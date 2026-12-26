package pl.muzyk.app.midi

import android.content.Context
import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiManager
import android.media.midi.MidiOutputPort
import android.media.midi.MidiReceiver
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.ServerSocket

data class MidiStatus(
    val listening: Boolean = false,
    val connected: Boolean = false,
    val deviceName: String = "",
    val transportLabel: String = ""
)

/**
 * Real-time MIDI input manager adapted from Akordy:
 * 1) Native Android USB-MIDI (`MidiManager`) with automatic USB-OTG hot-plug detection.
 * 2) Optional PC MIDI Bridge (UDP/TCP port 5004) for effortless desktop testing.
 */
class MidiInputManager(
    private val context: Context,
    private val onNoteOn: (midi: Int, velocity: Int) -> Unit,
    private val onNoteOff: (midi: Int) -> Unit,
    private val onSustainChanged: (pressed: Boolean) -> Unit = {}
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _status = MutableStateFlow(MidiStatus())
    val status: StateFlow<MidiStatus> = _status.asStateFlow()

    private var udpJob: Job? = null
    private var tcpJob: Job? = null
    private var udpSocket: DatagramSocket? = null
    private var tcpServer: ServerSocket? = null
    private val openedUsbDevices = mutableListOf<MidiDevice>()
    private val openedUsbPorts = mutableListOf<MidiOutputPort>()
    private var deviceCallback: MidiManager.DeviceCallback? = null

    fun start(enableNetworkBridge: Boolean = true) {
        if (_status.value.listening) return
        _status.update { it.copy(listening = true) }
        startNativeUsbMidi()
        if (enableNetworkBridge) {
            startUdpListener()
            startTcpListener()
        }
    }

    fun stop() {
        udpJob?.cancel()
        tcpJob?.cancel()
        try { udpSocket?.close() } catch (_: Exception) {}
        try { tcpServer?.close() } catch (_: Exception) {}
        udpSocket = null
        tcpServer = null

        try {
            val midiManager = context.getSystemService(Context.MIDI_SERVICE) as? MidiManager
            deviceCallback?.let { midiManager?.unregisterDeviceCallback(it) }
        } catch (_: Exception) {}
        deviceCallback = null

        openedUsbPorts.forEach { try { it.close() } catch (_: Exception) {} }
        openedUsbDevices.forEach { try { it.close() } catch (_: Exception) {} }
        openedUsbPorts.clear()
        openedUsbDevices.clear()
        _status.update { MidiStatus() }
    }

    @Suppress("DEPRECATION")
    private fun startNativeUsbMidi() {
        try {
            val midiManager = context.getSystemService(Context.MIDI_SERVICE) as? MidiManager ?: return
            midiManager.devices.forEach { info -> openUsbMidiDevice(midiManager, info) }
            val cb = object : MidiManager.DeviceCallback() {
                override fun onDeviceAdded(device: MidiDeviceInfo) {
                    openUsbMidiDevice(midiManager, device)
                }

                override fun onDeviceRemoved(device: MidiDeviceInfo) {
                    val remaining = midiManager.devices.any { it.outputPortCount > 0 && it.id != device.id }
                    if (!remaining) {
                        _status.update {
                            if (it.transportLabel == "USB-OTG") {
                                it.copy(connected = false, deviceName = "", transportLabel = "")
                            } else it
                        }
                    }
                }
            }
            deviceCallback = cb
            midiManager.registerDeviceCallback(cb, mainHandler)
        } catch (_: Exception) {
        }
    }

    private fun openUsbMidiDevice(midiManager: MidiManager, info: MidiDeviceInfo) {
        if (info.outputPortCount <= 0) return
        val name = info.properties.getString(MidiDeviceInfo.PROPERTY_NAME) ?: "Pianino USB"
        midiManager.openDevice(info, { device ->
            if (device == null) return@openDevice
            val port = device.openOutputPort(0) ?: return@openDevice
            openedUsbDevices.add(device)
            openedUsbPorts.add(port)
            _status.update { it.copy(connected = true, deviceName = name, transportLabel = "USB-OTG") }
            port.connect(object : MidiReceiver() {
                override fun onSend(msg: ByteArray, offset: Int, count: Int, timestamp: Long) {
                    var i = offset
                    val end = offset + count
                    while (i < end) {
                        val b = msg[i].toInt() and 0xFF
                        if (b < 0x80) {
                            i++
                            continue
                        }
                        val status = b and 0xF0
                        when (status) {
                            0x90 -> {
                                if (i + 2 < end) {
                                    val note = msg[i + 1].toInt() and 0x7F
                                    val vel = msg[i + 2].toInt() and 0x7F
                                    if (vel > 0) mainHandler.post { onNoteOn(note, vel) }
                                    else mainHandler.post { onNoteOff(note) }
                                }
                                i += 3
                            }
                            0x80 -> {
                                if (i + 2 < end) {
                                    val note = msg[i + 1].toInt() and 0x7F
                                    mainHandler.post { onNoteOff(note) }
                                }
                                i += 3
                            }
                            0xB0 -> {
                                if (i + 2 < end) {
                                    val cc = msg[i + 1].toInt() and 0x7F
                                    val value = msg[i + 2].toInt() and 0x7F
                                    if (cc == 64) mainHandler.post { onSustainChanged(value >= 64) }
                                }
                                i += 3
                            }
                            0xC0, 0xD0 -> i += 2
                            else -> i += 3
                        }
                    }
                }
            })
        }, mainHandler)
    }

    private fun startUdpListener() {
        udpJob = scope.launch {
            try {
                val sock = DatagramSocket(BRIDGE_PORT).apply {
                    broadcast = true
                    reuseAddress = true
                }
                udpSocket = sock
                val buf = ByteArray(512)
                while (isActive) {
                    val pkt = DatagramPacket(buf, buf.size)
                    sock.receive(pkt)
                    val msg = String(pkt.data, 0, pkt.length, Charsets.UTF_8)
                    msg.lines().forEach { line ->
                        if (line.isNotBlank()) handleBridgeLine(line.trim(), "Wi-Fi Bridge")
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun startTcpListener() {
        tcpJob = scope.launch {
            try {
                val server = ServerSocket(BRIDGE_PORT).apply { reuseAddress = true }
                tcpServer = server
                while (isActive) {
                    val client = server.accept()
                    launch {
                        try {
                            BufferedReader(InputStreamReader(client.getInputStream())).use { reader ->
                                while (isActive) {
                                    val line = reader.readLine() ?: break
                                    if (line.isNotBlank()) handleBridgeLine(line.trim(), "USB Bridge")
                                }
                            }
                        } catch (_: Exception) {
                        } finally {
                            try { client.close() } catch (_: Exception) {}
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun handleBridgeLine(line: String, transport: String) {
        val parts = line.split(" ")
        when (parts.firstOrNull()) {
            "HELLO" -> {
                val name = line.removePrefix("HELLO").trim().ifBlank { "Pianino MIDI" }
                _status.update { it.copy(connected = true, deviceName = name, transportLabel = transport) }
            }
            "ON" -> {
                val note = parts.getOrNull(1)?.toIntOrNull() ?: return
                val vel = parts.getOrNull(2)?.toIntOrNull() ?: 90
                _status.update { it.copy(connected = true, deviceName = it.deviceName.ifBlank { "Pianino MIDI" }, transportLabel = transport) }
                mainHandler.post { onNoteOn(note, vel) }
            }
            "OFF" -> {
                val note = parts.getOrNull(1)?.toIntOrNull() ?: return
                mainHandler.post { onNoteOff(note) }
            }
            "CC" -> {
                val cc = parts.getOrNull(1)?.toIntOrNull() ?: return
                val valNum = parts.getOrNull(2)?.toIntOrNull() ?: return
                if (cc == 64) mainHandler.post { onSustainChanged(valNum >= 64) }
            }
        }
    }

    companion object {
        const val BRIDGE_PORT = 5004
    }
}
