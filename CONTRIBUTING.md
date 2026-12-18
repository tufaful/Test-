# Contributing to OpenHost

Thank you for contributing to OpenHost. Contributions are accepted under **GNU GPL-3.0-or-later**.

## Guidelines

1. Keep code in Kotlin with Jetpack Compose and Material 3 design tokens.
2. Never add ads, analytics, telemetry, paywalls, or proprietary SDKs.
3. Preserve strict path confinement, PBKDF2 password hashing, and log redaction for any server/upload change.
4. Keep English (`res/values/strings.xml`) and Bengali (`res/values-bn/strings.xml`) resources in sync.
5. Update `/docs/FEATURE_MATRIX.md` honestly — never mark a feature `Tested` without running automated or device tests.
6. Run `./gradlew :app:testDebugUnitTest` and `./gradlew :app:assembleDebug` before opening a PR.
