package pl.muzyk.app.engine

class PlayTimeTracker(
    val inactivityTimeoutMs: Long = DEFAULT_INACTIVITY_TIMEOUT_MS, // 25_000L
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) {
    companion object {
        const val DEFAULT_INACTIVITY_TIMEOUT_MS: Long = 25_000L
    }

    private val lock = Any()

    private var _currentSongId: String? = null
    val currentSongId: String?
        get() = synchronized(lock) { _currentSongId }

    private var _isTracking: Boolean = false
    val isTracking: Boolean
        get() = synchronized(lock) { _isTracking }

    private var _isPausedForInactivity: Boolean = false
    val isPausedForInactivity: Boolean
        get() = synchronized(lock) { _isPausedForInactivity }

    private var lastActivityMs: Long = 0L
    private var lastUpdateMs: Long = 0L
    private var totalTrackedMs: Long = 0L
    private var unflushedMs: Long = 0L

    fun start(songId: String) = synchronized(lock) {
        val now = nowMs()
        settle(now)
        _currentSongId = songId
        _isTracking = true
        _isPausedForInactivity = false
        lastActivityMs = now
        lastUpdateMs = now
    }

    fun recordActivity() = synchronized(lock) {
        val now = nowMs()
        settle(now)
        if (_isTracking) {
            lastActivityMs = now
            lastUpdateMs = now
            _isPausedForInactivity = false
        }
    }

    fun pause() = synchronized(lock) {
        val now = nowMs()
        settle(now)
        _isTracking = false
    }

    fun resume() = synchronized(lock) {
        if (_currentSongId == null) return@synchronized
        val now = nowMs()
        _isTracking = true
        _isPausedForInactivity = false
        lastActivityMs = now
        lastUpdateMs = now
    }

    fun tick() = synchronized(lock) {
        settle(nowMs())
    }

    fun totalTrackedSeconds(): Long = synchronized(lock) {
        settle(nowMs())
        totalTrackedMs / 1000L
    }

    fun consumeUnflushedSeconds(): Long = synchronized(lock) {
        settle(nowMs())
        val seconds = unflushedMs / 1000L
        unflushedMs %= 1000L
        seconds
    }

    fun reset() = synchronized(lock) {
        _currentSongId = null
        _isTracking = false
        _isPausedForInactivity = false
        lastActivityMs = 0L
        lastUpdateMs = 0L
        totalTrackedMs = 0L
        unflushedMs = 0L
    }

    private fun settle(now: Long) = synchronized(lock) {
        if (!_isTracking || _isPausedForInactivity) return@synchronized
        val timeout = inactivityTimeoutMs.coerceAtLeast(0L)
        val deadline = lastActivityMs + timeout
        val effectiveEnd = minOf(now, deadline)
        if (effectiveEnd > lastUpdateMs) {
            val delta = effectiveEnd - lastUpdateMs
            totalTrackedMs += delta
            unflushedMs += delta
            lastUpdateMs = effectiveEnd
        }
        if (now >= deadline) {
            _isPausedForInactivity = true
        }
    }
}
