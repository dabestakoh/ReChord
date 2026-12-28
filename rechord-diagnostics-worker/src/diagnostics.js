import { triageAndReplyToThread } from "./triage.js";

const MAX_BODY_BYTES = 320 * 1024;
const MAX_MULTIPART_BODY_BYTES = 9 * 1024 * 1024;
const MAX_METADATA_BYTES = 16 * 1024;
const MAX_REPORT_BYTES = 260 * 1024;
const MAX_ATTACHMENTS = 3;
const MAX_TOTAL_ATTACHMENT_BYTES = Math.floor(7.5 * 1024 * 1024);
const ALLOWED_ATTACHMENT_MIMES = new Map([
  ["image/jpeg", "jpg"],
  ["image/png", "png"],
  ["image/webp", "webp"],
  ["video/mp4", "mp4"],
  ["video/webm", "webm"],
]);
const MAX_PHONE_MODEL_CHARS = 120;
const MAX_ANDROID_VERSION_CHARS = 80;
const MAX_OUTPUT_USED_CHARS = 140;
const MAX_CATEGORY_CHARS = 60;
const MAX_CATEGORY_KEY_CHARS = 40;
const MAX_REPORTER_CHARS = 80;
const MAX_DESCRIPTION_CHARS = 1000;
const MAX_THREAD_NAME_CHARS = 100;

const RATE_WINDOW_MS = 10 * 60 * 1000;
const RATE_MAX_REQUESTS = 3;
const RATE_MAX_KEYS = 2000;

const REF_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
const ALLOWED_DISCORD_HOSTS = new Set([
  "discord.com",
  "discordapp.com",
  "ptb.discord.com",
  "canary.discord.com",
]);
const WEBHOOK_PATH_RE = /^\/api(?:\/v\d+)?\/webhooks\/\d+\/[A-Za-z0-9._-]+$/;
const SNOWFLAKE_RE = /^\d{15,25}$/;

export function isValidDiscordWebhookUrl(raw) {
  if (typeof raw !== "string" || !raw.trim()) return false;
  try {
    const url = new URL(raw.trim());
    return (
      url.protocol === "https:" &&
      ALLOWED_DISCORD_HOSTS.has(url.hostname.toLowerCase()) &&
      url.username === "" &&
      url.password === "" &&
      url.search === "" &&
      url.hash === "" &&
      WEBHOOK_PATH_RE.test(url.pathname)
    );
  } catch {
    return false;
  }
}

export function generateReferenceId(getRandomValues = (buf) => crypto.getRandomValues(buf)) {
  const bytes = new Uint8Array(6);
  getRandomValues(bytes);
  let code = "";
  for (let i = 0; i < bytes.length; i += 1) {
    code += REF_ALPHABET[bytes[i] % REF_ALPHABET.length];
  }
  return `RC-${code}`;
}

export function neutralizeMentions(text) {
  return String(text ?? "")
    .replace(/@(everyone|here)\b/gi, "@\u200b$1")
    .replace(/<@/g, "<\u200b@")
    .replace(/\]\(/g, "]\u200b(");
}

export function cleanSingleLine(value, maxChars) {
  return String(value ?? "")
    .replace(/[\r\n\t]+/g, " ")
    .replace(/[\x00-\x1f\x7f]/g, "")
    .trim()
    .slice(0, maxChars);
}

function cleanMultiLine(value, maxChars) {
  return String(value ?? "")
    .replace(/\r\n/g, "\n")
    .replace(/\r/g, "\n")
    .replace(/\t/g, " ")
    .replace(/[\x00-\x09\x0b-\x1f\x7f]/g, "")
    .trim()
    .slice(0, maxChars);
}

export function detectReportFlags(reportText) {
  let text = String(reportText ?? "");
  // Exclude the user-authored report block so typing words like "app crashed:" cannot spoof flags.
  if (text.startsWith("=== User Report ===")) {
    const endIdx = text.indexOf("\n===================");
    if (endIdx !== -1) {
      text = text.slice(endIdx + "\n===================".length);
    }
  }
  const hasCrash =
    text.includes("Last recorded crash") ||
    text.includes("Uncaught exception") ||
    text.includes("app crashed:");
  const hasUsbIssues =
    text.includes("Recent USB events") ||
    text.includes("USB events from the previous runs") ||
    text.includes("USB feedback trace (last failure");
  return { hasCrash, hasUsbIssues };
}

