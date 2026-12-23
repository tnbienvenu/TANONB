import Foundation

public enum Verdict: String, Codable, Sendable {
    case favorable, reserves, unfavorable, incomplete

    public var label: String {
        switch self {
        case .favorable: return "FAVORABLE"
        case .reserves: return "FAVORABLE SOUS RÉSERVES"
        case .unfavorable: return "DÉFAVORABLE"
        case .incomplete: return "CONTRÔLE INCOMPLET"
        }
    }

    public static func compute(_ results: [CheckResult]) -> Verdict {
        if results.contains(where: { $0.status == .critical }) { return .unfavorable }
        // Un contrôle critique absent ou non vérifié ne donne jamais un feu vert.
        let present = Set(results.map(\.id))
        if CheckID.allCases.contains(where: { $0.isCritical && !present.contains($0) }) { return .incomplete }
        if results.contains(where: {
            $0.critical && !$0.status.isVerified && !($0.id == .activationLock && $0.status == .notApplicable)
        }) { return .incomplete }
        if results.contains(where: { $0.status == .warning }) { return .reserves }
        return .favorable
    }
}

public enum ControlMode: String, Codable, Sendable {
    case quick, full
    public var label: String { self == .quick ? "Contrôle rapide" : "Contrôle complet" }
}

public struct DeviceSummary: Codable, Equatable, Sendable {
    public var model: String?
    public var modelIdentifier: String?
    public var chip: String?
    public var cores: String?
    public var gpu: String?
    public var architecture: String?
    public var osVersion: String?
    public var maskedSerial: String?
}

/// Saisies de l'opérateur, pour reprendre un contrôle après redémarrage du Mac.
public struct SessionInputs: Codable, Equatable, Sendable {
    public var manual: [String: ManualEntry]
    public var diagnosticCodes: String

    public init(manual: [CheckID: ManualEntry], diagnosticCodes: String) {
        self.manual = Dictionary(uniqueKeysWithValues: manual.map { ($0.key.rawValue, $0.value) })
        self.diagnosticCodes = diagnosticCodes
    }

    public var entries: [CheckID: ManualEntry] {
        Dictionary(uniqueKeysWithValues: manual.compactMap { key, value in CheckID(rawValue: key).map { ($0, value) } })
    }
}

public struct Report: Codable, Equatable, Sendable {
    public var appVersion: String
    public var date: Date
    public var mode: ControlMode
    public var device: DeviceSummary
    public var expected: ExpectedSpecs
    public var results: [CheckResult]
    public var verdict: Verdict
    public var collectionErrors: [String]
    public var disclaimer: String
    public var inputs: SessionInputs?

    /// Reprise autorisée uniquement sur le même Mac (modèle et série masquée identiques).
    public func matchesDevice(_ s: Snapshot) -> Bool {
        device.maskedSerial != nil && device.maskedSerial == Privacy.maskSerial(s.hardware?.serial)
            && device.modelIdentifier == s.hardware?.modelIdentifier
    }

    public static let standardDisclaimer = """
    Ce rapport décrit l'état observé au moment du contrôle. Il ne certifie ni l'origine des composants, \
    ni la propriété de l'appareil, et ne fournit aucune estimation de prix. Une inscription MDM ou un \
    verrouillage côté serveur peuvent ne pas être détectables localement. La consultation de la couverture \
    Apple n'est pas une preuve de propriété.
    """

    public init(snapshot s: Snapshot, expected: ExpectedSpecs, results: [CheckResult], mode: ControlMode,
                inputs: SessionInputs? = nil, date: Date = Date()) {
        self.inputs = inputs
        appVersion = optiAppVersion
        self.date = date
        self.mode = mode
        let h = s.hardware
        device = DeviceSummary(
            model: h?.modelIdentifier.flatMap(MacCatalog.name(for:)) ?? h?.modelName,
            modelIdentifier: h?.modelIdentifier, chip: h?.chip, cores: h?.cores, gpu: s.gpu,
            architecture: s.architecture, osVersion: s.osVersion,
            maskedSerial: Privacy.maskSerial(h?.serial))
        self.expected = expected
        self.results = results
        verdict = Verdict.compute(results)
        collectionErrors = s.errors
        disclaimer = Self.standardDisclaimer
    }

    public var notPerformed: [CheckResult] { results.filter { !$0.status.isVerified } }

    public func json() throws -> Data {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.prettyPrinted, .sortedKeys]
        encoder.dateEncodingStrategy = .iso8601
        return try encoder.encode(self)
    }

    public static func load(_ data: Data) throws -> Report {
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601
        return try decoder.decode(Report.self, from: data)
    }
}
