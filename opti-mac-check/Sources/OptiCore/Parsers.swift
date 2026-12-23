import Foundation

public struct HardwareInfo: Codable, Equatable, Sendable {
    public var modelName: String?
    public var modelIdentifier: String?
    public var modelNumber: String?
    public var chip: String?
    public var cores: String?
    public var memoryBytes: Int64?
    public var serial: String?
    /// nil = donnée non publiée.
    public var activationLockEnabled: Bool?
    public init() {}
}

public struct BatteryInfo: Codable, Equatable, Sendable {
    // system_profiler SPPowerDataType
    public var cycleCount: Int?
    public var maxCapacityPercent: Int?
    public var condition: String?
    public var chargePercent: Int?
    public var isCharging: Bool?
    public var chargerConnected: Bool?
    public var chargerWatts: Int?
    // IORegistry AppleSmartBattery (clés non documentées, indicatives)
    public var registryCycleCount: Int?
    public var designCapacity_mAh: Int?
    public var nominalCapacity_mAh: Int?
    public var temperatureCelsius: Double?
    public init() {}

    public var hasBattery: Bool { cycleCount != nil || registryCycleCount != nil || chargePercent != nil }
    public var effectiveCycles: Int? { cycleCount ?? registryCycleCount }
    public var rawCapacityRatioPercent: Int? {
        guard let d = designCapacity_mAh, let n = nominalCapacity_mAh, d > 0 else { return nil }
        return Int((Double(n) / Double(d) * 100).rounded())
    }
}

public struct DiskInfo: Codable, Equatable, Sendable {
    public var model: String
    public var sizeBytes: Int64?
    public var smartStatus: String?
    public var bsdName: String?
    public init(model: String, sizeBytes: Int64?, smartStatus: String?, bsdName: String?) {
        self.model = model
        self.sizeBytes = sizeBytes
        self.smartStatus = smartStatus
        self.bsdName = bsdName
    }
}

public struct Enrollment: Codable, Equatable, Sendable {
    public var dep: Bool?
    public var mdm: Bool?
    public init(dep: Bool? = nil, mdm: Bool? = nil) {
        self.dep = dep
        self.mdm = mdm
    }
}

public struct ProfilesInfo: Codable, Equatable, Sendable {
    public var count: Int
    public var containsMDM: Bool
    public init(count: Int, containsMDM: Bool) {
        self.count = count
        self.containsMDM = containsMDM
    }
}

public enum Parsers {
    // MARK: outils