export function buildForumThreadName({ referenceId, category, phoneModel, hasCrash }) {
  const prefix = hasCrash ? `[${referenceId}] [Crash]` : `[${referenceId}]`;
  const parts = [category || "Report", phoneModel].filter(Boolean);
  const full = `${prefix} ${parts.join(" • ")}`;
  return full.length <= MAX_THREAD_NAME_CHARS
    ? full
    : `${full.slice(0, MAX_THREAD_NAME_CHARS - 1)}…`;
}

export function parseForumTagMap(raw) {
  if (typeof raw !== "string" || !raw.trim()) return {};
  try {
    const parsed = JSON.parse(raw);
    if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) return {};
    const out = {};
    for (const [key, value] of Object.entries(parsed)) {
      const id = String(value ?? "").trim();
      if (SNOWFLAKE_RE.test(id)) {
        out[key.toLowerCase()] = id;
      }
    }
    return out;
  } catch {
    return {};
  }
}

export function createRateLimiter({
  windowMs = RATE_WINDOW_MS,
  maxRequests = RATE_MAX_REQUESTS,
  maxKeys = RATE_MAX_KEYS,
} = {}) {
  const buckets = new Map();
  const normalizeKey = (ip) => cleanSingleLine(ip || "unknown", 64) || "unknown";
  return {
    allow(ip, now = Date.now()) {
      const key = normalizeKey(ip);
      const cutoff = now - windowMs;
      const existing = buckets.get(key);
      const recent = existing ? existing.filter((ts) => ts > cutoff) : [];
      if (recent.length >= maxRequests) {
        buckets.set(key, recent);
        return false;
      }
      recent.push(now);
      if (buckets.has(key)) {
        buckets.delete(key);
      } else if (buckets.size >= maxKeys) {
        const oldestKey = buckets.keys().next().value;
        if (oldestKey !== undefined) buckets.delete(oldestKey);
      }
      buckets.set(key, recent);
      return true;
    },
    release(ip, ts) {
      const key = normalizeKey(ip);
      const existing = buckets.get(key);
      if (!existing || existing.length === 0) return;
      const idx = existing.lastIndexOf(ts);
      if (idx !== -1) {
        existing.splice(idx, 1);
        if (existing.length === 0) {
          buckets.delete(key);
        }
      }
    },
  };
}

async function readBoundedBytes(request, maxBytes) {
  const declared = Number(request.headers.get("content-length"));
  if (Number.isFinite(declared) && declared > maxBytes) {
    return { tooLarge: true, bytes: new Uint8Array(0) };
  }
  if (!request.body) {
    return { tooLarge: false, bytes: new Uint8Array(0) };
  }
  const reader = request.body.getReader();
  const chunks = [];
  let total = 0;
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      total += value.byteLength;
      if (total > maxBytes) {
        await reader.cancel().catch(() => {});
        return { tooLarge: true, bytes: new Uint8Array(0) };
      }
      chunks.push(value);
    }
  } finally {
    reader.releaseLock();
  }
  const merged = new Uint8Array(total);
  let offset = 0;
  for (const chunk of chunks) {
    merged.set(chunk, offset);
    offset += chunk.byteLength;
  }
  return { tooLarge: false, bytes: merged };
}

async function readBoundedText(request, maxBytes) {
  const { tooLarge, bytes } = await readBoundedBytes(request, maxBytes);
  if (tooLarge) return { tooLarge: true, text: "" };
  return { tooLarge: false, text: new TextDecoder("utf-8").decode(bytes) };
}

const PNG_SIGNATURE = [0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a];
const PNG_IEND = [0x49, 0x45, 0x4e, 0x44, 0xae, 0x42, 0x60, 0x82];
const JPEG_EOI = [0xff, 0xd9];
const WEBM_EBML = [0x1a, 0x45, 0xdf, 0xa3];

