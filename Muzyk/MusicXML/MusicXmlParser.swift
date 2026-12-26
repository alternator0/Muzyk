import Foundation

/// Pure-Swift MusicXML (.musicxml / .xml / .mxl) parser with 1:1 parity with Android MusicXmlParser.kt.
/// - Supports 1-staff (RH) and 2-staff (Grand Staff: RH + LH) piano scores.
/// - Strips UTF-8 BOM, detects ZIP magic (`PK`) for `.mxl`, selects Piano `<part>` in multi-part files.
/// - Unrolls repeats (`forward`/`backward`) and 1st/2nd ending voltas into a flat linear timeline.
/// - Handles pickup measures (`implicit="yes"` / `number="0"`), `<metronome>` beat-unit scaling (24..280 BPM),
///   `<grace/>` and `<cue/>` skipping, `<tie>` and `<notations><tied>`, and breve/64th/128th note types.
enum MusicXmlParser {

    enum ParserError: LocalizedError {
        case emptyDocument
        case missingPart
        case missingXmlInMxl
        case invalidXml(String)

        var errorDescription: String? {
            switch self {
            case .emptyDocument:
                return "Plik MusicXML jest pusty"
            case .missingPart:
                return "Plik MusicXML nie zawiera sekcji <part>"
            case .missingXmlInMxl:
                return "Archiwum MXL nie zawiera pliku MusicXML"
            case .invalidXml(let detail):
                return "Nie udało się odczytać XML: \(detail)"
            }
        }
    }

    private final class XmlElement {
        let name: String
        let attributes: [String: String]
        var text: String = ""
        var children: [XmlElement] = []

        init(name: String, attributes: [String: String]) {
            self.name = name
            self.attributes = attributes
        }

        func childElements(_ tagName: String) -> [XmlElement] {
            children.filter { $0.name == tagName }
        }

        func firstChild(_ tagName: String) -> XmlElement? {
            children.first(where: { $0.name == tagName })
        }

        func firstChildText(_ tagName: String) -> String? {
            guard let t = firstChild(tagName)?.text.trimmingCharacters(in: .whitespacesAndNewlines),
                  !t.isEmpty else { return nil }
            return t
        }

        func descendants(_ tagName: String) -> [XmlElement] {
            var result: [XmlElement] = []
            for ch in children {
                if ch.name == tagName { result.append(ch) }
                result.append(contentsOf: ch.descendants(tagName))
            }
            return result
        }

        func firstDescendantText(_ tagName: String) -> String? {
            if let direct = descendants(tagName).first {
                let t = direct.text.trimmingCharacters(in: .whitespacesAndNewlines)
                if !t.isEmpty { return t }
            }
            return nil
        }
    }

    private final class DomBuilder: NSObject, XMLParserDelegate {
        private var stack: [XmlElement] = []
        var root: XmlElement?

        func parser(
            _ parser: XMLParser,
            didStartElement elementName: String,
            namespaceURI: String?,
            qualifiedName qName: String?,
            attributes attributeDict: [String: String] = [:]
        ) {
            let el = XmlElement(name: elementName, attributes: attributeDict)
            if let top = stack.last {
                top.children.append(el)
            } else {
                root = el
            }
            stack.append(el)
        }

        func parser(_ parser: XMLParser, foundCharacters string: String) {
            stack.last?.text += string
        }

        func parser(_ parser: XMLParser, foundCDATA CDATABlock: Data) {
            if let s = String(data: CDATABlock, encoding: .utf8) {
                stack.last?.text += s
            }
        }

        func parser(
            _ parser: XMLParser,
            didEndElement elementName: String,
            namespaceURI: String?,
            qualifiedName qName: String?
        ) {
            _ = stack.popLast()
        }

        func parser(
            _ parser: XMLParser,
            resolveExternalEntityName name: String,
            systemID: String?
        ) -> Data? {
            Data()
        }
    }

    private struct RawMeasure {
        let originalNumber: Int
        let divisions: Int
        let fifths: Int
        let timeSignature: TimeSignature
        let bpm: Int
        let repeatStart: Bool
        let repeatEnd: Bool
        let endingNumbers: Set<Int>
        let notes: [RawNote]
        let explicitBarBeats: Double?
    }

