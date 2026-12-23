import SwiftUI
import AppKit

struct ConfigurationView: View {
    @EnvironmentObject var model: AppModel
    @State private var showSerial = false

    var body: some View {
        Page {
            Card {
                HStack {
                    Text("Caractéristiques annoncées par le vendeur").font(.headline)
                    Spacer()
                    Button("Préremplir : Air M3 13\" 24/512") { model.expected = .airM3Listing }
                    Button("Vider") { model.expected = ExpectedSpecs() }
                }
                Text("Valeurs déclarées, jamais considérées comme vérifiées.")
                    .font(.caption).foregroundStyle(.secondary)
                Form {
                    Picker("Modèle", selection: $model.expected.modelIdentifier) {
                        Text("Non renseigné").tag(String?.none)
                        ForEach(MacCatalog.models) { m in
                            Text("\(m.name) — \(m.id)").tag(String?.some(m.id))
                        }
                    }
                    TextField("Puce (ex. Apple M3)", text: $model.expected.chip)
                    TextField("Mémoire (Go)", value: $model.expected.ramGB, format: .number)
                    TextField("SSD (Go ; 1 To = 1000)", value: $model.expected.ssdGB, format: .number.grouping(.never))
                    TextField("Santé batterie (%)", value: $model.expected.batteryHealthPercent, format: .number)
                    TextField("Cycles", value: $model.expected.batteryCycles, format: .number)
                    TextField("Clavier (ex. AZERTY)", text: $model.expected.keyboard)
                    TextField("Prix proposé (FCFA, facultatif)", value: $model.expected.priceFCFA, format: .number)
                }
            }
            ForEach([CheckID.model, .chip, .ram, .ssd], id: \.self) { ResultCard(result: model.result($0)) }
            identity
        }
    }

    private var identity: some View {
        let h = model.snapshot?.hardware
        return Card {
            Text("Identité détectée").font(.headline)
            row("Modèle", h?.modelName)
            row("Identifiant", h?.modelIdentifier)
            row("Référence commerciale", h?.modelNumber)
            row("Cœurs CPU (total:performance:efficacité)", h?.cores)
            row("GPU", model.snapshot?.gpu)
            row("Architecture", model.snapshot?.architecture)
            row("Système", model.snapshot?.osVersion)
            HStack {
                row("Numéro de série", showSerial ? h?.serial : Privacy.maskSerial(h?.serial))
                if h?.serial != nil {
                    Button(showSerial ? "Masquer" : "Afficher") { showSerial.toggle() }.buttonStyle(.link)
                }
            }
        }
    }

    private func row(_ label: String, _ value: String?) -> some View {
        Text("\(label) : \(value ?? "indisponible")").textSelection(.enabled)
    }
}

struct BatteryView: View {
    @EnvironmentObject var model: AppModel

    var body: some View {
        let b = model.snapshot?.battery
        return Page {
            ForEach([CheckID.batteryHealth, .batteryCycles, .batteryTemperature], id: \.self) {
                ResultCard(result: model.result($0))
            }
            Card {
                Text("Mesures brutes").font(.headline)
                if let date = model.snapshot?.date {
                    Text("Relevé le \(date.formatted(date: .abbreviated, time: .standard))").font(.caption)
                }
                Text("Niveau de charge actuel (n'est pas la santé) : \(b?.chargePercent.map { "\($0) %" } ?? "indisponible")")
                Text("Chargeur : \(b?.chargerConnected.map { $0 ? "connecté" : "non connecté" } ?? "indisponible")")
                Text("Puissance du chargeur : \(b?.chargerWatts.map { "\($0) W" } ?? "indisponible")")
                Text("En charge : \(b?.isCharging.map { $0 ? "oui" : "non" } ?? "indisponible")")
                Text("Capacité nominale / conception (IORegistry) : "
                     + "\(b?.nominalCapacity_mAh.map(String.init) ?? "?") / \(b?.designCapacity_mAh.map(String.init) ?? "?") mAh"
                     + (b?.rawCapacityRatioPercent.map { " (≈ \($0) %)" } ?? ""))
                Text("La valeur officielle est la « capacité maximale » de macOS ; le ratio brut peut différer et varier.")
                    .font(.caption).foregroundStyle(.secondary)
            }
        }
    }
}

struct StorageView: View {
    @EnvironmentObject var model: AppModel
    @State private var running = false
    @State private var readResult = ""
    @State private var writeResult = ""
    @State private var megabytes = 256

