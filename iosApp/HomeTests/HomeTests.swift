import XCTest

/// TEMPORARY: puts the widget on the simulator's Home Screen and uses it.
final class HomeTests: XCTestCase {
    let home = XCUIApplication(bundleIdentifier: "com.apple.springboard")
    var count = 0

    func shot(_ name: String) {
        guard let folder = ProcessInfo.processInfo.environment["SCREENSHOTS"] else { return }
        count += 1
        let file = URL(fileURLWithPath: folder).appendingPathComponent(String(format: "home-%02d-%@.png", count, name))
        try? XCUIScreen.main.screenshot().pngRepresentation.write(to: file)
    }

    func tap(_ query: XCUIElement, _ name: String, wait: Double = 15) -> Bool {
        let found = query.waitForExistence(timeout: wait)
        print("HOME \(name): \(found)")
        if found { query.tap() } else { print("HOME TREE\n\(home.debugDescription)") }
        sleep(3)
        shot(name)
        return found
    }

    func testWidgetOnHomeScreen() {
        continueAfterFailure = true
        let app = XCUIApplication()
        app.launch()
        sleep(4)
        shot("app")
        XCUIDevice.shared.press(.home)
        sleep(3)
        home.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.68)).press(forDuration: 3)
        sleep(2)
        shot("jiggle")
        _ = tap(home.buttons["Edit"], "edit")
        _ = tap(home.buttons["Add Widget"], "gallery")
        let search = home.searchFields.firstMatch
        if tap(search, "search") { search.typeText("Daysight"); sleep(4); shot("found") }
        let result = home.staticTexts.matching(NSPredicate(format: "label == 'Daysight'")).firstMatch
        _ = tap(home.cells["Daysight"].exists ? home.cells["Daysight"] : result, "sizes")
        home.swipeLeft()
        sleep(2)
        home.swipeLeft()
        sleep(3)
        shot("large")
        _ = tap(home.buttons.matching(NSPredicate(format: "label CONTAINS 'Add Widget'")).firstMatch, "added")
        _ = tap(home.buttons["Done"], "done")
        sleep(6)
        shot("widget")
        for _ in 0..<8 { sleep(2); shot("tick") }
        print("HOME TREE\n\(home.debugDescription)")
        let forward = home.buttons["Forward in time"]
        guard forward.waitForExistence(timeout: 10) else { return XCTFail("No widget") }
        forward.tap()
        for _ in 0..<12 { shot("sliding"); usleep(150_000) }
        sleep(6)
        shot("moved")
        forward.tap()
        sleep(9)
        shot("moved-2")
        _ = tap(home.buttons["Hide the list"], "no-list")
        sleep(8)
        _ = tap(home.buttons["Show the list"], "list")
        for _ in 0..<6 { sleep(18); shot("waiting") }
        shot("returned")
        let add = home.descendants(matching: .any)["Add a date"].firstMatch
        if tap(add, "add") {
            sleep(3)
            app.typeText("Dentist Thursday 14:00")
            sleep(2)
            shot("typed")
            _ = app.buttons["Save"].firstMatch.waitForExistence(timeout: 5)
            app.buttons["Save"].firstMatch.tap()
            sleep(4)
            shot("saved")
        }
        XCUIDevice.shared.press(.home)
        sleep(6)
        shot("widget-after-adding")
        let card = home.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH 'Dentist, '")).firstMatch
        _ = tap(card, "card")
        app.terminate()
        app.launchArguments = ["-AppleLanguages", "(sv)", "-AppleLocale", "sv_SE"]
        app.launch()
        sleep(5)
        shot("swedish")
        app.swipeUp()
        sleep(2)
        shot("scrolled")
        app.tabBars.buttons.element(boundBy: 2).tap()
        sleep(3)
        shot("swedish-settings")
        XCUIDevice.shared.press(.home)
        sleep(5)
    }
}
