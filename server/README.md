# Shared Shopping List server (local prototype)

A private-list API for optional household sync. Android is still responsible for local storage, outbox and offline UI. API contract: [sync-api.md](../docs/sync-api.md).

## Local testing (default)

Use Node 24 and npm. Dependencies are pinned in package-lock.json. No Cloudflare account, real database, credentials, subscription or deployment are needed. The checked-in database ID is deliberately a dummy ID and the worker's local-only guard rejects non-loopback hosts (Android emulator's host alias is also allowed). Do not run remote migration or deployment commands against this local config. The separate [family pilot](../docs/family-pilot.md) is explicit and restricted.

```sh
npm ci
npm run typecheck
npm test
npm run migrate:local
npm run dev
```

Alternatively, `npm run dev:miniflare` starts the actual local Workers runtime + local D1 at 127.0.0.1:8787 and initializes a distinct persistent development database in .local-state. It is useful where Wrangler's dev UI is unavailable. Both commands bind to loopback. Only use synthetic list data. Android emulator: 10.0.2.2:8787, if host/network permits. A physical device may use adb reverse for 127.0.0.1:8787; do not expose the local API to public networks.

## Current safeguards

- Independent cryptographically random device and invitation tokens; server retains only SHA-256 hashes. No shared account password, user email or device location; optional user-chosen device name.
- Owner invitation, 15-minute expiry, atomic single use and max 10 devices / five open invites per household. Owner revokes members; member can leave; owner can purge complete household.
- D1 transactional mutation insertion, per-household monotonic cursor, canonical payload for exactly-once replay, per-field patches, list/item tombstones, UUIDs and explicit ignored acknowledgements. Reusing a mutation ID with different content aborts the complete batch. Household scoped authorization is checked during batch reads/writes.
- Bounded JSON body (128 KiB), 100 mutations per push, 200 visible changes per pull, strict field validation, 20,000 total mutations per household, device limit 120 requests/minute; pairing 5 household creations/hour and 60 join attempts/hour per pseudonymous IP key; invalid tokens 300 attempts/hour. Rate limits protect prototype abuse but are not a production DDoS defense. Pairing rate keys are HMAC-derived, not raw IP addresses, and old keys are removed on later pairing calls.
- No list content, bearer tokens, IP addresses or invitation tokens sent to telemetry by Worker. Error responses are machine codes, not SQL exceptions. No real credentials in source. Keep Cloudflare platform logging configured to avoid payload logging in any future deployment.

## Verified local tests

Run `npm test`: TypeScript compilation and Node test harness execute HTTP requests against workerd using Miniflare and the actual D1 binding, applying the production-style SQL migration to an isolated database. Tests verify concurrent invite capture, expiry, sharing, cross-household isolation, exact retries and atomic conflict rollback, per-field concurrent updates, tombstones, cursor paging, revoke, leave, cascade deletion, input and rate bounds. Wrangler local migration also independently verified. The cloud host's Wrangler dev terminal UI may fail when enumerating interfaces; the Miniflare test harness avoids that UI.

## Android client-to-local-Worker test

On an isolated host with accelerated Android emulation, start `npm run dev:miniflare` in this directory and confirm `http://127.0.0.1:8787/v1/health` succeeds. From the repository root, run:

```sh
./gradlew :app:pixel2api34DebugAndroidTest -PlocalSyncTest=true
```

The manual Android device workflow also exposes the optional `live_sync` checkbox, starting the local Worker on the public standard runner only for that run. No Cloudflare credentials or deployment, no runner cache or uploaded artifacts. Without the explicit flag the network test is skipped; with it, an unreachable Worker fails the test.

This exercises two separate persistent Room client stores and the real Android HTTP transport and Keystore against actual Workers/D1. It checks pairing without implicit list upload, explicit sharing, member edits queued during an injected connection failure, reopen with pending edits, a lost response after a committed mutation, exact replay, convergence and local-list isolation. It does not exercise two separate emulator OS instances, their UI, or airplane-mode connectivity. Those remain distinct acceptance tests.

## Before any real deployment or commercial release

- Obtain explicit authorization for a production account/resource and separate config; real D1 ID, HTTPS endpoint, secret HMAC key, secure deployment identity, secrets rotation, scoped access, backup and cost/quota controls. No paid resources without permission.
- Current mutation history cap is intentionally hard: after 20,000 operations sync for new mutations returns 409 but existing mutations and pulls work. Android local data must remain usable. Implement versioned compact snapshots with tombstone safety, bounded deduplication/replay retention and deliberate stale-client reset protocol before production; preserve local pending edits. Deleted item text still exists in the v1 history until household purge; do not claim individual item content is immediately erased everywhere. Test compaction/recovery under two offline devices.
- Device tokens currently have no identity-based account recovery. Lost owner device requires recovery or data export/restore in a new household; no owner transfer yet. Design secure owner recovery/transfer, token rotation and recovery UX before release. Member leave removes credentials, not the shared household's collaborative list content, as described to users. Owner deletion cascades through live database tables; production provider backups may have retention, which must be disclosed.
- Establish deletion/retention policy (including web-based deletion request pathway if Play rules apply), support/contact, data safety/privacy disclosures. No production analytics or ad SDK; never use list content for advertising/telemetry. Household-wide ad entitlement requires trusted Google Play verification and explicit membership limits before release.
- Load-test edge/DB quotas and failure behavior; authenticated device rate limiter consumes writes even on polling. D1 free limits are account-wide and can stop sync. No auto-upgrade to paid tier. Add public endpoint abuse mitigation and monitor only aggregate status/volume, not item content.
