# Daysight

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
iosApp/          iOS app: SwiftUI screens and WidgetKit widget, see iosApp/README.md
gradle/libs.versions.toml   All dependency versions in one place
```

Rule of thumb: if it isn't UI or a platform API, it belongs in `shared/src/commonMain`.
The iPhone's own Kotlin code is in `shared/src/iosMain`.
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

GitHub Actions runs all of this on every pull request, `development` and `main`, and attaches an
installable debug APK and the screenshots to the run.

Or open the project in Android Studio and run the `androidApp` configuration.

## Release to Google Play

Uploads run by themselves and never go to production:

- A merge to `development` goes to **internal testing**.
- A merge to `main` goes to **closed testing**. Merge `development` into `main`
  when the closed testers should get a new version. Google reviews each one first.

The build number is the workflow's run number, so it always goes up. While Google reviews a version,
uploads stop instead of cancelling the review (`scripts/play-upload.sh`). Merges to `development`
then show a warning, and merges to `main` fail until the job is run again after the review.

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
5. Finish the app's setup in Play Console and send the first closed testing release for review there,
   with a bundle from the library. Later ones come from `main`. If you made your own closed track
   instead of using the one that is there from the start, set `PLAY_CLOSED_TRACK` to its name.

The upload key is not in this repository. To build a signed bundle locally:

```
UPLOAD_KEYSTORE=/path/to/upload-keystore.p12 UPLOAD_KEYSTORE_PASSWORD=... ./gradlew :androidApp:bundleRelease
```

## Release to TestFlight

Every merge to `development` also builds the iPhone app and uploads it to **TestFlight**, never to
the public App Store. Apple keeps the signing certificate, so there is none in the repository or its secrets.

One-time setup:

1. In Apple's developer account, register the app group `group.com.calendarwidget.daysight` and the
   identifiers `com.calendarwidget.daysight` and `com.calendarwidget.daysight.widget`, both with the
   App Groups capability and that group.
2. In App Store Connect, create the app with the first identifier.
3. In App Store Connect > Users and Access > Integrations, make a team key with the Admin role. Cloud
   signing needs that role.
4. Add the repository secrets `APPLE_TEAM_ID`, `APPSTORE_ISSUER_ID`, `APPSTORE_KEY_ID` and
   `APPSTORE_PRIVATE_KEY` (the text of the `.p8` file).
5. Set the repository variable `TESTFLIGHT_UPLOAD` to `true`.
6. In App Store Connect > TestFlight, make an internal group with automatic distribution and add the testers.

### The app's public pages and store pictures

`docs/` holds the privacy policy and the account deletion page that Google Play requires, in English
and Swedish. GitHub Pages serves it from `development` (Settings > Pages > Deploy from a branch >
`development`, `/docs`). The app links to it. Update the policy whenever the app handles data differently.

The `ScreenshotTest.store*` tests draw the pictures for the Play listing into
`androidApp/build/screenshots/store`.

## How dates get to the screen

- **This phone's calendars** are read fresh every time. **Birthdays** are stored on the phone.
- **Shared dates** come from the last sync, so the app and widget also work offline.
- Only calendars and birthdays that are shared with someone are uploaded. Turning sharing off
  deletes the uploaded copy.
- The widget redraws at least every half hour, when an event starts or ends, at midnight, and
  after the phone's calendar changes. The app sends no notifications.

## Timeline, colors and icons

- **Colors:** every color of the app and the widget comes from `SkyTheme.kt` in `shared`.
  Change a theme there, or add one as a new entry. `ThemeTest` fails when text gets hard to read.
- **Drawing:** `TimelinePainter` draws the timeline for both the app and the widget. Each app
  has a small canvas for it (`AndroidSkyCanvas`, `IosSkyCanvas`). Widgets can't be
  swiped sideways, so they move the timeline with arrows. On Android the next pages are in the
  widget before the tap, which then only turns the page (`TimelineArrows.kt`).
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
- `main`: releases. Merging `development` into it updates the closed test.
