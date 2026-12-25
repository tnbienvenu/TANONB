# Recette — RAZR MESSAGES 1.0.0-test

Exécutée le 25/12/2026 (UTC) sur émulateur Android 14 (API 34, x86_64, sans accélération matérielle), avec des données fictives.
**Aucun test n'a été fait sur un Motorola Razr 50s ni avec une carte SIM réelle.** La version n'est pas prête à remplacer
votre messagerie. Détail des 56 cas : [RECETTE_RESULTATS.csv](RECETTE_RESULTATS.csv).

Tests unitaires : 12 réussis (règles, codec MMS, entrées corrompues). Lint : sans erreur.

## Défauts trouvés sur émulateur et corrigés

| Défaut | Correction | Revérifié |
|---|---|---|
| Écran d'accueil bloqué sur « refusé » alors que le rôle venait d'être accordé | Nouvelles vérifications après le dialogue et au retour du focus | Non rejoué après la dernière retouche |
| Caractères perdus lors d'une saisie rapide | Champs `TextFieldState` | Oui : même taux de perte que les Réglages Android sur cet émulateur |
| SIM jamais rafraîchie après un retour du mode avion | Écoute des changements d'abonnement | Partiellement (SIM affichée après réinstallation) |
| Fil ouvert puis application en arrière-plan : SMS marqué lu et non notifié (relecture du code) | Lecture seulement si l'application est visible | Non |
| Brouillon réel visible dans le mode démonstration (relecture du code) | Brouillons séparés | Non |

## Non vérifié

MMS (envoi, réception, téléchargement), double SIM réelle, réponse depuis la notification, corbeille et effacement définitif,
favoris, recherche dans les messages, sélection multiple, contacts, deux panneaux, petite fenêtre, écran externe, pliage,
TalkBack, texte à 200 %, performances sur 10 000 messages, build signé par le propriétaire.
