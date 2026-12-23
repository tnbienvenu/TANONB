import SwiftUI

struct ReportView: View {
    @EnvironmentObject var model: AppModel

    var body: some View {
        let report = model.report
        return Page {
            VerdictCard(report: report)
            Card {
                Text("Exporter (localement, à l'endroit que vous choisissez)").font(.headline)
                HStack {
                    Button { model.exportPDF(model.report) } label: { Label("Exporter en PDF", systemImage: "doc.richtext") }
                    Button { model.exportJSON(model.report) } label: { Label("Exporter en JSON", systemImage: "curlybraces") }
                }
                TextField("Prix proposé (FCFA, facultatif)", value: $model.expected.priceFCFA, format: .number)
                    .textFieldStyle(.roundedBorder).frame(width: 300)
            }
            ForEach(report.results) { ResultCard(result: $0) }
        }
    }
}

struct VerdictCard: View {
    let report: Report

    var body: some View {
        Card {
            StatusBadge(status: report.verdict.status, text: "Verdict : \(report.verdict.label)")
                .scaleEffect(1.3, anchor: .leading)
                .padding(.vertical, 4)
            Text("\(report.mode.label) · \(report.date.formatted(date: .long, time: .shortened)) · version \(report.appVersion)")
                .font(.caption)
            Text("Contrôles non effectués ou indisponibles : \(report.notPerformed.count)")
            Text(report.disclaimer).font(.caption).foregroundStyle(.secondary)
        }
    }
}

struct LoadedReportView: View {
    @EnvironmentObject var model: AppModel
    let report: Report

    var body: some View {
        VStack(spacing: 0) {
            HStack {
                Button { model.loadedReport = nil } label: { Label("Accueil", systemImage: "house") }
                Spacer()
                if model.scanning { ProgressView().controlSize(.small) }
                Button("Reprendre ce contrôle sur ce Mac") { model.resume(report) }
                    .disabled(report.inputs == nil || model.scanning)
                Button("Exporter en PDF") { model.exportPDF(report) }
            }
            .padding(12)
            Page {
                VerdictCard(report: report)
                ForEach(report.results) { ResultCard(result: $0) }
            }
        }
    }
}
