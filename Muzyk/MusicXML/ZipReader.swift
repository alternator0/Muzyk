import Compression
import Foundation

/// Minimal zero-dependency ZIP archive reader for MusicXML `.mxl` files.
/// Parses End of Central Directory (EOCD) + Central Directory headers so archives with
/// streaming data descriptors (MuseScore, Finale, Java ZipOutputStream) decode cleanly.
enum ZipReader {
    enum ZipError: LocalizedError {
        case invalidArchive
        case unsupportedCompression(UInt16)
        case decompressionFailed

        var errorDescription: String? {
            switch self {
            case .invalidArchive:
                return "Nieprawidłowe archiwum ZIP/MXL"
            case .unsupportedCompression(let method):
                return "Nieobsługiwana metoda kompresji MXL (\(method))"
            case .decompressionFailed:
                return "Nie udało się rozpakować archiwum MXL"
            }
        }
    }

    static func readEntries(from data: Data) throws -> [String: Data] {
        let bytes = [UInt8](data)
        let count = bytes.count
        guard count >= 22 else { throw ZipError.invalidArchive }

        // Locate EOCD signature (0x06054b50) scanning backwards (up to 64 KB comment).
        let minOffset = max(0, count - 65_557)
        var eocdOffset = -1
        var idx = count - 22
        while idx >= minOffset {
            if readU32LE(bytes, idx) == 0x0605_4B50 {
                eocdOffset = idx
                break
            }
            idx -= 1
        }
        guard eocdOffset >= 0 else { throw ZipError.invalidArchive }

        let totalEntries = Int(readU16LE(bytes, eocdOffset + 10))
        let cdOffset = Int(readU32LE(bytes, eocdOffset + 16))
        guard cdOffset >= 0, cdOffset < count else { throw ZipError.invalidArchive }

        var entries: [String: Data] = [:]
        var pos = cdOffset

        for _ in 0..<totalEntries {
            guard pos + 46 <= count, readU32LE(bytes, pos) == 0x0201_4B50 else {
                break
            }
            let method = readU16LE(bytes, pos + 10)
            let compSize = Int(readU32LE(bytes, pos + 20))
            let uncompSize = Int(readU32LE(bytes, pos + 24))
            let nameLen = Int(readU16LE(bytes, pos + 28))
            let extraLen = Int(readU16LE(bytes, pos + 30))
            let commentLen = Int(readU16LE(bytes, pos + 32))
            let localOffset = Int(readU32LE(bytes, pos + 42))

            guard pos + 46 + nameLen <= count else { throw ZipError.invalidArchive }
            let nameBytes = bytes[(pos + 46)..<(pos + 46 + nameLen)]
            let name = String(bytes: nameBytes, encoding: .utf8) ?? ""
            pos += 46 + nameLen + extraLen + commentLen

            if name.hasSuffix("/") { continue }

            guard localOffset + 30 <= count, readU32LE(bytes, localOffset) == 0x0403_4B50 else {
                throw ZipError.invalidArchive
            }
            let localNameLen = Int(readU16LE(bytes, localOffset + 26))
            let localExtraLen = Int(readU16LE(bytes, localOffset + 28))
            let dataStart = localOffset + 30 + localNameLen + localExtraLen
            guard dataStart >= 0, dataStart + compSize <= count else {
                throw ZipError.invalidArchive
            }

            let compressed = Data(bytes[dataStart..<(dataStart + compSize)])
            switch method {
            case 0:
                entries[name] = compressed
            case 8:
                entries[name] = try inflateRaw(compressed, expectedSize: uncompSize)
            default:
                throw ZipError.unsupportedCompression(method)
            }
        }
        return entries
    }

    private static func inflateRaw(_ compressed: Data, expectedSize: Int) throws -> Data {
        if compressed.isEmpty { return Data() }
        var bufferSize = max(expectedSize, compressed.count * 4, 4096)
        // Guard against wildly malformed size headers while allowing legitimate large scores.
        if bufferSize > 64 * 1024 * 1024 { bufferSize = 64 * 1024 * 1024 }

        for _ in 0..<8 {
            var output = Data(count: bufferSize)
            let decodedCount: Int = output.withUnsafeMutableBytes { dstRaw in
                compressed.withUnsafeBytes { srcRaw in
                    guard let dst = dstRaw.bindMemory(to: UInt8.self).baseAddress,
                          let src = srcRaw.bindMemory(to: UInt8.self).baseAddress else {
                        return 0
                    }
                    return compression_decode_buffer(
                        dst, bufferSize,
                        src, compressed.count,
                        nil,
                        COMPRESSION_ZLIB
                    )
                }
            }
            if decodedCount > 0 && decodedCount < bufferSize {
                output.count = decodedCount
                return output
            }
            if decodedCount == bufferSize && expectedSize > 0 && decodedCount == expectedSize {
                return output
            }
            bufferSize *= 2
            if bufferSize > 64 * 1024 * 1024 { break }
        }
        throw ZipError.decompressionFailed
    }

