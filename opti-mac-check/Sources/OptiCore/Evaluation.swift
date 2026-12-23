import Foundation

/// Données relevées sur le Mac. Toute valeur absente reste nil : rien n'est supposé.
public struct Snapshot: Codable, Equatable, Sendable {
    public var date: Date
    public var hardware: HardwareInfo?
    public var architecture: String?
    public var gpu: String?
    public var osVersion: String?
    public var battery: BatteryInfo?
    public var disks: [DiskInfo]
    public var volumeTotalBytes: Int64?
    public var volumeFreeBytes: Int64?
    public var filesystem: String?
    public var enrollment: Enrollment?
    public var profiles: ProfilesInfo?
    public var fileVaultOn: Bool?
    public var sipEnabled: Bool?
    public var secureBoot: String?
    public var errors: [String]

    public init(date: Date = Date()) {
        self.date = date
        self.disks = []
        self.errors = []
    }

    /// SSD interne : le premier disque interne publié.
    public var internalDisk: DiskInfo? { disks.first }
}

public enum Capacity {
    static let nominalGB = [128, 256, 512, 1000, 2000, 4000, 8000]

    /// Capacité commerciale la plus proche (tolérance 8 %), sinon nil.
    public static func nominal(forBytes bytes: Int64) -> Int? {
        let gb = Double(bytes) / 1e9
        return nominalGB
            .filter { abs(gb - Double($0)) / Double($0) <= 0.08 }
            .min { abs(gb - Double($0)) < abs(gb - Double($1)) }
    }

    public static func go(_ bytes: Int64) -> String { format(Double(bytes) / 1e9) + " Go" }
    public static func gio(_ bytes: Int64) -> String { format(Double(bytes) / 1_073_741_824) + " Gio" }

    public static func nominalLabel(_ gb: Int) -> String {
        gb >= 1000 ? "\(gb / 1000) To" : "\(gb) Go"
    }

    static func format(_ v: Double) -> String {
        String(format: "%.1f", v).replacingOccurrences(of: ".", with: ",")
    }
}

public enum Privacy {
    public static func maskSerial(_ serial: String?) -> String? {
        guard let s = serial, !s.isEmpty else { return nil }
        if s.count <= 4 { return String(repeating: "•", count: s.count) }
        return String(repeating: "•", count: s.count - 3) + s.suffix(3)
    }
}

public struct DiagnosticResult: Equatable, Sendable {
    public var codes: [String]
    public var invalid: [String]

    public init(_ input: String) {
        var codes: [String] = []
        var invalid: [String] = []
        for part in input.uppercased().split(whereSeparator: { !$0.isLetter && !$0.isNumber }) {
            let c = String(part)
            let valid = c.count == 6 && c.prefix(3).allSatisfy(\.isLetter) && c.suffix(3).allSatisfy(\.isNumber)
            if valid { codes.append(c) } else { invalid.append(c) }
        }
        self.codes = codes
        self.invalid = invalid
    }
}

public enum Evaluator {
    static let healthTolerance = 2
    static let cycleTolerance = 5

    public static func evaluate(snapshot s: Snapshot, expected e: ExpectedSpecs,
                                manual: [CheckID: ManualEntry], diagnosticInput: String = "") -> [CheckResult] {
        var out: [CheckResult] = [
            model(s, e), chip(s, e), ram(s, e), ssd(s, e),
            batteryHealth(s, e), batteryCycles(s, e), batteryTemperature(s),
            smart(s), activationLock(s), mdm(s), fileVault(s), sip(s), secureBoot(s),
        ]
        for id in CheckID.allCases where id.proof == .declarative && id != .appleDiagnostics {
            out.append(declared(id, manual[id]))
        }
        out.append(diagnostics(diagnosticInput, manual[.appleDiagnostics]))

        // Sans statut publié, la réinitialisation réussie par le vendeur est la preuve de substitution.
        if let i = out.firstIndex(where: { $0.id == .activationLock }),
           out[i].status == .unavailable, manual[.sellerReset]?.status == .ok {
            out[i].status = .notApplicable
            out[i].note = "Statut non publié par ce Mac ; couvert par la réinitialisation confirmée par l'opérateur."
        }
        return out
    }