    var body: some View {
        let s = model.snapshot
        return Page {
            ResultCard(result: model.result(.smart))
            ResultCard(result: model.result(.ssd))
            Card {
                Text("Disques et volume").font(.headline)
                ForEach(Array((s?.disks ?? []).enumerated()), id: \.offset) { _, d in
                    Text("\(d.model) (\(d.bsdName ?? "?")) — \(d.sizeBytes.map(Capacity.go) ?? "taille inconnue") — SMART : \(d.smartStatus ?? "non publié")")
                }
                Text("Volume de données : \(bytes(s?.volumeTotalBytes)) au total, \(bytes(s?.volumeFreeBytes)) disponibles")
                if let total = s?.volumeTotalBytes, let free = s?.volumeFreeBytes {
                    Text("Utilisé : \(Capacity.go(max(total - free, 0)))")
                }
                Text("Système de fichiers : \(s?.filesystem ?? "indisponible")")
            }
            Card {
                Text("Test de lecture (aucune écriture)").font(.headline)
                Text("Lit jusqu'à 512 Mo de fichiers système de macOS.").font(.callout)
                Button("Lancer le test de lecture") {
                    run($readResult) { try Benchmark.readTest() }
                }
                .disabled(running)
                Text(readResult).textSelection(.enabled)
            }
            Card {
                Text("Benchmark facultatif lecture / écriture").font(.headline)
                Text("Crée un fichier temporaire dans le dossier que vous choisissez (avec l'accord du vendeur), puis le supprime. Choisissez un dossier du disque interne, pas la clé USB.")
                    .font(.callout)
                HStack {
                    Picker("Taille", selection: $megabytes) {
                        ForEach([128, 256, 512, 1024], id: \.self) { Text("\($0) Mo").tag($0) }
                    }
                    .frame(width: 180)
                    Button("Choisir un dossier et lancer…", action: chooseFolder).disabled(running)
                }
                Text(writeResult).textSelection(.enabled)
            }
            if running { ProgressView("Test en cours…") }
        }
    }

    private func bytes(_ v: Int64?) -> String { v.map(Capacity.go) ?? "indisponible" }

    private func chooseFolder() {
        let panel = NSOpenPanel()
        panel.canChooseDirectories = true
        panel.canChooseFiles = false
        panel.prompt = "Autoriser le test ici"
        panel.message = "Un fichier temporaire de \(megabytes) Mo sera écrit, relu puis supprimé."
        guard panel.runModal() == .OK, let folder = panel.url else { return }
        let size = megabytes
        run($writeResult) { try Benchmark.writeReadTest(in: folder, megabytes: size) }
    }

    private func run(_ output: Binding<String>, _ work: @escaping () throws -> String) {
        running = true
        output.wrappedValue = ""
        DispatchQueue.global(qos: .userInitiated).async {
            let text: String
            do { text = try work() } catch { text = "Échec : \(error.localizedDescription)" }
            DispatchQueue.main.async {
                output.wrappedValue = text
                running = false
            }
        }
    }
}

struct SecurityView: View {
    @EnvironmentObject var model: AppModel

    var body: some View {
        Page {
            ForEach([CheckID.activationLock, .mdm, .fileVault, .sip, .secureBoot], id: \.self) {
                ResultCard(result: model.result($0))
            }
            ManualCard(id: .sellerReset, instructions: """
                Obligatoire avant de payer, devant vous :
                1. Le vendeur désactive Localiser et se déconnecte de son compte Apple (Réglages Système).
                2. Il efface lui-même le Mac (Réglages Système › Général › Transférer ou réinitialiser › Effacer contenu et réglages).
                3. Vous poursuivez la configuration avec une connexion Internet.
                Si un ancien compte est demandé ou si « Gestion à distance » apparaît : cliquez « Bloqué » et n'achetez pas.
                Ensuite, relancez OPTI MAC CHECK depuis la clé. Exportez le rapport AVANT l'effacement.
                """)
            ManualCard(id: .coverage, instructions: "Vérifiez le numéro de série sur le site d'Apple (connexion requise, saisie par vous). Ce n'est pas une preuve de propriété.") {
                HStack {
                    Link("Ouvrir checkcoverage.apple.com", destination: URL(string: "https://checkcoverage.apple.com/")!)
                    Button("Copier le numéro de série") {
                        guard let serial = model.snapshot?.hardware?.serial else { return }
                        NSPasteboard.general.clearContents()
                        NSPasteboard.general.setString(serial, forType: .string)
                        model.message = "Numéro de série copié dans le presse-papiers. Videz-le après usage."
                    }
                    .disabled(model.snapshot?.hardware?.serial == nil)
                }
            }
            ManualCard(id: .proofOfPurchase, instructions: "Demandez la facture d'origine et comparez le numéro de série avec celui du Mac et de la boîte.")
        }
    }
}
