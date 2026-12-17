# iosApp (placeholder)

The SwiftUI app goes here. It is not created yet because it needs a Mac with Xcode.

When we start on iOS:

1. Create an Xcode project named `iosApp` in this folder (SwiftUI, iOS).
2. Add a build phase that runs `./gradlew :shared:embedAndSignAppleFrameworkForXcode`
   so Xcode builds the Kotlin code into the `Shared` framework.
3. `import Shared` in Swift to use the shared models and logic.
4. Add the WidgetKit extension for the home screen widget.

The iOS targets (`iosArm64`, `iosSimulatorArm64`) are already declared in `shared/build.gradle.kts`,
and iOS-specific code (EventKit calendar access) goes in `shared/src/iosMain`.