    static func compare(_ id: CheckID, detected: String?, expected: String?, matches: Bool,
                        source: String, note: String = "") -> CheckResult {
        guard let detected else {
            return CheckResult(id, .unavailable, expected: expected, source: source, note: "Donnée non publiée.")
        }
        guard let expected else {
            return CheckResult(id, .notRun, detected: detected, source: source,
                               note: "Saisir la valeur annoncée pour comparer.")
        }
        return CheckResult(id, matches ? .ok : .critical, detected: detected, expected: expected, source: source,
                           note: matches ? note : "Divergence avec l'annonce. " + note)
    }

    static func model(_ s: Snapshot, _ e: ExpectedSpecs) -> CheckResult {
        let id = s.hardware?.modelIdentifier
        let detected = id.map { "\(MacCatalog.name(for: $0) ?? "Modèle non répertorié") [\($0)]" }
        let expected = e.modelIdentifier.map { "\(MacCatalog.name(for: $0) ?? $0) [\($0)]" }
        return compare(.model, detected: detected, expected: expected, matches: id == e.modelIdentifier,
                       source: "system_profiler SPHardwareDataType")
    }

    static func normalizedChip(_ s: String) -> String {
        s.lowercased().replacingOccurrences(of: "apple", with: "").filter { !$0.isWhitespace }
    }

    static func chip(_ s: Snapshot, _ e: ExpectedSpecs) -> CheckResult {
        let want = e.chip.trimmingCharacters(in: .whitespaces)
        return compare(.chip, detected: s.hardware?.chip, expected: want.isEmpty ? nil : want,
                       matches: normalizedChip(s.hardware?.chip ?? "") == normalizedChip(want),
                       source: "system_profiler SPHardwareDataType")
    }

    static func ram(_ s: Snapshot, _ e: ExpectedSpecs) -> CheckResult {
        let gb = s.hardware?.memoryBytes.map { Int(($0 + 536_870_912) / 1_073_741_824) }
        return compare(.ram, detected: gb.map { "\($0) Go" }, expected: e.ramGB.map { "\($0) Go" },
                       matches: gb == e.ramGB, source: "system_profiler SPHardwareDataType")
    }

    static func ssd(_ s: Snapshot, _ e: ExpectedSpecs) -> CheckResult {
        let bytes = s.internalDisk?.sizeBytes
        let nominal = bytes.flatMap(Capacity.nominal(forBytes:))
        let detected = bytes.map { b in
            let label = nominal.map { "\(Capacity.nominalLabel($0)) nominal" } ?? "Capacité non standard"
            return "\(label) (\(Capacity.go(b)) = \(Capacity.gio(b)))"
        }
        return compare(.ssd, detected: detected, expected: e.ssdGB.map(Capacity.nominalLabel),
                       matches: nominal == e.ssdGB, source: "system_profiler SPNVMeDataType / diskutil",
                       note: "1 Go = 10⁹ octets (fabricant) ; 1 Gio = 2³⁰ octets.")
    }

    static func batteryHealth(_ s: Snapshot, _ e: ExpectedSpecs) -> CheckResult {
        let source = "system_profiler SPPowerDataType"
        let expected = e.batteryHealthPercent.map { "\($0) % (± \(healthTolerance) points)" }
        let condition = s.battery?.condition
        let bad = condition.map { $0.caseInsensitiveCompare("Good") != .orderedSame } ?? false
        guard let percent = s.battery?.maxCapacityPercent else {
            if bad {
                return CheckResult(.batteryHealth, .critical, detected: "État : \(condition ?? "?")", expected: expected,
                                   source: source, note: "macOS signale un problème de batterie.")
            }
            return CheckResult(.batteryHealth, .unavailable, detected: condition.map { "État : \($0)" }, expected: expected,
                               source: source, note: "Capacité maximale non publiée. Vérifier Réglages Système › Batterie.")
        }
        let detected = "\(percent) % de capacité maximale" + (condition.map { ", état « \($0) »" } ?? "")
        var status = CheckStatus.ok
        var note = "Santé (capacité maximale), à ne pas confondre avec le niveau de charge. L'origine de la batterie n'est pas certifiable."
        if let want = e.batteryHealthPercent, abs(percent - want) > healthTolerance {
            status = .warning
            note = "Écart avec l'annonce (\(want) %). " + note
        }
        if percent < 80 || bad {
            status = .critical
            note = "Batterie dégradée ou à réviser. " + note
        }
        return CheckResult(.batteryHealth, status, detected: detected, expected: expected, source: source, note: note)
    }

