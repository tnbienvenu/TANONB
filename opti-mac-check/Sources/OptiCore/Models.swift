import Foundation

public let optiAppVersion = "1.0.0"

public enum CheckStatus: String, Codable, Sendable, CaseIterable {
    case ok, warning, critical, notRun, notApplicable, unavailable

    public var label: String {
        switch self {
        case .ok: return "Conforme"
        case .warning: return "Anomalie / réserve"
        case .critical: return "Non conforme critique"
        case .notRun: return "Non exécuté"
        case .notApplicable: return "Non applicable"
        case .unavailable: return "Indisponible"
        }
    }

    public var isVerified: Bool { self == .ok || self == .warning || self == .critical }
}

public enum ProofType: String, Codable, Sendable {
    case automatic, declarative
    public var label: String { self == .automatic ? "Automatique" : "Déclaratif" }
}

public enum CheckSection: String, Codable, CaseIterable, Sendable {
    case configuration, battery, storage, security, hardware

    public var title: String {
        switch self {
        case .configuration: return "Configuration"
        case .battery: return "Batterie"
        case .storage: return "Stockage"
        case .security: return "Sécurité et propriété"
        case .hardware: return "Tests matériels"
        }
    }
}

public enum CheckID: String, Codable, CaseIterable, Sendable {
    // Automatiques
    case model, chip, ram, ssd
    case batteryHealth, batteryCycles, batteryTemperature
    case smart
    case activationLock, mdm, fileVault, sip, secureBoot
    // Déclaratifs
    case sellerReset, coverage, proofOfPurchase
    case screen, keyboard, trackpad, ports, charging, physical
    case speakers, microphone, camera, wifi, bluetooth, touchID
    case appleDiagnostics

    public var title: String {
        switch self {
        case .model: return "Modèle"
        case .chip: return "Puce"
        case .ram: return "Mémoire vive"
        case .ssd: return "Capacité SSD"
        case .batteryHealth: return "Santé de la batterie"
        case .batteryCycles: return "Cycles de la batterie"
        case .batteryTemperature: return "Température de la batterie"
        case .smart: return "État SMART du SSD"
        case .activationLock: return "Verrouillage d'activation"
        case .mdm: return "Gestion à distance (MDM)"
        case .fileVault: return "Chiffrement FileVault"
        case .sip: return "Protection de l'intégrité (SIP)"
        case .secureBoot: return "Démarrage sécurisé"
        case .sellerReset: return "Réinitialisation par le vendeur"
        case .coverage: return "Couverture Apple (vérification manuelle)"
        case .proofOfPurchase: return "Justificatif d'achat"
        case .screen: return "Écran"
        case .keyboard: return "Clavier AZERTY"
        case .trackpad: return "Trackpad"
        case .ports: return "Ports USB-C / Thunderbolt"
        case .charging: return "Charge (MagSafe / USB-C)"
        case .physical: return "Inspection physique"
        case .speakers: return "Haut-parleurs"
        case .microphone: return "Microphone"
        case .camera: return "Caméra"
        case .wifi: return "Wi-Fi"
        case .bluetooth: return "Bluetooth"
        case .touchID: return "Touch ID"
        case .appleDiagnostics: return "Diagnostic Apple"
        }
    }

    public var section: CheckSection {
        switch self {
        case .model, .chip, .ram, .ssd: return .configuration
        case .batteryHealth, .batteryCycles, .batteryTemperature: return .battery
        case .smart: return .storage
        case .activationLock, .mdm, .fileVault, .sip, .secureBoot, .sellerReset, .coverage, .proofOfPurchase: return .security
        default: return .hardware
        }
    }

    /// Un contrôle critique non réalisé empêche tout verdict favorable.
    /// Cet ensemble correspond à la checklist essentielle du contrôle rapide.
    public var isCritical: Bool {
        switch self {
        case .model, .chip, .ram, .ssd, .batteryHealth, .batteryCycles, .smart,
             .activationLock, .mdm, .sellerReset,
             .screen, .keyboard, .trackpad, .ports, .charging, .physical:
            return true
        default:
            return false
        }
    }

    public var proof: ProofType {
        switch self {
        case .model, .chip, .ram, .ssd, .batteryHealth, .batteryCycles, .batteryTemperature,
             .smart, .activationLock, .mdm, .fileVault, .sip, .secureBoot:
            return .automatic
        default:
            return .declarative
        }
    }
}

public struct CheckResult: Codable, Equatable, Identifiable, Sendable {
    public var id: CheckID
    public var status: CheckStatus
    public var detected: String?
    public var expected: String?
    public var source: String
    public var note: String
    public var proof: ProofType
    public var critical: Bool

    public init(_ id: CheckID, _ status: CheckStatus, detected: String? = nil, expected: String? = nil,
                source: String, note: String = "") {
        self.id = id
        self.status = status
        self.detected = detected
        self.expected = expected
        self.source = source
        self.note = note
        self.proof = id.proof
        self.critical = id.isCritical
    }
}

/// Caractéristiques annoncées par le vendeur. Jamais considérées comme vérifiées.
public struct ExpectedSpecs: Codable, Equatable, Sendable {
    public var modelIdentifier: String?
    public var chip: String
    public var ramGB: Int?
    public var ssdGB: Int?
    public var batteryHealthPercent: Int?
    public var batteryCycles: Int?
    public var keyboard: String
    public var priceFCFA: Int?

    public init(modelIdentifier: String? = nil, chip: String = "", ramGB: Int? = nil, ssdGB: Int? = nil,
                batteryHealthPercent: Int? = nil, batteryCycles: Int? = nil, keyboard: String = "",
                priceFCFA: Int? = nil) {
        self.modelIdentifier = modelIdentifier
        self.chip = chip
        self.ramGB = ramGB
        self.ssdGB = ssdGB
        self.batteryHealthPercent = batteryHealthPercent
        self.batteryCycles = batteryCycles
        self.keyboard = keyboard
        self.priceFCFA = priceFCFA
    }

    /// Annonce d'exemple : MacBook Air M3 13,6" (2024).
    public static let airM3Listing = ExpectedSpecs(
        modelIdentifier: "Mac15,12", chip: "Apple M3", ramGB: 24, ssdGB: 512,
        batteryHealthPercent: 97, batteryCycles: 49, keyboard: "AZERTY")
}

public struct ManualEntry: Codable, Equatable, Sendable {
    public var status: CheckStatus
    public var note: String
    public init(status: CheckStatus, note: String = "") {
        self.status = status
        self.note = note
    }
}
