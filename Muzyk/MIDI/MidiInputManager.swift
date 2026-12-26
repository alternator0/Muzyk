import Combine
import CoreMIDI
import Foundation
import Network

struct MidiStatus: Equatable {
    var listening: Bool = false
    var connected: Bool = false
    var deviceName: String = ""
    var transportLabel: String = ""
}

/// Real-time MIDI input manager for iPhone & iPad:
/// 1) Native CoreMIDI USB-C / Lightning / Bluetooth-MIDI with hot-plug detection (UMP 1.0).
/// 2) Optional PC MIDI Bridge (UDP/TCP port 5004) compatible with `midi-bridge/midi_bridge.py`.
final class MidiInputManager: ObservableObject {
    static let bridgePort: UInt16 = 5004

    @Published private(set) var status = MidiStatus()

    private let onNoteOn: (Int, Int) -> Void
    private let onNoteOff: (Int) -> Void
    private let onSustainChanged: (Bool) -> Void

    private var midiClient: MIDIClientRef = 0
    private var inputPort: MIDIPortRef = 0
    private var connectedSources: [MIDIEndpointRef] = []

    private var udpListener: NWListener?
    private var tcpListener: NWListener?
    private let netQueue = DispatchQueue(label: "pl.muzyk.midi.network", qos: .userInteractive)
    private var activeTcpConnections: [ObjectIdentifier: NWConnection] = [:]

    init(
        onNoteOn: @escaping (Int, Int) -> Void,
        onNoteOff: @escaping (Int) -> Void,
        onSustainChanged: @escaping (Bool) -> Void = { _ in }
    ) {
        self.onNoteOn = onNoteOn
        self.onNoteOff = onNoteOff
        self.onSustainChanged = onSustainChanged
    }

    deinit {
        stop()
    }

    func start(enableNetworkBridge: Bool = true) {
        if status.listening { return }
        DispatchQueue.main.async {
            self.status.listening = true
        }
        startCoreMidi()
        if enableNetworkBridge {
            startUdpBridge()
            startTcpBridge()
        }
    }

    func stop() {
        for src in connectedSources {
            if inputPort != 0 {
                MIDIPortDisconnectSource(inputPort, src)
            }
        }
        connectedSources.removeAll()
        if inputPort != 0 {
            MIDIPortDispose(inputPort)
            inputPort = 0
        }
        if midiClient != 0 {
            MIDIClientDispose(midiClient)
            midiClient = 0
        }

        udpListener?.cancel()
        tcpListener?.cancel()
        udpListener = nil
        tcpListener = nil
        for conn in activeTcpConnections.values { conn.cancel() }
        activeTcpConnections.removeAll()

        DispatchQueue.main.async {
            self.status = MidiStatus()
        }
    }

    // MARK: - CoreMIDI (iOS 16+ UMP 1.0)

    private func startCoreMidi() {
        var client: MIDIClientRef = 0
        let clientStatus = MIDIClientCreateWithBlock("pl.muzyk.app.midi" as CFString, &client) { [weak self] _ in
            self?.refreshMidiSources()
        }
        guard clientStatus == noErr else { return }
        self.midiClient = client

        var port: MIDIPortRef = 0
        let portStatus = MIDIInputPortCreateWithProtocol(
            client,
            "MuzykInputPort" as CFString,
            ._1_0,
            &port
        ) { [weak self] eventListPtr, _ in
            self?.handleEventList(eventListPtr)
        }
        guard portStatus == noErr else { return }
        self.inputPort = port
        refreshMidiSources()
    }

    private func refreshMidiSources() {
        guard inputPort != 0 else { return }
        let sourceCount = MIDIGetNumberOfSources()
        var foundNames: [String] = []

        for oldSrc in connectedSources {
            MIDIPortDisconnectSource(inputPort, oldSrc)
        }
        connectedSources.removeAll()

        for idx in 0..<sourceCount {
            let src = MIDIGetSource(idx)
            guard src != 0 else { continue }
            let name = Self.endpointName(src)
            // Ignore virtual loopback sources with empty name if connection fails
            if MIDIPortConnectSource(inputPort, src, nil) == noErr {
                connectedSources.append(src)
                foundNames.append(name)
            }
        }

        DispatchQueue.main.async {
            if let firstName = foundNames.first {
                self.status.connected = true
                self.status.deviceName = firstName
                self.status.transportLabel = "CoreMIDI"
            } else if self.status.transportLabel == "CoreMIDI" {
                self.status.connected = false
                self.status.deviceName = ""
                self.status.transportLabel = ""
            }
        }
    }

    private func handleEventList(_ eventListPtr: UnsafePointer<MIDIEventList>) {
        let numPackets = Int(eventListPtr.pointee.numPackets)
        guard numPackets > 0 else { return }
        var packetPtr = UnsafeRawPointer(eventListPtr)
            .advanced(by: MemoryLayout<MIDIEventList>.offset(of: \MIDIEventList.packet)!)
            .assumingMemoryBound(to: MIDIEventPacket.self)
        for _ in 0..<numPackets {
            let wordCount = min(Int(packetPtr.pointee.wordCount), 64)
            if wordCount >= 1 {
                let wordsOffset = MemoryLayout<MIDIEventPacket>.offset(of: \MIDIEventPacket.words)!
                let rawWords = UnsafeRawPointer(packetPtr)
                    .advanced(by: wordsOffset)
                    .assumingMemoryBound(to: UInt32.self)
                for w in 0..<wordCount {
                    let word = rawWords[w]
                    let messageType = (word >> 28) & 0x0F
                    // UMP Type 0x2 = MIDI 1.0 Channel Voice Message (32-bit)
                    if messageType == 0x2 {
                        let statusByte = UInt8((word >> 16) & 0xFF)
                        let statusNibble = statusByte & 0xF0
                        let data1 = Int((word >> 8) & 0x7F)
                        let data2 = Int(word & 0x7F)
                        if statusNibble == 0x90 {
                            if data2 > 0 {
                                DispatchQueue.main.async { self.onNoteOn(data1, data2) }
                            } else {
                                DispatchQueue.main.async { self.onNoteOff(data1) }
                            }
                        } else if statusNibble == 0x80 {
                            DispatchQueue.main.async { self.onNoteOff(data1) }
                        } else if statusNibble == 0xB0 && data1 == 64 {
                            let down = data2 >= 64
                            DispatchQueue.main.async { self.onSustainChanged(down) }
                        }
                    }
                }
            }
            packetPtr = UnsafePointer(MIDIEventPacketNext(packetPtr))
        }
    }

