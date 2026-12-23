// swift-tools-version:5.9
// Paquet des tests unitaires : `swift test` (macOS ou Linux).
// L'application elle-même se construit avec OptiMacCheck.xcodeproj.
import PackageDescription

let package = Package(
    name: "OptiCore",
    platforms: [.macOS(.v14)],
    targets: [
        .target(name: "OptiCore"),
        .testTarget(name: "OptiCoreTests", dependencies: ["OptiCore"], resources: [.copy("Fixtures")]),
    ]
)
