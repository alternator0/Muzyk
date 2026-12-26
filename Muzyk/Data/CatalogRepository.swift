import Foundation

struct CatalogSyncResult {
    let success: Bool
    let messagePl: String
    let downloadedSongs: Int
    let catalog: CatalogData?

    init(success: Bool, messagePl: String, downloadedSongs: Int = 0, catalog: CatalogData? = nil) {
        self.success = success
        self.messagePl = messagePl
        self.downloadedSongs = downloadedSongs
        self.catalog = catalog
    }
}

/// Loads `catalog.json` and `.musicxml`/`.mxl` songs with offline Bundle fallback,
/// remote GitHub RAW sync, and isolated `custom_songs/` storage for user imports.
final class CatalogRepository {
    static let defaultRemoteBaseUrl = "https://raw.githubusercontent.com/alternator0/Muzyk/main"

    private let baseDir: URL
    private let localCatalogDir: URL
    private let customDir: URL
    private let customFilesDir: URL
    private let customIndexFile: URL
    private let cacheLock = NSLock()
    private var scoreCache: [String: ParsedScore] = [:]

    init(storageDir: URL? = nil) {
        if let custom = storageDir {
            self.baseDir = custom
        } else {
            let appSupport = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
                ?? URL(fileURLWithPath: NSTemporaryDirectory())
            self.baseDir = appSupport.appendingPathComponent("Muzyk", isDirectory: true)
        }
        self.localCatalogDir = baseDir.appendingPathComponent("catalog", isDirectory: true)
        self.customDir = baseDir.appendingPathComponent("custom_songs", isDirectory: true)
        self.customFilesDir = customDir.appendingPathComponent("files", isDirectory: true)
        self.customIndexFile = customDir.appendingPathComponent("custom_catalog.json")
    }

    func loadCatalog() -> CatalogData {
        let bundledUrl = Bundle.main.url(forResource: "catalog", withExtension: "json")
            ?? Bundle(for: CatalogRepository.self).url(forResource: "catalog", withExtension: "json")
        let bundledData = bundledUrl.flatMap { try? Data(contentsOf: $0) }
        let bundled = bundledData
            .flatMap { String(data: $0, encoding: .utf8) }
            .map { Self.parseCatalogJson($0) } ?? CatalogData()

        let syncedFile = localCatalogDir.appendingPathComponent("catalog.json")
        let synced = (try? Data(contentsOf: syncedFile))
            .flatMap { String(data: $0, encoding: .utf8) }
            .map { Self.parseCatalogJson($0) }

        if let s = synced, s.catalogVersion >= bundled.catalogVersion, !s.levels.isEmpty {
            return s
        }
        return bundled
    }

    func loadSongScore(_ song: SongEntry) throws -> ParsedScore {
        cacheLock.lock()
        if let cached = scoreCache[song.id] {
            cacheLock.unlock()
            return cached
        }
        cacheLock.unlock()

        let data: Data
        if song.isCustom {
            let rel = song.file.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
            data = try Data(contentsOf: baseDir.appendingPathComponent(rel))
        } else {
            data = try readSongData(relativeFile: song.file)
        }

        let parsed = try MusicXmlParser.parseData(
            data,
            fileName: song.file,
            songId: song.id,
            fallbackTitle: song.title,
            fallbackBpm: song.defaultBpm
        )
        cacheLock.lock()
        scoreCache[song.id] = parsed
        cacheLock.unlock()
        return parsed
    }

    func loadCustomSongs() -> [SongEntry] {
        guard let text = try? String(contentsOf: customIndexFile, encoding: .utf8) else { return [] }
        let parsed = Self.parseCustomCatalogJson(text)
        let fm = FileManager.default
        return parsed.filter { entry in
            let rel = entry.file.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
            let url = baseDir.appendingPathComponent(rel)
            if let attrs = try? fm.attributesOfItem(atPath: url.path),
               let size = attrs[.size] as? Int64 {
                return size > 0
            }
            return false
        }
    }

