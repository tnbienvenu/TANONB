# Rapport de validation — OPTI MAC CHECK 1.0.0

Date : 23 décembre 2026. Code construit : commit `a726d11`. Exécution CI : <https://github.com/tnbienvenu/TANONB/actions/runs/51339839306>.

DMG : `dist/OPTI_MAC_CHECK.dmg`, SHA-256 dans `dist/OPTI_MAC_CHECK.dmg.sha256`.

## Ce qui a été exécuté

| Vérification | Commande | Où | Résultat |
|---|---|---|---|
| 23 tests unitaires (données **simulées**) | `swift test` | macOS 15.8.3 (CI) et Linux, Swift 6.1 | 0 échec |
| Build Release universel (arm64 + x86_64) | `scripts/build_dmg.sh` | macOS 15.8.3, Xcode 16.4 | réussi |
| Somme, `hdiutil verify`, montage, `codesign --verify` | `scripts/verify_dmg.sh` | CI | voir `validation/` |
| Lancement depuis le DMG monté, auto-test, export PDF et JSON | idem | CI | voir `validation/` |
| Lancement par LaunchServices (actif après 8 s) | idem | CI | voir `validation/` |

Détails : `validation/statut.txt`, `validation/tests.log`, `validation/build.log`, `validation/macos-15/` (journal, rapport PDF/JSON, captures, formats réels des commandes).

**macOS 26 : le DMG livré n'y a pas été testé** (trois annulations GitHub, faute de runner). Seul le build précédent (`d59b84f`, sans la reprise de session) a réussi la même vérification sur macOS 26.7.3 : `validation/macos-26-build-precedent-d59b84f/`.

## Matériel réellement utilisé

Uniquement des **machines virtuelles** GitHub (`VirtualMac2,1`, puce « Apple M1 (Virtual) », 7 Go), sans batterie, caméra, trackpad ni clavier physiques.

- **Aucun essai sur le Mac M1 de l'acheteur.**
- **Aucun essai sur un MacBook Air M3**, ni sur M2, M4, M5 ou Intel.
- macOS 14 (version minimale visée) non testé à l'exécution.

Sur ces machines, le verdict « Défavorable » est le résultat attendu : elles ne correspondent pas à l'annonce M3 24/512.

## Non vérifié sur matériel réel

| Élément | Couverture actuelle | À faire sur votre M1 |
|---|---|---|
| Santé, cycles, charge, température de batterie | données simulées | comparer avec Réglages Système › Batterie et Informations système › Alimentation |
| SMART et capacité d'un SSD Apple (NVMe) | données simulées (la VM n'en publie pas) | Stockage : « Verified » et capacité nominale correcte |
| Écran plein écran, clavier, trackpad | compilés, affichage capturé pour clavier et trackpad | exécuter chaque test, vérifier en particulier la touche `@ #` et `< >` |
| Haut-parleurs, micro, caméra, Touch ID, Wi-Fi, Bluetooth | compilés ; son de test généré et lisible | ouvrir chaque test, accepter puis refuser une permission |
| Ports USB, détection de charge | compilés | brancher une clé et le chargeur |
| Verrouillage d'activation **activé**, MDM présent | données simulées | sur votre Mac, avec Localiser activé, le statut doit être « Activé » |
| Export via la fenêtre « Enregistrer » | le moteur PDF/JSON est testé, pas la fenêtre | exporter sur la clé USB |
| Reprise après redémarrage | aller-retour JSON testé | exporter, fermer, rouvrir, reprendre |
| Ouverture avec Gatekeeper | `spctl` refuse (attendu) | suivre « Premier lancement » du README depuis la clé |

## Signature

Signature ad hoc avec « hardened runtime ». Aucun certificat Developer ID : **pas de notarisation**, version de test. Gatekeeper n'est ni désactivé ni contourné.

## Écarts par rapport à la demande

- Santé batterie et SMART non publiés : le verdict reste « incomplet », sans saisie manuelle de substitution.
- La détection des ports ne couvre que l'USB ; Thunderbolt et prise casque sont vérifiés par l'opérateur.
- Les tests unitaires se lancent par `swift test` (ou `Package.swift` dans Xcode), pas depuis le projet `.xcodeproj`.
