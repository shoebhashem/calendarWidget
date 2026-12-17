# Calendar Widget

An Android and iOS app with a home screen widget that shows your next important dates:
your own events, birthdays, and dates that friends and family share with you.

Built with **Kotlin Multiplatform**: the core logic is written once in Kotlin and shared,
and each platform has its own native UI.

## Project structure

```
shared/          Kotlin Multiplatform module used by both apps
  src/commonMain    Shared code: data model, calendar-access interface, sync,
                    sharing rules, and (later) Supabase backend access
  src/androidMain   Android implementations (Calendar Provider, ...)
  src/iosMain       iOS implementations (EventKit, ...)
  src/commonTest    Tests for the shared code
androidApp/      Android app, Jetpack Compose (widget via Glance, sync via WorkManager later)
iosApp/          iOS app, SwiftUI (placeholder for now, see iosApp/README.md)
gradle/libs.versions.toml   All dependency versions in one place
```

Rule of thumb: if it isn't UI or a platform API, it belongs in `shared/src/commonMain`.
Platform APIs sit behind an interface in `commonMain` with an implementation in
`androidMain` and `iosMain`.

## Build and run (Android)

Needs JDK 17+ and the Android SDK (Android Studio installs both).

```
./gradlew :androidApp:assembleDebug     # build the APK
./gradlew :androidApp:installDebug      # install on a connected device or emulator
./gradlew :shared:testAndroidHostTest   # run shared tests on the JVM
```

Or open the project in Android Studio and run the `androidApp` configuration.

## Branches

- `development`: integration branch, PRs go here.
- `main`: releases.
