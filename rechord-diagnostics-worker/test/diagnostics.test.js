import test from "node:test";
import assert from "node:assert/strict";
import {
  buildForumThreadName,
  createRateLimiter,
  handleDiagnosticsRequest,
  isValidDiscordWebhookUrl,
  neutralizeMentions,
} from "../src/diagnostics.js";

const VALID_WEBHOOK = "https://discord.com/api/webhooks/123456789012345678/AbCdEfGhIjKlMnOpQrStUvWxYz-123456";

function makeRequest(body, { ip = "203.0.113.10", method = "POST", path = "/api/diagnostics/submit" } = {}) {
  return new Request(`https://diagnostics.example.workers.dev${path}`, {
    method,
    headers: {
      "Content-Type": "application/json",
      "CF-Connecting-IP": ip,
    },
    body: body === undefined ? undefined : typeof body === "string" ? body : JSON.stringify(body),
  });
}

function validPayload(overrides = {}) {
  return {
    phoneModel: "Poco F9 Ultra",
    androidVersion: "Android 15 (SDK 35)",
    outputUsed: "USB DAC",
    category: "USB DAC",
    categoryKey: "usb_dac",
    reporter: "@marlon",
    description: "Crackling after 2 minutes on 192 kHz FLAC",
    appVersion: "1.32.6",
    buildType: "debug",
    buildNumber: "42",
    androidSdk: 35,
    report: "=== User Report ===\nReChord 1.32.6\nRecent USB events\nopen ok",
    ...overrides,
  };
}

test("GET /health returns 200 ok", async () => {
  const res = await handleDiagnosticsRequest(
    new Request("https://diagnostics.example.workers.dev/health", { method: "GET" }),
  );
  assert.equal(res.status, 200);
  assert.deepEqual(await res.json(), { ok: true });
});

test("isValidDiscordWebhookUrl accepts Discord webhooks only", () => {
  assert.equal(isValidDiscordWebhookUrl(VALID_WEBHOOK), true);
  assert.equal(isValidDiscordWebhookUrl("https://discordapp.com/api/v10/webhooks/123/abc_123"), true);
  assert.equal(isValidDiscordWebhookUrl("http://discord.com/api/webhooks/123/abc"), false);
  assert.equal(isValidDiscordWebhookUrl("https://evil.example.com/api/webhooks/123/abc"), false);
  assert.equal(isValidDiscordWebhookUrl(`${VALID_WEBHOOK}?wait=true`), false);
});

test("POST submits multipart forum post with structured embed and .txt attachment", async () => {
  let capturedUrl = null;
  let capturedFormData = null;
  const mockFetch = async (url, init) => {
    capturedUrl = url;
    capturedFormData = init.body;
    return new Response(JSON.stringify({ id: "1" }), { status: 200 });
  };

  const res = await handleDiagnosticsRequest(
    makeRequest(validPayload()),
    { DISCORD_DIAGNOSTICS_WEBHOOK_URL: VALID_WEBHOOK },
    {
      fetch: mockFetch,
      rateLimiter: createRateLimiter(),
      getRandomValues: (buf) => buf.set([0, 1, 2, 3, 4, 5]),
      now: () => Date.UTC(2026, 3, 1, 12, 0, 0),
    },
  );

  assert.equal(res.status, 200);
  const body = await res.json();
  assert.equal(body.ok, true);
  assert.match(body.referenceId, /^RC-[A-Z2-9]{6}$/);
  assert.equal(capturedUrl, `${VALID_WEBHOOK}?wait=true`);

  const payloadJson = JSON.parse(capturedFormData.get("payload_json"));
  assert.deepEqual(payloadJson.allowed_mentions, { parse: [] });
  assert.equal(payloadJson.thread_name, `[${body.referenceId}] USB DAC • Poco F9 Ultra`);
  assert.equal(payloadJson.embeds[0].color, 0x5865f2);
  assert.equal(payloadJson.embeds[0].description, "Crackling after 2 minutes on 192 kHz FLAC");

  const fields = Object.fromEntries(payloadJson.embeds[0].fields.map((f) => [f.name, f.value]));
  assert.equal(fields["Phone Model"], "Poco F9 Ultra");
  assert.equal(fields["Android Version"], "Android 15 (SDK 35)");
  assert.equal(fields["Output Used"], "USB DAC");
  assert.equal(fields["Category"], "USB DAC");
  assert.equal(fields["Reporter"], "@marlon");
  assert.equal(fields["App"], "1.32.6 (debug) #42");
  assert.equal(fields["Auto-Flags"], "Crash: No • USB Issues: Yes");

  const file = capturedFormData.get("files[0]");
  assert.equal(file.name, `rechord-diagnostics-${body.referenceId}.txt`);
  assert.match(await file.text(), /Recent USB events/);
});

