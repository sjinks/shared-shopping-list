# Private two-phone pilot

This is a limited, disposable family test, not a production service or a Play Store release.
Use synthetic grocery lists only; do not enter medical, financial or other sensitive information.

## Deployment prerequisites (owner-approved, Cloudflare Workers Free only)

The initial dispatch creates a dedicated D1 database named `shared-shopping-list-pilot` only if the name is unused. The Worker name is also `shared-shopping-list-pilot`. A name collision stops deployment; it never adopts an unrelated resource. Do not reuse a database, Workers route,
site, or account credentials from another project. Verify the account is on Workers Free; never
upgrade or enable paid add-ons for this test. Use a scoped Cloudflare token permitting only the
required pilot Workers/D1 operations. Do not paste the token in chat or commit it.

Configure repository Actions variables/secrets:
- Optional variable `SHOPPING_PILOT_DATABASE_ID`: dedicated database UUID. Leave empty for initial creation, then copy the issued ID from the deployment summary before subsequent deployments.
- Secrets `SHOPPING_PILOT_CLOUDFLARE_ACCOUNT_ID` and `SHOPPING_PILOT_CLOUDFLARE_API_TOKEN`.
- Secrets `SHOPPING_PILOT_ENROLLMENT_CODE` and `SHOPPING_PILOT_RATE_LIMIT_SECRET`: independent
  random 32-byte values encoded as 64 lowercase hex characters (e.g. two separate
  `openssl rand -hex 32` invocations). Keep the enrollment code with the owner; don't share
  the rate-limit secret. Do not place either in an APK, artifact or public commit.

The manual **Deploy private family pilot** workflow only runs on master and requires an affirmative Free-plan verification input; it validates the D1 name and an existing Worker binding before applying migrations/deploying. The local config remains local-only.
Cloudflare platform observability is disabled; only the dedicated Worker serves the API.
Check the assigned HTTPS workers.dev address and `/v1/health` before building the APK.
Do not change routing, custom domains or production resources. Stop on any request to pay.

Use **Android device validation** with the `pilot_endpoint` input set to the actual HTTPS URL
(without trailing slash). This assembles a separate `com.example.sharedshopping.pilot` debug APK
with the specific endpoint fixed in the build and no enrollment code embedded. Install the
same APK on both phones alongside the earlier app; do not uninstall previous builds.
The initial debug signer is only suitable for this pilot. The same package ID cannot
be installed alongside an existing pilot signed with a different certificate. Keep the installed
pilot if a rebuilt APK has a different certificate; do **not** uninstall to force an update.
Exporting a list does not preserve pairing credentials. There is no owner recovery yet.
Before a later build, compare application ID and signer fingerprint; use a matching dedicated
pilot signer for in-place upgrades, or plan an explicit new package/household migration.
The first test uses one identical APK on both devices.

## Two-phone acceptance (five minutes)

1. On phone A, open list options > Share live > Create household. Enter a device nickname and
   the private enrollment code. Pairing itself must not upload any existing lists.
2. Open list options > Invite household member. Send the single-use code privately to phone B.
   On phone B, select Join household, enter a nickname and the invitation. No enrollment code
   is required on B. Do not share these codes publicly.
3. On A, make a disposable list, add three groceries, then explicitly Share live.
   On B, choose the shared list; the same items should appear within one foreground polling interval.
   Check off one item on B and confirm A reflects the change.
4. Turn airplane mode on both phones. Add a synthetic item on A and edit a different item's
   quantity on B. Close and reopen the app, then reconnect both. Changes must converge without
   duplicates and the pending count should return to zero.
5. Leave a separate local-only list on one device and verify that it never appears on the other.
   A deletion from a shared list should appear on both phones. If a device loses access, the
   existing local copy remains available. Use the owner Delete household action only when
   the test is finished and data can be purged.

The pilot accepts only one active household; creation requires the private enrollment code.
Invitation tokens are single-use and expire after 15 minutes. A retry after a lost response
uses the same encrypted client device credential; a fresh request cannot consume the same
invitation. Server-side data is household-scoped, not end-to-end encrypted. The service retains
a bounded mutation history (including deleted item text) until household deletion. Cloudflare
database recovery backups can retain deleted data for the provider's retention interval.
There is no owner recovery if the installation is erased; contact the test administrator if
the pilot is locked out. Never use this pilot for important or sensitive data. Background sync is
not yet supported; updates sync while the app is open. No ads, analytics, account subscriptions,
payments or billing are configured.
