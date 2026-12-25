# Calendar Widget

An Android and iOS app with a home screen widget that shows your next important dates:
your own events, birthdays, and dates that friends and family share with you.

Built with **Kotlin Multiplatform**: the core logic is written once in Kotlin and shared,
and each platform has its own native UI.

## Project structure

```
shared/          Kotlin Multiplatform module used by both apps
  src/commonMain    Shared code: data model, upcoming list, sharing sync, Supabase access.
                    CalendarCore is the entry point for the apps and widgets.
  src/commonTest    Tests for the shared code
androidApp/      Android app: Compose screens, Glance widget, WorkManager refresh, Calendar Provider
iosApp/          iOS app, SwiftUI (placeholder for now, see iosApp/README.md)
gradle/libs.versions.toml   All dependency versions in one place
```

Rule of thumb: if it isn't UI or a platform API, it belongs in `shared/src/commonMain`.
Platform APIs sit behind an interface in `commonMain` (`DeviceCalendars`, `TextFile`) that each
app implements.

## Build and run (Android)

Needs JDK 17+ and the Android SDK (Android Studio installs both).

```
./gradlew :androidApp:assembleDebug     # build the APK
./gradlew :androidApp:installDebug      # install on a connected device or emulator
./gradlew :shared:testAndroidHostTest   # run shared tests on the JVM
./gradlew :androidApp:testDebugUnitTest # run app tests; screenshots land in androidApp/build/screenshots
```

GitHub Actions runs all of this on every pull request and on `development`, and attaches an
installable debug APK and the screenshots to the run.

Or open the project in Android Studio and run the `androidApp` configuration.

## How dates get to the screen

- **This phone's calendars** are read fresh every time. **Birthdays** are stored on the phone.
- **Shared dates** come from the last sync, so the app and widget also work offline.
- Only calendars and birthdays that are shared with someone are uploaded. Turning sharing off
  deletes the uploaded copy.
- The widget redraws at least every half hour, when an event starts or ends, at midnight, and
  after the phone's calendar changes. The app sends no notifications.

## Timeline, colors and icons

- **Colors:** every color of the app and the widget comes from `androidApp/.../theme/SkyTheme.kt`.
  Change a theme there, or add one as a new entry. `ThemeTest` fails when text gets hard to read.
- **Drawing:** `TimelinePainter` draws the timeline for both the app and the widget. Android
  widgets only support taps and vertical swipes, so the widget moves the timeline with arrows.
- **Icons:** picked from words in the title, in English and Swedish, in `EntryCategory.kt`.
- **Sun** times are calculated on the phone. **Weather** comes from open-meteo.com, 16 days ahead,
  which is free for non-commercial use only. It gets a rounded position and nothing else.
- **Location** is approximate and only read while the app is open. The widget uses the last place.
- Icons are from Phosphor (MIT) and the font is Figtree (OFL), see `licenses/`.

## Sign-in

Google and Apple sign-in open in the browser and return to `calendarwidget://auth`. That address
must be listed in Supabase under Authentication > URL Configuration > Redirect URLs.

## Branches

- `development`: integration branch, PRs go here.
- `main`: releases.