    static func items(_ data: Data, key: String) -> [[String: Any]]? {
        guard let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return nil }
        return root[key] as? [[String: Any]]
    }

    static func int(_ value: Any?) -> Int? {
        if let n = value as? NSNumber { return n.intValue }
        if let s = value as? String {
            let digits = s.trimmingCharacters(in: CharacterSet(charactersIn: " %W"))
            return Int(digits)
        }
        return nil
    }

    static func bool(_ value: Any?) -> Bool? {
        if let s = (value as? String)?.uppercased() {
            if s == "TRUE" || s == "YES" { return true }
            if s == "FALSE" || s == "NO" { return false }
            return nil
        }
        return (value as? NSNumber)?.boolValue
    }

    public static func memoryBytes(_ text: String) -> Int64? {
        let parts = text.replacingOccurrences(of: "\u{00a0}", with: " ").split(separator: " ")
        guard parts.count == 2,
              let value = Double(parts[0].replacingOccurrences(of: ",", with: ".")) else { return nil }
        switch parts[1].uppercased() {
        case "GB", "GO": return Int64(value * 1_073_741_824)
        case "TB", "TO": return Int64(value * 1_099_511_627_776)
        default: return nil
        }
    }

    // MARK: system_profiler

    public static func hardware(_ data: Data) -> HardwareInfo? {
        guard let d = items(data, key: "SPHardwareDataType")?.first else { return nil }
        var h = HardwareInfo()
        h.modelName = d["machine_name"] as? String
        h.modelIdentifier = d["machine_model"] as? String
        h.modelNumber = d["model_number"] as? String
        h.chip = (d["chip_type"] as? String) ?? (d["cpu_type"] as? String)
        if let p = d["number_processors"] as? String {
            h.cores = p.replacingOccurrences(of: "proc ", with: "")
        } else if let n = int(d["number_processors"]) {
            h.cores = String(n)
        }
        h.memoryBytes = (d["physical_memory"] as? String).flatMap(memoryBytes)
        h.serial = d["serial_number"] as? String
        if let lock = d["activation_lock_status"] as? String {
            if lock.hasSuffix("disabled") { h.activationLockEnabled = false }
            else if lock.hasSuffix("enabled") { h.activationLockEnabled = true }
        }
        return h
    }

    public static func gpuCores(_ data: Data) -> String? {
        guard let d = items(data, key: "SPDisplaysDataType")?.first else { return nil }
        let name = (d["sppci_model"] as? String) ?? (d["_name"] as? String)
        let cores = d["sppci_cores"] as? String
        switch (name, cores) {
        case let (n?, c?): return "\(n), \(c) cœurs GPU"
        case let (n?, nil): return n
        default: return nil
        }
    }

    /// Renvoie nil si la sortie est illisible ; un BatteryInfo vide si aucune batterie.
    public static func power(_ data: Data) -> BatteryInfo? {
        guard let list = items(data, key: "SPPowerDataType") else { return nil }
        var b = BatteryInfo()
        for d in list {
            if let health = d["sppower_battery_health_info"] as? [String: Any] {
                b.cycleCount = int(health["sppower_battery_cycle_count"])
                b.condition = health["sppower_battery_health"] as? String
                b.maxCapacityPercent = int(health["sppower_battery_health_maximum_capacity"])
            }
            if let charge = d["sppower_battery_charge_info"] as? [String: Any] {
                b.chargePercent = int(charge["sppower_battery_state_of_charge"])
                b.isCharging = bool(charge["sppower_battery_is_charging"])
            }
            if let connected = bool(d["sppower_battery_charger_connected"]) {
                b.chargerConnected = connected
                b.chargerWatts = connected ? int(d["sppower_ac_charger_watts"]) : nil
            }
        }
        return b
    }

    /// Complète `info` avec les propriétés du service AppleSmartBattery.
    public static func mergeRegistry(_ props: [String: Any], into info: inout BatteryInfo) {
        info.registryCycleCount = int(props["CycleCount"])
        info.designCapacity_mAh = int(props["DesignCapacity"])
        info.nominalCapacity_mAh = int(props["NominalChargeCapacity"]) ?? int(props["AppleRawMaxCapacity"])
        if let t = int(props["Temperature"]) {
            let celsius = Double(t) / 100
            if celsius > -20 && celsius < 100 { info.temperatureCelsius = celsius }
        }
        if info.chargerConnected == nil { info.chargerConnected = bool(props["ExternalConnected"]) }
        if info.chargerWatts == nil, info.chargerConnected == true,
           let adapter = props["AdapterDetails"] as? [String: Any] {
            info.chargerWatts = int(adapter["Watts"])
        }
    }

    public static func nvmeDisks(_ data: Data) -> [DiskInfo]? {
        guard let controllers = items(data, key: "SPNVMeDataType") else { return nil }
        var disks: [DiskInfo] = []
        for controller in controllers {
            for d in (controller["_items"] as? [[String: Any]]) ?? [] {
                if (d["detachable_drive"] as? String) == "yes" { continue }
                disks.append(DiskInfo(
                    model: (d["device_model"] as? String) ?? (d["_name"] as? String) ?? "SSD",
                    sizeBytes: (d["size_in_bytes"] as? NSNumber)?.int64Value,
                    smartStatus: d["smart_status"] as? String,
                    bsdName: d["bsd_name"] as? String))
            }
        }
        return disks
    }

    public static func secureBoot(_ data: Data) -> String? {
        items(data, key: "SPiBridgeDataType")?.first?["ibridge_secure_boot"] as? String
    }

    public static func profiles(_ data: Data) -> ProfilesInfo? {
        guard let list = items(data, key: "SPConfigurationProfileDataType") else { return nil }
        var count = 0
        var mdm = false
        func walk(_ node: [String: Any], depth: Int) {
            if node.values.contains(where: { ($0 as? String)?.contains("com.apple.mdm") == true }) { mdm = true }
            let children = (node["_items"] as? [[String: Any]]) ?? []
            // Niveau 0 = section (utilisateur / ordinateur), niveau 1 = profil.
            if depth == 1 { count += 1 }
            for child in children { walk(child, depth: depth + 1) }
        }
        for section in list { walk(section, depth: 0) }
        return ProfilesInfo(count: count, containsMDM: mdm)
    }

    // MARK: diskutil

    public static func diskutilInfo(_ data: Data) -> DiskInfo? {
        guard let d = (try? PropertyListSerialization.propertyList(from: data, options: [], format: nil)) as? [String: Any],
              d["DeviceNode"] != nil else { return nil }
        return DiskInfo(model: (d["MediaName"] as? String) ?? "Disque",
                        sizeBytes: ((d["TotalSize"] ?? d["Size"]) as? NSNumber)?.int64Value,
                        smartStatus: d["SMARTStatus"] as? String,
                        bsdName: d["DeviceIdentifier"] as? String)
    }

    public static func filesystem(_ data: Data) -> String? {
        let d = (try? PropertyListSerialization.propertyList(from: data, options: [], format: nil)) as? [String: Any]
        return (d?["FilesystemName"] as? String) ?? (d?["FilesystemType"] as? String)
    }

    // MARK: commandes texte

    public static func enrollment(_ text: String) -> Enrollment {
        var e = Enrollment()
        for line in text.split(whereSeparator: \.isNewline) {
            let parts = line.split(separator: ":", maxSplits: 1).map { $0.trimmingCharacters(in: .whitespaces) }
            guard parts.count == 2 else { continue }
            let value = parts[1].lowercased()
            let flag: Bool? = value.hasPrefix("yes") ? true : (value.hasPrefix("no") ? false : nil)
            if parts[0] == "Enrolled via DEP" { e.dep = flag }
            if parts[0] == "MDM enrollment" { e.mdm = flag }
        }
        return e
    }

    public static func fileVault(_ text: String) -> Bool? {
        if text.contains("FileVault is On") { return true }
        if text.contains("FileVault is Off") { return false }
        return nil
    }

    public static func sip(_ text: String) -> Bool? {
        let line = text.lowercased()
        if line.contains("status: enabled.") { return true }
        if line.contains("status: disabled") { return false }
        return nil
    }
}
