import XCTest

/// Drives the real app in the iOS Simulator the way a person would, and keeps
/// a screenshot of every step. CI exports the screenshots (and a screen
/// recording of the whole run) as a downloadable artifact, so the app can be
/// checked without a Mac or an iPhone. The tests reach YouTube Music over the
/// network, like the app does.
final class OpenTuneUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launch()
    }

    /// Home opens and its shelves load.
    func test1_HomeLoads() {
        XCTAssertTrue(app.staticTexts["What's playing?"].waitForExistence(timeout: 20), "Home never appeared")
        // Shelves come from the network; give them a moment before the shot.
        _ = app.scrollViews.buttons.firstMatch.waitForExistence(timeout: 20)
        shot("01-home")
        app.swipeUp()
        shot("02-home-scrolled")
    }

    /// Every tab opens.
    func test2_TabsOpen() {
        for (i, tab) in ["Search", "Library", "Home"].enumerated() {
            let button = app.tabBars.buttons[tab]
            XCTAssertTrue(button.waitForExistence(timeout: 10), "No \(tab) tab")
            button.tap()
            sleep(2)
            shot("03-tab-\(i + 1)-\(tab.lowercased())")
        }
    }

    /// Search for a song, play it, and open the full player.
    func test3_SearchAndPlay() {
        app.tabBars.buttons["Search"].tap()
        let field = app.searchFields.firstMatch
        XCTAssertTrue(field.waitForExistence(timeout: 10), "No search field")
        field.tap()
        field.typeText("Blinding Lights")
        sleep(2)
        shot("04-search-suggestions")
        field.typeText("\n")

        let result = app.buttons.matching(NSPredicate(format: "identifier IN %@", ["search.topResult", "song.row"])).firstMatch
        XCTAssertTrue(result.waitForExistence(timeout: 30), "Search returned no songs")
        shot("05-search-results")
        result.tap()

        let playPause = app.buttons["miniPlayer.playPause"]
        XCTAssertTrue(playPause.waitForExistence(timeout: 15), "Mini player never appeared after tapping a song")
        // Watch the player for up to 45 s, keeping every state it passes
        // through: a song that can't be played is skipped, so an error may
        // only show for a moment.
        var seen: [String] = []
        var playing = false
        let deadline = Date().addingTimeInterval(45)
        while Date() < deadline {
            let state = (playPause.value as? String) ?? "unknown"
            if seen.last != state {
                seen.append(state)
                if state.hasPrefix("error") { shot("06-player-error") }
            }
            if state == "playing" { playing = true; break }
            sleep(1)
        }
        shot("06-mini-player")
        XCTAssertTrue(playing, "The song didn't start playing within 45 s. Player states seen: \(seen.joined(separator: " → "))")

        // Tap the song title side of the mini player to open the full player.
        app.otherElements["miniPlayer"].coordinate(withNormalizedOffset: CGVector(dx: 0.35, dy: 0.5)).tap()
        sleep(3)
        shot("07-full-player")
        sleep(5)
        shot("08-full-player-later")
    }

    private func shot(_ name: String) {
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
