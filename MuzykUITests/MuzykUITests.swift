import XCTest

final class MuzykUITests: XCTestCase {

    override func setUpWithError() throws {
        continueAfterFailure = false
    }

    func testMainFlowAndScreenshots() throws {
        let app = XCUIApplication()
        app.launch()

        XCTAssertTrue(app.staticTexts["Muzyk"].waitForExistence(timeout: 10))
        attachScreenshot(name: "01_levels_map")

        // Open Settings and return
        let settingsBtn = app.buttons["Ustawienia"]
        XCTAssertTrue(settingsBtn.waitForExistence(timeout: 5))
        settingsBtn.tap()
        XCTAssertTrue(app.staticTexts["Profile graczy"].waitForExistence(timeout: 5))
        attachScreenshot(name: "02_settings")
        app.buttons["Wróć"].tap()

        // Open Oda do radości in Trening
        let songTitle = app.staticTexts["Oda do radości (uproszczona)"]
        XCTAssertTrue(songTitle.waitForExistence(timeout: 5))
        songTitle.tap()
        XCTAssertTrue(app.buttons["Start"].waitForExistence(timeout: 5))
        attachScreenshot(name: "03_practice_mode")

        // Switch to Normalny mode
        let normalBtn = app.buttons["Normalny"]
        XCTAssertTrue(normalBtn.waitForExistence(timeout: 5))
        normalBtn.tap()
        attachScreenshot(name: "04_normal_roll")
    }

    private func attachScreenshot(name: String) {
        let shot = XCUIScreen.main.screenshot()
        let attachment = XCTAttachment(screenshot: shot)
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
