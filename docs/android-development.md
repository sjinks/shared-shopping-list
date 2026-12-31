# Android prototype

Version 0.1.0 (debug application ID `com.example.sharedshopping.dev`). Local-only use requires no sign-in. Lists and items are stored in Room; named lists, fast entry, recent/common localized suggestions, checkboxes, edit quantity/note, accessible Move up/down actions, and undo of item deletion are implemented. Sending text copies uses Android's share sheet. Incoming plain-text ingredient lists display a preview and must be explicitly confirmed before any items are added.

## Build

Use Gradle 8.13, JDK 21, Android SDK 36 and Build Tools 35.0.0:

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug
```

On an isolated device/emulator, `./gradlew :app:connectedDebugAndroidTest` runs real Room persistence/reopen, UI entry and translation tests, and a deterministic two-device sync/transport-retry simulation. The simulation is not a substitute for running the Android app against the actual local Worker. The backend has separate local D1 integration tests.

## Kotlin code quality

Run before opening or updating a PR:

```sh
./gradlew spotlessApply
./gradlew spotlessCheck detekt :app:assembleDebugAndroidTest :app:lintDebug
```

Spotless pins ktlint 1.8.0; the repository uses Android Kotlin style,
four-space indentation, a 120-character line limit, explicit imports, and
Compose-compatible function naming. Detekt 1.23.8 runs source-only against
hand-written production and test Kotlin, isolated from the app's Kotlin
compiler. The checked-in baseline records existing findings, not allowed
new debt; remove entries when the underlying issue is fixed. CI fails on
any new finding. Do not regenerate the baseline to hide new violations.
The automatic quality workflow also builds the instrumentation test APK to catch
Android test compilation errors before the manually dispatched device suite.
Android Lint still checks Android-specific correctness and accessibility.

## Pair two test emulators

Start the local backend according to its development instructions, no deployment. Make it accessible at emulator host loopback `http://10.0.2.2:8787` (or an explicitly configured HTTPS test endpoint). Debug build only offers live pairing; cleartext is limited by debug network-security config to localhost/127.0.0.1/10.0.2.2. Default offline operation makes no network calls.

1. On device A, select a list and Options → Share live. Enter the local test endpoint and device name; create household. Pairing alone uploads nothing.
2. Explicitly select Options → Share live again to share that list with the paired household. Other local lists remain private.
3. Select Options → Invite household member; transmit the single-use code to device B privately (15-minute expiry).
4. On device B, Options → Share live, configure same server, select Join household, paste invite. Remote lists appear after synchronization.
5. Test disconnected edits, same-item different-field changes, deletion vs stale edit, and reconnect. App checks for changes only while foregrounded, approximately every eight seconds, with backoff on failure. It shows pending queue count or offline status; this is not instant background delivery.
6. Household owner can view and revoke other devices, or explicitly delete the household; members can leave and revoke their own access. Disconnect locally is explicitly labeled as not revoking the server token. Shared data is copied locally when disconnecting.

Server sequence/deltas and acknowledgements are applied transactionally with a persistent outbox and local projection. Token ciphertext is stored in the private Room database; the AES-GCM key is Android Keystore-backed. Android automatic backup and device transfer are excluded. No list contents or credentials are logged or sent to telemetry.

The prototype has no deployed server URL, store publication, advertisements, paid billing, push notifications, account recovery, owner transfer, or production signing. Physical device and TalkBack/large-text accessibility verification, privacy review, production capacity/security review and user-authorized deployment remain gates.

## 0.1.1 side-by-side UI preview

The normal debug application ID remains `com.example.sharedshopping.dev`.
A fresh development signing certificate cannot update an APK signed by a
different certificate. To safely try the new UI without uninstalling or
overwriting existing shopping lists, build a separate locally installable
preview:

```sh
./gradlew -PsideBySidePreview=true :app:assembleDebug
```

This makes the debug ID `com.example.sharedshopping.preview` and uses a distinct
localized launcher label. It has its own local database and device credentials.
It does not copy, share, or modify data in the installed .dev app. Normal CI uses
the default debug ID; the release application ID is unchanged.

## Import from text (0.1.1)

Choose a destination list, open its overflow menu, and select Import from text.
Paste multiline plain text, then review the preview and confirm. Cancel leaves the
list unchanged. Android's Share-to-Shopping-List action opens the same preview.
Regular unmarked lines are retained as names; a possible title can be explicitly
excluded. The new text copy format uses a readable `# List title` and bullet
or check-mark rows, with escaped delimiters when needed; its preview defaults
to recognizing the title and restoring quantities, notes and checked state.
Older bullet lists offer the same heading/format interpretation controls, but
leave them off by default to avoid silently discarding meaningful content.
Inputs over 20,000 characters, over 100 items, invalid fields or secret-shaped
64-hex tokens are rejected rather than partially imported. No clipboard data
is read until the user explicitly pastes it.

### Remaining static-analysis debt

The first refactor removes every production `LongMethod` and
`CyclomaticComplexMethod` baseline entry. The remaining baseline is limited
to existing code rather than disabling rule sets. Numeric findings include
palette colors, glyph coordinates, and a few protocol values; guard clauses
and exception handling keep the existing validation and cancellation behavior.
The repository, ViewModel and Room DAO deliberately retain cohesive entry
points. The two long tests exercise whole multi-client synchronization flows;
splitting their assertions solely for a metric would obscure the scenario.

Do not add baseline entries when changing unrelated code. The baseline was
recomputed for the structural move because Detekt signatures include source
file names; review the exact changes and require the number of findings to fall.
