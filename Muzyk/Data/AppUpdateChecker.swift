import Foundation

struct GitHubReleaseInfo: Equatable {
    let tagName: String
    let releaseName: String
    let releaseNotes: String
    let ipaName: String?
    let ipaDownloadUrl: String?
    let ipaSizeBytes: Int64
    let htmlUrl: String
}

enum AppUpdatePhase: Equatable {
    case idle
    case checking
    case updateAvailable
    case upToDate
    case error
}

struct AppUpdateUiState: Equatable {
    var phase: AppUpdatePhase = .idle
    var statusMessage: String? = nil
    var latestTag: String? = nil
    var releasePageUrl: String? = nil
    var ipaDownloadUrl: String? = nil
}

/// Strictly manual GitHub Releases checker for unsigned `.ipa` builds (zero background checks, zero notifications).
enum AppUpdateChecker {
    static let defaultGitHubRepo = "alternator0/Muzyk"

    static var currentVersionName: String {
        (Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String) ?? "1.0"
    }

    static var currentBuildNumber: String {
        (Bundle.main.infoDictionary?["CFBundleVersion"] as? String) ?? "1"
    }

    static func checkLatestRelease(repoInput: String) async -> Result<GitHubReleaseInfo, Error> {
        guard let (owner, repo) = parseOwnerRepo(repoInput) else {
            return .failure(NSError(
                domain: "MuzykUpdate", code: 400,
                userInfo: [NSLocalizedDescriptionKey: "Wpisz repozytorium w formacie uzytkownik/Muzyk lub pełny link GitHub."]
            ))
        }
        guard let url = URL(string: "https://api.github.com/repos/\(owner)/\(repo)/releases?per_page=20") else {
            return .failure(NSError(
                domain: "MuzykUpdate", code: 400,
                userInfo: [NSLocalizedDescriptionKey: "Nieprawidłowy adres repozytorium GitHub."]
            ))
        }

        var req = URLRequest(url: url, timeoutInterval: 12)
        req.httpMethod = "GET"
        req.setValue("application/vnd.github+json", forHTTPHeaderField: "Accept")
        req.setValue("Muzyk-iOS", forHTTPHeaderField: "User-Agent")

        do {
            let (data, resp) = try await URLSession.shared.data(for: req)
            let code = (resp as? HTTPURLResponse)?.statusCode ?? 0
            switch code {
            case 200...299:
                guard let text = String(data: data, encoding: .utf8),
                      let info = parseReleasesListJson(text) else {
                    return .failure(NSError(
                        domain: "MuzykUpdate", code: 404,
                        userInfo: [NSLocalizedDescriptionKey: "Brak wydania iOS (.ipa) w repozytorium \(owner)/\(repo)."]
                    ))
                }
                return .success(info)
            case 404:
                return .failure(NSError(
                    domain: "MuzykUpdate", code: 404,
                    userInfo: [NSLocalizedDescriptionKey: "Brak opublikowanego wydania w repozytorium \(owner)/\(repo)."]
                ))
            case 403:
                return .failure(NSError(
                    domain: "MuzykUpdate", code: 403,
                    userInfo: [NSLocalizedDescriptionKey: "Przekroczono limit zapytań GitHub API. Spróbuj później."]
                ))
            default:
                return .failure(NSError(
                    domain: "MuzykUpdate", code: code,
                    userInfo: [NSLocalizedDescriptionKey: "Błąd odpowiedzi GitHub (HTTP \(code))."]
                ))
            }
        } catch {
            return .failure(NSError(
                domain: "MuzykUpdate", code: -1,
                userInfo: [NSLocalizedDescriptionKey: "Nie udało się sprawdzić aktualizacji: \(error.localizedDescription)"]
            ))
        }
    }

