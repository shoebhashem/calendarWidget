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

## Release to Google Play

Every merge to `development` builds a signed bundle and uploads it to Play's **internal testing**
track, never to production. The build number is the workflow's run number, so it always goes up.

One-time setup:

1. Create the app in Play Console and upload the first bundle to Internal testing by hand. Play
   requires that before it accepts automatic uploads.
2. Enable the **Google Play Android Developer API** in the service account's Google Cloud project.
   In Play Console > Users and permissions, invite the service account's email with permission to
   release this app to testing tracks.
3. Add the repository secrets `ANDROID_KEYSTORE_BASE64` (the upload keystore, base64),
   `ANDROID_KEYSTORE_PASS` and `PLAY_SERVICE_ACCOUNT` (the service account's JSON key).
4. Set the repository variable `PLAY_UPLOAD` to `true`. If Play answers that only draft releases
   are allowed on a draft app, also set `PLAY_RELEASE_STATUS` to `draft`. Uploads then have to be
   rolled out in Play Console until the app's setup there is finished.

The upload key is not in this repository. To build a signed bundle locally:

```
UPLOAD_KEYSTORE=/path/to/upload-keystore.p12 UPLOAD_KEYSTORE_PASSWORD=... ./gradlew :androidApp:bundleRelease
```

## How dates get to the screen

- **This phone's calendars** are read fresh every time. **Birthdays** are stored on the phone.
- **Shared dates** come from the last sync, so the app and widget also work offline.
- Only calendars and birthdays that are shared with someone are uploaded. Turning sharing off
  deletes the uploaded copy.
- The widget redraws every hour, when an event ends, at midnight, and after the phone's calendar
  changes. The app sends no notifications.

## Sign-in

Google and Apple sign-in open in the browser and return to `calendarwidget://auth`. That address
must be listed in Supabase under Authentication > URL Configuration > Redirect URLs.

## Branches

- `development`: integration branch, PRs go here.
- `main`: releases.