    func importCustomSong(data: Data, displayName: String) -> Result<SongEntry, Error> {
        do {
            guard !data.isEmpty else {
                throw NSError(domain: "Muzyk", code: 1, userInfo: [NSLocalizedDescriptionKey: "Wybrany plik jest pusty"])
            }
            let cleanName = (displayName as NSString).lastPathComponent
            let finalName = cleanName.isEmpty ? "utwor.musicxml" : cleanName
            let fallbackTitle = (finalName as NSString).deletingPathExtension
            let ts = Int64(Date().timeIntervalSince1970 * 1000.0)
            let rnd = Int.random(in: 1000...9999)
            let songId = "\(ProgressionRules.customSongIdPrefix)\(ts)_\(rnd)"

            let parsed = try MusicXmlParser.parseData(
                data,
                fileName: finalName,
                songId: songId,
                fallbackTitle: fallbackTitle.isEmpty ? "Własny utwór" : fallbackTitle
            )
            guard !parsed.measures.isEmpty && !parsed.playableNotes.isEmpty else {
                throw NSError(domain: "Muzyk", code: 2, userInfo: [NSLocalizedDescriptionKey: "Plik nie zawiera nut do zagrania"])
            }

            let bytes = [UInt8](data.prefix(4))
            let isZipMagic = bytes.count >= 4 && bytes[0] == 0x50 && bytes[1] == 0x4B
            let ext = (finalName.lowercased().hasSuffix(".mxl") || isZipMagic) ? ".mxl" : ".musicxml"
            let relPath = "custom_songs/files/\(songId)\(ext)"

            try FileManager.default.createDirectory(at: customFilesDir, withIntermediateDirectories: true)
            let targetUrl = customFilesDir.appendingPathComponent("\(songId)\(ext)")
            try data.write(to: targetUrl, options: .atomic)

            cacheLock.lock()
            scoreCache[songId] = parsed
            cacheLock.unlock()

            let entry = SongEntry(
                id: songId,
                title: parsed.title,
                composer: parsed.composer,
                file: relPath,
                defaultBpm: parsed.baseBpm,
                durationSec: parsed.durationSec,
                levelNumber: nil,
                isExtra: false,
                isCustom: true
            )
            let updated = [entry] + loadCustomSongs()
            try saveCustomIndex(updated)
            return .success(entry)
        } catch {
            return .failure(error)
        }
    }

    @discardableResult
    func deleteCustomSong(songId: String) -> Bool {
        let current = loadCustomSongs()
        guard let target = current.first(where: { $0.id == songId }) else { return false }
        let rel = target.file.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        try? FileManager.default.removeItem(at: baseDir.appendingPathComponent(rel))
        cacheLock.lock()
        scoreCache.removeValue(forKey: songId)
        cacheLock.unlock()
        let remaining = current.filter { $0.id != songId }
        try? saveCustomIndex(remaining)
        return true
    }

    private func saveCustomIndex(_ songs: [SongEntry]) throws {
        try FileManager.default.createDirectory(at: customDir, withIntermediateDirectories: true)
        let json = Self.serializeCustomCatalogJson(songs)
        try Data(json.utf8).write(to: customIndexFile, options: .atomic)
    }

    func clearScoreCache() {
        cacheLock.lock()
        scoreCache.removeAll()
        cacheLock.unlock()
    }

    private func readSongData(relativeFile: String) throws -> Data {
        let cleanRel = relativeFile.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        let localFile = localCatalogDir.appendingPathComponent(cleanRel)
        if let localData = try? Data(contentsOf: localFile), !localData.isEmpty {
            return localData
        }
        if let bundleUrl = Self.bundledUrl(forRelativePath: cleanRel) {
            return try Data(contentsOf: bundleUrl)
        }
        throw NSError(domain: "Muzyk", code: 404, userInfo: [NSLocalizedDescriptionKey: "Nie znaleziono pliku nut: \(cleanRel)"])
    }

    static func bundledUrl(forRelativePath relativePath: String) -> URL? {
        let ns = relativePath as NSString
        let fileName = ns.lastPathComponent
        let ext = (fileName as NSString).pathExtension
        let base = (fileName as NSString).deletingPathExtension
        let dir = ns.deletingLastPathComponent
        let bundles = [Bundle.main, Bundle(for: CatalogRepository.self)]
        for bundle in bundles {
            if !dir.isEmpty && dir != "." {
                if let url = bundle.url(forResource: base, withExtension: ext, subdirectory: dir) {
                    return url
                }
            }
            if let url = bundle.url(forResource: base, withExtension: ext) {
                return url
            }
        }
        return nil
    }

    func syncFromRemote(baseUrl: String) async -> CatalogSyncResult {
        var normalized = baseUrl.trimmingCharacters(in: .whitespacesAndNewlines)
        while normalized.hasSuffix("/") { normalized.removeLast() }
        guard !normalized.isEmpty, normalized.hasPrefix("http"),
              let catalogUrl = URL(string: "\(normalized)/catalog.json") else {
            return CatalogSyncResult(success: false, messagePl: "Podaj poprawny adres HTTPS repozytorium z catalog.json")
        }

        do {
            let catalogData = try await downloadData(from: catalogUrl, timeout: 12)
            guard let catalogText = String(data: catalogData, encoding: .utf8) else {
                return CatalogSyncResult(success: false, messagePl: "Nie udało się odczytać catalog.json (błędne kodowanie)")
            }
            let remoteCatalog = Self.parseCatalogJson(catalogText)
            if remoteCatalog.levels.isEmpty && remoteCatalog.extras.isEmpty {
                return CatalogSyncResult(success: false, messagePl: "Zdalny catalog.json jest pusty lub niepoprawny")
            }

            try FileManager.default.createDirectory(at: localCatalogDir, withIntermediateDirectories: true)
            var downloadedCount = 0

            for song in remoteCatalog.allSongs {
                let cleanRel = song.file.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
                let targetFile = localCatalogDir.appendingPathComponent(cleanRel)
                let existsLocal = FileManager.default.fileExists(atPath: targetFile.path)
                let existsInBundle = Self.bundledUrl(forRelativePath: cleanRel) != nil

                if !existsLocal && !existsInBundle, let songUrl = URL(string: "\(normalized)/\(cleanRel)") {
                    let songData = try await downloadData(from: songUrl, timeout: 15)
                    try FileManager.default.createDirectory(
                        at: targetFile.deletingLastPathComponent(),
                        withIntermediateDirectories: true
                    )
                    try songData.write(to: targetFile, options: .atomic)
                    downloadedCount += 1
                }
            }

            let catTarget = localCatalogDir.appendingPathComponent("catalog.json")
            try catalogData.write(to: catTarget, options: .atomic)
            clearScoreCache()

            let msg = downloadedCount > 0
                ? "Zaktualizowano katalog! Pobrano \(downloadedCount) nowych utworów."
                : "Katalog jest aktualny (wersja \(remoteCatalog.catalogVersion))."
            return CatalogSyncResult(success: true, messagePl: msg, downloadedSongs: downloadedCount, catalog: remoteCatalog)
        } catch {
            return CatalogSyncResult(success: false, messagePl: "Nie udało się połączyć: \(error.localizedDescription)")
        }
    }