    private struct RawNote {
        let staff: Int
        let voice: Int
        let isRest: Bool
        let isChordMember: Bool
        let step: Character
        let alter: Int
        let octave: Int
        let midi: Int
        let staffPosition: Int
        let startBeatInMeasure: Double
        let durationBeats: Double
        let noteType: NoteDurationType
        let dotted: Bool
        let tieStart: Bool
        let tieStop: Bool
    }

    static func parseData(
        _ data: Data,
        fileName: String,
        songId: String,
        fallbackTitle: String = "",
        fallbackBpm: Int = 96
    ) throws -> ParsedScore {
        let bytes = [UInt8](data)
        let isZipMagic = bytes.count >= 4 && bytes[0] == 0x50 && bytes[1] == 0x4B
        if fileName.lowercased().hasSuffix(".mxl") || isZipMagic {
            return try parseMxl(data, songId: songId, fallbackTitle: fallbackTitle, fallbackBpm: fallbackBpm)
        } else {
            return try parseXml(stripUtf8Bom(data), songId: songId, fallbackTitle: fallbackTitle, fallbackBpm: fallbackBpm)
        }
    }

    static func parseMxl(
        _ data: Data,
        songId: String,
        fallbackTitle: String = "",
        fallbackBpm: Int = 96
    ) throws -> ParsedScore {
        let entries = try ZipReader.readEntries(from: data)
        let rootPath = entries["META-INF/container.xml"].flatMap { extractContainerRootFile($0) }
        let xmlData: Data?
        if let rp = rootPath, let found = entries[rp] {
            xmlData = found
        } else {
            xmlData = entries.first { key, _ in
                !key.hasPrefix("META-INF") &&
                    (key.lowercased().hasSuffix(".musicxml") || key.lowercased().hasSuffix(".xml"))
            }?.value
        }
        guard let payload = xmlData else { throw ParserError.missingXmlInMxl }
        return try parseXml(stripUtf8Bom(payload), songId: songId, fallbackTitle: fallbackTitle, fallbackBpm: fallbackBpm)
    }

