# WiFi Téléphone

Application Android d'appels **audio et vidéo**, à deux ou en **conférence**, entre membres
du personnel connectés au même Wi-Fi. Aucun serveur, aucun forfait, aucun accès à Internet.

## Installation

1. Copier `dist/wifi-telephone-1.2.0.apk` sur chaque téléphone (Android 8 ou plus récent).
2. L'ouvrir et autoriser l'installation depuis cette source.
3. Au premier lancement : autoriser le micro et les notifications, saisir son nom, son service
   et le **code entreprise** (le même sur tous les téléphones).

La 1.2.0 s’installe par-dessus la précédente. Elle communique avec la 1.1.0, mais pas avec la 1.0.0.

## Utilisation

- Un collègue : **Appel audio**, **Appel vidéo** ou **Message**.
- Plusieurs : **Appel en conférence**, cocher jusqu'à 5 personnes, puis **Conférence audio**
  ou **Conférence vidéo**. Pendant un appel, **Ajouter** fait entrer une autre personne.
- Pendant l'appel : micro, haut-parleur, caméra (activer, couper, changer), raccrocher.
  Celui qui raccroche quitte seul ; la conférence continue pour les autres.
- Onglet **Appels** : historique et rappel. Onglet **Messages** : messages écrits.

## Sécurité

Voix, images et messages sont chiffrés entre les téléphones (ECDH éphémère + AES-GCM). Avec un
code entreprise, une personne qui ne le connaît pas ne peut ni faire sonner ni écrire.

## Limites

- Le Wi-Fi doit autoriser les appareils à communiquer entre eux. Les réseaux « invités » ou
  avec « isolation des clients » (AP isolation) bloquent les appels : désactiver cette option.
- En conférence, chaque téléphone envoie sa voix et son image à tous les autres. En vidéo,
  compter environ 2 Mbit/s par correspondant : rester à 3 ou 4 personnes sur un Wi-Fi moyen.
- La vidéo est modeste (480 px, environ 12 images par seconde). Elle s'interrompt quand
  l'application est masquée ; la voix continue.
- Un message n'est remis que si le destinataire est connecté ; sinon, « Renvoyer » plus tard.
- Pas de messages de groupe, ni d'appel vers le réseau téléphonique.
- La liste montre aussi les téléphones ayant un autre code ; l'appel est alors refusé.
- Un code court peut être deviné par quelqu'un de présent sur le réseau : choisir une phrase longue.
- L'application doit être ouverte une fois après chaque redémarrage du téléphone. Certains
  fabricants coupent les applications en arrière-plan : désactiver l'optimisation de batterie.

## Ports utilisés

UDP 45455 (découverte), TCP 45456 (signalisation), UDP dynamique (voix et images).

## Développement

- `core/` : protocole, conférence, chiffrement, audio G.711, images (Kotlin pur, testable sur PC).
- `app/` : interface Compose, service Android, micro, caméra, journal.

```
./gradlew :core:test :app:testDebugUnitTest :app:assembleRelease
```

L'APK fourni est signé avec une clé de développement. Avant une diffusion durable, le signer
avec une clé propre à l'entreprise (sinon une mise à jour peut exiger de désinstaller).
