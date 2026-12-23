import AppKit
import CoreText

/// PDF A4 paginé, généré localement.
enum PDFExporter {
    static func render(_ report: Report) -> Data {
        let text = attributed(report)
        let data = NSMutableData()
        var page = CGRect(x: 0, y: 0, width: 595, height: 842)
        guard let consumer = CGDataConsumer(data: data),
              let context = CGContext(consumer: consumer, mediaBox: &page, nil) else { return Data() }
        let setter = CTFramesetterCreateWithAttributedString(text)
        let area = page.insetBy(dx: 42, dy: 48)
        var location = 0
        var number = 1
        repeat {
            context.beginPDFPage(nil)
            let frame = CTFramesetterCreateFrame(setter, CFRange(location: location, length: 0),
                                                 CGPath(rect: area, transform: nil), nil)
            CTFrameDraw(frame, context)
            let footer = CTLineCreateWithAttributedString(NSAttributedString(
                string: "OPTI MAC CHECK \(report.appVersion) — page \(number)",
                attributes: [.font: NSFont.systemFont(ofSize: 8), .foregroundColor: NSColor.darkGray]))
            context.textPosition = CGPoint(x: 42, y: 24)
            CTLineDraw(footer, context)
            context.endPDFPage()
            let visible = CTFrameGetVisibleStringRange(frame)
            if visible.length == 0 { break }
            location += visible.length
            number += 1
        } while location < text.length
        context.closePDF()
        return data as Data
    }

    static func attributed(_ r: Report) -> NSAttributedString {
        let out = NSMutableAttributedString()
        func add(_ s: String, size: CGFloat = 10, bold: Bool = false, color: NSColor = .black, gap: CGFloat = 2) {
            let style = NSMutableParagraphStyle()
            style.paragraphSpacing = gap
            out.append(NSAttributedString(string: s + "\n", attributes: [
                .font: bold ? NSFont.boldSystemFont(ofSize: size) : NSFont.systemFont(ofSize: size),
                .foregroundColor: color, .paragraphStyle: style,
            ]))
        }

        let date = DateFormatter()
        date.locale = Locale(identifier: "fr_FR")
        date.dateStyle = .long
        date.timeStyle = .medium

        add("OPTI MAC CHECK — Rapport de contrôle", size: 18, bold: true, gap: 6)
        add("Date : \(date.string(from: r.date)) · \(r.mode.label) · version \(r.appVersion)")
        add("VERDICT : \(r.verdict.label)", size: 15, bold: true, color: color(r.verdict), gap: 8)

        add("Appareil (identité masquée)", size: 12, bold: true)
        let d = r.device
        add("Modèle : \(d.model ?? "indisponible") [\(d.modelIdentifier ?? "?")]")
        add("Puce : \(d.chip ?? "indisponible") · cœurs CPU : \(d.cores ?? "?") · \(d.gpu ?? "GPU indisponible")")
        add("Architecture : \(d.architecture ?? "?") · \(d.osVersion ?? "?")")
        add("Numéro de série : \(d.maskedSerial ?? "indisponible")", gap: 8)

        add("Annonce du vendeur (non vérifiée par elle-même)", size: 12, bold: true)
        let e = r.expected
        add("Modèle : \(e.modelIdentifier.map { MacCatalog.name(for: $0) ?? $0 } ?? "—") · Puce : \(e.chip.isEmpty ? "—" : e.chip)")
        add("Mémoire : \(e.ramGB.map { "\($0) Go" } ?? "—") · SSD : \(e.ssdGB.map(Capacity.nominalLabel) ?? "—") · Clavier : \(e.keyboard.isEmpty ? "—" : e.keyboard)")
        add("Batterie : \(e.batteryHealthPercent.map { "\($0) %" } ?? "—") · Cycles : \(e.batteryCycles.map(String.init) ?? "—")")
        add("Prix proposé : \(e.priceFCFA.map { "\($0.formatted(.number.locale(Locale(identifier: "fr_FR")))) FCFA" } ?? "non renseigné")", gap: 8)

        for section in CheckSection.allCases {
            add(section.title, size: 12, bold: true, gap: 4)
            for c in r.results where c.id.section == section {
                add("[\(c.status.label.uppercased())] \(c.id.title)\(c.critical ? " (essentiel)" : "")",
                    bold: true, color: color(c.status))
                var line: [String] = []
                if let v = c.detected { line.append("Relevé : \(v)") }
                if let v = c.expected { line.append("Annoncé : \(v)") }
                if !c.note.isEmpty { line.append(c.note) }
                line.append("Source : \(c.source) — preuve \(c.proof.label.lowercased())")
                add(line.joined(separator: "\u{2028}"), size: 9, gap: 5)
            }
        }

        add("Contrôles non effectués, non applicables ou indisponibles", size: 12, bold: true)
        add(r.notPerformed.isEmpty ? "Aucun." : r.notPerformed.map { "\($0.id.title) (\($0.status.label.lowercased()))" }.joined(separator: ", "), gap: 8)
        if !r.collectionErrors.isEmpty {
            add("Limites de lecture", size: 12, bold: true)
            add(r.collectionErrors.joined(separator: "\n"), gap: 8)
        }
        add("Portée du rapport", size: 12, bold: true)
        add(r.disclaimer, size: 9)
        return out
    }

    static func color(_ status: CheckStatus) -> NSColor {
        switch status {
        case .ok: return NSColor(red: 0, green: 0.45, blue: 0.1, alpha: 1)
        case .warning: return NSColor(red: 0.75, green: 0.4, blue: 0, alpha: 1)
        case .critical: return NSColor(red: 0.75, green: 0, blue: 0, alpha: 1)
        default: return .darkGray
        }
    }

    static func color(_ verdict: Verdict) -> NSColor {
        switch verdict {
        case .favorable: return color(CheckStatus.ok)
        case .reserves: return color(CheckStatus.warning)
        case .unfavorable: return color(CheckStatus.critical)
        case .incomplete: return .darkGray
        }
    }
}
