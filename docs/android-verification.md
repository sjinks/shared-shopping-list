# Android verification

## 0.1.1 UI and text import update (2026-12-24)

- Refined the shopping-first interface after physical-phone feedback: compact
  title/list selector and chevron, accessible 48dp overflow menus, secondary
  progress, a clearer empty state, and persistent quick-add controls. Clip
  scrolling content against fixed controls and adapt to enlarged text.
- Added explicit Import from text with paste, editable preview and
  confirmation. The text export includes a marked title, checked state, quantity
  and note with escaped delimiters. The preview distinguishes formatted copies
  from ordinary text and offers explicit first-line handling; cancellation
  does not add items. Android's existing share-in uses the same review.
- Added targeted unit and instrumentation tests, including actual Android
  200% system font size (restored after test) and UI import round trip. Runtime
  result is pending a new emulator run. No automated accessibility suppression.
- A separately installable debug preview is available with
  -PsideBySidePreview=true so a fresh debug signature does not require removing
  a prior .dev install. It has a distinct application ID, launcher label and
  independent local data. Production application ID remains unchanged.

The prototype uses Kotlin/Compose/Room, JDK 21, Gradle 8.13, API 36 compile
SDK, minimum API 26, and a separate debug application ID.

Automated local JVM tests exercise the projection's field-wise conflict
behavior, terminal deletion, bounded shared-text parsing (including Ukrainian
text and secret-like text), and strict test endpoint validation.

Android instrumentation tests cover persisted Room drafts/outbox after reopen,
a two-device simulated sync that retries an accepted-but-lost response and
preserves distinct field edits, deletion versus stale edit, actual UI quick add
and checked semantics, switching lists, Ukrainian resources, and Android 14+
Accessibility Test Framework checks. These five tests passed on an accelerated API 34 Android emulator
in [CI run #1](https://github.com/sjinks/shared-shopping-list/actions/runs/51449746460).

A separate server test suite uses real D1 in the local Worker runtime. This
does not prove actual Android + HTTP integration. Two test devices against the
local service, large fonts, dark mode, TalkBack, privacy/security review, and
production rollout remain pending.

## Build result, 2026-12-24

Executed `:app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug`
on the final source. BUILD SUCCESSFUL; 4 JVM tests passed, zero failures or skipped.
Both Android APKs compiled and verified with APK Signature Scheme v2. The app
manifest declares version 0.1.0 (code 1), package `com.example.sharedshopping.dev`,
and includes Internet permission for explicit development sync only plus the
normal app-scoped dynamic receiver permission. Ukrainian launcher label verified.

- Debug app SHA-256: `504e9281ea79e1536d61d15ad6e99323bb8b64eb2f4da7b4d02c5f3c94462f45`
- Instrumentation APK SHA-256: `0a969286144d2dab98350f40f4c5ee1eacea10400668fea2d362fa1c38d26409`

## CI result, 2026-12-24

[Android validation run #1](https://github.com/sjinks/shared-shopping-list/actions/runs/51449746460)
executed the five instrumentation tests on the Pixel 2 API 34 emulator:
**5 passed, 0 failures, 0 errors, 0 skipped**. The JVM test and lint step also
succeeded. The test suite includes the Android Accessibility Test Framework;
manual TalkBack, large-font and dark mode verification remain separate.
The sync integration test uses simulated Android transport; actual two-device
HTTP sync against a live test service remains unverified. No service deployed.
The app source and previously delivered APK are unchanged.

Lint: 0 errors, 10 warnings