    private func downloadData(from url: URL, timeout: TimeInterval) async throws -> Data {
        var req = URLRequest(url: url, timeoutInterval: timeout)
        req.httpMethod = "GET"
        let (data, resp) = try await URLSession.shared.data(for: req)
        if let http = resp as? HTTPURLResponse, !(200...299).contains(http.statusCode) {
            throw NSError(domain: "Muzyk", code: http.statusCode, userInfo: [NSLocalizedDescriptionKey: "HTTP \(http.statusCode)"])
        }
        return data
    }

    // MARK: - Pure JSON Parsing & Serialization

    static func parseCatalogJson(_ jsonText: String) -> CatalogData {
        guard let data = jsonText.data(using: .utf8),
              let root = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] else {
            return CatalogData()
        }
        let version = (root["catalogVersion"] as? NSNumber)?.intValue ?? 1

        var levels: [LevelDef] = []
        if let rawLevels = root["levels"] as? [[String: Any]] {
            for obj in rawLevels {
                guard let lvlNum = (obj["level"] as? NSNumber)?.intValue else { continue }
                let rawTitle = (obj["title"] as? String) ?? ""
                let title = rawTitle.isEmpty ? "Poziom \(lvlNum)" : rawTitle
                let rawSongs = (obj["songs"] as? [[String: Any]]) ?? []
                let songs = rawSongs.compactMap { parseSongObj($0, levelNumber: lvlNum, isExtra: false) }
                levels.append(LevelDef(level: lvlNum, title: title, songs: songs))
            }
            levels.sort { $0.level < $1.level }
        }

        let rawExtras = (root["extras"] as? [[String: Any]]) ?? []
        let extras = rawExtras.compactMap { parseSongObj($0, levelNumber: nil, isExtra: true) }

        return CatalogData(catalogVersion: version, levels: levels, extras: extras)
    }

    private static func parseSongObj(
        _ obj: [String: Any],
        levelNumber: Int?,
        isExtra: Bool,
        isCustom: Bool = false
    ) -> SongEntry? {
        guard let id = obj["id"] as? String, !id.isEmpty,
              let file = obj["file"] as? String, !file.isEmpty else {
            return nil
        }
        let rawTitle = (obj["title"] as? String) ?? ""
        let title = rawTitle.isEmpty ? id : rawTitle
        let composer = (obj["composer"] as? String) ?? ""
        let rawBpm = (obj["defaultBpm"] as? NSNumber)?.intValue ?? 96
        let bpm = max(24, min(280, rawBpm))
        let dur = max(0, (obj["durationSec"] as? NSNumber)?.intValue ?? 0)
        return SongEntry(
            id: id,
            title: title,
            composer: composer,
            file: file,
            defaultBpm: bpm,
            durationSec: dur,
            levelNumber: levelNumber,
            isExtra: isExtra,
            isCustom: isCustom
        )
    }

    static func parseCustomCatalogJson(_ jsonText: String) -> [SongEntry] {
        guard let data = jsonText.data(using: .utf8),
              let root = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any],
              let rawSongs = root["songs"] as? [[String: Any]] else {
            return []
        }
        return rawSongs.compactMap { parseSongObj($0, levelNumber: nil, isExtra: false, isCustom: true) }
    }

    static func serializeCustomCatalogJson(_ songs: [SongEntry]) -> String {
        let dicts: [[String: Any]] = songs.map { s in
            [
                "id": s.id,
                "title": s.title,
                "composer": s.composer,
                "file": s.file,
                "defaultBpm": s.defaultBpm,
                "durationSec": s.durationSec
            ]
        }
        let root: [String: Any] = ["songs": dicts]
        guard let data = try? JSONSerialization.data(withJSONObject: root, options: [.prettyPrinted, .sortedKeys]),
              let str = String(data: data, encoding: .utf8) else {
            return "{\n  \"songs\": []\n}\n"
        }
        return str
    }
}
