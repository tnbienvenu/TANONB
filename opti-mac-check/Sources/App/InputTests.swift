import SwiftUI
import AppKit

// MARK: écran

/// Fenêtre plein écran au-dessus de tout, fermée par Échap.
final class ScreenTest {
    static let shared = ScreenTest()
    private var window: NSWindow?
    private var monitor: Any?
    private var index = 0

    private let pages: [AnyView] = [Color.red, .green, .blue, .black, .white]
        .map { AnyView($0) } + [
            AnyView(LinearGradient(colors: [.black, .white], startPoint: .leading, endPoint: .trailing)),
            AnyView(LinearGradient(colors: [.red, .yellow, .green, .cyan, .blue, .purple],
                                   startPoint: .leading, endPoint: .trailing)),
            AnyView(Color(white: 0.5)),
        ]

    private final class KeyableWindow: NSWindow {
        override var canBecomeKey: Bool { true }
    }

    func start() {
        guard window == nil, let screen = NSScreen.main else { return }
        index = 0
        let w = KeyableWindow(contentRect: screen.frame, styleMask: .borderless, backing: .buffered, defer: false)
        w.level = .screenSaver
        w.isReleasedWhenClosed = false
        window = w
        show()
        w.setFrame(screen.frame, display: true)
        w.makeKeyAndOrderFront(nil)
        monitor = NSEvent.addLocalMonitorForEvents(matching: [.keyDown, .leftMouseDown]) { [weak self] event in
            guard let self else { return event }
            if event.type == .keyDown && event.keyCode == 53 {
                self.stop()
            } else {
                let back = event.type == .keyDown && event.keyCode == 123
                self.index = (self.index + (back ? self.pages.count - 1 : 1)) % self.pages.count
                self.show()
            }
            return nil
        }
    }

    private func show() {
        window?.contentView = NSHostingView(rootView: pages[index].ignoresSafeArea())
    }

    private func stop() {
        if let monitor { NSEvent.removeMonitor(monitor) }
        monitor = nil
        window?.close()
        window = nil
    }
}

// MARK: clavier

private struct Key: Identifiable {
    let code: UInt16
    let label: String
    var width: CGFloat = 1
    var id: UInt16 { code }
}

/// Disposition ISO française, identifiée par codes matériels.
private let azertyRows: [[Key]] = [
    [Key(code: 53, label: "esc", width: 1.5), Key(code: 122, label: "F1"), Key(code: 120, label: "F2"),
     Key(code: 99, label: "F3"), Key(code: 118, label: "F4"), Key(code: 96, label: "F5"), Key(code: 97, label: "F6"),
     Key(code: 98, label: "F7"), Key(code: 100, label: "F8"), Key(code: 101, label: "F9"),
     Key(code: 109, label: "F10"), Key(code: 103, label: "F11"), Key(code: 111, label: "F12")],
    [Key(code: 10, label: "@ #"), Key(code: 18, label: "& 1"), Key(code: 19, label: "é 2"), Key(code: 20, label: "\" 3"),
     Key(code: 21, label: "' 4"), Key(code: 23, label: "( 5"), Key(code: 22, label: "§ 6"), Key(code: 26, label: "è 7"),
     Key(code: 28, label: "! 8"), Key(code: 25, label: "ç 9"), Key(code: 29, label: "à 0"), Key(code: 27, label: ") °"),
     Key(code: 24, label: "- _"), Key(code: 51, label: "⌫", width: 1.5)],
    [Key(code: 48, label: "⇥", width: 1.5), Key(code: 12, label: "A"), Key(code: 13, label: "Z"), Key(code: 14, label: "E"),
     Key(code: 15, label: "R"), Key(code: 17, label: "T"), Key(code: 16, label: "Y"), Key(code: 32, label: "U"),
     Key(code: 34, label: "I"), Key(code: 31, label: "O"), Key(code: 35, label: "P"), Key(code: 33, label: "^ ¨"),
     Key(code: 30, label: "$ *"), Key(code: 36, label: "↩")],
    [Key(code: 57, label: "⇪", width: 1.8), Key(code: 0, label: "Q"), Key(code: 1, label: "S"), Key(code: 2, label: "D"),
     Key(code: 3, label: "F"), Key(code: 5, label: "G"), Key(code: 4, label: "H"), Key(code: 38, label: "J"),
     Key(code: 40, label: "K"), Key(code: 37, label: "L"), Key(code: 41, label: "M"), Key(code: 39, label: "ù %"),
     Key(code: 42, label: "` £")],
    [Key(code: 56, label: "⇧", width: 1.3), Key(code: 50, label: "< >"), Key(code: 6, label: "W"), Key(code: 7, label: "X"),
     Key(code: 8, label: "C"), Key(code: 9, label: "V"), Key(code: 11, label: "B"), Key(code: 45, label: "N"),
     Key(code: 46, label: ", ?"), Key(code: 43, label: "; ."), Key(code: 47, label: ": /"), Key(code: 44, label: "= +"),
     Key(code: 60, label: "⇧", width: 2)],
    [Key(code: 63, label: "fn"), Key(code: 59, label: "⌃"), Key(code: 58, label: "⌥"), Key(code: 55, label: "⌘", width: 1.3),
     Key(code: 49, label: "espace", width: 5), Key(code: 54, label: "⌘", width: 1.3), Key(code: 61, label: "⌥"),
     Key(code: 123, label: "←"), Key(code: 126, label: "↑"), Key(code: 125, label: "↓"), Key(code: 124, label: "→")],
]

