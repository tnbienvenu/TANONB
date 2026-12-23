import SwiftUI

struct RootView: View {
    @EnvironmentObject var model: AppModel

    var body: some View {
        Group {
            if let report = model.loadedReport {
                LoadedReportView(report: report)
            } else if model.mode == nil {
                HomeView()
            } else {
                MainView()
            }
        }
        .alert("Information", isPresented: Binding(get: { model.message != nil },
                                                   set: { if !$0 { model.message = nil } })) {
            Button("OK") {}
        } message: {
            Text(model.message ?? "")
        }
    }
}

struct HomeView: View {
    @EnvironmentObject var model: AppModel

    var body: some View {
        VStack(spacing: 22) {
            Image(systemName: "laptopcomputer.and.arrow.down").font(.system(size: 52))
            Text("OPTI MAC CHECK").font(.largeTitle.bold())
            Text("Vérification d'un MacBook avant achat · hors ligne · lecture seule")
                .foregroundStyle(.secondary)
            HStack(spacing: 14) {
                choice("Contrôle rapide", "Identité, batterie, stockage, sécurité et checklist essentielle",
                       "bolt") { model.start(.quick) }
                choice("Contrôle complet", "Tous les modules, dont audio, caméra, réseaux et diagnostic Apple",
                       "checklist") { model.start(.full) }
                choice("Rapports", "Relire un rapport JSON, reprendre un contrôle ou créer le PDF",
                       "doc.text.magnifyingglass") { model.openReport() }
            }
            .frame(maxWidth: 820)
            Text("Version \(optiAppVersion) · Aucune donnée n'est transmise sur le réseau.")
                .font(.caption).foregroundStyle(.secondary)
        }
        .padding(30)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    private func choice(_ title: String, _ detail: String, _ icon: String,
                        action: @escaping () -> Void) -> some View {
        Button(action: action) {
            VStack(spacing: 8) {
                Image(systemName: icon).font(.title)
                Text(title).font(.headline)
                Text(detail).font(.caption).multilineTextAlignment(.center).foregroundStyle(.secondary)
                    .lineLimit(3).fixedSize(horizontal: false, vertical: true)
            }
            .frame(maxWidth: .infinity, minHeight: 130)
            .padding(8)
        }
        .buttonStyle(.bordered)
    }
}

struct MainView: View {
    @EnvironmentObject var model: AppModel

    var body: some View {
        VStack(spacing: 0) {
            header
            Divider()
            TabContent(tab: model.tab)
        }
    }

    private var header: some View {
        VStack(spacing: 8) {
            HStack {
                Button { model.mode = nil } label: { Label("Accueil", systemImage: "house") }
                Text(model.mode?.label ?? "").font(.headline)
                Spacer()
                if model.scanning {
                    ProgressView().controlSize(.small)
                    Text("Relevé en cours…")
                }
                Button { model.scan() } label: { Label("Relancer le relevé", systemImage: "arrow.clockwise") }
                    .disabled(model.scanning)
            }
            HStack {
                ProgressView(value: model.progress)
                Text("\(Int(model.progress * 100)) % vérifié").font(.caption).monospacedDigit()
                StatusBadge(status: model.report.verdict.status, text: model.report.verdict.label)
            }
            Picker("", selection: $model.tab) {
                ForEach(Tab.allCases) { Text($0.rawValue).tag($0) }
            }
            .pickerStyle(.segmented)
            .labelsHidden()
        }
        .padding(12)
    }
}

struct TabContent: View {
    let tab: Tab

    var body: some View {
        switch tab {
        case .dashboard: DashboardView()
        case .configuration: ConfigurationView()
        case .battery: BatteryView()
        case .storage: StorageView()
        case .security: SecurityView()
        case .hardware: HardwareView()
        case .report: ReportView()
        }
    }
}

struct DashboardView: View {
    @EnvironmentObject var model: AppModel

    var body: some View {
        Page {
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 260), spacing: 12)], spacing: 12) {
                ForEach(Tab.allCases.filter { $0 != .dashboard }) { tab in
                    Button { model.tab = tab } label: { card(tab) }
                        .buttonStyle(.plain)
                }
            }
            let blocking = model.results.filter { $0.status == .critical }
            if !blocking.isEmpty {
                Text("Points bloquants").font(.title3.bold())
                ForEach(blocking) { ResultCard(result: $0) }
            }
            let pending = model.trackedResults.filter { !$0.status.isVerified && $0.status != .notApplicable }
            if !pending.isEmpty {
                Text("Reste à vérifier : " + pending.map(\.id.title).joined(separator: ", "))
                    .font(.callout).foregroundStyle(.secondary)
            }
        }
    }

    private func results(for tab: Tab) -> [CheckResult] {
        let section: CheckSection?
        switch tab {
        case .configuration: section = .configuration
        case .battery: section = .battery
        case .storage: section = .storage
        case .security: section = .security
        case .hardware: section = .hardware
        default: section = nil
        }
        return model.trackedResults.filter { $0.id.section == section }
    }

    private func card(_ tab: Tab) -> some View {
        let list = results(for: tab)
        return Card {
            Label(tab.rawValue, systemImage: tab.icon).font(.headline)
            if tab == .report {
                StatusBadge(status: model.report.verdict.status, text: model.report.verdict.label)
            } else {
                let done = list.filter { $0.status.isVerified || $0.status == .notApplicable }.count
                Text("\(done) / \(list.count) contrôle(s) vérifié(s)").font(.caption)
                let worst: CheckStatus = list.contains { $0.status == .critical } ? .critical
                    : list.contains { $0.status == .warning } ? .warning
                    : done == list.count && !list.isEmpty ? .ok : .notRun
                StatusBadge(status: worst, text: worst == .notRun ? "À compléter" : nil)
            }
        }
    }
}
