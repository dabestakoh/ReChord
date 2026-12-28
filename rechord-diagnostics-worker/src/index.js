import { createRateLimiter, handleDiagnosticsRequest } from "./diagnostics.js";
import { runScheduledTriageSweep } from "./triage.js";

const rateLimiter = createRateLimiter();

export default {
  async fetch(request, env, ctx) {
    return handleDiagnosticsRequest(request, env, {
      rateLimiter,
      waitUntil: (promise) => ctx?.waitUntil?.(promise),
    });
  },

  async scheduled(_event, env, ctx) {
    ctx.waitUntil(runScheduledTriageSweep(env));
  },
};