test("Crash reports use red color, [Crash] thread prefix, and optional forum tags", async () => {
  let payloadJson = null;
  const res = await handleDiagnosticsRequest(
    makeRequest(validPayload({ report: "ReChord\nLast recorded crash\nNullPointerException" })),
    {
      DISCORD_DIAGNOSTICS_WEBHOOK_URL: VALID_WEBHOOK,
      DISCORD_FORUM_TAG_MAP: JSON.stringify({ usb_dac: "111111111111111111", crash: "222222222222222222" }),
    },
    {
      fetch: async (_url, init) => {
        payloadJson = JSON.parse(init.body.get("payload_json"));
        return new Response("{}", { status: 200 });
      },
      rateLimiter: createRateLimiter(),
    },
  );
  assert.equal(res.status, 200);
  assert.equal(payloadJson.embeds[0].color, 0xed4245);
  assert.match(payloadJson.thread_name, /\[Crash\]/);
  assert.deepEqual(payloadJson.applied_tags, ["111111111111111111", "222222222222222222"]);
});

test("DISCORD_CHANNEL_TYPE=text omits thread_name", async () => {
  let payloadJson = null;
  const res = await handleDiagnosticsRequest(
    makeRequest(validPayload()),
    {
      DISCORD_DIAGNOSTICS_WEBHOOK_URL: VALID_WEBHOOK,
      DISCORD_CHANNEL_TYPE: "text",
    },
    {
      fetch: async (_url, init) => {
        payloadJson = JSON.parse(init.body.get("payload_json"));
        return new Response("{}", { status: 200 });
      },
      rateLimiter: createRateLimiter(),
    },
  );
  assert.equal(res.status, 200);
  assert.equal("thread_name" in payloadJson, false);
});

test("Mention neutralization and forum thread name cap at 100 chars", () => {
  const safe = neutralizeMentions("ping @everyone and @here and <@123456> [click](https://evil.example)");
  assert.equal(safe.includes("@everyone"), false);
  assert.equal(safe.includes("@here"), false);
  assert.equal(safe.includes("<@123456>"), false);
  assert.equal(safe.includes("[click](https://evil.example)"), false);

  const longTitle = buildForumThreadName({
    referenceId: "RC-ABCDEF",
    category: "Playback / Audio",
    phoneModel: "Very Long Device Name ".repeat(10),
    hasCrash: true,
  });
  assert.ok(longTitle.length <= 100);
});

test("Rate limiter blocks 4th request from same IP within 10 min", async () => {
  const rateLimiter = createRateLimiter();
  const mockFetch = async () => new Response("{}", { status: 200 });
  const env = { DISCORD_DIAGNOSTICS_WEBHOOK_URL: VALID_WEBHOOK };
  const t0 = 1_700_000_000_000;

  for (let i = 0; i < 3; i += 1) {
    const res = await handleDiagnosticsRequest(makeRequest(validPayload(), { ip: "198.51.100.1" }), env, {
      fetch: mockFetch,
      rateLimiter,
      now: () => t0 + i * 1000,
    });
    assert.equal(res.status, 200);
  }

  const blocked = await handleDiagnosticsRequest(makeRequest(validPayload(), { ip: "198.51.100.1" }), env, {
    fetch: mockFetch,
    rateLimiter,
    now: () => t0 + 5000,
  });
  assert.equal(blocked.status, 429);

  const otherIp = await handleDiagnosticsRequest(makeRequest(validPayload(), { ip: "198.51.100.2" }), env, {
    fetch: mockFetch,
    rateLimiter,
    now: () => t0 + 5000,
  });
  assert.equal(otherIp.status, 200);
});