    static func parseOwnerRepo(_ input: String) -> (String, String)? {
        var trimmed = input.trimmingCharacters(in: .whitespacesAndNewlines)
        while trimmed.hasSuffix("/") { trimmed.removeLast() }
        guard !trimmed.isEmpty else { return nil }

        let prefixes = [
            "https://github.com/",
            "http://github.com/",
            "https://raw.githubusercontent.com/",
            "http://raw.githubusercontent.com/",
            "github.com/"
        ]
        var candidate = trimmed
        let lower = trimmed.lowercased()
        if let match = prefixes.first(where: { lower.hasPrefix($0) }) {
            candidate = String(trimmed.dropFirst(match.count))
        } else if trimmed.contains("://") {
            return nil
        }

        let segments = candidate.split(separator: "/").map(String.init).filter { !$0.isEmpty }
        guard segments.count >= 2 else { return nil }
        let owner = segments[0].trimmingCharacters(in: .whitespaces)
        var repo = segments[1].trimmingCharacters(in: .whitespaces)
        if repo.hasSuffix(".git") { repo.removeLast(4) }
        guard !owner.isEmpty, !repo.isEmpty, isValidSlug(owner), isValidSlug(repo) else { return nil }
        return (owner, repo)
    }

    private static func isValidSlug(_ s: String) -> Bool {
        s.range(of: #"^[A-Za-z0-9._-]+$"#, options: .regularExpression) != nil
    }

    /// Parses GitHub `/releases` array and picks the newest release that carries an `.ipa` asset (or starts with `ios-`).
    static func parseReleasesListJson(_ jsonText: String) -> GitHubReleaseInfo? {
        guard let data = jsonText.data(using: .utf8),
              let arr = (try? JSONSerialization.jsonObject(with: data)) as? [[String: Any]] else {
            return nil
        }
        let parsed = arr.compactMap { parseSingleReleaseObj($0) }
        return parsed.first(where: { $0.ipaDownloadUrl != nil })
            ?? parsed.first(where: { $0.tagName.lowercased().hasPrefix("ios-") })
    }

    static func parseSingleReleaseObj(_ root: [String: Any]) -> GitHubReleaseInfo? {
        let tagName = ((root["tag_name"] as? String) ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        guard !tagName.isEmpty else { return nil }
        let rawName = ((root["name"] as? String) ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let releaseName = rawName.isEmpty ? tagName : rawName
        let body = ((root["body"] as? String) ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let htmlUrl = ((root["html_url"] as? String) ?? "").trimmingCharacters(in: .whitespacesAndNewlines)

        let assets = (root["assets"] as? [[String: Any]]) ?? []
        let chosenIpa = assets.first { asset in
            let name = ((asset["name"] as? String) ?? "").lowercased()
            let dl = ((asset["browser_download_url"] as? String) ?? "")
            return name.hasSuffix(".ipa") && !dl.isEmpty
        }

        return GitHubReleaseInfo(
            tagName: tagName,
            releaseName: releaseName,
            releaseNotes: body,
            ipaName: (chosenIpa?["name"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines),
            ipaDownloadUrl: (chosenIpa?["browser_download_url"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines),
            ipaSizeBytes: (chosenIpa?["size"] as? NSNumber)?.int64Value ?? 0,
            htmlUrl: htmlUrl
        )
    }

    static func isRemoteNewer(remoteTag: String, currentVersion: String) -> Bool {
        let rParts = parseVersionParts(remoteTag)
        let lParts = parseVersionParts(currentVersion)
        guard !rParts.isEmpty else { return false }
        let maxLen = max(rParts.count, lParts.count)
        for i in 0..<maxLen {
            let r = i < rParts.count ? rParts[i] : 0
            let l = i < lParts.count ? lParts[i] : 0
            if r > l { return true }
            if r < l { return false }
        }
        return false
    }

    private static func parseVersionParts(_ raw: String) -> [Int] {
        var s = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        let lower = s.lowercased()
        if lower.hasPrefix("ios-v") {
            s = String(s.dropFirst(5))
        } else if lower.hasPrefix("ios-") {
            s = String(s.dropFirst(4))
        } else if lower.hasPrefix("v") {
            s = String(s.dropFirst(1))
        }
        if let dash = s.firstIndex(of: "-") { s = String(s[..<dash]) }
        if let plus = s.firstIndex(of: "+") { s = String(s[..<plus]) }
        return s.split(separator: ".").compactMap { Int($0.trimmingCharacters(in: .whitespaces)).flatMap { $0 >= 0 ? $0 : nil } }
    }

    static func formatSizeMb(_ bytes: Int64) -> String {
        guard bytes > 0 else { return "" }
        return String(format: "%.1f MB", Double(bytes) / (1024.0 * 1024.0))
    }
}
