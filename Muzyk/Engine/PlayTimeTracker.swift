import Foundation

/// Tracks active practice time with a 25-second inactivity timeout cap.
final class PlayTimeTracker {
    static let defaultInactivityTimeoutMs: Int64 = 25_000

    let inactivityTimeoutMs: Int64
    private let nowMs: () -> Int64
    private let lock = NSLock()

    private var _currentSongId: String?
    private var _isTracking: Bool = false
    private var _isPausedForInactivity: Bool = false
    private var lastActivityMs: Int64 = 0
    private var lastUpdateMs: Int64 = 0
    private var totalTrackedMs: Int64 = 0
    private var unflushedMs: Int64 = 0

    init(
        inactivityTimeoutMs: Int64 = PlayTimeTracker.defaultInactivityTimeoutMs,
        nowMs: @escaping () -> Int64 = { Int64(Date().timeIntervalSince1970 * 1000.0) }
    ) {
        self.inactivityTimeoutMs = inactivityTimeoutMs
        self.nowMs = nowMs
    }

    var currentSongId: String? {
        lock.lock(); defer { lock.unlock() }
        return _currentSongId
    }

    var isTracking: Bool {
        lock.lock(); defer { lock.unlock() }
        return _isTracking
    }

    var isPausedForInactivity: Bool {
        lock.lock(); defer { lock.unlock() }
        return _isPausedForInactivity
    }

    func start(songId: String) {
        lock.lock(); defer { lock.unlock() }
        let now = nowMs()
        settleLocked(now)
        _currentSongId = songId
        _isTracking = true
        _isPausedForInactivity = false
        lastActivityMs = now
        lastUpdateMs = now
    }

    func recordActivity() {
        lock.lock(); defer { lock.unlock() }
        let now = nowMs()
        settleLocked(now)
        if _isTracking {
            lastActivityMs = now
            lastUpdateMs = now
            _isPausedForInactivity = false
        }
    }

    func pause() {
        lock.lock(); defer { lock.unlock() }
        let now = nowMs()
        settleLocked(now)
        _isTracking = false
    }

    func resume() {
        lock.lock(); defer { lock.unlock() }
        guard _currentSongId != nil else { return }
        let now = nowMs()
        _isTracking = true
        _isPausedForInactivity = false
        lastActivityMs = now
        lastUpdateMs = now
    }

    func tick() {
        lock.lock(); defer { lock.unlock() }
        settleLocked(nowMs())
    }

    func totalTrackedSeconds() -> Int64 {
        lock.lock(); defer { lock.unlock() }
        settleLocked(nowMs())
        return totalTrackedMs / 1000
    }

    func consumeUnflushedSeconds() -> Int64 {
        lock.lock(); defer { lock.unlock() }
        settleLocked(nowMs())
        let seconds = unflushedMs / 1000
        unflushedMs %= 1000
        return seconds
    }

    func reset() {
        lock.lock(); defer { lock.unlock() }
        _currentSongId = nil
        _isTracking = false
        _isPausedForInactivity = false
        lastActivityMs = 0
        lastUpdateMs = 0
        totalTrackedMs = 0
        unflushedMs = 0
    }

    private func settleLocked(_ now: Int64) {
        guard _isTracking && !_isPausedForInactivity else { return }
        let timeout = max(0, inactivityTimeoutMs)
        let deadline = lastActivityMs + timeout
        let effectiveEnd = min(now, deadline)
        if effectiveEnd > lastUpdateMs {
            let delta = effectiveEnd - lastUpdateMs
            totalTrackedMs += delta
            unflushedMs += delta
            lastUpdateMs = effectiveEnd
        }
        if now >= deadline {
            _isPausedForInactivity = true
        }
    }
}