test("Validation and upstream error codes: 503, 413, 422, 502", async () => {
  const missingWebhook = await handleDiagnosticsRequest(makeRequest(validPayload()), {});
  assert.equal(missingWebhook.status, 503);

  const env = { DISCORD_DIAGNOSTICS_WEBHOOK_URL: VALID_WEBHOOK };

  const invalidJson = await handleDiagnosticsRequest(makeRequest("{broken"), env);
  assert.equal(invalidJson.status, 422);

  const missingDesc = await handleDiagnosticsRequest(makeRequest(validPayload({ description: "   " })), env);
  assert.equal(missingDesc.status, 422);

  const tooBig = await handleDiagnosticsRequest(
    makeRequest(validPayload({ report: "a".repeat(330 * 1024) })),
    env,
  );
  assert.equal(tooBig.status, 413);

  const reportOver260kUnder320k = await handleDiagnosticsRequest(
    makeRequest(validPayload({ report: "a".repeat(270 * 1024) })),
    env,
  );
  assert.equal(reportOver260kUnder320k.status, 413);

  const upstreamFail = await handleDiagnosticsRequest(makeRequest(validPayload()), env, {
    fetch: async () => new Response("error", { status: 500 }),
  });
  assert.equal(upstreamFail.status, 502);

  const upstreamRateLimited = await handleDiagnosticsRequest(makeRequest(validPayload()), env, {
    fetch: async () => new Response("slow down", { status: 429 }),
  });
  assert.equal(upstreamRateLimited.status, 429);
});

test("User description mentioning crash text does not trigger Crash flag", async () => {
  let payloadJson = null;
  const res = await handleDiagnosticsRequest(
    makeRequest(
      validPayload({
        report:
          "=== User Report ===\nDescription:\nNot a crash, just typing app crashed: and Last recorded crash\n===================\n\nReChord 1.32.6\nPhone\nmodel: Test",
      }),
    ),
    { DISCORD_DIAGNOSTICS_WEBHOOK_URL: VALID_WEBHOOK },
    {
      fetch: async (_url, init) => {
        payloadJson = JSON.parse(init.body.get("payload_json"));
        return new Response("{}", { status: 200 });
      },
      rateLimiter: createRateLimiter(),
    },
  );
  assert.equal(res.status, 200);
  assert.equal(payloadJson.embeds[0].color, 0x5865f2);
  assert.equal(payloadJson.thread_name.includes("[Crash]"), false);
});

test("Failed validation and Discord 5xx outages do not consume rate limit quota", async () => {
  const rateLimiter = createRateLimiter();
  const env = { DISCORD_DIAGNOSTICS_WEBHOOK_URL: VALID_WEBHOOK };
  const t0 = 1_700_000_000_000;

  for (let i = 0; i < 4; i += 1) {
    const invalid = await handleDiagnosticsRequest(
      makeRequest(validPayload({ description: "" }), { ip: "198.51.100.55" }),
      env,
      { rateLimiter, now: () => t0 + i * 100 },
    );
    assert.equal(invalid.status, 422);
  }

  for (let i = 0; i < 3; i += 1) {
    const outage = await handleDiagnosticsRequest(
      makeRequest(validPayload(), { ip: "198.51.100.55" }),
      env,
      {
        fetch: async () => new Response("err", { status: 500 }),
        rateLimiter,
        now: () => t0 + 1000 + i * 100,
      },
    );
    assert.equal(outage.status, 502);
  }

  const ok = await handleDiagnosticsRequest(
    makeRequest(validPayload(), { ip: "198.51.100.55" }),
    env,
    {
      fetch: async () => new Response("{}", { status: 200 }),
      rateLimiter,
      now: () => t0 + 2000,
    },
  );
  assert.equal(ok.status, 200);
});

test("Multipart upload forwards up to 3 screenshots/videos alongside .txt log", async () => {
  const form = new FormData();
  const meta = validPayload();
  delete meta.report;
  form.append("metadata", JSON.stringify(meta));
  form.append("report", new Blob(["ReChord 1.32.6\nPhone\nmodel: Poco"], { type: "text/plain" }), "log.txt");
  form.append("attachment", new Blob([new Uint8Array([0xff, 0xd8, 0xff, 0xd9])], { type: "image/jpeg" }), "shot1.jpg");
  form.append(
    "attachment",
    new Blob(
      [
        new Uint8Array([
          0x00, 0x00, 0x00, 0x0c, 0x66, 0x74, 0x79, 0x70, 0x69, 0x73, 0x6f, 0x6d,
          0x00, 0x00, 0x00, 0x08, 0x6d, 0x6f, 0x6f, 0x76,
        ]),
      ],
      { type: "video/mp4" },
    ),
    "clip.mp4",
  );

  let forwarded = null;
  const res = await handleDiagnosticsRequest(
    new Request("https://diagnostics.example.workers.dev/api/diagnostics/submit", {
      method: "POST",
      headers: { "CF-Connecting-IP": "198.51.100.88" },
      body: form,
    }),
    { DISCORD_DIAGNOSTICS_WEBHOOK_URL: VALID_WEBHOOK },
    {
      fetch: async (_url, init) => {
        forwarded = init.body;
        return new Response("{}", { status: 200 });
      },
      rateLimiter: createRateLimiter(),
    },
  );

  assert.equal(res.status, 200);
  const json = await res.json();
  assert.match(json.referenceId, /^RC-[A-Z2-9]{6}$/);
  assert.equal(forwarded.get("files[0]").name, `rechord-diagnostics-${json.referenceId}.txt`);
  assert.equal(forwarded.get("files[1]").name, "attachment-1.jpg");
  assert.equal(forwarded.get("files[2]").name, "attachment-2.mp4");
  const payload = JSON.parse(forwarded.get("payload_json"));
  const flagsField = payload.embeds[0].fields.find((f) => f.name === "Auto-Flags");
  assert.match(flagsField.value, /Attachments: 2/);
});

