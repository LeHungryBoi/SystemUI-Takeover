# Takeover

> **Agent & Developer Notice:** Read [PROGRESS.md](./PROGRESS.md) before modifying Recents `TaskSnapshot` or `system_server` hooks — it logs Android 17 (API 37) APIs that have already been tested and failed so you do not repeat them.

Takeover (`com.wide.takeover`) is an LSPosed/Xposed gesture launcher built on EdgeX's multi-zone input interception engine, paired with a Compose configuration UI, `DummyTakeoverActivity`, and `CustomRecentsActivity`.

See [ARCHITECTURE.md](./ARCHITECTURE.md) for system architecture and [docs/backend_api.md](./docs/backend_api.md) for backend and AIDL contracts.
