import SwiftUI

struct HardwareView: View {
    @EnvironmentObject var model: AppModel

    var body: some View {
        Page {
            ManualCard(id: .screen, instructions: "Plein écran rouge, vert, bleu, noir, blanc et dégradés. Cherchez pixels morts, taches, fuites de lumière ; réglez la luminosité au minimum puis au maximum. Clic ou flèches pour changer, Échap pour quitter.") {
                Button("Lancer le test d'écran") { ScreenTest.shared.start() }
            }
            ManualCard(id: .keyboard, instructions: "Pressez chaque touche : elle devient verte. Pour F1–F12, maintenez fn. Vérifiez que les inscriptions correspondent à un clavier AZERTY.") {
                Expandable(title: "Test du clavier") { KeyboardTestView() }
            }
            ManualCard(id: .trackpad, instructions: "Déplacez le pointeur sur toute la zone, cliquez, clic secondaire, défilez, pincez, faites pivoter, appuyez fort (Force Touch).") {
                Expandable(title: "Test du trackpad") { TrackpadTestView() }
            }
            ManualCard(id: .ports, instructions: "Branchez une clé ou un accessoire sur CHAQUE port USB-C, un par un : il doit apparaître ci-dessous. Vérifiez aussi la prise casque.") {
                PortsView()
            }
            ManualCard(id: .charging, instructions: "Branchez le chargeur sur MagSafe (voyant orange ou vert), puis sur chaque port USB-C. La charge doit être détectée à chaque fois.") {
                ChargingView()
            }
            ManualCard(id: .physical, instructions: "Charnières (l'écran tient sans jeu), coque (chocs, torsion, batterie gonflée), vis (absence de traces d'ouverture), pieds, chargeur et câble, propreté des ports, indices de liquide.")

            if model.mode == .full {
                ManualCard(id: .speakers, instructions: "Volume modéré. Écoutez chaque côté : aucun grésillement.") { SpeakerTestView() }
                ManualCard(id: .microphone, instructions: "Parlez : la jauge doit bouger. Aucun son n'est enregistré.") { MicrophoneTestView() }
                ManualCard(id: .camera, instructions: "Aperçu local uniquement, rien n'est enregistré. Vérifiez netteté et taches.") { CameraTestView() }
                ManualCard(id: .wifi, instructions: "Vérifiez la détection, puis connectez-vous à un réseau (partage de connexion) et ouvrez une page.") { WiFiTestView() }
                ManualCard(id: .bluetooth, instructions: "Vérifiez la détection, puis associez un appareil (écouteurs, souris) avec l'accord du vendeur.") { BluetoothTestView() }
                ManualCard(id: .touchID, instructions: "macOS vérifie un doigt déjà enregistré. Sinon, enregistrez le vôtre dans Réglages Système › Touch ID (à supprimer ensuite). Aucune empreinte n'est lue par l'application.") { TouchIDTestView() }
                diagnostics
            }
        }
    }

    private var diagnostics: some View {
        Card {
            HStack {
                Text("Diagnostic Apple (Apple Silicon)").font(.headline)
                Spacer()
                StatusBadge(status: model.result(.appleDiagnostics).status)
            }
            Text("""
                L'application ne lance ni ne simule ce diagnostic et ne redémarre rien.
                1. Exportez d'abord le rapport JSON sur la clé (onglet Rapport).
                2. Éteignez le Mac, débranchez les accessoires non nécessaires.
                3. Maintenez le bouton d'alimentation jusqu'aux options de démarrage.
                4. Maintenez Commande + D.
                5. Notez les codes affichés, puis redémarrez et relancez l'application.
                6. Accueil › Rapports › ouvrez le JSON › « Reprendre ce contrôle », puis saisissez les codes ici.
                """).font(.callout)
            TextField("Codes obtenus (ex. ADP000)", text: $model.diagnosticCodes).textFieldStyle(.roundedBorder)
            Text(model.result(.appleDiagnostics).note).font(.caption)
            Link("Procédure officielle Apple", destination: URL(string: "https://support.apple.com/fr-fr/102550")!)
        }
    }
}

struct Expandable<Content: View>: View {
    let title: String
    @ViewBuilder var content: Content
    @State private var open = false

    var body: some View {
        Button(open ? "Fermer : \(title)" : "Ouvrir : \(title)") { open.toggle() }
        if open { content }
    }
}
