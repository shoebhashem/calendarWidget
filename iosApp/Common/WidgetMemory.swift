import AppIntents
import Shared
import WidgetKit

/// What the user changed by tapping a widget. Widgets of the same size share it.
struct WidgetMemory {
    /// How long the timeline stays where the arrows moved it.
    static let lookAhead: TimeInterval = 75

    static let defaults = UserDefaults(suiteName: Daysight.shared.APP_GROUP)!

    let family: String

    init(_ family: WidgetFamily) {
        self.init(name: family.description)
    }

    init(name: String) {
        family = name
    }

    var filter: EntryFilter {
        get { EntryFilter.entries.first { $0.name == Self.defaults.string(forKey: "filter-\(family)") } ?? .all }
        nonmutating set { Self.defaults.set(newValue.name, forKey: "filter-\(family)") }
    }

    /// Nil until the user opens or closes the list.
    var list: Bool? {
        get { Self.defaults.object(forKey: "list-\(family)") as? Bool }
        nonmutating set { Self.defaults.set(newValue, forKey: "list-\(family)") }
    }

    /// How many taps on the arrow the timeline is ahead of now.
    var step: Int {
        get { isLookingAhead ? Self.defaults.integer(forKey: "step-\(family)") : 0 }
        nonmutating set {
            Self.defaults.set(newValue, forKey: "step-\(family)")
            Self.defaults.set(Date().timeIntervalSince1970, forKey: "moved-\(family)")
        }
    }

    private var isLookingAhead: Bool {
        let moved = Date(timeIntervalSince1970: Self.defaults.double(forKey: "moved-\(family)"))
        return Date().timeIntervalSince(moved) < Self.lookAhead
    }

    /// The moments that were drawn the last time that no arrow was tapped, in order.
    var drawn: [Date] {
        get { (Self.defaults.array(forKey: "drawn-\(family)") as? [Double] ?? []).map(Date.init(timeIntervalSince1970:)) }
        nonmutating set { Self.defaults.set(newValue.map(\.timeIntervalSince1970), forKey: "drawn-\(family)") }
    }

    /// The moment that the widget showed when an arrow was tapped. Nil when none was tapped just now.
    var lookingAheadFrom: Date? {
        guard isLookingAhead, let shown = drawn.last(where: { $0 <= .now }) else { return nil }
        // iOS may be late with new ones, but not by this much.
        return shown.timeIntervalSinceNow > -2 * 3600 ? shown : nil
    }

    static func returnToNow() {
        for family in [WidgetFamily.systemSmall, .systemMedium, .systemLarge] {
            defaults.removeObject(forKey: "step-\(family)")
            defaults.removeObject(forKey: "moved-\(family)")
        }
    }
}

/// The arrows.
struct MoveTimeline: AppIntent {
    static let title: LocalizedStringResource = "widget_forward"
    static let isDiscoverable = false

    @Parameter(title: "widget_name") var family: String
    @Parameter(title: "widget_forward") var by: Int
    @Parameter(title: "timeline_later") var last: Int

    init() {}

    init(family: String, by: Int, last: Int) {
        self.family = family
        self.by = by
        self.last = last
    }

    func perform() async throws -> some IntentResult {
        let memory = WidgetMemory(name: family)
        // Counted from what is stored, so that no tap is lost when tapping fast.
        memory.step = min(max(memory.step + by, 0), last)
        return .result()
    }
}

/// Tapping the filter moves to the next one.
struct NextFilter: AppIntent {
    static let title: LocalizedStringResource = "filter_all"
    static let isDiscoverable = false

    @Parameter(title: "widget_name") var family: String

    init() {}

    init(family: String) {
        self.family = family
    }

    func perform() async throws -> some IntentResult {
        let memory = WidgetMemory(name: family)
        let filters = EntryFilter.entries
        let current = filters.firstIndex { $0 == memory.filter } ?? 0
        memory.filter = filters[(current + 1) % filters.count]
        return .result()
    }
}

struct ShowList: AppIntent {
    static let title: LocalizedStringResource = "widget_show_list"
    static let isDiscoverable = false

    @Parameter(title: "widget_name") var family: String
    @Parameter(title: "widget_show_list") var show: Bool

    init() {}

    init(family: String, show: Bool) {
        self.family = family
        self.show = show
    }

    func perform() async throws -> some IntentResult {
        WidgetMemory(name: family).list = show
        return .result()
    }
}

/// Opens the app to add a date. The small widget needs it, because links don't work there.
struct AddDate: AppIntent {
    static let title: LocalizedStringResource = "widget_add"
    static let isDiscoverable = false
    static let openAppWhenRun = true

    /// Set while the app still has to show the sheet.
    static let pendingKey = "add-date"
    static let requested = Notification.Name("add-date")

    func perform() async throws -> some IntentResult {
        WidgetMemory.defaults.set(true, forKey: Self.pendingKey)
        await MainActor.run { NotificationCenter.default.post(name: Self.requested, object: nil) }
        return .result()
    }
}
