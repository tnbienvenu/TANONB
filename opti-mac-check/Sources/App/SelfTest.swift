import SwiftUI
import AppKit
import AVFoundation

/// Vérification non interactive (`--self-test <dossier>`) : relevé réel, rapports et captures
/// des écrans. Aucun test matériel n'est validé et aucune permission n'est demandée.
enum SelfTest {
    static func run(outputDirectory: URL) {
        let snapshot = Collector.collect()
        var failures: [String] = []
        var summary = ["OPTI MAC CHECK \(optiAppVersion) — auto-test"]
        do {
            try FileManager.default.createDirectory(at: outputDirectory, withIntermediateDirectories: true)
            let model = AppModel()
            model.snapshot = snapshot
            model.expected = .airM3Listing
            model.mode = .full
            let report = model.report

            let pdf = PDFExporter.render(report)
            try pdf.write(to: outputDirectory.appendingPathComponent("rapport.pdf"))
            let json = try report.json()
            try json.write(to: outputDirectory.appendingPathComponent("rapport.json"))

            let pages = CGDataProvider(data: pdf as CFData).flatMap(CGPDFDocument.init)?.numberOfPages ?? 0
            if pages < 1 { failures.append("PDF illisible") }
            if (try? Report.load(json)) == nil { failures.append("JSON non relisible") }
            if snapshot.hardware?.modelIdentifier == nil { failures.append("identifiant de modèle absent") }
            if snapshot.hardware?.memoryBytes == nil { failures.append("mémoire absente") }
            if snapshot.internalDisk?.sizeBytes == nil { failures.append("disque interne absent") }
            if let serial = snapshot.hardware?.serial, !serial.isEmpty,
               String(decoding: json, as: UTF8.self).contains(serial) {
                failures.append("numéro de série non masqué")
            }
            // Un rapport sans aucun test matériel ne doit jamais être favorable.
            if report.verdict == .favorable || report.verdict == .reserves { failures.append("faux feu vert") }

            summary.append("Modèle : \(report.device.modelIdentifier ?? "?") · \(report.device.chip ?? "?") · \(report.device.osVersion ?? "?")")
            summary.append("PDF : \(pages) page(s), \(pdf.count) octets · Verdict : \(report.verdict.label)")
            for c in report.results where c.proof == .automatic {
                summary.append("\(c.id.rawValue) = \(c.status.rawValue) | \(c.detected ?? "-")")
            }
            summary.append(contentsOf: snapshot.errors)
            do { summary.append(try Benchmark.readTest(limitMB: 128)) } catch {
                summary.append("Test de lecture : \(error.localizedDescription)")
            }
            do {
                summary.append(try Benchmark.writeReadTest(in: FileManager.default.temporaryDirectory, megabytes: 64))
            } catch {
                failures.append("benchmark : \(error.localizedDescription)")
            }

            if (try? AVAudioPlayer(data: SpeakerTestView.tone()))?.duration ?? 0 < 1 {
                failures.append("son de test illisible")
            }
            // Reprise : les saisies doivent survivre à un aller-retour JSON sur le même Mac.
            model.manual[.screen] = ManualEntry(status: .ok, note: "auto-test")
            let saved = try Report.load(try model.report.json())
            if saved.inputs?.entries[.screen]?.note != "auto-test" || !saved.matchesDevice(snapshot) {
                failures.append("reprise de session impossible")
            }
            model.manual = [:]

            screenshot(HomeView(), model, "01-accueil", outputDirectory)
            screenshot(KeyboardTestView().padding(), model, "20-test-clavier", outputDirectory)
            screenshot(TrackpadTestView().padding(), model, "21-test-trackpad", outputDirectory)
            for (i, tab) in Tab.allCases.enumerated() {
                model.tab = tab
                screenshot(MainView(), model, "\(String(format: "%02d", i + 2))-\(tab)", outputDirectory)
            }
        } catch {
            failures.append(error.localizedDescription)
        }
        summary.append(failures.isEmpty ? "RÉSULTAT : OK" : "RÉSULTAT : ÉCHEC — \(failures.joined(separator: " ; "))")
        let text = summary.joined(separator: "\n") + "\n"
        print(text)
        try? text.write(to: outputDirectory.appendingPathComponent("self-test.txt"), atomically: true, encoding: .utf8)
        exit(failures.isEmpty ? 0 : 1)
    }

    private static func screenshot<V: View>(_ view: V, _ model: AppModel, _ name: String, _ directory: URL) {
        let size = NSSize(width: 1040, height: 700)
        let host = NSHostingView(rootView: view.environmentObject(model)
            .frame(width: size.width, height: size.height)
            .background(Color(nsColor: .windowBackgroundColor)))
        host.frame = NSRect(origin: .zero, size: size)
        let window = NSWindow(contentRect: host.frame, styleMask: [.titled], backing: .buffered, defer: false)
        window.isReleasedWhenClosed = false
        window.appearance = NSAppearance(named: .aqua)
        window.contentView = host
        window.orderFrontRegardless()
        RunLoop.main.run(until: Date().addingTimeInterval(1))
        if let rep = host.bitmapImageRepForCachingDisplay(in: host.bounds) {
            host.cacheDisplay(in: host.bounds, to: rep)
            try? rep.representation(using: .png, properties: [:])?
                .write(to: directory.appendingPathComponent("\(name).png"))
        }
        window.close()
    }
}
