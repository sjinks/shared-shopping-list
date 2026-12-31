# Shopping List sync API v1 (local development)

JSON over HTTPS in production; loopback HTTP in tests only. Base path `/v1`. No live service is configured in the prototype. Each installation gets an independent random device bearer token; Android stores it privately, never logs it. Solo lists need no credentials. IDs are client-generated UUIDs (lowercase standard format). Users select a household only after pairing; never silently upload preexisting local lists.

## Pairing

- `POST /v1/households` body `{"deviceName":"My phone"}`; 201 `{"householdId":"uuid","deviceId":"uuid","token":"64 hex characters","role":"owner"}`.
- `POST /v1/invites` with Authorization: Bearer <token>, owner only, empty JSON object; 201 `{"inviteToken":"64 hex characters","expiresAt":"2026-01-01T12:00:00.000Z"}`. Invite expires after 15 minutes, single use; display via copy/paste/QR. Do not log/store plaintext invitation server-side.
- `POST /v1/join` body `{"deviceName":"Partner","inviteToken":"..."}`; 201 same credentials response with role `member`. An invalid, expired or consumed invitation yields 404.
- `GET /v1/devices` -> `{"devices":[{"deviceId":"uuid","deviceName":"...","role":"owner|member"}]}` (owner only). `DELETE /v1/devices/{deviceId}` owner only, revoke a member (204). `DELETE /v1/device` revoke the authenticated member (204). Owners instead use `DELETE /v1/household` (204, irreversible: deletes all shared household data, credentials and invites). Local copy remains on device; explicit UI confirmation required. Owner transfer not in v1.

## Sync

`GET /v1/sync?after=0` returns `{"cursor":42,"hasMore":false,"changes":[{"cursor":42,"mutation":{...}}],"acks":[]}`.

`POST /v1/sync` body `{"after":0,"mutations":[... up to 100 ...]}` returns same shape, with `acks` containing `{"id":"mutation-uuid","status":"applied|ignored"}`. Always process acknowledgements and changes even if `hasMore`; repeat GET using returned cursor until caught up. Cursor is an opaque monotonically increasing integer, initially zero. Last cursor must be saved with local changes atomically. Changes are limited to 200 per request. Never advance based on acknowledgement alone. Reusing a mutation ID with different content yields 409. Exact retry returns original acknowledgement without reapplying. Keep local outbox until an ack, even after network error. `ignored` indicates invalid target state (missing or deleted parent/target, duplicate create etc.); no change emitted. Reconcile optimistic local changes with authoritative changes/ack; do not blindly resurrect ignored data. The server never returns mutations from other households. Server order is conflict order for same fields; patches to different fields do not overwrite each other. Deleted IDs cannot be reused. The mutation log is retained in v1 and is bounded per household (server responds 409 when limit reached; local lists remain usable).

Mutation format (no extra fields):
- `{"id":"uuid","type":"list.create","listId":"uuid","name":"Weekly groceries"}`
- `{"id":"uuid","type":"list.patch","listId":"uuid","patch":{"name":"New name"}}`
- `{"id":"uuid","type":"list.delete","listId":"uuid"}`
- `{"id":"uuid","type":"item.create","listId":"uuid","itemId":"uuid","name":"Milk","quantity":"2 L","note":"Brand","checked":false,"position":1000}`
- `{"id":"uuid","type":"item.patch","listId":"uuid","itemId":"uuid","patch":{"checked":true}}` (any nonempty subset of name, quantity, note, checked, position)
- `{"id":"uuid","type":"item.delete","listId":"uuid","itemId":"uuid"}`

Names 1–120 chars; quantity 0–40 chars; note 0–240 chars; position a signed integer in [-1e9, 1e9], order ascending then item UUID (use sparse positions). Deleting a list removes its items from user view. New lists/items require new UUIDs. On receiving `list.delete`, retain tombstone, hide child items; on receiving `item.delete`, tombstone item. Don't send list or item content to telemetry. Max request body 128 KiB. Errors `{"error":"machine_code"}` with 400 invalid, 401 auth, 403 forbidden, 404 not found, 409 conflict, 413 size, 429 rate limit, 503 temporarily unavailable. No plaintext credentials in stored application data or logs. The prototype requires explicit sync configuration; no real service credentials or data.

## Restricted family pilot

The only allowed remote configuration currently is the HTTPS family pilot. Remote
`POST /v1/households` additionally requires `enrollmentCode` and a random client-generated
`deviceToken` (both 64 lowercase hexadecimal characters); it accepts at most one active
household. Remote `POST /v1/join` requires `deviceToken` in addition to the ordinary invitation.
The server stores only the hash of the device token as before. Repeating a pairing request
with the same token returns its original credentials (200) if the device still exists.
A different token may not reuse an invitation. The app seals its pending token in private
storage before sending, and atomically clears the pending token when storing the session.
Ordinary loopback clients retain the original server-generated token protocol.
