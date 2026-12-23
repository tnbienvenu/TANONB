import SwiftUI
import AVFoundation
import CoreWLAN
import LocalAuthentication

// MARK: ports et charge

struct PortsView: View {
    @State private var devices: [String] = []
    @State private var seen: [String] = []
    private let timer = Timer.publish(every: 2, on: .main, in: .common).autoconnect()

    var body: some View {
        VStack(alignment: .leading) {
            Text("Connectés maintenant : " + (devices.isEmpty ? "aucun périphérique USB" : devices.joined(separator: ", ")))
            if !seen.isEmpty { Text("Vus pendant ce test : " + seen.joined(separator: ", ")).font(.caption) }
        }
        .onAppear(perform: refresh)
        .onReceive(timer) { _ in refresh() }
    }

    private func refresh() {
        devices = Registry.usbDevices()
        for d in devices where !seen.contains(d) { seen.append(d) }
    }
}

struct ChargingView: View {
    @State private var text = "Lecture…"
    private let timer = Timer.publish(every: 2, on: .main, in: .common).autoconnect()

    var body: some View {
        Text(text)
            .onAppear(perform: refresh)
            .onReceive(timer) { _ in refresh() }
    }

    private func refresh() {
        guard let props = Registry.batteryProperties() else {
            text = "Information de charge indisponible."
            return
        }
        var info = BatteryInfo()
        Parsers.mergeRegistry(props, into: &info)
        if info.chargerConnected == true {
            text = "Chargeur détecté" + (info.chargerWatts.map { " : \($0) W" } ?? "") + "."
        } else {
            text = "Aucun chargeur détecté."
        }
    }
}

// MARK: audio

struct SpeakerTestView: View {
    @State private var player: AVAudioPlayer?
    @State private var error = ""

    var body: some View {
        HStack {
            Button("Son à gauche") { play(pan: -1) }
            Button("Son à droite") { play(pan: 1) }
            Button("Les deux") { play(pan: 0) }
            Text(error).font(.caption)
        }
    }

    private func play(pan: Float) {
        do {
            let p = try AVAudioPlayer(data: Self.tone())
            p.pan = pan
            p.volume = 0.4
            p.play()
            player = p
            error = ""
        } catch {
            self.error = "Lecture impossible : \(error.localizedDescription)"
        }
    }

    /// Sinusoïde de 1,2 s générée en mémoire au format WAV 16 bits mono.
    static func tone(frequency: Double = 440, seconds: Double = 1.2, rate: Int = 44_100) -> Data {
        let count = Int(Double(rate) * seconds)
        var data = Data()
        func append<T: FixedWidthInteger>(_ v: T) { withUnsafeBytes(of: v.littleEndian) { data.append(contentsOf: $0) } }
        data.append(contentsOf: Array("RIFF".utf8)); append(UInt32(36 + count * 2))
        data.append(contentsOf: Array("WAVEfmt ".utf8)); append(UInt32(16))
        append(UInt16(1)); append(UInt16(1)); append(UInt32(rate)); append(UInt32(rate * 2))
        append(UInt16(2)); append(UInt16(16))
        data.append(contentsOf: Array("data".utf8)); append(UInt32(count * 2))
        for i in 0..<count {
            let fade = min(1, Double(min(i, count - i)) / 2000)
            append(Int16(sin(2 * .pi * frequency * Double(i) / Double(rate)) * 16_000 * fade))
        }
        return data
    }
}

final class MicrophoneMeter: ObservableObject {
    @Published var level: Double = 0
    @Published var message = ""
    @Published var running = false
    private var engine: AVAudioEngine?

    func start() {
        AVCaptureDevice.requestAccess(for: .audio) { granted in
            DispatchQueue.main.async {
                guard granted else {
                    self.message = "Accès au micro refusé : test indisponible."
                    return
                }
                self.run()
            }
        }
    }

    private func run() {
        let engine = AVAudioEngine()
        let input = engine.inputNode
        let format = input.outputFormat(forBus: 0)
        guard format.sampleRate > 0, format.channelCount > 0 else {
            message = "Aucune entrée audio disponible."
            return
        }
        // Seul le niveau efficace est calculé ; les échantillons ne sont ni copiés ni conservés.
        input.installTap(onBus: 0, bufferSize: 1024, format: format) { [weak self] buffer, _ in
            guard let samples = buffer.floatChannelData?[0], buffer.frameLength > 0 else { return }
            var sum: Float = 0
            for i in 0..<Int(buffer.frameLength) { sum += samples[i] * samples[i] }
            let db = 20 * log10(max(Double((sum / Float(buffer.frameLength)).squareRoot()), 0.000_01))
            DispatchQueue.main.async { self?.level = min(max((db + 60) / 60, 0), 1) }
        }
        do {
            try engine.start()
            self.engine = engine
            running = true
            message = "Écoute en cours (rien n'est enregistré)."
        } catch {
            message = "Micro indisponible : \(error.localizedDescription)"
        }
    }

