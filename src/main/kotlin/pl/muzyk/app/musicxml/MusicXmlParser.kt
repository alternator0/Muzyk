package pl.muzyk.app.musicxml

import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import pl.muzyk.app.model.NoteDurationType
import pl.muzyk.app.model.ParsedScore
import pl.muzyk.app.model.ScoreMeasure
import pl.muzyk.app.model.ScoreNote
import pl.muzyk.app.model.TimeSignature
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.StringReader
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.roundToLong

/**
 * Pure Kotlin + JDK/Android DOM MusicXML (.musicxml / .xml / .mxl) parser.
 * - Zero external libraries (runs identically on Android runtime and JVM unit tests).
 * - Supports 1-staff (RH only) and 2-staff (Grand Staff: RH + LH) piano scores.
 * - Unrolls repeats (`repeat forward/backward` and 1st/2nd `ending` voltas) into a linear timeline
 *   so smooth scrolling, scrubbing, A-B looping, and the Odtwarzacz never jump mid-song.
 */
object MusicXmlParser {

    private data class RawMeasure(
        val originalNumber: Int,
        val divisions: Int,
        val fifths: Int,
        val timeSignature: TimeSignature,
        val bpm: Int,
        val repeatStart: Boolean,
        val repeatEnd: Boolean,
        val endingNumbers: Set<Int>,
        val notes: List<RawNote>,
        val explicitBarBeats: Double? = null
    )

    private data class RawNote(
        val staff: Int,
        val voice: Int,
        val isRest: Boolean,
        val isChordMember: Boolean,
        val step: Char,
        val alter: Int,
        val octave: Int,
        val midi: Int,
        val staffPosition: Int,
        val startBeatInMeasure: Double,
        val durationBeats: Double,
        val noteType: NoteDurationType,
        val dotted: Boolean,
        val tieStart: Boolean,
        val tieStop: Boolean
    )

    fun parseBytes(
        bytes: ByteArray,
        fileName: String,
        songId: String,
        fallbackTitle: String = "",
        fallbackBpm: Int = 96
    ): ParsedScore {
        val isZipMagic = bytes.size >= 4 &&
            bytes[0] == 0x50.toByte() &&
            bytes[1] == 0x4B.toByte()
        return if (fileName.lowercase().endsWith(".mxl") || isZipMagic) {
            parseMxl(ByteArrayInputStream(bytes), songId, fallbackTitle, fallbackBpm)
        } else {
            parseXml(ByteArrayInputStream(stripUtf8Bom(bytes)), songId, fallbackTitle, fallbackBpm)
        }
    }

