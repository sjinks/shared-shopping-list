# Android verification

The prototype uses Kotlin/Compose/Room, JDK 21, Gradle 8.13, API 36 compile
SDK, minimum API 26, and a separate debug application ID.

Automated local JVM tests exercise the projection's field-wise conflict
behavior, terminal deletion, bounded shared-text parsing (including Ukrainian
text and secret-like text), and strict test endpoint validation.

Android instrumentation tests cover persisted Room drafts/outbox after reopen,
a two-device simulated sync that retries an accepted-but-lost response and
preserves distinct field edits, deletion versus stale edit, actual UI quick add
and checked semantics, switching lists, Ukrainian resources, and Android 14+
Accessibility Test Framework checks. The test APK must be executed on a real or
accelerated emulator before these are considered runtime-verified.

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

Android instrumentation remains compiled, not executed; no physical Android
device or accelerated emulator was available for this separate project.

Lint: 0 errors, 10 warnings
