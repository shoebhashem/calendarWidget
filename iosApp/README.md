# The iPhone app

SwiftUI and WidgetKit on top of the shared Kotlin code. Open `Daysight.xcodeproj` in Xcode 27 or
later. Building runs Gradle for the Kotlin part, so it also needs JDK 17+.

```
Common/           Used by both the app and the widget: the widget's look, its buttons, texts and icons
Daysight/         The app: AppModel holds what the screens show
DaysightWidget/   Decides when the widget is drawn anew
DaysightTests/    Runs in the app on a simulator and takes pictures of the screens and widgets
Config/           Info.plists, entitlements and the settings for the upload
```

Files that are added to these folders become part of the project by themselves.

- `shared/src/iosMain` holds the iPhone's own Kotlin code: `Daysight` is what Swift calls, and there
  are EventKit, storage and drawing with Core Graphics. `./gradlew :shared:compileKotlinIosArm64`
  checks it without a Mac.
- The app and the widget share a file and settings through an app group. Only the app writes the file.
- `Localizable.strings` has the same keys as Android's `strings.xml`. Placeholders are written `%@`,
  and plurals are two keys that end in `_one` and `_other`.
- Widgets on iPhone can't be swiped or scrolled. The arrows move the timeline by half its width,
  and it returns to now a little over a minute after the last tap. After a tap the widget shows the
  same moment as before, so that it can reuse its pictures (`PictureFiles`) and iOS only slides them.
- Sign-in opens a web page and returns to `calendarwidget://auth`, as on Android.
