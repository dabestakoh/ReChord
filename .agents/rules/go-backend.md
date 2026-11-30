---
trigger: glob
globs:
  - "backend/**/*.go"
---
# Go Backend Rules (`backend/`)

- **Concurrency & State:** Guard shared hub/party/presence maps and clocks with explicit mutexes or channel ownership; avoid data races (verify with `go test -race ./...`).
- **Stateless & Clean Handlers:** Keep HTTP/WebSocket handlers bounded with timeouts, validate inputs early, return consistent JSON error responses, and never log secrets or PII.
- **Protocol Compatibility:** Preserve `protocol` message schemas used by ReChord's Ktor WebSocket client (`ListenTogether`) and diagnostics endpoint.