    func stop() {
        engine?.inputNode.removeTap(onBus: 0)
        engine?.stop()
        engine = nil
        running = false
        level = 0
    }
}

struct MicrophoneTestView: View {
    @StateObject private var meter = MicrophoneMeter()

    var body: some View {
        VStack(alignment: .leading) {
            Button(meter.running ? "Arrêter" : "Démarrer l'écoute") {
                meter.running ? meter.stop() : meter.start()
            }
            ProgressView(value: meter.level).frame(width: 300)
            Text(meter.message).font(.caption)
        }
        .onDisappear { meter.stop() }
    }
}

// MARK: caméra

private struct CameraPreview: NSViewRepresentable {
    let session: AVCaptureSession

    func makeNSView(context: Context) -> NSView {
        let view = NSView()
        let layer = AVCaptureVideoPreviewLayer(session: session)
        layer.videoGravity = .resizeAspect
        view.layer = layer
        view.wantsLayer = true
        return view
    }

    func updateNSView(_ view: NSView, context: Context) {}
}

struct CameraTestView: View {
    @State private var session: AVCaptureSession?
    @State private var message = ""

    var body: some View {
        VStack(alignment: .leading) {
            Button(session == nil ? "Ouvrir l'aperçu" : "Fermer l'aperçu") {
                session == nil ? open() : close()
            }
            if let session { CameraPreview(session: session).frame(width: 420, height: 260) }
            Text(message).font(.caption)
        }
        .onDisappear(perform: close)
    }

    private func open() {
        AVCaptureDevice.requestAccess(for: .video) { granted in
            DispatchQueue.main.async {
                guard granted else {
                    message = "Accès à la caméra refusé : test indisponible."
                    return
                }
                let s = AVCaptureSession()
                guard let device = AVCaptureDevice.default(for: .video),
                      let input = try? AVCaptureDeviceInput(device: device), s.canAddInput(input) else {
                    message = "Aucune caméra détectée."
                    return
                }
                s.addInput(input)
                session = s
                message = "Caméra : \(device.localizedName)"
                DispatchQueue.global().async { s.startRunning() }
            }
        }
    }

    private func close() {
        let s = session
        session = nil
        DispatchQueue.global().async { s?.stopRunning() }
    }
}

// MARK: réseaux et Touch ID

struct WiFiTestView: View {
    @State private var text = ""

    var body: some View {
        Text(text).onAppear {
            if let interface = CWWiFiClient.shared().interface() {
                text = "Interface Wi-Fi \(interface.interfaceName ?? "") détectée, "
                    + (interface.powerOn() ? "activée." : "désactivée.")
            } else {
                text = "Aucune interface Wi-Fi détectée."
            }
        }
    }
}

struct BluetoothTestView: View {
    @State private var text = ""

    var body: some View {
        VStack(alignment: .leading) {
            Button("Détecter le contrôleur Bluetooth", action: detect)
            Text(text)
        }
    }

    private func detect() {
        text = "Recherche…"
        DispatchQueue.global().async {
            let data = Command.profilerFull("SPBluetoothDataType")
            // Seul l'état du contrôleur est lu ; les noms d'appareils sont ignorés.
            let root = data.flatMap { try? JSONSerialization.jsonObject(with: $0) as? [String: Any] }
            let controller = (root?["SPBluetoothDataType"] as? [[String: Any]])?.first?["controller_properties"] as? [String: Any]
            let state = controller?["controller_state"] as? String
            DispatchQueue.main.async {
                text = controller == nil ? "Contrôleur non publié ou accès refusé."
                    : "Contrôleur détecté, " + (state?.hasSuffix("on") == true ? "activé." : "désactivé.")
            }
        }
    }
}

struct TouchIDTestView: View {
    @State private var text = ""

    var body: some View {
        VStack(alignment: .leading) {
            Button("Vérifier avec Touch ID", action: verify)
            Text(text)
        }
    }

    private func verify() {
        let context = LAContext()
        var error: NSError?
        guard context.canEvaluatePolicy(.deviceOwnerAuthenticationWithBiometrics, error: &error) else {
            text = "Touch ID indisponible : \(error?.localizedDescription ?? "aucune empreinte enregistrée")."
            return
        }
        context.evaluatePolicy(.deviceOwnerAuthenticationWithBiometrics,
                               localizedReason: "tester le capteur Touch ID") { success, error in
            DispatchQueue.main.async {
                text = success ? "Empreinte reconnue par macOS. Validez le test ci-dessous."
                    : "Non reconnu ou annulé : \(error?.localizedDescription ?? "")"
            }
        }
    }
}