    static func parseXml(
        _ rawData: Data,
        songId: String,
        fallbackTitle: String = "",
        fallbackBpm: Int = 96
    ) throws -> ParsedScore {
        let data = stripUtf8Bom(rawData)
        guard !data.isEmpty else { throw ParserError.emptyDocument }
        let root = try parseDom(data)

        let title = root.firstDescendantText("work-title")
            ?? root.firstDescendantText("movement-title")
            ?? (fallbackTitle.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? songId : fallbackTitle)
        let composer = findComposer(root) ?? ""

        let parts = root.childElements("part")
        guard let pianoPart = selectPianoPart(root: root, parts: parts) else {
            throw ParserError.missingPart
        }

        var currentDivisions = 1
        var currentFifths = 0
        var currentTime = TimeSignature(beats: 4, beatType: 4)
        var currentBpm = max(24, min(280, fallbackBpm))
        var baseBpmSet = false
        var baseBpm = currentBpm

        var rawMeasures: [RawMeasure] = []
        let measureEls = pianoPart.childElements("measure")

        for (mIdx, mEl) in measureEls.enumerated() {
            let origNum = Int(mEl.attributes["number"] ?? "") ?? (mIdx + 1)
            var repeatStart = false
            var repeatEnd = false
            var endingNumbers = Set<Int>()

            var cursorTicks = 0
            var lastNoteStartTicks = 0
            var maxEndTicks = 0
            var rawNotes: [RawNote] = []

            for el in mEl.children {
                switch el.name {
                case "attributes":
                    if let dStr = el.firstChildText("divisions"), let d = Int(dStr), d > 0 {
                        currentDivisions = d
                    }
                    if let kEl = el.firstChild("key"), let fStr = kEl.firstChildText("fifths"), let f = Int(fStr) {
                        currentFifths = f
                    }
                    if let tEl = el.firstChild("time") {
                        let beats = tEl.firstChildText("beats").flatMap(Int.init) ?? currentTime.beats
                        let beatType = tEl.firstChildText("beat-type").flatMap(Int.init) ?? currentTime.beatType
                        currentTime = TimeSignature(beats: max(1, beats), beatType: max(1, beatType))
                    }

                case "direction":
                    let soundTempo = el.firstChild("sound")?.attributes["tempo"].flatMap(Double.init)
                    let metroTempo = parseMetronomeQuarterBpm(el)
                    if let found = soundTempo ?? metroTempo, found >= 24.0 && found <= 280.0 {
                        currentBpm = max(24, min(280, Int(found.rounded())))
                        if !baseBpmSet {
                            baseBpm = currentBpm
                            baseBpmSet = true
                        }
                    }

                case "sound":
                    if let found = el.attributes["tempo"].flatMap(Double.init), found >= 24.0 && found <= 280.0 {
                        currentBpm = max(24, min(280, Int(found.rounded())))
                        if !baseBpmSet {
                            baseBpm = currentBpm
                            baseBpmSet = true
                        }
                    }

                case "barline":
                    if let dir = el.firstChild("repeat")?.attributes["direction"]?.lowercased() {
                        if dir == "forward" { repeatStart = true }
                        if dir == "backward" { repeatEnd = true }
                    }
                    if let endEl = el.firstChild("ending") {
                        let endType = (endEl.attributes["type"] ?? "").lowercased()
                        if endType == "start" || endType.isEmpty {
                            let numAttr = endEl.attributes["number"] ?? ""
                            for tok in numAttr.split(whereSeparator: { $0 == "," || $0 == " " }) {
                                if let num = Int(tok) { endingNumbers.insert(num) }
                            }
                        }
                    }

                case "backup":
                    let dur = el.firstChildText("duration").flatMap(Int.init) ?? 0
                    cursorTicks = max(0, cursorTicks - dur)

                case "forward":
                    let dur = el.firstChildText("duration").flatMap(Int.init) ?? 0
                    cursorTicks += dur
                    maxEndTicks = max(maxEndTicks, cursorTicks)

                case "note":
                    if el.firstChild("grace") != nil || el.firstChild("cue") != nil { continue }
                    let isChord = el.firstChild("chord") != nil
                    let isRest = el.firstChild("rest") != nil
                    let durTicks = max(1, el.firstChildText("duration").flatMap(Int.init) ?? currentDivisions)
                    let staff = max(1, min(2, el.firstChildText("staff").flatMap(Int.init) ?? 1))
                    let voice = el.firstChildText("voice").flatMap(Int.init) ?? staff
                    let dotted = el.firstChild("dot") != nil
                    let noteType = parseNoteType(el.firstChildText("type"), durationBeats: Double(durTicks) / Double(currentDivisions))

                    var tieStart = false
                    var tieStop = false
                    for tieEl in el.childElements("tie") {
                        let t = (tieEl.attributes["type"] ?? "").lowercased()
                        if t == "start" { tieStart = true }
                        if t == "stop" { tieStop = true }
                    }
                    if let notationsEl = el.firstChild("notations") {
                        for tiedEl in notationsEl.childElements("tied") {
                            let t = (tiedEl.attributes["type"] ?? "").lowercased()
                            if t == "start" { tieStart = true }
                            if t == "stop" { tieStop = true }
                        }
                    }

                    let noteStartTicks = isChord ? lastNoteStartTicks : cursorTicks
                    maxEndTicks = max(maxEndTicks, noteStartTicks + durTicks)
                    let startBeatInMeasure = Double(noteStartTicks) / Double(currentDivisions)
                    let durationBeats = Double(durTicks) / Double(currentDivisions)

                    if isRest {
                        rawNotes.append(RawNote(
                            staff: staff, voice: voice, isRest: true, isChordMember: false,
                            step: "R", alter: 0, octave: 4, midi: -1, staffPosition: 28,
                            startBeatInMeasure: startBeatInMeasure, durationBeats: durationBeats,
                            noteType: noteType, dotted: dotted, tieStart: false, tieStop: false
                        ))
                    } else if let pitchEl = el.firstChild("pitch") {
                        let rawStep = pitchEl.firstChildText("step")?.uppercased().first ?? "C"
                        let alterDouble = pitchEl.firstChildText("alter").flatMap(Double.init) ?? 0.0
                        let alter = Int(alterDouble.rounded())
                        let octave = pitchEl.firstChildText("octave").flatMap(Int.init) ?? 4
                        let midi = pitchToMidi(step: rawStep, alter: alter, octave: octave)
                        let staffPos = pitchToStaffPos(step: rawStep, octave: octave)
                        rawNotes.append(RawNote(
                            staff: staff, voice: voice, isRest: false, isChordMember: isChord,
                            step: rawStep, alter: alter, octave: octave, midi: midi, staffPosition: staffPos,
                            startBeatInMeasure: startBeatInMeasure, durationBeats: durationBeats,
                            noteType: noteType, dotted: dotted, tieStart: tieStart, tieStop: tieStop
                        ))
                    }

                    if !isChord {
                        lastNoteStartTicks = cursorTicks
                        cursorTicks += durTicks
                    }

                default:
                    break
                }
            }

            let isImplicit = (mEl.attributes["implicit"] ?? "").lowercased() == "yes" || origNum == 0
            let explicitBarBeats: Double?
            if isImplicit && maxEndTicks > 0 {
                let rawBeats = Double(maxEndTicks) / Double(currentDivisions)
                if rawBeats >= 0.25 && rawBeats <= currentTime.quarterBeatsPerMeasure - 0.01 {
                    explicitBarBeats = rawBeats
                } else {
                    explicitBarBeats = nil
                }
            } else {
                explicitBarBeats = nil
            }

            rawMeasures.append(RawMeasure(
                originalNumber: origNum,
                divisions: currentDivisions,
                fifths: currentFifths,
                timeSignature: currentTime,
                bpm: currentBpm,
                repeatStart: repeatStart,
                repeatEnd: repeatEnd,
                endingNumbers: endingNumbers,
                notes: rawNotes,
                explicitBarBeats: explicitBarBeats
            ))
        }

        let unrolled = unrollRepeats(rawMeasures)
        var builtMeasures: [ScoreMeasure] = []
        var allNotes: [ScoreNote] = []
        var runningBeat = 0.0
        var runningTimeMs = 0.0
        var nextNoteId = 0

        for (mIndex, rm) in unrolled.enumerated() {
            let barBeats = rm.explicitBarBeats ?? rm.timeSignature.quarterBeatsPerMeasure
            let msPerQuarter = 60_000.0 / Double(max(30, rm.bpm))
            let barMs = barBeats * msPerQuarter

            let measureNotes: [ScoreNote] = rm.notes.map { rn in
                let absBeat = runningBeat + rn.startBeatInMeasure
                let absMs = Int64((runningTimeMs + rn.startBeatInMeasure * msPerQuarter).rounded())
                let durMs = max(40, Int64((rn.durationBeats * msPerQuarter).rounded()))
                let note = ScoreNote(
                    id: nextNoteId,
                    measureIndex: mIndex,
                    staff: rn.staff,
                    voice: rn.voice,
                    isRest: rn.isRest,
                    isChordMember: rn.isChordMember,
                    step: rn.step,
                    alter: rn.alter,
                    octave: rn.octave,
                    midi: rn.midi,
                    staffPosition: rn.staffPosition,
                    startBeatInMeasure: rn.startBeatInMeasure,
                    startBeat: absBeat,
                    durationBeats: rn.durationBeats,
                    startTimeMs: absMs,
                    durationMs: durMs,
                    noteType: rn.noteType,
                    dotted: rn.dotted,
                    tieStart: rn.tieStart,
                    tieStop: rn.tieStop
                )
                nextNoteId += 1
                return note
            }.sorted { a, b in
                if a.startBeat != b.startBeat { return a.startBeat < b.startBeat }
                if a.staff != b.staff { return a.staff < b.staff }
                return a.midi < b.midi
            }

            builtMeasures.append(ScoreMeasure(
                index: mIndex,
                displayNumber: mIndex + 1,
                originalMeasureNumber: rm.originalNumber,
                fifths: rm.fifths,
                timeSignature: rm.timeSignature,
                bpm: rm.bpm,
                startBeat: runningBeat,
                durationBeats: barBeats,
                startTimeMs: Int64(runningTimeMs.rounded()),
                durationMs: Int64(barMs.rounded()),
                notes: measureNotes
            ))
            allNotes.append(contentsOf: measureNotes)
            runningBeat += barBeats
            runningTimeMs += barMs
        }

        let hasTwoHands = allNotes.contains(where: { $0.staff == 2 && !$0.isRest })
        let firstM = builtMeasures.first

        return ParsedScore(
            songId: songId,
            title: title,
            composer: composer,
            baseBpm: baseBpm,
            hasTwoHands: hasTwoHands,
            initialFifths: firstM?.fifths ?? 0,
            initialTimeSignature: firstM?.timeSignature ?? TimeSignature(beats: 4, beatType: 4),
            measures: builtMeasures,
            allNotes: allNotes,
            totalBeats: runningBeat,
            totalDurationMs: Int64(runningTimeMs.rounded())
        )
    }

