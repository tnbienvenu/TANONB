# RAZR MESSAGES 1.0.0 (version de test)

Application SMS/MMS Android native (Kotlin, Compose), en français, visant le Motorola Razr 50s. minSdk 29, sans serveur
ni permission Internet. Projet indépendant de CardioSuivi (à la racine du dépôt), non affilié à Motorola ni à Apple.

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleRecette   # JDK 17+, SDK Android 36
```

- [Installation et retour arrière](docs/INSTALLATION.md)
- [Rapport de recette](docs/RAPPORT_RECETTE.md)

## Architecture
| Paquet | Rôle |
|---|---|
| `core` | Modèles et règles pures : numéros +225, recherche, filtres, favoris, choix SIM, états multi-segments |
| `mms` | Codec PDU MMS écrit pour l'application (Android n'en publie pas) |
| `data` | `MessageStore` (téléphone ou démonstration), Room pour les seules métadonnées, préférences |
| `telephony` | Rôle SMS, fournisseur système, envoi, réception, MMS, contacts |
| `notify`, `ui` | Notifications avec réponse rapide, écrans Compose |

Écarts avec le cahier des charges : module unique ; injection et navigation manuelles ; `SharedPreferences` au lieu de DataStore.

## Lots
| Lot | État |
|---|---|
| 0 Socle | Fait |
| 1 Rôle SMS et SMS | Fait, vérifié sur émulateur |
| 2 Interface | Écrit, vérifié en partie |
| 3 Double SIM et MMS | Écrit, **jamais testé avec un opérateur** |
| 4 Corbeille, indésirables, réglages | Écrit, non testé. Sauvegarde locale optionnelle non faite |
| 5 Adaptation Razr | Deux panneaux et petite fenêtre écrits, non testés. Pas de gestion de la charnière |
| 6 Recette réelle et signature | À faire par le propriétaire |

## Limites connues
- Réponse aux conversations de groupe non prise en charge ; un MMS de groupe reçu est classé sous l'expéditeur.
- Accusés de remise : SMS seulement, sur option. RCS et iMessage exclus.
- Recherche et liste relisent tout l'historique : à mesurer sur un gros volume.
- Messages reçus marqués avec la SIM telle que fournie par Android ; à vérifier en double SIM.