    static func batteryCycles(_ s: Snapshot, _ e: ExpectedSpecs) -> CheckResult {
        let source = "system_profiler SPPowerDataType / IORegistry"
        let expected = e.batteryCycles.map { "\($0) cycles (± \(cycleTolerance))" }
        guard let cycles = s.battery?.effectiveCycles else {
            return CheckResult(.batteryCycles, .unavailable, expected: expected, source: source, note: "Nombre de cycles non publié.")
        }
        var status = CheckStatus.ok
        var notes: [String] = []
        if let want = e.batteryCycles, abs(cycles - want) > cycleTolerance {
            status = .warning
            notes.append("Écart avec l'annonce (\(want)).")
        }
        if let a = s.battery?.cycleCount, let b = s.battery?.registryCycleCount, abs(a - b) > 2 {
            status = .warning
            notes.append("Sources contradictoires : rapport système \(a), IORegistry \(b).")
        }
        if cycles >= 1000 {
            status = .critical
            notes.append("Au-delà de la limite de conception Apple (1000 cycles).")
        }
        return CheckResult(.batteryCycles, status, detected: "\(cycles) cycles", expected: expected,
                           source: source, note: notes.joined(separator: " "))
    }

    static func batteryTemperature(_ s: Snapshot) -> CheckResult {
        let source = "IORegistry AppleSmartBattery (clé non documentée)"
        guard let t = s.battery?.temperatureCelsius else {
            return CheckResult(.batteryTemperature, .unavailable, source: source)
        }
        return CheckResult(.batteryTemperature, t > 45 ? .warning : .ok,
                           detected: Capacity.format(t) + " °C", source: source, note: "Valeur indicative et instantanée.")
    }

    static func smart(_ s: Snapshot) -> CheckResult {
        let source = "system_profiler / diskutil"
        guard let status = s.internalDisk?.smartStatus, status != "Not Supported" else {
            return CheckResult(.smart, .unavailable, source: source, note: "SMART non publié par le contrôleur.")
        }
        let ok = status.caseInsensitiveCompare("Verified") == .orderedSame
        return CheckResult(.smart, ok ? .ok : .critical, detected: status, source: source,
                           note: ok ? "Indicateur global : ne garantit pas l'absence de défaut futur." : "Disque signalé défaillant.")
    }

    static func activationLock(_ s: Snapshot) -> CheckResult {
        let source = "system_profiler SPHardwareDataType"
        switch s.hardware?.activationLockEnabled {
        case .some(true):
            return CheckResult(.activationLock, .critical, detected: "Activé", source: source,
                               note: "ACHAT BLOQUÉ tant que le vendeur n'a pas désactivé Localiser. Relancer ensuite le contrôle.")
        case .some(false):
            return CheckResult(.activationLock, .ok, detected: "Désactivé", source: source,
                               note: "Aucun blocage détecté à cet instant ; cela ne garantit pas la propriété.")
        case .none:
            return CheckResult(.activationLock, .unavailable, source: source, note: "Statut non publié par ce Mac.")
        }
    }