    private static func unrollRepeats(_ raw: [RawMeasure]) -> [RawMeasure] {
        guard !raw.isEmpty else { return [] }
        var result: [RawMeasure] = []
        let maxMeasures = max(32, raw.count * 4)
        var i = 0
        var repeatStartIdx = 0
        var passNumber = 1
        var completedRepeatEnds = Set<Int>()

        while i < raw.count && result.count < maxMeasures {
            let m = raw[i]
            if m.repeatStart && passNumber == 1 {
                repeatStartIdx = i
            }
            if !m.endingNumbers.isEmpty && !m.endingNumbers.contains(passNumber) {
                i += 1
                continue
            }
            result.append(m)
            if m.repeatEnd && passNumber == 1 && !completedRepeatEnds.contains(i) {
                completedRepeatEnds.insert(i)
                passNumber = 2
                i = repeatStartIdx
                continue
            }
            if passNumber > 1 && m.endingNumbers.contains(2) {
                passNumber = 1
                repeatStartIdx = i + 1
            } else if m.repeatEnd && passNumber > 1 {
                passNumber = 1
                repeatStartIdx = i + 1
            }
            i += 1
        }
        return result
    }

    private static func extractContainerRootFile(_ containerData: Data) -> String? {
        guard let root = try? parseDom(stripUtf8Bom(containerData)) else { return nil }
        for node in root.descendants("rootfile") {
            if let fp = node.attributes["full-path"]?.trimmingCharacters(in: .whitespacesAndNewlines), !fp.isEmpty {
                return fp
            }
        }
        return nil
    }