function matchesBytesAt(buf, offset, expected) {
  if (offset < 0 || offset + expected.length > buf.length) return false;
  for (let i = 0; i < expected.length; i += 1) {
    if (buf[offset + i] !== expected[i]) return false;
  }
  return true;
}

function matchesAsciiAt(buf, offset, str) {
  if (offset < 0 || offset + str.length > buf.length) return false;
  for (let i = 0; i < str.length; i += 1) {
    if (buf[offset + i] !== str.charCodeAt(i)) return false;
  }
  return true;
}

function containsBytes(buf, needle) {
  if (needle.length === 0 || buf.length < needle.length) return false;
  outer: for (let i = 0; i <= buf.length - needle.length; i += 1) {
    for (let j = 0; j < needle.length; j += 1) {
      if (buf[i + j] !== needle[j]) continue outer;
    }
    return true;
  }
  return false;
}

function readUint32BE(buf, offset) {
  return (
    ((buf[offset] << 24) >>> 0) +
    ((buf[offset + 1] << 16) >>> 0) +
    ((buf[offset + 2] << 8) >>> 0) +
    (buf[offset + 3] >>> 0)
  );
}

function readUint32LE(buf, offset) {
  return (
    (buf[offset] >>> 0) +
    ((buf[offset + 1] << 8) >>> 0) +
    ((buf[offset + 2] << 16) >>> 0) +
    ((buf[offset + 3] << 24) >>> 0)
  );
}

async function hasCompleteMp4Boxes(blob, size) {
  if (size < 16) return false;
  let offset = 0;
  let hasFtyp = false;
  let hasMoov = false;
  let boxes = 0;
  while (offset < size && boxes < 4096) {
    if (offset + 8 > size) return false;
    const sliceEnd = Math.min(size, offset + 16);
    const hdr = new Uint8Array(await blob.slice(offset, sliceEnd).arrayBuffer());
    if (hdr.length < 8) return false;
    const rawSize = readUint32BE(hdr, 0);
    let boxSize = rawSize;
    let minHeader = 8;
    if (rawSize === 0) {
      boxSize = size - offset;
    } else if (rawSize === 1) {
      if (hdr.length < 16) return false;
      const hi = readUint32BE(hdr, 8);
      const lo = readUint32BE(hdr, 12);
      if (hi > 0x1fffff) return false;
      boxSize = hi * 0x100000000 + lo;
      minHeader = 16;
    }
    if (boxSize < minHeader || boxSize > size - offset) return false;
    if (matchesAsciiAt(hdr, 4, "ftyp")) hasFtyp = true;
    if (matchesAsciiAt(hdr, 4, "moov")) hasMoov = true;
    offset += boxSize;
    boxes += 1;
  }
  return hasFtyp && hasMoov && offset === size;
}

export async function isValidAttachmentBlob(blob, mime) {
  const size = Number(blob?.size ?? 0);
  if (!Number.isFinite(size) || size < 4 || typeof blob?.slice !== "function") return false;
  if (mime === "video/mp4") {
    return hasCompleteMp4Boxes(blob, size);
  }
  const head = new Uint8Array(await blob.slice(0, Math.min(size, 64)).arrayBuffer());
  const tail =
    size > 64
      ? new Uint8Array(await blob.slice(Math.max(0, size - 64), size).arrayBuffer())
      : head;

  if (mime === "image/jpeg") {
    return head.length >= 2 && head[0] === 0xff && head[1] === 0xd8 && containsBytes(tail, JPEG_EOI);
  }
  if (mime === "image/png") {
    return size >= 24 && matchesBytesAt(head, 0, PNG_SIGNATURE) && containsBytes(tail, PNG_IEND);
  }
  if (mime === "image/webp") {
    if (size < 16 || !matchesAsciiAt(head, 0, "RIFF") || !matchesAsciiAt(head, 8, "WEBP")) {
      return false;
    }
    const riffPayloadSize = readUint32LE(head, 4);
    return riffPayloadSize >= 4 && 8 + riffPayloadSize <= size;
  }
  if (mime === "video/webm") {
    return matchesBytesAt(head, 0, WEBM_EBML);
  }
  return false;
}