    fun parseMxl(
        input: InputStream,
        songId: String,
        fallbackTitle: String = "",
        fallbackBpm: Int = 96
    ): ParsedScore {
        val entries = LinkedHashMap<String, ByteArray>()
        ZipInputStream(input).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                if (!entry.isDirectory) {
                    entries[entry.name] = zis.readBytes()
                }
                zis.closeEntry()
            }
        }
        val rootPath = entries["META-INF/container.xml"]?.let { extractContainerRootFile(it) }
        val xmlBytes = (rootPath?.let { entries[it] })
            ?: entries.entries.firstOrNull {
                !it.key.startsWith("META-INF") &&
                    (it.key.endsWith(".musicxml", ignoreCase = true) || it.key.endsWith(".xml", ignoreCase = true))
            }?.value
            ?: throw IllegalArgumentException("Archiwum MXL nie zawiera pliku MusicXML")

        return parseXml(ByteArrayInputStream(stripUtf8Bom(xmlBytes)), songId, fallbackTitle, fallbackBpm)
    }

    private fun stripUtf8Bom(bytes: ByteArray): ByteArray {
        return if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            bytes.copyOfRange(3, bytes.size)
        } else {
            bytes
        }
    }

    fun parseXml(
        input: InputStream,
        songId: String,
        fallbackTitle: String = "",
        fallbackBpm: Int = 96
    ): ParsedScore {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            isValidating = false
            try { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) } catch (_: Throwable) {}
            try { setFeature("http://xml.org/sax/features/external-general-entities", false) } catch (_: Throwable) {}
            try { setFeature("http://xml.org/sax/features/external-parameter-entities", false) } catch (_: Throwable) {}
        }
        val builder = factory.newDocumentBuilder().apply {
            setEntityResolver { _, _ -> InputSource(StringReader("")) }
        }
        val doc = builder.parse(input)
        val root = doc.documentElement

        val title = firstDescendantText(root, "work-title")
            ?: firstDescendantText(root, "movement-title")
            ?: fallbackTitle.ifBlank { songId }
        val composer = findComposer(root).orEmpty()

        val parts = childElements(root, "part")
        val pianoPart = selectPianoPart(root, parts)
            ?: throw IllegalArgumentException("Plik MusicXML nie zawiera sekcji <part>")

        var currentDivisions = 1
        var currentFifths = 0
        var currentTime = TimeSignature(4, 4)
        var currentBpm = fallbackBpm.coerceIn(24, 280)
        var baseBpmSet = false
        var baseBpm = currentBpm

        val rawMeasures = mutableListOf<RawMeasure>()
        val measureEls = childElements(pianoPart, "measure")

        for ((mIdx, mEl) in measureEls.withIndex()) {
            val origNum = mEl.getAttribute("number").toIntOrNull() ?: (mIdx + 1)
            var repeatStart = false
            var repeatEnd = false
            val endingNumbers = mutableSetOf<Int>()

            var cursorTicks = 0
            var lastNoteStartTicks = 0
            var maxEndTicks = 0
            val rawNotes = mutableListOf<RawNote>()

            val children = elementChildren(mEl)
            for (el in children) {
                when (el.tagName) {
                    "attributes" -> {
                        firstChildText(el, "divisions")?.toIntOrNull()?.takeIf { it > 0 }?.let {
                            currentDivisions = it
                        }
                        firstChildElement(el, "key")?.let { kEl ->
                            firstChildText(kEl, "fifths")?.toIntOrNull()?.let { currentFifths = it }
                        }
                        firstChildElement(el, "time")?.let { tEl ->
                            val beats = firstChildText(tEl, "beats")?.toIntOrNull() ?: currentTime.beats
                            val beatType = firstChildText(tEl, "beat-type")?.toIntOrNull() ?: currentTime.beatType
                            currentTime = TimeSignature(beats.coerceAtLeast(1), beatType.coerceAtLeast(1))
                        }
                    }
                    "direction" -> {
                        val soundTempo = firstChildElement(el, "sound")?.getAttribute("tempo")?.toDoubleOrNull()
                        val metroTempo = parseMetronomeQuarterBpm(el)
                        val found = soundTempo ?: metroTempo
                        if (found != null && found in 24.0..280.0) {
                            currentBpm = found.roundToLong().toInt().coerceIn(24, 280)
                            if (!baseBpmSet) {
                                baseBpm = currentBpm
                                baseBpmSet = true
                            }
                        }
                    }
                    "sound" -> {
                        el.getAttribute("tempo").toDoubleOrNull()?.takeIf { it in 24.0..280.0 }?.let {
                            currentBpm = it.roundToLong().toInt().coerceIn(24, 280)
                            if (!baseBpmSet) {
                                baseBpm = currentBpm
                                baseBpmSet = true
                            }
                        }
                    }
                    "barline" -> {
                        firstChildElement(el, "repeat")?.getAttribute("direction")?.let { dir ->
                            if (dir.equals("forward", ignoreCase = true)) repeatStart = true
                            if (dir.equals("backward", ignoreCase = true)) repeatEnd = true
                        }
                        firstChildElement(el, "ending")?.let { endEl ->
                            val endType = endEl.getAttribute("type")
                            if (endType.equals("start", ignoreCase = true) || endType.isBlank()) {
                                endEl.getAttribute("number").split(",", " ").forEach { tok ->
                                    tok.trim().toIntOrNull()?.let { endingNumbers.add(it) }
                                }
                            }
                        }
                    }
                    "backup" -> {
                        val dur = firstChildText(el, "duration")?.toIntOrNull() ?: 0
                        cursorTicks = (cursorTicks - dur).coerceAtLeast(0)
                    }
                    "forward" -> {
                        val dur = firstChildText(el, "duration")?.toIntOrNull() ?: 0
                        cursorTicks += dur
                        maxEndTicks = maxOf(maxEndTicks, cursorTicks)
                    }
                    "note" -> {
                        if (firstChildElement(el, "grace") != null || firstChildElement(el, "cue") != null) continue
                        val isChord = firstChildElement(el, "chord") != null
                        val isRest = firstChildElement(el, "rest") != null
                        val durTicks = (firstChildText(el, "duration")?.toIntOrNull() ?: currentDivisions).coerceAtLeast(1)
                        val staff = (firstChildText(el, "staff")?.toIntOrNull() ?: 1).coerceIn(1, 2)
                        val voice = firstChildText(el, "voice")?.toIntOrNull() ?: staff
                        val dotted = firstChildElement(el, "dot") != null
                        val noteType = parseNoteType(firstChildText(el, "type"), durTicks.toDouble() / currentDivisions)

                        var tieStart = false
                        var tieStop = false
                        for (tieEl in childElements(el, "tie")) {
                            when (tieEl.getAttribute("type").lowercase()) {
                                "start" -> tieStart = true
                                "stop" -> tieStop = true
                            }
                        }
                        firstChildElement(el, "notations")?.let { notationsEl ->
                            for (tiedEl in childElements(notationsEl, "tied")) {
                                when (tiedEl.getAttribute("type").lowercase()) {
                                    "start" -> tieStart = true
                                    "stop" -> tieStop = true
                                }
                            }
                        }

                        val noteStartTicks = if (isChord) lastNoteStartTicks else cursorTicks
                        maxEndTicks = maxOf(maxEndTicks, noteStartTicks + durTicks)
                        val startBeatInMeasure = noteStartTicks.toDouble() / currentDivisions.toDouble()
                        val durationBeats = durTicks.toDouble() / currentDivisions.toDouble()

                        if (isRest) {
                            rawNotes.add(
                                RawNote(
                                    staff = staff,
                                    voice = voice,
                                    isRest = true,
                                    isChordMember = false,
                                    step = 'R',
                                    alter = 0,
                                    octave = 4,
                                    midi = -1,
                                    staffPosition = 28,
                                    startBeatInMeasure = startBeatInMeasure,
                                    durationBeats = durationBeats,
                                    noteType = noteType,
                                    dotted = dotted,
                                    tieStart = false,
                                    tieStop = false
                                )
                            )
                        } else {
                            val pitchEl = firstChildElement(el, "pitch")
                            if (pitchEl != null) {
                                val stepChar = (firstChildText(pitchEl, "step")?.firstOrNull() ?: 'C').uppercaseChar()
                                val alter = firstChildText(pitchEl, "alter")?.toDoubleOrNull()?.roundToLong()?.toInt() ?: 0
                                val octave = firstChildText(pitchEl, "octave")?.toIntOrNull() ?: 4
                                val midi = pitchToMidi(stepChar, alter, octave)
                                val staffPos = pitchToStaffPos(stepChar, octave)
                                rawNotes.add(
                                    RawNote(
                                        staff = staff,
                                        voice = voice,
                                        isRest = false,
                                        isChordMember = isChord,
                                        step = stepChar,
                                        alter = alter,
                                        octave = octave,
                                        midi = midi,
                                        staffPosition = staffPos,
                                        startBeatInMeasure = startBeatInMeasure,
                                        durationBeats = durationBeats,
                                        noteType = noteType,
                                        dotted = dotted,
                                        tieStart = tieStart,
                                        tieStop = tieStop
                                    )
                                )
                            }
                        }

                        if (!isChord) {
                            lastNoteStartTicks = cursorTicks
                            cursorTicks += durTicks
                        }
                    }
                }
            }

            val explicitBarBeats = if (
                (mEl.getAttribute("implicit").equals("yes", ignoreCase = true) || origNum == 0) &&
                maxEndTicks > 0
            ) {
                val rawBeats = maxEndTicks.toDouble() / currentDivisions.toDouble()
                if (rawBeats in 0.25..(currentTime.quarterBeatsPerMeasure - 0.01)) rawBeats else null
            } else {
                null
            }

            rawMeasures.add(
                RawMeasure(
                    originalNumber = origNum,
                    divisions = currentDivisions,
                    fifths = currentFifths,
                    timeSignature = currentTime,
                    bpm = currentBpm,
                    repeatStart = repeatStart,
                    repeatEnd = repeatEnd,
                    endingNumbers = endingNumbers,
                    notes = rawNotes,
                    explicitBarBeats = explicitBarBeats
                )
            )
        }

        val unrolled = unrollRepeats(rawMeasures)
        val builtMeasures = mutableListOf<ScoreMeasure>()
        val allNotes = mutableListOf<ScoreNote>()

        var runningBeat = 0.0
        var runningTimeMs = 0.0
        var nextNoteId = 0

        for ((mIndex, rm) in unrolled.withIndex()) {
            val barBeats = rm.explicitBarBeats ?: rm.timeSignature.quarterBeatsPerMeasure
            val msPerQuarter = 60_000.0 / rm.bpm.coerceAtLeast(30)
            val barMs = barBeats * msPerQuarter

            val measureNotes = rm.notes.map { rn ->
                val absBeat = runningBeat + rn.startBeatInMeasure
                val absMs = (runningTimeMs + rn.startBeatInMeasure * msPerQuarter).roundToLong()
                val durMs = (rn.durationBeats * msPerQuarter).roundToLong().coerceAtLeast(40L)
                ScoreNote(
                    id = nextNoteId++,
                    measureIndex = mIndex,
                    staff = rn.staff,
                    voice = rn.voice,
                    isRest = rn.isRest,
                    isChordMember = rn.isChordMember,
                    step = rn.step,
                    alter = rn.alter,
                    octave = rn.octave,
                    midi = rn.midi,
                    staffPosition = rn.staffPosition,
                    startBeatInMeasure = rn.startBeatInMeasure,
                    startBeat = absBeat,
                    durationBeats = rn.durationBeats,
                    startTimeMs = absMs,
                    durationMs = durMs,
                    noteType = rn.noteType,
                    dotted = rn.dotted,
                    tieStart = rn.tieStart,
                    tieStop = rn.tieStop
                )
            }.sortedWith(compareBy<ScoreNote> { it.startBeat }.thenBy { it.staff }.thenBy { it.midi })

            builtMeasures.add(
                ScoreMeasure(
                    index = mIndex,
                    displayNumber = mIndex + 1,
                    originalMeasureNumber = rm.originalNumber,
                    fifths = rm.fifths,
                    timeSignature = rm.timeSignature,
                    bpm = rm.bpm,
                    startBeat = runningBeat,
                    durationBeats = barBeats,
                    startTimeMs = runningTimeMs.roundToLong(),
                    durationMs = barMs.roundToLong(),
                    notes = measureNotes
                )
            )
            allNotes.addAll(measureNotes)
            runningBeat += barBeats
            runningTimeMs += barMs
        }

        val hasTwoHands = allNotes.any { it.staff == 2 && !it.isRest }
        val firstM = builtMeasures.firstOrNull()

        return ParsedScore(
            songId = songId,
            title = title,
            composer = composer,
            baseBpm = baseBpm,
            hasTwoHands = hasTwoHands,
            initialFifths = firstM?.fifths ?: 0,
            initialTimeSignature = firstM?.timeSignature ?: TimeSignature(4, 4),
            measures = builtMeasures,
            allNotes = allNotes,
            totalBeats = runningBeat,
            totalDurationMs = runningTimeMs.roundToLong()
        )
    }

    /**
     * Unrolls simple and volta (1st/2nd ending) repeat structures into a flat measure list.
     * Guarded against malformed infinite repeat loops (caps at 4x raw measures).
     */
    private fun unrollRepeats(raw: List<RawMeasure>): List<RawMeasure> {
        if (raw.isEmpty()) return emptyList()
        val result = mutableListOf<RawMeasure>()
        val maxMeasures = (raw.size * 4).coerceAtLeast(32)
        var i = 0
        var repeatStartIdx = 0
        var passNumber = 1
        val completedRepeatEnds = mutableSetOf<Int>()

        while (i < raw.size && result.size < maxMeasures) {
            val m = raw[i]
            if (m.repeatStart && passNumber == 1) {
                repeatStartIdx = i
            }
            if (m.endingNumbers.isNotEmpty() && passNumber !in m.endingNumbers) {
                i++
                continue
            }
            result.add(m)
            if (m.repeatEnd && passNumber == 1 && i !in completedRepeatEnds) {
                completedRepeatEnds.add(i)
                passNumber = 2
                i = repeatStartIdx
                continue
            }
            if (passNumber > 1 && m.endingNumbers.contains(2)) {
                passNumber = 1
                repeatStartIdx = i + 1
            } else if (m.repeatEnd && passNumber > 1) {
                passNumber = 1
                repeatStartIdx = i + 1
            }
            i++
        }
        return result
    }

    private fun extractContainerRootFile(containerBytes: ByteArray): String? {
        return try {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = false
                isValidating = false
            }
            val doc = factory.newDocumentBuilder().parse(ByteArrayInputStream(containerBytes))
            val nodes = doc.getElementsByTagName("rootfile")
            if (nodes.length > 0) {
                (nodes.item(0) as? Element)?.getAttribute("full-path")?.takeIf { it.isNotBlank() }
            } else null
        } catch (_: Throwable) {
            null
        }
    }

    private fun selectPianoPart(root: Element, parts: List<Element>): Element? {
        if (parts.isEmpty()) return null
        if (parts.size == 1) return parts.first()

        // 1) Prefer the first part that uses >= 2 staves (Grand Staff)
        for (part in parts) {
            val stavesNodes = part.getElementsByTagName("staves")
            for (i in 0 until stavesNodes.length) {
                val count = stavesNodes.item(i)?.textContent?.trim()?.toIntOrNull() ?: 0
                if (count >= 2) return part
            }
        }

        // 2) Otherwise look up part names in <part-list>
        val scoreParts = root.getElementsByTagName("score-part")
        val pianoKeywords = listOf("piano", "fortepian", "klavier", "keyboard")
        for (i in 0 until scoreParts.length) {
            val spEl = scoreParts.item(i) as? Element ?: continue
            val spId = spEl.getAttribute("id")
            val partName = firstChildText(spEl, "part-name")?.lowercase().orEmpty()
            if (pianoKeywords.any { partName.contains(it) }) {
                parts.firstOrNull { it.getAttribute("id") == spId }?.let { return it }
            }
        }

        // 3) Fallback to first part
        return parts.firstOrNull()
    }

    private fun parseMetronomeQuarterBpm(directionEl: Element): Double? {
        val metroNodes = directionEl.getElementsByTagName("metronome")
        if (metroNodes.length == 0) return null
        val metroEl = metroNodes.item(0) as? Element ?: return null
        val perMinuteRaw = firstChildText(metroEl, "per-minute") ?: return null
        val numberMatch = Regex("""\d+(\.\d+)?""").find(perMinuteRaw) ?: return null
        val perMinute = numberMatch.value.toDoubleOrNull() ?: return null

        val beatUnit = firstChildText(metroEl, "beat-unit")?.lowercase()?.trim()
        val unitQuarters = when (beatUnit) {
            "whole" -> 4.0
            "half" -> 2.0
            "eighth" -> 0.5
            "16th" -> 0.25
            else -> 1.0
        }
        val dottedScale = if (firstChildElement(metroEl, "beat-unit-dot") != null) 1.5 else 1.0
        return perMinute * unitQuarters * dottedScale
    }

    private fun parseNoteType(typeText: String?, durationBeats: Double): NoteDurationType {
        return when (typeText?.lowercase()?.trim()) {
            "breve", "whole" -> NoteDurationType.WHOLE
            "half" -> NoteDurationType.HALF
            "quarter" -> NoteDurationType.QUARTER
            "eighth" -> NoteDurationType.EIGHTH
            "16th" -> NoteDurationType.SIXTEENTH
            "32nd", "64th", "128th" -> NoteDurationType.THIRTY_SECOND
            else -> when {
                durationBeats >= 3.5 -> NoteDurationType.WHOLE
                durationBeats >= 1.75 -> NoteDurationType.HALF
                durationBeats >= 0.85 -> NoteDurationType.QUARTER
                durationBeats >= 0.4 -> NoteDurationType.EIGHTH
                else -> NoteDurationType.SIXTEENTH
            }
        }
    }

    private fun pitchToMidi(step: Char, alter: Int, octave: Int): Int {
        val baseSemi = when (step) {
            'C' -> 0
            'D' -> 2
            'E' -> 4
            'F' -> 5
            'G' -> 7
            'A' -> 9
            'B' -> 11
            else -> 0
        }
        return ((octave + 1) * 12 + baseSemi + alter).coerceIn(0, 127)
    }

    private fun pitchToStaffPos(step: Char, octave: Int): Int {
        val letterIdx = when (step) {
            'C' -> 0
            'D' -> 1
            'E' -> 2
            'F' -> 3
            'G' -> 4
            'A' -> 5
            'B' -> 6
            else -> 0
        }
        return octave * 7 + letterIdx
    }

    private fun findComposer(root: Element): String? {
        val creators = root.getElementsByTagName("creator")
        for (i in 0 until creators.length) {
            val el = creators.item(i) as? Element ?: continue
            if (el.getAttribute("type").equals("composer", ignoreCase = true)) {
                return el.textContent?.trim()?.takeIf { it.isNotBlank() }
            }
        }
        return null
    }

    private fun elementChildren(parent: Element): List<Element> {
        val list = mutableListOf<Element>()
        val nodes = parent.childNodes
        for (i in 0 until nodes.length) {
            val n = nodes.item(i)
            if (n.nodeType == Node.ELEMENT_NODE) list.add(n as Element)
        }
        return list
    }

    private fun childElements(parent: Element, tagName: String): List<Element> =
        elementChildren(parent).filter { it.tagName == tagName }

    private fun firstChildElement(parent: Element, tagName: String): Element? =
        elementChildren(parent).firstOrNull { it.tagName == tagName }

    private fun firstChildText(parent: Element, tagName: String): String? =
        firstChildElement(parent, tagName)?.textContent?.trim()?.takeIf { it.isNotBlank() }

    private fun firstDescendantText(parent: Element, tagName: String): String? {
        val nodes = parent.getElementsByTagName(tagName)
        if (nodes.length == 0) return null
        return nodes.item(0)?.textContent?.trim()?.takeIf { it.isNotBlank() }
    }
}
