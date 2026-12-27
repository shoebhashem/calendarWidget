import BackgroundTasks
import Shared
import SwiftUI
import WidgetKit

@main
final class AppDelegate: UIResponder, UIApplicationDelegate {
    private static let refreshTask = "com.calendarwidget.daysight.refresh"

    func application(
        _ application: UIApplication, didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]? = nil
    ) -> Bool {
        BGTaskScheduler.shared.register(forTaskWithIdentifier: Self.refreshTask, using: .main) { task in
            Self.scheduleRefresh()
            let work = Task { @MainActor in
                try? await Daysight.shared.refreshInBackground()
                WidgetCenter.shared.reloadAllTimelines()
                task.setTaskCompleted(success: !Task.isCancelled)
            }
            task.expirationHandler = { work.cancel() }
        }
        return true
    }

    func application(
        _ application: UIApplication, configurationForConnecting session: UISceneSession, options: UIScene.ConnectionOptions
    ) -> UISceneConfiguration {
        let configuration = UISceneConfiguration(name: nil, sessionRole: session.role)
        configuration.delegateClass = SceneDelegate.self
        return configuration
    }

    /// Syncs sharing and weather now and then. iOS decides when.
    static func scheduleRefresh() {
        let request = BGAppRefreshTaskRequest(identifier: refreshTask)
        request.earliestBeginDate = Date(timeIntervalSinceNow: 60 * 60)
        do {
            try BGTaskScheduler.shared.submit(request)
        } catch {
            // Turned off in the iPhone's settings. The app still refreshes when it opens.
            NSLog("Background refresh is not available: \(error)")
        }
    }
}

final class SceneDelegate: UIResponder, UIWindowSceneDelegate {
    var window: UIWindow?

    func scene(_ scene: UIScene, willConnectTo session: UISceneSession, options: UIScene.ConnectionOptions) {
        guard let scene = scene as? UIWindowScene else { return }
        let window = UIWindow(windowScene: scene)
        window.rootViewController = AppController(rootView: AppView(model: .shared))
        window.makeKeyAndVisible()
        self.window = window
        open(options.urlContexts)
    }

    func scene(_ scene: UIScene, openURLContexts contexts: Set<UIOpenURLContext>) {
        open(contexts)
    }

    func sceneDidBecomeActive(_ scene: UIScene) {
        AppModel.shared.becameActive()
    }

    func sceneDidEnterBackground(_ scene: UIScene) {
        AppDelegate.scheduleRefresh()
        // Often back to the Home Screen, where the widget should show what is next.
        WidgetMemory.returnToNow()
        WidgetCenter.shared.reloadAllTimelines()
    }

    private func open(_ contexts: Set<UIOpenURLContext>) {
        contexts.forEach { AppModel.shared.open($0.url) }
    }
}

/// The sky is dark behind the status bar in every theme, also in light mode. SwiftUI has no setting for that.
final class AppController: UIHostingController<AppView> {
    override var preferredStatusBarStyle: UIStatusBarStyle { AppModel.shared.skyBehindStatusBar ? .lightContent : .default }

    override func viewDidLoad() {
        super.viewDidLoad()
        AppModel.shared.statusBarChanged = { [weak self] in self?.setNeedsStatusBarAppearanceUpdate() }
    }
}
