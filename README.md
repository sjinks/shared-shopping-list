# Shared Shopping List — development prototype

A deliberately small Android shopping checklist for households. The solo app
works without an account or connectivity. Household sync is optional; the
development backend runs locally; a separate, restricted family pilot can be deployed after owner approval. English and Ukrainian are first-class
languages, including onboarding, feedback, and accessibility labels.

## Product goals

- Add items quickly, check them off at the store, reuse recent entries, and
  switch between named lists without unnecessary screens.
- Share a static text copy with any other app, or explicitly pair devices for
  a live shared list. These are distinct actions.
- Store changes locally before attempting network transmission. Display
  pending/offline/synced states honestly. Do not silently upload private lists.
- Preserve distinct field edits, acknowledge retries idempotently, and never
  resurrect a deleted item because another device was offline.
- Readable light/dark UI and actual 48dp touch targets; labels usable in
  Ukrainian and at large font scales.
- No ads in this development build. Future experiments must keep ads out of
  active shopping and clearly separate them from actual list items.

## Structure

- `app/`: Android Kotlin/Compose and Room persistence.
- `server/`: local Cloudflare Workers + D1 implementation, no deployed service.
- `docs/sync-api.md`: explicit v1 API and conflict model.

See [private family pilot](docs/family-pilot.md) for the separate HTTPS test deployment and two-phone acceptance. No production service, ad SDK, billing, paid infrastructure, production signing, or store publication is configured. Do not use real or sensitive household data in the pilot.

## Acceptance scenarios

1. Create multiple lists while offline, add/edit/check/reorder items, restart,
   and verify the local state and suggestions are retained.
2. Pair two independent test devices with a single-use, expiring invite.
   Add from one and check off from another.
3. Disconnect both, edit different fields of the same item, reconnect in either
   order. Preserve separate edits. Retransmit requests after simulated network
   failures without duplicate items. Delete on one device, edit the stale row
   on another, reconnect; deletion must win.
4. Check invalid or expired invites, authentication, tenant isolation, device
   revocation, and irreversible shared-data deletion. Local lists remain local.
5. Exercise the key checklist flow in English/Ukrainian, on small screens,
   at 200% font scale, dark mode, and with TalkBack. Automated tests are not
   a substitute for a physical-device accessibility review.

Future cookbook app: private user-saved recipes, safe user-initiated URL import
from standard recipe structured data, useful cooking mode, and an explicit
ingredient handoff to this app. No hosted recipe catalog or scraping service.