    private static func selectPianoPart(root: XmlElement, parts: [XmlElement]) -> XmlElement? {
        guard !parts.isEmpty else { return nil }
        if parts.count == 1 { return parts[0] }

        // 1) Prefer first part that declares >= 2 staves (Grand Staff).
        for part in parts {
            for st in part.descendants("staves") {
                if let count = Int(st.text.trimmingCharacters(in: .whitespacesAndNewlines)), count >= 2 {
                    return part
                }
            }
        }

        // 2) Match Piano / Fortepian / Klavier / Keyboard in <part-list>.
        let keywords = ["piano", "fortepian", "klavier", "keyboard"]
        for sp in root.descendants("score-part") {
            let spId = sp.attributes["id"] ?? ""
            let partName = (sp.firstChildText("part-name") ?? "").lowercased()
            if keywords.contains(where: { partName.contains($0) }) {
                if let match = parts.first(where: { $0.attributes["id"] == spId }) {
                    return match
                }
            }
        }

        return parts.first
    }

    private static func parseMetronomeQuarterBpm(_ directionEl: XmlElement) -> Double? {
        guard let metroEl = directionEl.descendants("metronome").first,
              let perMinuteRaw = metroEl.firstChildText("per-minute") else {
            return nil
        }
        guard let match = perMinuteRaw.range(of: #"\d+(\.\d+)?"#, options: .regularExpression),
              let perMinute = Double(perMinuteRaw[match]) else {
            return nil
        }
        let beatUnit = (metroEl.firstChildText("beat-unit") ?? "").lowercased()
        let unitQuarters: Double
        switch beatUnit {
        case "whole": unitQuarters = 4.0
        case "half": unitQuarters = 2.0
        case "eighth": unitQuarters = 0.5
        case "16th": unitQuarters = 0.25
        default: unitQuarters = 1.0
        }
        let dottedScale = metroEl.firstChild("beat-unit-dot") != nil ? 1.5 : 1.0
        return perMinute * unitQuarters * dottedScale
    }

    private static func parseNoteType(_ typeText: String?, durationBeats: Double) -> NoteDurationType {
        switch (typeText ?? "").lowercased().trimmingCharacters(in: .whitespacesAndNewlines) {
        case "breve", "whole": return .whole
        case "half": return .half
        case "quarter": return .quarter
        case "eighth": return .eighth
        case "16th": return .sixteenth
        case "32nd", "64th", "128th": return .thirtySecond
        default:
            if durationBeats >= 3.5 { return .whole }
            if durationBeats >= 1.75 { return .half }
            if durationBeats >= 0.85 { return .quarter }
            if durationBeats >= 0.4 { return .eighth }
            return .sixteenth
        }
    }

    private static func pitchToMidi(step: Character, alter: Int, octave: Int) -> Int {
        let baseSemi: Int
        switch step {
        case "C": baseSemi = 0
        case "D": baseSemi = 2
        case "E": baseSemi = 4
        case "F": baseSemi = 5
        case "G": baseSemi = 7
        case "A": baseSemi = 9
        case "B": baseSemi = 11
        default: baseSemi = 0
        }
        return max(0, min(127, (octave + 1) * 12 + baseSemi + alter))
    }

    private static func pitchToStaffPos(step: Character, octave: Int) -> Int {
        let idx: Int
        switch step {
        case "C": idx = 0
        case "D": idx = 1
        case "E": idx = 2
        case "F": idx = 3
        case "G": idx = 4
        case "A": idx = 5
        case "B": idx = 6
        default: idx = 0
        }
        return octave * 7 + idx
    }

    private static func findComposer(_ root: XmlElement) -> String? {
        for el in root.descendants("creator") {
            if (el.attributes["type"] ?? "").lowercased() == "composer" {
                let t = el.text.trimmingCharacters(in: .whitespacesAndNewlines)
                if !t.isEmpty { return t }
            }
        }
        return nil
    }

    private static func stripUtf8Bom(_ data: Data) -> Data {
        if data.count >= 3 {
            let b0 = data[data.startIndex]
            let b1 = data[data.index(data.startIndex, offsetBy: 1)]
            let b2 = data[data.index(data.startIndex, offsetBy: 2)]
            if b0 == 0xEF && b1 == 0xBB && b2 == 0xBF {
                return data.dropFirst(3)
            }
        }
        return data
    }

    private static func parseDom(_ data: Data) throws -> XmlElement {
        let cleaned = stripDoctypeForSafety(data)
        let parser = XMLParser(data: cleaned)
        parser.shouldProcessNamespaces = false
        parser.shouldResolveExternalEntities = false
        let builder = DomBuilder()
        parser.delegate = builder
        let ok = parser.parse()
        guard let root = builder.root else {
            let detail = parser.parserError?.localizedDescription ?? "brak elementu głównego"
            throw ParserError.invalidXml(detail)
        }
        if !ok, let err = parser.parserError {
            throw ParserError.invalidXml(err.localizedDescription)
        }
        return root
    }

    /// Strips external DTD declarations (`<!DOCTYPE ...>`) so offline iOS parsing never stalls or fails on W3C URLs.
    private static func stripDoctypeForSafety(_ data: Data) -> Data {
        guard let str = String(data: data, encoding: .utf8) else { return data }
        guard str.contains("<!DOCTYPE") else { return data }
        let cleaned = str.replacingOccurrences(
            of: #"<!DOCTYPE[^>\[]*(\[[^\]]*\])?\s*>"#,
            with: "",
            options: .regularExpression
        )
        return Data(cleaned.utf8)
    }
}
