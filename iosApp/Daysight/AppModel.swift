import EventKit
import Observation
import Shared
import SwiftUI
import WidgetKit

enum AppTab: Hashable {
    case upcoming, people, settings
}

enum AppSheet: Identifiable {
    case entry(String)
    case quickAdd
    case event(FormDraft)
    case birthday(FormDraft?, id: String?)

    var id: String {
        switch self {
        case .entry(let id): "entry-\(id)"
        case .quickAdd: "quick-add"
        case .event: "event"
        case .birthday(_, let id): "birthday-\(id ?? "")"
        }
    }
}

/// Everything the screens show, and what can be done in them.
@MainActor @Observable
final class AppModel {
    static let shared = AppModel()

    /// Nil until the first load is done.
    private(set) var state: AppState?
    private(set) var upcoming: UpcomingView?
    private(set) var now = Date()
    var filter = EntryFilter.all { didSet { rebuild() } }
    var tab = AppTab.upcoming { didSet { statusBarChanged() } }
    var sheet: AppSheet?

    private(set) var account: Account?
    /// While something with the account is going on.
    private(set) var busy = false
    private(set) var accountFailed = false

    private(set) var locating = false
    private(set) var locationFailed = false

    var skyInView = true { didSet { if skyInView != oldValue { statusBarChanged() } } }
    var skyBehindStatusBar: Bool { tab == .upcoming && skyInView }
    @ObservationIgnored var statusBarChanged: () -> Void = {}

    @ObservationIgnored let timeline = TimelineController()
    @ObservationIgnored private let location = PhoneLocation()
    @ObservationIgnored private let signIn = SignIn()
    @ObservationIgnored private var lastSync: Date?
    @ObservationIgnored private var clock: Task<Void, Never>?

    /// Switching between apps shouldn't cause a full sync every time.
    private static let syncInterval: TimeInterval = 5 * 60

    private init() {
        let center = NotificationCenter.default
        center.addObserver(forName: .EKEventStoreChanged, object: nil, queue: .main) { _ in
            Task { @MainActor in await AppModel.shared.reload() }
        }
        center.addObserver(forName: AddDate.requested, object: nil, queue: .main) { _ in
            Task { @MainActor in AppModel.shared.openPendingSheet() }
        }
        center.addObserver(forName: UIContentSizeCategory.didChangeNotification, object: nil, queue: .main) { _ in
            Task { @MainActor in AppModel.shared.rebuild() }
        }
    }

    var theme: ThemeItem { state?.theme ?? ThemeItem.companion.named(name: nil) }

    // Loading

    /// Calendars may have changed while the app was closed.
    func becameActive() {
        openPendingSheet()
        startClock()
        Task {
            await reload()
            async let sky: Void = updateSky()
            if lastSync.map({ Date().timeIntervalSince($0) > Self.syncInterval }) ?? true { await sync() }
            await refreshAccount()
            await sky
        }
    }

    func reload() async {
        do {
            state = try await Daysight.shared.state()
            now = Date()
            rebuild()
            WidgetCenter.shared.reloadAllTimelines()
        } catch {
            NSLog("Loading failed: \(error)")
        }
    }

    private func rebuild() {
        let fontScale = UIFontMetrics(forTextStyle: .body).scaledValue(for: 1)
        upcoming = state?.upcoming(filter: filter, now: now, fontScale: fontScale)
    }

    /// Countdowns and the timeline's "now" move on while the app is open.
    private func startClock() {
        clock?.cancel()
        clock = Task {
            while !Task.isCancelled {
                let toNextMinute = 60 - Date().timeIntervalSince1970.truncatingRemainder(dividingBy: 60)
                try? await Task.sleep(for: .seconds(toNextMinute))
                if Task.isCancelled || UIApplication.shared.applicationState == .background { return }
                if state?.outdated(now: Date()) == true {
                    await reload()
                } else {
                    now = Date()
                    rebuild()
                }
            }
        }
    }

    // Opening

    func open(_ url: URL) {
        switch url.host() {
        case "add": show(.quickAdd)
        case "entry": AppLink.entryId(in: url).map { show(.entry($0)) }
        default: break
        }
    }

    private func openPendingSheet() {
        guard WidgetMemory.defaults.bool(forKey: AddDate.pendingKey) else { return }
        WidgetMemory.defaults.removeObject(forKey: AddDate.pendingKey)
        show(.quickAdd)
    }

    func show(_ next: AppSheet) {
        tab = .upcoming
        sheet = next
    }

