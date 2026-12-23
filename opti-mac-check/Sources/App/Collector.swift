import Foundation
import IOKit

/// Exécution en lecture seule des utilitaires natifs, sans élévation de privilèges.
enum Command {
    struct Output {
        let data: Data
        let status: Int32
        var text: String { String(decoding: data, as: UTF8.self) }
    }

    static func run(_ path: String, _ arguments: [String], timeout: TimeInterval = 30) -> Output? {
        let process = Process()
        process.executableURL = URL(fileURLWithPath: path)
        process.arguments = arguments
        var environment = ProcessInfo.processInfo.environment
        environment["LANG"] = "C"
        environment["LC_ALL"] = "C"
        process.environment = environment
        let pipe = Pipe()
        process.standardOutput = pipe
        process.standardError = pipe
        do { try process.run() } catch { return nil }
        let killer = DispatchWorkItem { if process.isRunning { process.terminate() } }
        DispatchQueue.global().asyncAfter(deadline: .now() + timeout, execute: killer)
        let data = pipe.fileHandleForReading.readDataToEndOfFile()
        process.waitUntilExit()
        killer.cancel()
        return Output(data: data, status: process.terminationStatus)
    }

    static func profiler(_ type: String) -> Data? {
        guard let out = run("/usr/sbin/system_profiler", [type, "-json", "-detailLevel", "mini"]),
              out.status == 0 else { return nil }
        return out.data
    }

    /// SPPowerDataType et SPHardwareDataType ont besoin du niveau de détail complet.
    static func profilerFull(_ type: String) -> Data? {
        guard let out = run("/usr/sbin/system_profiler", [type, "-json"]), out.status == 0 else { return nil }
        return out.data
    }
}

enum Registry {
    static func batteryProperties() -> [String: Any]? {
        let service = IOServiceGetMatchingService(kIOMainPortDefault, IOServiceMatching("AppleSmartBattery"))
        guard service != 0 else { return nil }
        defer { IOObjectRelease(service) }
        var properties: Unmanaged<CFMutableDictionary>?
        guard IORegistryEntryCreateCFProperties(service, &properties, kCFAllocatorDefault, 0) == KERN_SUCCESS
        else { return nil }
        return properties?.takeRetainedValue() as? [String: Any]
    }

    /// Noms des périphériques USB actuellement connectés.
    static func usbDevices() -> [String] {
        var iterator: io_iterator_t = 0
        guard IOServiceGetMatchingServices(kIOMainPortDefault, IOServiceMatching("IOUSBHostDevice"), &iterator)
                == KERN_SUCCESS else { return [] }
        defer { IOObjectRelease(iterator) }
        var names: [String] = []
        while case let service = IOIteratorNext(iterator), service != 0 {
            let name = IORegistryEntryCreateCFProperty(service, "USB Product Name" as CFString,
                                                       kCFAllocatorDefault, 0)?.takeRetainedValue() as? String
            names.append(name ?? "Périphérique USB")
            IOObjectRelease(service)
        }
        return names.sorted()
    }
}

enum Collector {
    static func architecture() -> String {
        var info = utsname()
        uname(&info)
        return withUnsafeBytes(of: &info.machine) { raw in
            String(decoding: raw.prefix { $0 != 0 }, as: UTF8.self)
        }
    }

    /// Relevé complet. Appel bloquant : à lancer hors du fil principal.
    static func collect() -> Snapshot {
        var s = Snapshot()
        s.architecture = architecture()
        let v = ProcessInfo.processInfo.operatingSystemVersion
        s.osVersion = "macOS \(v.majorVersion).\(v.minorVersion).\(v.patchVersion)"

        func missing(_ what: String) { s.errors.append("Lecture impossible : \(what).") }

        s.hardware = Command.profilerFull("SPHardwareDataType").flatMap(Parsers.hardware)
        if s.hardware == nil { missing("configuration matérielle") }
        s.gpu = Command.profiler("SPDisplaysDataType").flatMap(Parsers.gpuCores)

        var battery = Command.profilerFull("SPPowerDataType").flatMap(Parsers.power)
        if let props = Registry.batteryProperties() {
            var info = battery ?? BatteryInfo()
            Parsers.mergeRegistry(props, into: &info)
            battery = info
        }
        s.battery = battery
        if battery?.hasBattery != true { s.errors.append("Aucune information de batterie publiée.") }

        // SSD interne : NVMe (Apple Silicon), à défaut diskutil.
        s.disks = Command.profilerFull("SPNVMeDataType").flatMap(Parsers.nvmeDisks) ?? []
        if let out = Command.run("/usr/sbin/diskutil", ["info", "-plist", "disk0"]),
           let disk = Parsers.diskutilInfo(out.data) {
            if s.disks.isEmpty {
                s.disks = [disk]
            } else {
                if s.disks[0].smartStatus == nil { s.disks[0].smartStatus = disk.smartStatus }
                if s.disks[0].sizeBytes == nil { s.disks[0].sizeBytes = disk.sizeBytes }
            }
        }
        if s.disks.isEmpty { missing("disque interne") }
        if let out = Command.run("/usr/sbin/diskutil", ["info", "-plist", "/"]) {
            s.filesystem = Parsers.filesystem(out.data)
        }
        let keys: Set<URLResourceKey> = [.volumeTotalCapacityKey, .volumeAvailableCapacityForImportantUsageKey]
        if let values = try? URL(fileURLWithPath: "/System/Volumes/Data").resourceValues(forKeys: keys) {
            s.volumeTotalBytes = values.volumeTotalCapacity.map(Int64.init)
            s.volumeFreeBytes = values.volumeAvailableCapacityForImportantUsage
        }

        if let out = Command.run("/usr/bin/profiles", ["status", "-type", "enrollment"]), out.status == 0 {
            s.enrollment = Parsers.enrollment(out.text)
        } else {
            missing("état d'inscription MDM")
        }
        s.profiles = Command.profiler("SPConfigurationProfileDataType").flatMap(Parsers.profiles)
        s.fileVaultOn = Command.run("/usr/bin/fdesetup", ["status"]).flatMap { Parsers.fileVault($0.text) }
        s.sipEnabled = Command.run("/usr/bin/csrutil", ["status"]).flatMap { Parsers.sip($0.text) }
        s.secureBoot = Command.profilerFull("SPiBridgeDataType").flatMap(Parsers.secureBoot)
        return s
    }
}
