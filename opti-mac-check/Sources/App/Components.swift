import SwiftUI

extension CheckStatus {
    var color: Color {
        switch self {
        case .ok: return .green
        case .warning: return .orange
        case .critical: return .red
        case .notRun, .notApplicable, .unavailable: return .gray
        }
    }

    var icon: String {
        switch self {
        case .ok: return "checkmark.circle.fill"
        case .warning: return "exclamationmark.triangle.fill"
        case .critical: return "xmark.octagon.fill"
        case .notRun: return "circle.dashed"
        case .notApplicable: return "minus.circle"
        case .unavailable: return "questionmark.circle"
        }
    }
}

extension Verdict {
    var status: CheckStatus {
        switch self {
        case .favorable: return .ok
        case .reserves: return .warning
        case .unfavorable: return .critical
        case .incomplete: return .notRun
        }
    }
}

/// Statut toujours exprimé par une couleur, une icône et un texte.
struct StatusBadge: View {
    let status: CheckStatus
    var text: String?

    var body: some View {
        Label(text ?? status.label, systemImage: status.icon)
            .font(.caption.bold())
            .padding(.horizontal, 8)
            .padding(.vertical, 4)
            .background(status.color.opacity(0.18), in: Capsule())
            .foregroundStyle(.primary)
    }
}

struct Card<Content: View>: View {
    @ViewBuilder var content: Content
    var body: some View {
        VStack(alignment: .leading, spacing: 8) { content }
            .padding(14)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Color(nsColor: .controlBackgroundColor), in: RoundedRectangle(cornerRadius: 10))
    }
}

struct ResultCard: View {
    let result: CheckResult

    var body: some View {
        Card {
            HStack {
                Text(result.id.title).font(.headline)
                if result.critical { Text("essentiel").font(.caption2).foregroundStyle(.secondary) }
                Spacer()
                StatusBadge(status: result.status)
            }
            if let detected = result.detected { Text("Relevé : \(detected)").textSelection(.enabled) }
            if let expected = result.expected { Text("Annoncé : \(expected)").foregroundStyle(.secondary) }
            if !result.note.isEmpty { Text(result.note).font(.callout) }
            Text("Source : \(result.source) · Preuve : \(result.proof.label.lowercased())")
                .font(.caption).foregroundStyle(.secondary)
        }
    }
}

/// Boutons de validation humaine. Rien n'est « réussi » sans un clic explicite.
struct ManualControls: View {
    @EnvironmentObject var model: AppModel
    let id: CheckID

    var body: some View {
        let current = model.manual[id]?.status
        HStack(spacing: 6) {
            button("Réussi", .ok, current)
            if id.isCritical {
                button("Réserve", .warning, current)
                button(id == .sellerReset ? "Bloqué" : "Échec", .critical, current)
            } else {
                button("Problème", .warning, current)
                button("Non applicable", .notApplicable, current)
                button("Indisponible", .unavailable, current)
            }
            Button("Effacer") { model.manual[id] = nil }
                .buttonStyle(.link)
        }
        .controlSize(.small)
        TextField("Remarque (facultatif)", text: model.note(id))
            .textFieldStyle(.roundedBorder)
    }

    private func button(_ title: String, _ status: CheckStatus, _ current: CheckStatus?) -> some View {
        Button {
            model.set(id, status)
        } label: {
            Label(title, systemImage: current == status ? "largecircle.fill.circle" : "circle")
        }
        .tint(current == status ? status.color : nil)
    }
}

struct ManualCard<Extra: View>: View {
    @EnvironmentObject var model: AppModel
    let id: CheckID
    let instructions: String
    @ViewBuilder var extra: Extra

    var body: some View {
        Card {
            HStack {
                Text(id.title).font(.headline)
                if id.isCritical { Text("essentiel").font(.caption2).foregroundStyle(.secondary) }
                Spacer()
                StatusBadge(status: model.result(id).status)
            }
            Text(instructions).font(.callout).fixedSize(horizontal: false, vertical: true)
            extra
            ManualControls(id: id)
        }
    }
}

extension ManualCard where Extra == EmptyView {
    init(id: CheckID, instructions: String) {
        self.init(id: id, instructions: instructions) { EmptyView() }
    }
}

struct Page<Content: View>: View {
    @ViewBuilder var content: Content
    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) { content }
                .padding(16)
                .frame(maxWidth: 900)
                .frame(maxWidth: .infinity)
        }
    }
}