    static func mdm(_ s: Snapshot) -> CheckResult {
        let source = "profiles status -type enrollment ; SPConfigurationProfileDataType"
        let e = s.enrollment
        if e?.dep == true || e?.mdm == true || s.profiles?.containsMDM == true {
            let d = "Inscription Apple (DEP/ADE) : \(yesNo(e?.dep)), MDM : \(yesNo(e?.mdm))"
            return CheckResult(.mdm, .critical, detected: d, source: source,
                               note: "ACHAT BLOQUÉ : le Mac est géré à distance par une organisation.")
        }
        guard let dep = e?.dep, let m = e?.mdm else {
            return CheckResult(.mdm, .unavailable, source: source, note: "La commande n'a pas renvoyé l'état d'inscription.")
        }
        let base = "Inscription Apple (DEP/ADE) : \(yesNo(dep)), MDM : \(yesNo(m))"
        if let count = s.profiles?.count, count > 0 {
            return CheckResult(.mdm, .warning, detected: base + ", \(count) profil(s)", source: source,
                               note: "Profils de configuration présents : demander au vendeur leur origine.")
        }
        return CheckResult(.mdm, .ok, detected: base, source: source,
                           note: "Aucun indice détecté. Une inscription côté serveur (Apple Business) ne peut pas être exclue localement.")
    }

    static func yesNo(_ b: Bool?) -> String { b.map { $0 ? "oui" : "non" } ?? "inconnu" }

    static func fileVault(_ s: Snapshot) -> CheckResult {
        guard let on = s.fileVaultOn else { return CheckResult(.fileVault, .unavailable, source: "fdesetup status") }
        return CheckResult(.fileVault, .ok, detected: on ? "Activé" : "Désactivé", source: "fdesetup status",
                           note: "Information : l'effacement par le vendeur réinitialise ce réglage.")
    }

    static func sip(_ s: Snapshot) -> CheckResult {
        guard let on = s.sipEnabled else { return CheckResult(.sip, .unavailable, source: "csrutil status") }
        return CheckResult(.sip, on ? .ok : .warning, detected: on ? "Activée" : "Désactivée", source: "csrutil status",
                           note: on ? "" : "Protection système désactivée : demander pourquoi et réinstaller macOS.")
    }

    static func secureBoot(_ s: Snapshot) -> CheckResult {
        let source = "system_profiler SPiBridgeDataType"
        guard let v = s.secureBoot else { return CheckResult(.secureBoot, .unavailable, source: source) }
        let full = v.localizedCaseInsensitiveContains("full")
        return CheckResult(.secureBoot, full ? .ok : .warning, detected: v, source: source,
                           note: full ? "" : "Niveau de sécurité réduit.")
    }

    static func declared(_ id: CheckID, _ entry: ManualEntry?) -> CheckResult {
        let source = "Déclaration de l'opérateur"
        guard let entry else { return CheckResult(id, .notRun, source: source) }
        var status = entry.status
        // Un défaut sur un contrôle critique bloque ; sur un contrôle secondaire, c'est une réserve.
        if status == .critical && !id.isCritical { status = .warning }
        var note = entry.note
        if id == .sellerReset && status == .critical {
            note = "ACHAT BLOQUÉ : ancien compte exigé, Gestion à distance ou refus d'effacer. " + note
        }
        return CheckResult(id, status, source: source, note: note)
    }

    static func diagnostics(_ input: String, _ entry: ManualEntry?) -> CheckResult {
        let source = "Codes saisis par l'opérateur (Apple Diagnostics)"
        let r = DiagnosticResult(input)
        if r.codes.isEmpty {
            let note = r.invalid.isEmpty ? (entry?.note ?? "") : "Saisie non reconnue : " + r.invalid.joined(separator: ", ")
            return CheckResult(.appleDiagnostics, entry?.status == .notApplicable ? .notApplicable : .notRun,
                               source: source, note: note)
        }
        let problems = r.codes.filter { $0 != "ADP000" }
        return CheckResult(.appleDiagnostics, problems.isEmpty ? .ok : .critical,
                           detected: r.codes.joined(separator: ", "), source: source,
                           note: problems.isEmpty
                               ? "ADP000 : aucun problème détecté par ce diagnostic."
                               : "Codes signalant un problème potentiel : " + problems.joined(separator: ", "))
    }
}