function formatBytesSummary(bytes) {
  if (bytes < 1024 * 1024) {
    return `${Math.max(1, Math.round(bytes / 1024))} KB`;
  }
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

async function parseSubmissionRequest(request) {
  const contentType = String(request.headers.get("content-type") || "").toLowerCase();
  if (contentType.startsWith("multipart/form-data")) {
    const { tooLarge, bytes } = await readBoundedBytes(request, MAX_MULTIPART_BODY_BYTES);
    if (tooLarge) return { status: 413, error: "payload_too_large" };

    let incomingForm;
    try {
      const clone = new Request(request.url, {
        method: "POST",
        headers: { "Content-Type": request.headers.get("content-type") || "multipart/form-data" },
        body: bytes,
      });
      incomingForm = await clone.formData();
    } catch {
      return { status: 422, error: "invalid_multipart" };
    }

    const rawMeta = incomingForm.get("metadata");
    const metaText = typeof rawMeta === "string" ? rawMeta : rawMeta && typeof rawMeta.text === "function" ? await rawMeta.text() : "";
    if (!metaText || new TextEncoder().encode(metaText).byteLength > MAX_METADATA_BYTES) {
      return { status: 422, error: "invalid_metadata" };
    }
    let body;
    try {
      body = JSON.parse(metaText);
    } catch {
      return { status: 422, error: "invalid_json" };
    }
    if (!body || typeof body !== "object" || Array.isArray(body)) {
      return { status: 422, error: "invalid_payload" };
    }

    const rawReport = incomingForm.get("report");
    const reportText =
      typeof rawReport === "string"
        ? rawReport
        : rawReport && typeof rawReport.text === "function"
          ? await rawReport.text()
          : "";

    const rawAttachments = [
      ...incomingForm.getAll("attachment"),
      ...incomingForm.getAll("attachments"),
    ].filter((item) => item && typeof item !== "string" && typeof item.arrayBuffer === "function");

    if (rawAttachments.length > MAX_ATTACHMENTS) {
      return { status: 422, error: "too_many_attachments" };
    }

    const attachments = [];
    let totalAttachmentBytes = 0;
    for (let i = 0; i < rawAttachments.length; i += 1) {
      const file = rawAttachments[i];
      const mime = String(file.type || "").split(";")[0].trim().toLowerCase();
      const ext = ALLOWED_ATTACHMENT_MIMES.get(mime);
      if (!ext) {
        return { status: 422, error: "unsupported_attachment_type" };
      }
      const size = Number(file.size ?? 0);
      if (!Number.isFinite(size) || size <= 0) {
        return { status: 422, error: "empty_attachment" };
      }
      totalAttachmentBytes += size;
      if (totalAttachmentBytes > MAX_TOTAL_ATTACHMENT_BYTES) {
        return { status: 413, error: "attachments_too_large" };
      }
      attachments.push({
        blob: file,
        mime,
        fileName: `attachment-${i + 1}.${ext}`,
        size,
      });
    }

    for (const item of attachments) {
      if (!(await isValidAttachmentBlob(item.blob, item.mime))) {
        return { status: 422, error: "invalid_attachment" };
      }
    }

    return {
      status: 200,
      body,
      report: reportText.trim(),
      attachments,
      totalAttachmentBytes,
    };
  }

  const { tooLarge, text: rawBody } = await readBoundedText(request, MAX_BODY_BYTES);
  if (tooLarge) return { status: 413, error: "payload_too_large" };

  let body;
  try {
    body = JSON.parse(rawBody);
  } catch {
    return { status: 422, error: "invalid_json" };
  }
  if (!body || typeof body !== "object" || Array.isArray(body)) {
    return { status: 422, error: "invalid_payload" };
  }
  return {
    status: 200,
    body,
    report: typeof body.report === "string" ? body.report.trim() : "",
    attachments: [],
    totalAttachmentBytes: 0,
  };
}

function jsonResponse(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
    },
  });
}

