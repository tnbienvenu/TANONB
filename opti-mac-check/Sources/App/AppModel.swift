import SwiftUI
import AppKit
import UniformTypeIdentifiers

enum Tab: String, CaseIterable, Identifiable {
    case dashboard = "Tableau de bord"
    case configuration = "Configuration"
    case battery = "Batterie"
    case storage = "Stockage"
    case security = "Sécurité"
    case hardware = "Tests matériels"
    case report = "Rapport"
    var id: String { rawValue }

    var icon: String {
        switch self {
        case .dashboard: return "square.grid.2x2"
        case .configuration: return "laptopcomputer"
        case .battery: return "battery.75percent"
        case .storage: return "internaldrive"
        case .security: return "lock.shield"
        case .hardware: return "wrench.and.screwdriver"
        case .report: return "doc.text"
        }
    }
}

/// État de la session. Rien n'est conservé à la fermeture, hors rapports exportés.
final class AppModel: ObservableObject {
    @Published var mode: ControlMode?
    @Published var tab: Tab = .dashboard
    @Published var snapshot: Snapshot?
    @Published var scanning = false
    @Published var expected = ExpectedSpecs()
    @Published var manual: [CheckID: ManualEntry] = [:]
    @Published var diagnosticCodes = ""
    @Published var loadedReport: Report?
    @Published var message: String?

    var results: [CheckResult] {
        Evaluator.evaluate(snapshot: snapshot ?? Snapshot(), expected: expected, manual: manual,
                           diagnosticInput: diagnosticCodes)
    }

    var report: Report {
        Report(snapshot: snapshot ?? Snapshot(), expected: expected, results: results, mode: mode ?? .full,
               inputs: SessionInputs(manual: manual, diagnosticCodes: diagnosticCodes))
    }

    /// Restaure les saisies d'un rapport puis refait le relevé automatique.
    func resume(_ saved: Report) {
        guard let inputs = saved.inputs, !scanning else { return }
        scanning = true
        DispatchQueue.global(qos: .userInitiated).async {
            let current = Collector.collect()
            DispatchQueue.main.async {
                self.scanning = false
                guard saved.matchesDevice(current) else {
                    self.message = "Reprise refusée : ce rapport ne correspond pas à ce Mac."
                    return
                }
                self.snapshot = current
                self.expected = saved.expected
                self.manual = inputs.entries
                self.diagnosticCodes = inputs.diagnosticCodes
                self.mode = saved.mode
                self.tab = .dashboard
                self.loadedReport = nil
            }
        }
    }

    func result(_ id: CheckID) -> CheckResult {
        results.first { $0.id == id } ?? CheckResult(id, .notRun, source: "")
    }

    /// Contrôles suivis par la barre de progression selon le mode.
    var trackedResults: [CheckResult] {
        mode == .quick ? results.filter(\.critical) : results
    }

    var progress: Double {
        let tracked = trackedResults
        guard !tracked.isEmpty else { return 0 }
        return Double(tracked.filter { $0.status.isVerified || $0.status == .notApplicable }.count) / Double(tracked.count)
    }

    func start(_ mode: ControlMode) {
        self.mode = mode
        tab = .dashboard
        scan()
    }

    func scan() {
        guard !scanning else { return }
        scanning = true
        DispatchQueue.global(qos: .userInitiated).async {
            let result = Collector.collect()
            DispatchQueue.main.async {
                self.snapshot = result
                self.scanning = false
            }
        }
    }

    func set(_ id: CheckID, _ status: CheckStatus?) {
        if let status {
            manual[id] = ManualEntry(status: status, note: manual[id]?.note ?? "")
        } else {
            manual[id] = nil
        }
    }

    func note(_ id: CheckID) -> Binding<String> {
        Binding(get: { self.manual[id]?.note ?? "" }, set: { text in
            var entry = self.manual[id] ?? ManualEntry(status: .notRun)
            entry.note = text
            self.manual[id] = entry
        })
    }

    // MARK: fichiers (uniquement à la demande explicite)

    private func save(_ data: Data, name: String, type: UTType) {
        let panel = NSSavePanel()
        panel.nameFieldStringValue = name
        panel.allowedContentTypes = [type]
        guard panel.runModal() == .OK, let url = panel.url else { return }
        do {
            try data.write(to: url)
            message = "Rapport enregistré : \(url.lastPathComponent)"
        } catch {
            message = "Enregistrement impossible : \(error.localizedDescription)"
        }
    }

    private func fileName(_ report: Report, _ ext: String) -> String {
        let f = DateFormatter()
        f.dateFormat = "yyyy-MM-dd-HHmm"
        return "OptiMacCheck-\(f.string(from: report.date)).\(ext)"
    }

    func exportPDF(_ report: Report) {
        save(PDFExporter.render(report), name: fileName(report, "pdf"), type: .pdf)
    }

    func exportJSON(_ report: Report) {
        do {
            save(try report.json(), name: fileName(report, "json"), type: .json)
        } catch {
            message = "Export JSON impossible : \(error.localizedDescription)"
        }
    }

    func openReport() {
        let panel = NSOpenPanel()
        panel.allowedContentTypes = [.json]
        guard panel.runModal() == .OK, let url = panel.url else { return }
        do {
            loadedReport = try Report.load(try Data(contentsOf: url))
        } catch {
            message = "Ce fichier n'est pas un rapport OPTI MAC CHECK lisible."
        }
    }
}
