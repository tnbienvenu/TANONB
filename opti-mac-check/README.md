# OPTI MAC CHECK

Application macOS (SwiftUI) pour vérifier un MacBook neuf, d'occasion ou reconditionné avant achat. Hors ligne, en lecture seule, sans installation.

> **Version de test** : signée « ad hoc », **non notarisée** (pas de certificat Developer ID). Voir « Premier lancement ».

## Utilisation

1. Copiez `dist/OPTI_MAC_CHECK.dmg` sur une clé USB (format APFS, Mac OS étendu ou exFAT).
2. Sur le Mac à contrôler : ouvrez le DMG, puis « OPTI MAC CHECK ».
3. Choisissez **Contrôle rapide** ou **Contrôle complet**.
4. Onglet Configuration : saisissez l'annonce (bouton « Préremplir : Air M3 13" 24/512 » : MacBook Air M3 13,6" 2024, 24 Go, 512 Go, batterie 97 %, 49 cycles, AZERTY).
5. Validez les tests à la main. Rien n'est « réussi » sans preuve automatique ou clic explicite.
6. Onglet Rapport : exportez PDF et JSON **sur la clé**, avant que le vendeur efface le Mac.

La session n'est pas enregistrée automatiquement. Avant de fermer l'application ou de redémarrer (diagnostic Apple), exportez le JSON sur la clé. Ensuite : Accueil › Rapports › ouvrir le JSON › « Reprendre ce contrôle ». La reprise refait le relevé automatique et n'est acceptée que sur le même Mac.

### Premier lancement (application non notarisée)

macOS peut refuser l'ouverture. Procédure officielle, avec l'accord du propriétaire : Réglages Système › Confidentialité et sécurité › « Ouvrir quand même » (mot de passe administrateur requis). Ne désactivez pas Gatekeeper. **Répétez la procédure à l'avance sur votre propre Mac**, et prévenez le vendeur qu'un mot de passe administrateur peut être demandé.

## Verdict

| Verdict | Règle |
|---|---|
| Défavorable | Au moins un contrôle non conforme critique : verrouillage d'activation, MDM, divergence modèle/puce/RAM/SSD, batterie < 80 % ou signalée, SMART défaillant, code de diagnostic autre qu'ADP000, échec d'un test essentiel |
| Contrôle incomplet | Aucun échec critique, mais un contrôle essentiel n'est pas fait ou pas lisible |
| Favorable sous réserves | Contrôles essentiels faits, au moins une anomalie |
| Favorable | Contrôles essentiels faits, aucune anomalie. Les contrôles secondaires non faits restent listés |

Essentiels : modèle, puce, mémoire, SSD, santé et cycles de batterie, SMART, verrouillage d'activation, MDM, réinitialisation par le vendeur, écran, clavier, trackpad, ports, charge, inspection physique. Sans valeurs annoncées, les comparaisons restent « non exécutées » : verdict incomplet.

Tolérances : santé ± 2 points, cycles ± 5.

## Limites

- « Aucun indice détecté » ne veut pas dire « absence garantie » : une inscription Apple Business ou un verrouillage côté serveur peuvent ne pas être visibles. Seule la configuration après effacement par le vendeur le montre.
- Le verrouillage d'activation vient de `system_profiler`. Tant que le compte du vendeur est connecté avec Localiser, il est « activé » : c'est normal avant la réinitialisation, et le verdict reste défavorable jusqu'à sa désactivation.
- Capacité SSD : le contrôleur publie des octets ; la capacité commerciale est déduite (± 8 %).
- Température et capacités en mAh viennent de clés IORegistry non documentées : indicatives.
- L'origine des pièces (batterie, écran) n'est pas certifiable. Sur un Mac où le vendeur vous laisse faire, comparez avec Réglages Système › Général › Informations.
- Le clavier ne capte ni la touche Touch ID ni Cmd+Tab ; F1–F12 nécessitent `fn`.
- Ports : la détection couvre l'USB. Un écran ou un accessoire Thunderbolt se vérifie à l'œil.
- Lancée sur le Mac du vendeur, l'application n'installe rien ; macOS peut néanmoins garder de petites traces (préférences de fenêtre, journaux, autorisations caméra/micro).

## Confidentialité

Aucun réseau, aucune télémétrie, aucun compte, aucun droit administrateur demandé par l'application. Numéro de série masqué à l'écran et dans les rapports. Caméra et micro demandés seulement à l'ouverture de leur test ; rien n'est enregistré. Le seul fichier écrit sans « Enregistrer sous » est le fichier temporaire du benchmark, dans le dossier que vous choisissez, supprimé aussitôt. Les liens Apple ne s'ouvrent que sur clic.

## Compiler

Prérequis : macOS avec Xcode 16 ou plus récent.

```bash
cd opti-mac-check
swift test                      # tests unitaires (données simulées)
scripts/build_dmg.sh            # dist/OPTI_MAC_CHECK.dmg + .sha256 (arm64 + x86_64)
scripts/verify_dmg.sh out       # somme, image, signature, auto-test, export PDF, lancement
```

Dans Xcode : ouvrir `OptiMacCheck.xcodeproj` (application) ou `Package.swift` (tests).

Avec un compte Apple Developer :

```bash
DEVELOPER_ID="Developer ID Application: Nom (TEAMID)" NOTARY_PROFILE=mon-profil scripts/build_dmg.sh
```

La CI (`.github/workflows/opti-mac-check.yml`) exécute ces scripts sur macOS 15, rejoue le DMG sur macOS 26, puis dépose le DMG et les preuves dans `dist/` et `validation/`.

## Organisation

| Dossier | Contenu |
|---|---|
| `Sources/OptiCore` | Modèles, parseurs, comparaisons, verdict, rapport (Foundation seul) |
| `Sources/App` | Interface SwiftUI, relevé, tests interactifs, PDF, auto-test |
| `Tests` | Tests unitaires et données simulées |
| `scripts`, `Support` | Build du DMG, vérification, Info.plist, autorisations |

## Références Apple

[Diagnostic](https://support.apple.com/fr-ca/102550) · [102888](https://support.apple.com/fr-fr/102888) · [102541](https://support.apple.com/fr-fr/102541) · [102664](https://support.apple.com/fr-fr/102664) · [Ouvrir des apps en sécurité](https://support.apple.com/fr-fr/102445) · [Notarisation](https://developer.apple.com/documentation/security/notarizing-macos-software-before-distribution)