export async function handleDiagnosticsRequest(request, env = {}, options = {}) {
  const url = new URL(request.url);
  const path = url.pathname.replace(/\/+$/, "") || "/";

  if (path === "/health") {
    if (request.method !== "GET" && request.method !== "HEAD") {
      return jsonResponse({ ok: false, error: "method_not_allowed" }, 405);
    }
    return jsonResponse({ ok: true }, 200);
  }

  if (path !== "/api/diagnostics/submit") {
    return jsonResponse({ ok: false, error: "not_found" }, 404);
  }

  if (request.method !== "POST") {
    return jsonResponse({ ok: false, error: "method_not_allowed" }, 405);
  }

  const webhookUrl = String(env.DISCORD_DIAGNOSTICS_WEBHOOK_URL ?? "").trim();
  if (!isValidDiscordWebhookUrl(webhookUrl)) {
    return jsonResponse({ ok: false, error: "not_configured" }, 503);
  }

  const nowFn = options.now ?? Date.now;
  const parsed = await parseSubmissionRequest(request);
  if (parsed.status !== 200) {
    return jsonResponse({ ok: false, error: parsed.error }, parsed.status);
  }
  const { body, report, attachments, totalAttachmentBytes } = parsed;

  const description = cleanMultiLine(body.description, MAX_DESCRIPTION_CHARS);
  if (!report || !description) {
    return jsonResponse({ ok: false, error: "missing_required_fields" }, 422);
  }
  const reportBytes = new TextEncoder().encode(report).byteLength;
  if (reportBytes > MAX_REPORT_BYTES) {
    return jsonResponse({ ok: false, error: "payload_too_large" }, 413);
  }

  const rateLimiter = options.rateLimiter;
  const requestTs = nowFn();
  const clientIp =
    request.headers.get("cf-connecting-ip") ||
    request.headers.get("x-forwarded-for")?.split(",")[0] ||
    "unknown";
  if (rateLimiter && !rateLimiter.allow(clientIp, requestTs)) {
    return jsonResponse({ ok: false, error: "rate_limited" }, 429);
  }

  const phoneModel = cleanSingleLine(body.phoneModel, MAX_PHONE_MODEL_CHARS) || "Unknown";
  const androidVersion = cleanSingleLine(body.androidVersion, MAX_ANDROID_VERSION_CHARS) ||
    (Number.isInteger(body.androidSdk) ? `SDK ${body.androidSdk}` : "Unknown");
  const outputUsed = cleanSingleLine(body.outputUsed, MAX_OUTPUT_USED_CHARS) || "Not specified";
  const category = cleanSingleLine(body.category, MAX_CATEGORY_CHARS) || "Other";
  const categoryKey = cleanSingleLine(body.categoryKey, MAX_CATEGORY_KEY_CHARS).toLowerCase();
  const reporter = cleanSingleLine(body.reporter, MAX_REPORTER_CHARS) || "Anonymous";
  const appVersion = cleanSingleLine(body.appVersion, 64) || "Unknown";
  const buildType = cleanSingleLine(body.buildType, 32);
  const buildNumber = cleanSingleLine(body.buildNumber, 32);

  const appLabel = [
    appVersion,
    buildType ? `(${buildType})` : "",
    buildNumber ? `#${buildNumber}` : "",
  ]
    .filter(Boolean)
    .join(" ");

  const referenceId = generateReferenceId(options.getRandomValues);
  const { hasCrash, hasUsbIssues } = detectReportFlags(report);

  const safeDescription = neutralizeMentions(description);
  const safeReporter = neutralizeMentions(reporter);
  const safePhoneModel = neutralizeMentions(phoneModel);
  const safeAndroidVersion = neutralizeMentions(androidVersion);
  const safeOutputUsed = neutralizeMentions(outputUsed);
  const safeCategory = neutralizeMentions(category);

  const channelType = cleanSingleLine(env.DISCORD_CHANNEL_TYPE || "forum", 16).toLowerCase();
  const isForum = channelType !== "text";

  const discordPayload = {
    username: "ReChord Diagnostics",
    allowed_mentions: { parse: [] },
    embeds: [
      {
        title: hasCrash
          ? `[${referenceId}] Crash • ${safeCategory}`
          : `[${referenceId}] ${safeCategory}`,
        color: hasCrash ? 0xed4245 : 0x5865f2,
        description: safeDescription,
        fields: [
          { name: "Reporter", value: safeReporter, inline: true },
          { name: "Category", value: safeCategory, inline: true },
          { name: "App", value: neutralizeMentions(appLabel), inline: true },
          { name: "Phone Model", value: safePhoneModel, inline: true },
          { name: "Android Version", value: safeAndroidVersion, inline: true },
          { name: "Output Used", value: safeOutputUsed, inline: true },
          {
            name: "Auto-Flags",
            value: `Crash: ${hasCrash ? "Yes" : "No"} • USB Issues: ${hasUsbIssues ? "Yes" : "No"}${
              attachments.length > 0
                ? ` • Attachments: ${attachments.length} (${formatBytesSummary(totalAttachmentBytes)})`
                : ""
            }`,
            inline: false,
          },
        ],
        footer: { text: `Reference ID: ${referenceId}` },
        timestamp: new Date(nowFn()).toISOString(),
      },
    ],
  };

  if (isForum) {
    discordPayload.thread_name = buildForumThreadName({
      referenceId,
      category: safeCategory,
      phoneModel: safePhoneModel,
      hasCrash,
    });
    const tagMap = parseForumTagMap(env.DISCORD_FORUM_TAG_MAP);
    const appliedTags = [];
    if (categoryKey && tagMap[categoryKey]) appliedTags.push(tagMap[categoryKey]);
    if (hasCrash && tagMap.crash && !appliedTags.includes(tagMap.crash)) {
      appliedTags.push(tagMap.crash);
    }
    if (appliedTags.length > 0) {
      discordPayload.applied_tags = appliedTags;
    }
  }

  const formData = new FormData();
  formData.append("payload_json", JSON.stringify(discordPayload));
  formData.append(
    "files[0]",
    new Blob([report], { type: "text/plain; charset=utf-8" }),
    `rechord-diagnostics-${referenceId}.txt`,
  );
  for (let i = 0; i < attachments.length; i += 1) {
    const item = attachments[i];
    formData.append(`files[${i + 1}]`, item.blob, item.fileName);
  }

  const fetchImpl = options.fetch ?? fetch;
  let discordResponse;
  try {
    discordResponse = await fetchImpl(`${webhookUrl}?wait=true`, {
      method: "POST",
      body: formData,
    });
  } catch {
    rateLimiter?.release?.(clientIp, requestTs);
    return jsonResponse({ ok: false, error: "upstream_unreachable" }, 502);
  }

  if (discordResponse.status === 429) {
    rateLimiter?.release?.(clientIp, requestTs);
    return jsonResponse({ ok: false, error: "rate_limited" }, 429);
  }

  if (!discordResponse.ok) {
    rateLimiter?.release?.(clientIp, requestTs);
    return jsonResponse({ ok: false, error: "upstream_failed" }, 502);
  }

  if (
    isForum &&
    typeof options.waitUntil === "function" &&
    typeof env.DISCORD_DEFECTS_BOT_TOKEN === "string" &&
    env.DISCORD_DEFECTS_BOT_TOKEN.trim()
  ) {
    const discordMessage = await discordResponse.json().catch(() => null);
    const threadId = discordMessage?.channel_id || discordMessage?.id || "";
    if (SNOWFLAKE_RE.test(String(threadId))) {
      options.waitUntil(
        triageAndReplyToThread(
          {
            threadId: String(threadId),
            referenceId,
            category: safeCategory,
            appLabel,
            phoneModel: safePhoneModel,
            androidVersion: safeAndroidVersion,
            outputUsed: safeOutputUsed,
            description,
            report,
            attachmentCount: attachments.length,
          },
          env,
          {
            fetch: fetchImpl,
            channelId: env.DISCORD_DEFECTS_CHANNEL_ID || "",
          }
        ).catch(() => null)
      );
    }
  }

  return jsonResponse({ ok: true, referenceId }, 200);
}