struct KeyboardTestView: View {
    @State private var pressed: Set<UInt16> = []
    @State private var monitor: Any?

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            ForEach(Array(azertyRows.enumerated()), id: \.offset) { _, row in
                HStack(spacing: 4) {
                    ForEach(row) { key in
                        let done = pressed.contains(key.code)
                        Text(done ? "✓ " + key.label : key.label)
                            .font(.caption)
                            .lineLimit(1)
                            .minimumScaleFactor(0.6)
                            .frame(width: 40 * key.width + 4 * (key.width - 1), height: 30)
                            .background(done ? Color.green.opacity(0.45) : Color.gray.opacity(0.18),
                                        in: RoundedRectangle(cornerRadius: 5))
                    }
                }
            }
            let total = azertyRows.joined().count
            Text("\(pressed.count) touche(s) détectée(s) sur \(total). La touche Touch ID n'est pas testable ici.")
                .font(.caption)
            Button("Réinitialiser") { pressed = [] }
        }
        .onAppear {
            // Les touches sont absorbées pendant le test (Cmd+Tab reste géré par le système).
            monitor = NSEvent.addLocalMonitorForEvents(matching: [.keyDown, .flagsChanged]) { event in
                // La saisie d'une remarque reste possible pendant le test.
                if NSApp.keyWindow?.firstResponder is NSTextView { return event }
                pressed.insert(event.keyCode)
                return event.type == .keyDown ? nil : event
            }
        }
        .onDisappear {
            if let monitor { NSEvent.removeMonitor(monitor) }
            monitor = nil
        }
    }
}

// MARK: trackpad

private enum Gesture: String, CaseIterable {
    case move = "Déplacement"
    case click = "Clic"
    case secondary = "Clic secondaire"
    case drag = "Glisser"
    case scroll = "Défilement 2 doigts"
    case magnify = "Pincement"
    case rotate = "Rotation"
    case force = "Clic appuyé"
}

private final class TrackpadNSView: NSView {
    var onGesture: ((Gesture) -> Void)?
    var onPoint: ((CGPoint) -> Void)?

    override var isFlipped: Bool { true }
    override var acceptsFirstResponder: Bool { true }

    override func updateTrackingAreas() {
        super.updateTrackingAreas()
        trackingAreas.forEach(removeTrackingArea)
        addTrackingArea(NSTrackingArea(rect: bounds, options: [.mouseMoved, .activeInKeyWindow], owner: self))
    }

    private func report(_ gesture: Gesture, _ event: NSEvent) {
        onGesture?(gesture)
        let p = convert(event.locationInWindow, from: nil)
        if bounds.width > 0, bounds.height > 0 {
            onPoint?(CGPoint(x: p.x / bounds.width, y: p.y / bounds.height))
        }
    }

    override func mouseMoved(with event: NSEvent) { report(.move, event) }
    override func mouseDown(with event: NSEvent) { report(.click, event) }
    override func mouseDragged(with event: NSEvent) { report(.drag, event) }
    override func rightMouseDown(with event: NSEvent) { report(.secondary, event) }
    override func scrollWheel(with event: NSEvent) { onGesture?(.scroll) }
    override func magnify(with event: NSEvent) { onGesture?(.magnify) }
    override func rotate(with event: NSEvent) { onGesture?(.rotate) }
    override func pressureChange(with event: NSEvent) { if event.stage >= 2 { onGesture?(.force) } }
}

private struct TrackpadSurface: NSViewRepresentable {
    let onGesture: (Gesture) -> Void
    let onPoint: (CGPoint) -> Void

    func makeNSView(context: Context) -> TrackpadNSView {
        let view = TrackpadNSView()
        view.onGesture = onGesture
        view.onPoint = onPoint
        return view
    }

    func updateNSView(_ view: TrackpadNSView, context: Context) {}
}

struct TrackpadTestView: View {
    private let columns = 10
    private let rows = 5
    @State private var done: Set<Gesture> = []
    @State private var cells: Set<Int> = []

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            ZStack {
                Canvas { context, size in
                    let w = size.width / CGFloat(columns), h = size.height / CGFloat(rows)
                    for i in 0..<(columns * rows) {
                        let rect = CGRect(x: CGFloat(i % columns) * w, y: CGFloat(i / columns) * h, width: w, height: h)
                            .insetBy(dx: 2, dy: 2)
                        context.fill(Path(rect), with: .color(cells.contains(i) ? .green.opacity(0.45) : .gray.opacity(0.18)))
                    }
                }
                TrackpadSurface(onGesture: { done.insert($0) }, onPoint: { p in
                    let x = min(max(Int(p.x * CGFloat(columns)), 0), columns - 1)
                    let y = min(max(Int(p.y * CGFloat(rows)), 0), rows - 1)
                    cells.insert(y * columns + x)
                })
            }
            .frame(height: 220)
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 170), alignment: .leading)], alignment: .leading) {
                ForEach(Gesture.allCases, id: \.self) { g in
                    Label(g.rawValue, systemImage: done.contains(g) ? "checkmark.circle.fill" : "circle.dashed")
                }
            }
            Text("Zones couvertes : \(cells.count) / \(columns * rows). Les gestes à 3 ou 4 doigts (Mission Control) se vérifient sur le Bureau.")
                .font(.caption)
            Button("Réinitialiser") { done = []; cells = [] }
        }
    }
}