    private static func endpointName(_ endpoint: MIDIEndpointRef) -> String {
        var param: Unmanaged<CFString>?
        if MIDIObjectGetStringProperty(endpoint, kMIDIPropertyDisplayName, &param) == noErr,
           let str = param?.takeRetainedValue() as String?, !str.isEmpty {
            return str
        }
        if MIDIObjectGetStringProperty(endpoint, kMIDIPropertyName, &param) == noErr,
           let str = param?.takeRetainedValue() as String?, !str.isEmpty {
            return str
        }
        return "Pianino MIDI"
    }

    // MARK: - Network MIDI Bridge (UDP/TCP 5004)

    private func startUdpBridge() {
        guard let port = NWEndpoint.Port(rawValue: Self.bridgePort) else { return }
        let params = NWParameters.udp
        params.allowLocalEndpointReuse = true
        guard let listener = try? NWListener(using: params, on: port) else { return }
        listener.newConnectionHandler = { [weak self] conn in
            conn.start(queue: self?.netQueue ?? .main)
            self?.receiveUdp(on: conn)
        }
        listener.start(queue: netQueue)
        self.udpListener = listener
    }

    private func receiveUdp(on conn: NWConnection) {
        conn.receiveMessage { [weak self] data, _, _, error in
            guard let self = self else { return }
            if let data = data, let text = String(data: data, encoding: .utf8) {
                for rawLine in text.split(whereSeparator: \.isNewline) {
                    let line = rawLine.trimmingCharacters(in: .whitespacesAndNewlines)
                    if !line.isEmpty {
                        self.handleBridgeLine(line, transport: "Wi-Fi Bridge")
                    }
                }
            }
            if error == nil {
                self.receiveUdp(on: conn)
            }
        }
    }

    private func startTcpBridge() {
        guard let port = NWEndpoint.Port(rawValue: Self.bridgePort) else { return }
        let params = NWParameters.tcp
        params.allowLocalEndpointReuse = true
        guard let listener = try? NWListener(using: params, on: port) else { return }
        listener.newConnectionHandler = { [weak self] conn in
            guard let self = self else { return }
            let id = ObjectIdentifier(conn)
            self.activeTcpConnections[id] = conn
            conn.stateUpdateHandler = { [weak self] st in
                if case .failed = st { self?.activeTcpConnections.removeValue(forKey: id) }
                if case .cancelled = st { self?.activeTcpConnections.removeValue(forKey: id) }
            }
            conn.start(queue: self.netQueue)
            self.receiveTcp(on: conn, buffer: "")
        }
        listener.start(queue: netQueue)
        self.tcpListener = listener
    }

    private func receiveTcp(on conn: NWConnection, buffer: String) {
        conn.receive(minimumIncompleteLength: 1, maximumLength: 2048) { [weak self] data, _, isComplete, error in
            guard let self = self else { return }
            var acc = buffer
            if let data = data, let chunk = String(data: data, encoding: .utf8) {
                acc += chunk
                while let nlIdx = acc.firstIndex(of: "\n") {
                    let line = String(acc[..<nlIdx]).trimmingCharacters(in: .whitespacesAndNewlines)
                    acc = String(acc[acc.index(after: nlIdx)...])
                    if !line.isEmpty {
                        self.handleBridgeLine(line, transport: "USB Bridge")
                    }
                }
            }
            if !isComplete && error == nil {
                self.receiveTcp(on: conn, buffer: acc)
            } else {
                self.activeTcpConnections.removeValue(forKey: ObjectIdentifier(conn))
                conn.cancel()
            }
        }
    }

    private func handleBridgeLine(_ line: String, transport: String) {
        let parts = line.split(separator: " ").map(String.init)
        guard let cmd = parts.first else { return }
        switch cmd {
        case "HELLO":
            let name = String(line.dropFirst("HELLO".count)).trimmingCharacters(in: .whitespacesAndNewlines)
            let finalName = name.isEmpty ? "Pianino MIDI" : name
            DispatchQueue.main.async {
                self.status.connected = true
                self.status.deviceName = finalName
                self.status.transportLabel = transport
            }
        case "ON":
            guard parts.count >= 2, let note = Int(parts[1]) else { return }
            let vel = parts.count >= 3 ? (Int(parts[2]) ?? 90) : 90
            DispatchQueue.main.async {
                if !self.status.connected {
                    self.status.connected = true
                    self.status.deviceName = "Pianino MIDI"
                    self.status.transportLabel = transport
                }
                self.onNoteOn(note, vel)
            }
        case "OFF":
            guard parts.count >= 2, let note = Int(parts[1]) else { return }
            DispatchQueue.main.async { self.onNoteOff(note) }
        case "CC":
            guard parts.count >= 3, let cc = Int(parts[1]), let val = Int(parts[2]) else { return }
            if cc == 64 {
                DispatchQueue.main.async { self.onSustainChanged(val >= 64) }
            }
        default:
            break
        }
    }
}