    func openForm(_ text: String) {
        let draft = FormDraft(input: text, now: Date())
        sheet = draft.birthday ? .birthday(draft, id: nil) : .event(draft)
    }

    func showOnTimeline(_ entryId: String) {
        sheet = nil
        timeline.show(entryId)
    }

    // Changes on this iPhone

    func allowCalendar() {
        Task {
            if EKEventStore.authorizationStatus(for: .event) == .notDetermined {
                _ = try? await Daysight.shared.eventStore.requestFullAccessToEvents()
            } else if let settings = URL(string: UIApplication.openSettingsURLString) {
                // iOS only asks once. After that, only its settings help.
                await UIApplication.shared.open(settings)
            }
            await reload()
        }
    }

    func setTheme(_ theme: ThemeItem) {
        change { try await Daysight.shared.setTheme(name: theme.name) }
    }

    func setCalendar(_ key: String, enabled: Bool) {
        change(syncing: true) { try await Daysight.shared.setCalendarEnabled(key: key, enabled: enabled) }
    }

    func saveBirthday(id: String?, name: String, month: Int, day: Int, birthYear: String) {
        change(syncing: true) {
            try await Daysight.shared.saveBirthday(id: id, name: name, month: Int32(month), day: Int32(day), birthYear: birthYear)
        }
    }

    func deleteBirthday(_ id: String) {
        sheet = nil
        change(syncing: true) { try await Daysight.shared.deleteBirthday(id: id) }
    }

    /// Whether it could be saved.
    func save(_ work: () async throws -> Void) async -> Bool {
        do {
            try await work()
        } catch {
            NSLog("Adding a date failed: \(error)")
            return false
        }
        sheet = nil
        await reload()
        Task { await sync() }
        return true
    }

    private func change(syncing: Bool = false, _ work: @escaping () async throws -> Void) {
        Task {
            do {
                try await work()
            } catch {
                NSLog("Saving failed: \(error)")
            }
            await reload()
            if syncing { await sync() }
        }
    }

    // Weather

    func usePhoneLocation() {
        Task {
            if location.denied {
                // Without it, a town can be picked in Settings.
                locationFailed = true
                tab = .settings
                return
            }
            locating = true
            locationFailed = false
            let found = await location.current()
            locating = false
            locationFailed = found == nil
            if let found {
                try? await Daysight.shared.setPhoneLocation(latitude: found.latitude, longitude: found.longitude)
                await updateWeather()
            } else if location.denied {
                tab = .settings
            }
        }
    }

    func setPlace(_ place: Place) {
        locationFailed = false
        Task {
            try? await Daysight.shared.setPlace(place: place)
            await updateWeather()
        }
    }

    /// Follows the iPhone when its own location is used. The widget then shows this place until the next time.
    private func updateSky() async {
        if state?.usesPhoneLocation == true, !location.denied, let found = await location.current() {
            try? await Daysight.shared.setPhoneLocation(latitude: found.latitude, longitude: found.longitude)
        }
        if state?.hasPlace == true { await updateWeather() }
    }

    /// The timeline works without weather, so being offline is no reason for an error.
    private func updateWeather() async {
        do {
            try await Daysight.shared.refreshWeather()
        } catch {
            NSLog("Weather update failed: \(error)")
        }
        await reload()
    }

    // Account and sharing

    /// Sharing is a background matter here; the People screen reports connection problems.
    private func sync() async {
        do {
            guard try await Daysight.shared.account() != nil else { return }
            try await Daysight.shared.syncSharing()
            lastSync = Date()
            await reload()
        } catch {
            NSLog("Sharing sync failed: \(error)")
        }
    }

    private func refreshAccount() async {
        let known = try? await Daysight.shared.account()
        if known?.id != account?.id { account = known }
        if known != nil, account?.displayName.isEmpty != false { updateAccount() }
    }

    func signIn(apple: Bool) {
        updateAccount { [signIn] in
            guard let callback = try await signIn.run(Daysight.shared.signInUrl(apple: apple)) else { return }
            try await Daysight.shared.finishSignIn(callback: callback)
        }
    }

    /// Does [work] with the account and then gets what changed. Without work it only gets that.
    func updateAccount(_ work: @escaping () async throws -> Void = {}) {
        Task {
            busy = true
            accountFailed = false
            do {
                try await work()
                account = try await Daysight.shared.account()
                if account != nil { account = try await Daysight.shared.loadAccount() }
            } catch {
                NSLog("Backend call failed: \(error)")
                accountFailed = true
            }
            busy = false
            await reload()
        }
    }
}
