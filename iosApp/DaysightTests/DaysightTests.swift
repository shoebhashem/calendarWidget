@testable import DaysightApp
import EventKit
import Shared
import SwiftUI
import WidgetKit
import XCTest

/// Runs in the app on a simulator. Pictures of the screens and widgets go to the folder in SCREENSHOTS.
@MainActor
final class DaysightTests: XCTestCase {
    private static var prepared = false

    private var model: AppModel { .shared }
    private var window: UIWindow {
        UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.keyWindow }.first!
    }

    override func setUp() async throws {
        continueAfterFailure = true
        guard !Self.prepared else { return }
        Self.prepared = true
        try await addSampleDates()
        try await Daysight.shared.setPlace(place: Place(name: "Stockholm, Sweden", latitude: 59.33, longitude: 18.07))
        // The weather is only there when the service answers.
        try? await Daysight.shared.refreshWeather()
        await model.reload()
    }

    private func addSampleDates() async throws {
        let soon = Calendar.current.dateComponents([.month, .day], from: Date(timeIntervalSinceNow: 4 * 86_400))
        try await Daysight.shared.saveBirthday(
            id: "anna", name: "Anna", month: Int32(soon.month!), day: Int32(soon.day!), birthYear: "1990"
        )
        try await Daysight.shared.saveBirthday(id: "leo", name: "Leo", month: 6, day: 12, birthYear: "")
        guard Daysight.shared.calendarAccess else { return }
        await model.reload()
        // They stay in the simulator's calendar.
        if model.state?.upcoming(filter: .own, now: Date(), fontScale: 1).isEmpty == false { return }
        let key = try XCTUnwrap(model.state?.calendarsForNewEvents.first?.key)
        let samples: [(String, Double, Double, Bool)] = [
            ("Dentist", 3.4, 1, false), ("Lunch with Sam", 22, 1, false), ("Football practice", 23, 1.5, false),
            ("Flight to Rome", 70, 3, false), ("Trip to Rome", 72, 72, true), ("Concert", 300, 2, false),
        ]
        for (title, hours, length, allDay) in samples {
            let start = Date(timeIntervalSinceNow: hours * 3600)
            try await Daysight.shared.addEvent(
                calendarKey: key, title: title, location: "", start: start, end: start.addingTimeInterval(length * 3600), allDay: allDay
            )
        }
    }

    // What the code does

    func testEveryPhraseIsTranslated() throws {
        for language in ["en", "sv"] {
            let path = try XCTUnwrap(Bundle.main.path(forResource: language, ofType: "lproj"))
            let bundle = try XCTUnwrap(Bundle(path: path))
            let keys = Phrase.entries.map(\.key) + Plural.entries.flatMap { [$0.key + "_one", $0.key + "_other"] }
                + EntryFilter.entries.map(\.label) + ThemeItem.companion.all.map(\.label)
            for key in keys {
                XCTAssertNotEqual(bundle.localizedString(forKey: key, value: nil, table: nil), key, "\(key) in \(language)")
            }
        }
    }

    func testFontHasItsWeights() {
        let light = IosSkyCanvasKt.figtree(size: 40, weight: 400)
        let heavy = IosSkyCanvasKt.figtree(size: 40, weight: 800)
        XCTAssertEqual(light.familyName, "Figtree")
        let width = { (font: UIFont) in ("Countdown" as NSString).size(withAttributes: [.font: font]).width }
        XCTAssertGreaterThan(width(heavy), width(light) + 2)
    }

    func testIconsExist() {
        for category in EntryCategory.entries {
            XCTAssertNotNil(UIImage(named: category.iconName), category.name)
        }
    }

    func testCalendarEventsAreRead() throws {
        try XCTSkipUnless(Daysight.shared.calendarAccess, "The simulator has no calendar access")
        let entries = try XCTUnwrap(model.state?.upcoming(filter: .own, now: Date(), fontScale: 1))
        let first = try XCTUnwrap(entries.next)
        XCTAssertNotNil(Daysight.shared.phoneEvent(entryId: first.id), "Opens on the iPhone's own screen")
        let trip = entries.months.flatMap(\.entries).first { $0.title == "Trip to Rome" }
        XCTAssertNotNil(trip, "All-day events are there")
    }

    func testQuickAdd() {
        let form = QuickAddForm(input: "Dentist tomorrow 14:00", tappedDate: nil, tappedTime: nil, calendarKey: "x", themeName: "DAWN", now: Date())
        XCTAssertEqual(form.title, "Dentist")
        XCTAssertTrue(form.canSave)
        XCTAssertEqual(Calendar.current.component(.hour, from: form.date), 14)
        XCTAssertTrue(Calendar.current.isDateInTomorrow(form.date))
    }

    func testLinksKeepTheEntry() {
        let id = "event:ab12:X&Y=Z/ö@17"
        XCTAssertEqual(AppLink.entryId(in: AppLink.entry(id)), id)
    }

    func testArrowsMoveTheWidget() async throws {
        let memory = WidgetMemory(.systemLarge)
        WidgetMemory.returnToNow()
        _ = try await MoveTimeline(family: memory.family, by: -1, last: 5).perform()
        XCTAssertEqual(memory.step, 0)
        _ = try await MoveTimeline(family: memory.family, by: 1, last: 5).perform()
        _ = try await MoveTimeline(family: memory.family, by: 1, last: 5).perform()
        XCTAssertEqual(memory.step, 2)
        WidgetMemory.returnToNow()
        XCTAssertEqual(memory.step, 0)
    }

    /// What the widget does after a tap: show the same moment at another step, with the pictures that are there already.
    func testTappingAnArrowReusesThePictures() async throws {
        let layout = WidgetLayout(.systemLarge, CGSize(width: 338, height: 354), list: true)
        let size = layout.forDrawing(fontScale: 1, scale: 3)
        let date = Date()
        func content(_ source: WidgetSource, step: Int32, again: Bool) async throws -> WidgetContent {
            let start = Date()
            defer { print("Drawing step \(step) took \(Int(Date().timeIntervalSince(start) * 1000)) ms, again: \(again)") }
            return try await source.content(at: date, filter: .all, step: step, size: size, again: again)
        }
        let source = WidgetSource()
        let before = try await content(source, step: 0, again: false)
        XCTAssertEqual(before.pieces.map(\.index), [0, 1, 2, 3])
        // The second is what happens when iOS has ended the widget's process in the meantime.
        for source in [source, WidgetSource()] {
            for step in Int32(1)...2 {
                let after = try await content(source, step: step, again: true)
                XCTAssertEqual(after.step, step)
                for piece in after.pieces {
                    XCTAssertEqual(piece.left, Double(piece.index - step) * 169, accuracy: 0.01)
                    if let same = before.pieces.first(where: { $0.index == piece.index }) {
                        XCTAssertEqual(piece.jpeg, same.jpeg)
                    }
                }
            }
        }
    }

    func testTheWidgetLooksAheadFromWhatItShowed() async throws {
        let memory = WidgetMemory(.systemLarge)
        let before = memory.drawn
        defer { memory.drawn = before }
        WidgetMemory.returnToNow()
        let now = Date.now
        memory.drawn = [now - 1800, now - 60, now + 1800]
        XCTAssertNil(memory.lookingAheadFrom)
        _ = try await MoveTimeline(family: memory.family, by: 1, last: 5).perform()
        XCTAssertEqual(memory.lookingAheadFrom?.timeIntervalSince1970, (now - 60).timeIntervalSince1970)
        // Back at the start, but still tapping.
        _ = try await MoveTimeline(family: memory.family, by: -1, last: 5).perform()
        XCTAssertNotNil(memory.lookingAheadFrom)
        WidgetMemory.returnToNow()
        XCTAssertNil(memory.lookingAheadFrom)
    }

    // What it looks like

    func testScreens() async throws {
        model.tab = .upcoming
        try await capture("upcoming")
        let entries = try XCTUnwrap(model.upcoming).months.flatMap(\.entries)
        let far = try XCTUnwrap(entries.last)
        model.timeline.show(far.id)
        try await capture("upcoming-later")
        model.timeline.showNow()
        model.sheet = .entry(entries[0].id)
        try await capture("entry")
        model.sheet = nil
        try await pause()
        model.sheet = .quickAdd
        try await capture("quick-add")
        model.sheet = nil
        try await pause()
        model.openForm("Dentist tomorrow 14:00")
        try await capture("event")
        model.sheet = nil
        try await pause()
        model.openForm("Anna birthday 12 March 1990")
        try await capture("birthday")
        model.sheet = nil
        try await pause()
        model.tab = .people
        try await capture("people")
        model.tab = .settings
        try await capture("settings")
        window.overrideUserInterfaceStyle = .dark
        try await capture("settings-dark")
        model.tab = .upcoming
        try await capture("upcoming-dark")
        window.overrideUserInterfaceStyle = .unspecified
    }

    func testWidgets() async throws {
        let sizes: [(String, WidgetFamily, CGSize)] = [
            ("small", .systemSmall, CGSize(width: 158, height: 158)),
            ("medium", .systemMedium, CGSize(width: 338, height: 158)),
            ("large", .systemLarge, CGSize(width: 338, height: 354)),
        ]
        for (name, family, size) in sizes {
            try await captureWidget(name, family, size)
        }
        try await captureWidget("large-later", .systemLarge, sizes[2].2, step: 2)
        try await captureWidget("large-dark", .systemLarge, sizes[2].2, dark: true)
        try await captureWidget("large-no-list", .systemLarge, sizes[2].2, list: false)
        try await captureWidget("medium-list", .systemMedium, sizes[1].2, list: true)
    }

    private func captureWidget(
        _ name: String, _ family: WidgetFamily, _ size: CGSize, step: Int32 = 0, list: Bool? = nil, dark: Bool = false
    ) async throws {
        let layout = WidgetLayout(family, size, list: list)
        let content = try await WidgetSource().content(at: Date(), filter: .all, step: step, size: layout.forDrawing(fontScale: 1, scale: 3), again: false)
        XCTAssertEqual(content.step, step)
        XCTAssertFalse(content.pieces.isEmpty && layout.skyHeight > 0)
        let moment = WidgetMoment(date: Date(), layout: layout, content: content)
        let palette = dark ? content.theme.dark : content.theme.light
        let view = WidgetView(moment: moment).background(Color(palette.background)).environment(\.colorScheme, dark ? .dark : .light)
        let host = UIHostingController(rootView: view.ignoresSafeArea())
        let other = UIWindow(windowScene: window.windowScene!)
        other.frame = CGRect(origin: .zero, size: size)
        other.rootViewController = host
        other.isHidden = false
        try await pause(0.6)
        try save("widget-\(name)", of: host.view)
        other.isHidden = true
    }

    private func pause(_ seconds: Double = 1.2) async throws {
        try await Task.sleep(for: .seconds(seconds))
    }

    private func capture(_ name: String) async throws {
        try await pause(2)
        try save(name, of: window)
    }

    private func save(_ name: String, of view: UIView) throws {
        guard let folder = ProcessInfo.processInfo.environment["SCREENSHOTS"] else { return }
        let picture = UIGraphicsImageRenderer(bounds: view.bounds).image { _ in view.drawHierarchy(in: view.bounds, afterScreenUpdates: true) }
        try picture.pngData()?.write(to: URL(fileURLWithPath: folder).appendingPathComponent("\(name).png"))
    }
}