test("Multipart upload enforces max 3 count, allowed MIME types, and 7.5 MB total cap", async () => {
  const env = { DISCORD_DIAGNOSTICS_WEBHOOK_URL: VALID_WEBHOOK };
  const makeMultipart = (files) => {
    const form = new FormData();
    const meta = validPayload();
    delete meta.report;
    form.append("metadata", JSON.stringify(meta));
    form.append("report", "ReChord 1.32.6\nlog");
    for (const [bytes, type, name] of files) {
      form.append("attachment", new Blob([bytes], { type }), name);
    }
    return new Request("https://diagnostics.example.workers.dev/api/diagnostics/submit", {
      method: "POST",
      body: form,
    });
  };

  const tooMany = await handleDiagnosticsRequest(
    makeMultipart([
      [new Uint8Array(10), "image/jpeg", "1.jpg"],
      [new Uint8Array(10), "image/jpeg", "2.jpg"],
      [new Uint8Array(10), "image/jpeg", "3.jpg"],
      [new Uint8Array(10), "image/jpeg", "4.jpg"],
    ]),
    env,
  );
  assert.equal(tooMany.status, 422);

  const badType = await handleDiagnosticsRequest(
    makeMultipart([[new Uint8Array(10), "application/pdf", "bad.pdf"]]),
    env,
  );
  assert.equal(badType.status, 422);

  const overTotalLimit = await handleDiagnosticsRequest(
    makeMultipart([
      [new Uint8Array(4 * 1024 * 1024), "video/mp4", "a.mp4"],
      [new Uint8Array(4 * 1024 * 1024), "video/mp4", "b.mp4"],
    ]),
    env,
  );
  assert.equal(overTotalLimit.status, 413);

  const truncatedJpeg = await handleDiagnosticsRequest(
    makeMultipart([[new Uint8Array([0xff, 0xd8, 0xff, 0xe0, 0x01, 0x02]), "image/jpeg", "broken.jpg"]]),
    env,
  );
  assert.equal(truncatedJpeg.status, 422);
  assert.equal((await truncatedJpeg.json()).error, "invalid_attachment");

  const truncatedPng = await handleDiagnosticsRequest(
    makeMultipart([
      [new Uint8Array([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, ...new Uint8Array(32)]), "image/png", "cut.png"],
    ]),
    env,
  );
  assert.equal(truncatedPng.status, 422);
  assert.equal((await truncatedPng.json()).error, "invalid_attachment");

  const spoofedMp4 = await handleDiagnosticsRequest(
    makeMultipart([[new TextEncoder().encode("not a real mp4 file"), "video/mp4", "fake.mp4"]]),
    env,
  );
  assert.equal(spoofedMp4.status, 422);
  assert.equal((await spoofedMp4.json()).error, "invalid_attachment");

  const truncatedMp4NoMoov = await handleDiagnosticsRequest(
    makeMultipart([
      [
        new Uint8Array([0x00, 0x00, 0x00, 0x0c, 0x66, 0x74, 0x79, 0x70, 0x69, 0x73, 0x6f, 0x6d, 0x00, 0x00, 0x00, 0x20, 0x6d, 0x64, 0x61, 0x74]),
        "video/mp4",
        "cut.mp4",
      ],
    ]),
    env,
  );
  assert.equal(truncatedMp4NoMoov.status, 422);
  assert.equal((await truncatedMp4NoMoov.json()).error, "invalid_attachment");
});
