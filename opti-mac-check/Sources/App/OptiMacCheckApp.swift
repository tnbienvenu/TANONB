import SwiftUI
import AppKit

final class AppDelegate: NSObject, NSApplicationDelegate {
    func applicationShouldTerminateAfterLastWindowClosed(_ sender: NSApplication) -> Bool { true }

    func applicationDidFinishLaunching(_ notification: Notification) {
        let arguments = CommandLine.arguments
        if let i = arguments.firstIndex(of: "--self-test"), arguments.count > i + 1 {
            SelfTest.run(outputDirectory: URL(fileURLWithPath: arguments[i + 1]))
        }
    }
}

@main
struct OptiMacCheckApp: App {
    @NSApplicationDelegateAdaptor(AppDelegate.self) private var delegate
    @StateObject private var model = AppModel()

    var body: some Scene {
        Window("OPTI MAC CHECK", id: "main") {
            RootView()
                .environmentObject(model)
                .frame(minWidth: 880, minHeight: 580)
        }
        .defaultSize(width: 1040, height: 700)
    }
}
