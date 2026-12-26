import XCTest

final class MuzykUITests: XCTestCase {

    override func setUpWithError() throws {
        continueAfterFailure = false
    }

    func testMainFlowAndScreenshots() throws {
        let app = XCUIApplication()
        app.launchArguments.append("-UITesting")
        app.launch()

        XCTAssertTrue(app.staticTexts["Muzyk"].waitForExistence(timeout: 15))
        attachScreenshot(name: "01_levels_map")

        // Open Settings and return
        let settingsBtn = app.buttons["Ustawienia"]
        XCTAssertTrue(settingsBtn.waitForExistence(timeout: 10))
        settingsBtn.tap()
        XCTAssertTrue(app.staticTexts["Profile graczy"].waitForExistence(timeout: 10))
        attachScreenshot(name: "02_settings")
        app.buttons["Wróć"].tap()

        // Open Oda do radości in Trening (starts immediately in immersive full-screen mode!)
        let songTitle = app.staticTexts["Oda do radości (uproszczona)"]
        XCTAssertTrue(songTitle.waitForExistence(timeout: 10))
        songTitle.tap()
        let stopBtn = app.buttons["Stop"]
        XCTAssertTrue(stopBtn.waitForExistence(timeout: 10))
        attachScreenshot(name: "03_practice_mode")

        // Tap Stop to reveal the top bar and switch to Normalny mode
        stopBtn.tap()
        let normalBtn = app.buttons["Normalny"]
        XCTAssertTrue(normalBtn.waitForExistence(timeout: 10))
        normalBtn.tap()
        XCTAssertTrue(app.buttons["Start"].waitForExistence(timeout: 10))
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
