import Foundation

public struct MacModel: Identifiable, Equatable, Sendable {
    public let id: String
    public let name: String
}

/// Identifiants publiés par Apple (pages « Identifier votre MacBook Air / Pro »,
/// support.apple.com/102869 et /108052). Un identifiant absent est signalé comme inconnu.
public enum MacCatalog {
    public static let models: [MacModel] = [
        MacModel(id: "MacBookAir10,1", name: "MacBook Air 13\" M1 (2020)"),
        MacModel(id: "Mac14,2", name: "MacBook Air 13\" M2 (2022)"),
        MacModel(id: "Mac14,15", name: "MacBook Air 15\" M2 (2023)"),
        MacModel(id: "Mac15,12", name: "MacBook Air 13\" M3 (2024)"),
        MacModel(id: "Mac15,13", name: "MacBook Air 15\" M3 (2024)"),
        MacModel(id: "Mac16,12", name: "MacBook Air 13\" M4 (2025)"),
        MacModel(id: "Mac16,13", name: "MacBook Air 15\" M4 (2025)"),
        MacModel(id: "Mac17,3", name: "MacBook Air 13\" M5"),
        MacModel(id: "Mac17,4", name: "MacBook Air 15\" M5"),
        MacModel(id: "MacBookPro17,1", name: "MacBook Pro 13\" M1 (2020)"),
        MacModel(id: "MacBookPro18,3", name: "MacBook Pro 14\" (2021)"),
        MacModel(id: "MacBookPro18,4", name: "MacBook Pro 14\" (2021)"),
        MacModel(id: "MacBookPro18,1", name: "MacBook Pro 16\" (2021)"),
        MacModel(id: "MacBookPro18,2", name: "MacBook Pro 16\" (2021)"),
        MacModel(id: "Mac14,7", name: "MacBook Pro 13\" M2 (2022)"),
        MacModel(id: "Mac14,5", name: "MacBook Pro 14\" (2023)"),
        MacModel(id: "Mac14,9", name: "MacBook Pro 14\" (2023)"),
        MacModel(id: "Mac14,6", name: "MacBook Pro 16\" (2023)"),
        MacModel(id: "Mac14,10", name: "MacBook Pro 16\" (2023)"),
        MacModel(id: "Mac15,3", name: "MacBook Pro 14\" (nov. 2023)"),
        MacModel(id: "Mac15,6", name: "MacBook Pro 14\" (nov. 2023)"),
        MacModel(id: "Mac15,8", name: "MacBook Pro 14\" (nov. 2023)"),
        MacModel(id: "Mac15,10", name: "MacBook Pro 14\" (nov. 2023)"),
        MacModel(id: "Mac15,7", name: "MacBook Pro 16\" (nov. 2023)"),
        MacModel(id: "Mac15,9", name: "MacBook Pro 16\" (nov. 2023)"),
        MacModel(id: "Mac15,11", name: "MacBook Pro 16\" (nov. 2023)"),
        MacModel(id: "Mac16,1", name: "MacBook Pro 14\" (2024)"),
        MacModel(id: "Mac16,6", name: "MacBook Pro 14\" (2024)"),
        MacModel(id: "Mac16,8", name: "MacBook Pro 14\" (2024)"),
        MacModel(id: "Mac16,5", name: "MacBook Pro 16\" (2024)"),
        MacModel(id: "Mac16,7", name: "MacBook Pro 16\" (2024)"),
        MacModel(id: "Mac17,2", name: "MacBook Pro 14\" M5"),
        MacModel(id: "Mac17,7", name: "MacBook Pro 14\" M5 Pro/Max"),
        MacModel(id: "Mac17,9", name: "MacBook Pro 14\" M5 Pro/Max"),
        MacModel(id: "Mac17,6", name: "MacBook Pro 16\" M5 Pro/Max"),
        MacModel(id: "Mac17,8", name: "MacBook Pro 16\" M5 Pro/Max"),
    ]

    public static func name(for identifier: String) -> String? {
        models.first { $0.id == identifier }?.name
    }
}
