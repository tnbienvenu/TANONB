import Foundation

/// Mesures de débit. Aucune écriture sur le disque brut.
enum Benchmark {
    static let chunk = 4 * 1024 * 1024
    static let maxMegabytes = 1024

    struct Failure: LocalizedError {
        let errorDescription: String?
        init(_ message: String) { errorDescription = message }
    }

    /// Lecture seule de fichiers système publics (cache dyld) : aucun fichier personnel.
    static func readTest(limitMB: Int = 512) throws -> String {
        let folders = ["/System/Volumes/Preboot/Cryptexes/OS/System/Library/dyld",
                       "/System/Library/dyld"]
        let files = folders.flatMap { folder in
            ((try? FileManager.default.contentsOfDirectory(atPath: folder)) ?? [])
                .filter { $0.hasPrefix("dyld_shared_cache") }
                .map { folder + "/" + $0 }
        }
        guard !files.isEmpty else { throw Failure("Aucun fichier système de test trouvé.") }
        let buffer = UnsafeMutableRawPointer.allocate(byteCount: chunk, alignment: 16_384)
        defer { buffer.deallocate() }
        var total = 0
        let start = Date()
        for path in files where total < limitMB * 1_048_576 {
            let fd = open(path, O_RDONLY)
            guard fd >= 0 else { continue }
            defer { close(fd) }
            _ = fcntl(fd, F_NOCACHE, 1)
            while total < limitMB * 1_048_576 {
                let n = read(fd, buffer, chunk)
                if n < 0 { throw Failure("Erreur de lecture (\(String(cString: strerror(errno)))).") }
                if n == 0 { break }
                total += n
            }
        }
        guard total > 0 else { throw Failure("Lecture impossible.") }
        let seconds = max(Date().timeIntervalSince(start), 0.001)
        return "Lecture : \(total / 1_048_576) Mo sans erreur, environ \(Int(Double(total) / 1e6 / seconds)) Mo/s (indicatif)."
    }

    /// Écrit puis relit un fichier temporaire dans le dossier choisi, et le supprime dans tous les cas.
    static func writeReadTest(in folder: URL, megabytes: Int) throws -> String {
        let size = min(max(megabytes, 16), maxMegabytes) * 1_048_576
        let free = try folder.resourceValues(forKeys: [.volumeAvailableCapacityKey]).volumeAvailableCapacity ?? 0
        guard free > size * 2 else { throw Failure("Espace libre insuffisant dans ce dossier.") }
        let url = folder.appendingPathComponent("opti-mac-check-\(UUID().uuidString).tmp")
        let fd = open(url.path, O_CREAT | O_EXCL | O_RDWR, 0o600)
        guard fd >= 0 else { throw Failure("Écriture refusée dans ce dossier.") }
        defer {
            close(fd)
            unlink(url.path)
        }
        _ = fcntl(fd, F_NOCACHE, 1)
        let buffer = UnsafeMutableRawPointer.allocate(byteCount: chunk, alignment: 16_384)
        defer { buffer.deallocate() }
        arc4random_buf(buffer, chunk)

        var written = 0
        let writeStart = Date()
        while written < size {
            let n = write(fd, buffer, min(chunk, size - written))
            if n <= 0 { throw Failure("Erreur d'écriture (\(String(cString: strerror(errno)))).") }
            written += n
        }
        _ = fcntl(fd, F_FULLFSYNC)
        let writeSeconds = max(Date().timeIntervalSince(writeStart), 0.001)

        lseek(fd, 0, SEEK_SET)
        var readBytes = 0
        let readStart = Date()
        while readBytes < size {
            let n = read(fd, buffer, chunk)
            if n <= 0 { throw Failure("Erreur de relecture.") }
            readBytes += n
        }
        let readSeconds = max(Date().timeIntervalSince(readStart), 0.001)
        return "Fichier de \(size / 1_048_576) Mo : écriture \(Int(Double(written) / 1e6 / writeSeconds)) Mo/s, "
            + "lecture \(Int(Double(readBytes) / 1e6 / readSeconds)) Mo/s. Fichier temporaire supprimé."
    }
}
