package pl.muzyk.app.midi

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.awt.GraphicsEnvironment
import javax.sound.midi.MidiDevice
import javax.sound.midi.MidiMessage
import javax.sound.midi.MidiSystem
import javax.sound.midi.Receiver
import javax.sound.midi.ShortMessage
import javax.sound.midi.Transmitter
import javax.swing.SwingUtilities

data class MidiStatus(
    val listening: Boolean = false,
    val connected: Boolean = false,
    val deviceName: String = "",
    val transportLabel: String = ""
)

/**
 * Windows/Desktop USB MIDI input manager using standard `javax.sound.midi`.
 * Polls connected MIDI input devices every 2 seconds for automatic plug/unplug hot-plugging.
 * No network bridge required on PC.
 */
class MidiInputManager(
    private val onNoteOn: (midi: Int, velocity: Int) -> Unit,
    private val onNoteOff: (midi: Int) -> Unit,
    private val onSustainChanged: (pressed: Boolean) -> Unit = {}
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _status = MutableStateFlow(MidiStatus())
    val status: StateFlow<MidiStatus> = _status.asStateFlow()

    private var pollJob: Job? = null
    private val openedDevices = LinkedHashMap<String, Pair<MidiDevice, Transmitter>>()

    private fun postUi(block: () -> Unit) {
        if (!GraphicsEnvironment.isHeadless()) {
            SwingUtilities.invokeLater(block)
        } else {
            block()
        }
    }

    fun start() {
        if (_status.value.listening) return
        _status.update { it.copy(listening = true) }
        pollJob = scope.launch {
            while (isActive) {
                refreshUsbMidiDevices()
                delay(2000L)
            }
        }
    }

    fun stop() {
        pollJob?.cancel()
        pollJob = null
        synchronized(openedDevices) {
            openedDevices.values.forEach { (device, transmitter) ->
                try { transmitter.close() } catch (_: Throwable) {}
                try { device.close() } catch (_: Throwable) {}
            }
            openedDevices.clear()
        }
        _status.value = MidiStatus()
    }

    private fun isIgnoredVirtualDevice(name: String): Boolean {
        val lower = name.lowercase()
        return lower.contains("real time sequencer") ||
            lower.contains("microsoft gs wavetable") ||
            lower.contains("gervill")
    }

    private fun refreshUsbMidiDevices() {
        val infos = try {
            MidiSystem.getMidiDeviceInfo()
        } catch (_: Throwable) {
            emptyArray()
        }

        val currentKeys = mutableSetOf<String>()
        var primaryDeviceName = ""

        synchronized(openedDevices) {
            for (info in infos) {
                val displayName = info.name?.trim().orEmpty().ifBlank { "Pianino USB" }
                if (isIgnoredVirtualDevice(displayName)) continue
                val key = "${info.name}|${info.vendor}|${info.description}"

                val existing = openedDevices[key]
                if (existing != null) {
                    if (existing.first.isOpen) {
                        currentKeys.add(key)
                        if (primaryDeviceName.isEmpty()) primaryDeviceName = displayName
                        continue
                    } else {
                        try { existing.second.close() } catch (_: Throwable) {}
                        try { existing.first.close() } catch (_: Throwable) {}
                        openedDevices.remove(key)
                    }
                }

                try {
                    val device = MidiSystem.getMidiDevice(info)
                    // Only input-capable devices (transmitters != 0; -1 means unlimited)
                    if (device.maxTransmitters == 0) continue
                    device.open()
                    val transmitter = device.transmitter
                    transmitter.receiver = object : Receiver {
                        override fun send(message: MidiMessage, timeStamp: Long) {
                            if (message !is ShortMessage) return
                            when (message.command) {
                                ShortMessage.NOTE_ON -> {
                                    val note = message.data1 and 0x7F
                                    val vel = message.data2 and 0x7F
                                    if (vel > 0) postUi { onNoteOn(note, vel) }
                                    else postUi { onNoteOff(note) }
                                }
                                ShortMessage.NOTE_OFF -> {
                                    val note = message.data1 and 0x7F
                                    postUi { onNoteOff(note) }
                                }
                                ShortMessage.CONTROL_CHANGE -> {
                                    val cc = message.data1 and 0x7F
                                    val value = message.data2 and 0x7F
                                    if (cc == 64) postUi { onSustainChanged(value >= 64) }
                                }
                            }
                        }

                        override fun close() = Unit
                    }
                    openedDevices[key] = device to transmitter
                    currentKeys.add(key)
                    if (primaryDeviceName.isEmpty()) primaryDeviceName = displayName
                } catch (_: Throwable) {
                    // Device busy or removed during enumeration — retry next poll.
                }
            }

            // Close unplugged devices
            val removedKeys = openedDevices.keys.filter { it !in currentKeys }
            for (rk in removedKeys) {
                openedDevices.remove(rk)?.let { (dev, tr) ->
                    try { tr.close() } catch (_: Throwable) {}
                    try { dev.close() } catch (_: Throwable) {}
                }
            }
        }

        _status.update {
            if (primaryDeviceName.isNotEmpty()) {
                it.copy(listening = true, connected = true, deviceName = primaryDeviceName, transportLabel = "USB MIDI")
            } else {
                it.copy(listening = true, connected = false, deviceName = "", transportLabel = "")
            }
        }
    }
}