    private static func readU16LE(_ bytes: [UInt8], _ offset: Int) -> UInt16 {
        UInt16(bytes[offset]) | (UInt16(bytes[offset + 1]) << 8)
    }

    private static func readU32LE(_ bytes: [UInt8], _ offset: Int) -> UInt32 {
        UInt32(bytes[offset]) |
            (UInt32(bytes[offset + 1]) << 8) |
            (UInt32(bytes[offset + 2]) << 16) |
            (UInt32(bytes[offset + 3]) << 24)
    }
}

/// Minimal ZIP writer used by XCTest to verify DEFLATE `.mxl` archives with realistic structure.
enum ZipWriter {
    static func createArchive(entries: [(name: String, data: Data)], compress: Bool = true) -> Data {
        var out = Data()
        var centralDir = Data()

        for entry in entries {
            let nameData = Data(entry.name.utf8)
            let crc = crc32(entry.data)
            let payload: Data
            let method: UInt16
            if compress && !entry.data.isEmpty, let deflated = deflateRaw(entry.data) {
                payload = deflated
                method = 8
            } else {
                payload = entry.data
                method = 0
            }

            let localHeaderOffset = UInt32(out.count)
            // Local file header
            appendU32LE(&out, 0x0403_4B50)
            appendU16LE(&out, 20)
            appendU16LE(&out, 0)
            appendU16LE(&out, method)
            appendU16LE(&out, 0)
            appendU16LE(&out, 0)
            appendU32LE(&out, crc)
            appendU32LE(&out, UInt32(payload.count))
            appendU32LE(&out, UInt32(entry.data.count))
            appendU16LE(&out, UInt16(nameData.count))
            appendU16LE(&out, 0)
            out.append(nameData)
            out.append(payload)

            // Central directory header
            appendU32LE(&centralDir, 0x0201_4B50)
            appendU16LE(&centralDir, 20)
            appendU16LE(&centralDir, 20)
            appendU16LE(&centralDir, 0)
            appendU16LE(&centralDir, method)
            appendU16LE(&centralDir, 0)
            appendU16LE(&centralDir, 0)
            appendU32LE(&centralDir, crc)
            appendU32LE(&centralDir, UInt32(payload.count))
            appendU32LE(&centralDir, UInt32(entry.data.count))
            appendU16LE(&centralDir, UInt16(nameData.count))
            appendU16LE(&centralDir, 0)
            appendU16LE(&centralDir, 0)
            appendU16LE(&centralDir, 0)
            appendU16LE(&centralDir, 0)
            appendU32LE(&centralDir, 0)
            appendU32LE(&centralDir, localHeaderOffset)
            centralDir.append(nameData)
        }

        let cdOffset = UInt32(out.count)
        out.append(centralDir)

        // End of central directory
        appendU32LE(&out, 0x0605_4B50)
        appendU16LE(&out, 0)
        appendU16LE(&out, 0)
        appendU16LE(&out, UInt16(entries.count))
        appendU16LE(&out, UInt16(entries.count))
        appendU32LE(&out, UInt32(centralDir.count))
        appendU32LE(&out, cdOffset)
        appendU16LE(&out, 0)
        return out
    }

    private static func deflateRaw(_ input: Data) -> Data? {
        let cap = max(input.count + 1024, 4096)
        var out = Data(count: cap)
        let written = out.withUnsafeMutableBytes { dstRaw in
            input.withUnsafeBytes { srcRaw in
                guard let dst = dstRaw.bindMemory(to: UInt8.self).baseAddress,
                      let src = srcRaw.bindMemory(to: UInt8.self).baseAddress else {
                    return 0
                }
                return compression_encode_buffer(dst, cap, src, input.count, nil, COMPRESSION_ZLIB)
            }
        }
        guard written > 0 else { return nil }
        out.count = written
        return out
    }

    private static func crc32(_ data: Data) -> UInt32 {
        var crc: UInt32 = 0xFFFF_FFFF
        for b in data {
            crc ^= UInt32(b)
            for _ in 0..<8 {
                if (crc & 1) != 0 {
                    crc = (crc >> 1) ^ 0xEDB8_8320
                } else {
                    crc >>= 1
                }
            }
        }
        return ~crc
    }

    private static func appendU16LE(_ data: inout Data, _ value: UInt16) {
        data.append(UInt8(value & 0xFF))
        data.append(UInt8((value >> 8) & 0xFF))
    }

    private static func appendU32LE(_ data: inout Data, _ value: UInt32) {
        data.append(UInt8(value & 0xFF))
        data.append(UInt8((value >> 8) & 0xFF))
        data.append(UInt8((value >> 16) & 0xFF))
        data.append(UInt8((value >> 24) & 0xFF))
    }
}
