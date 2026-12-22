# WiFi Téléphone

Application Android d'appels vocaux entre membres du personnel connectés au même Wi-Fi.
Aucun serveur, aucun forfait, aucun accès à Internet nécessaire.

## Installation

1. Copier `dist/wifi-telephone-1.0.0.apk` sur chaque téléphone (Android 8 ou plus récent).
2. L'ouvrir et autoriser l'installation depuis cette source.
3. Au premier lancement : autoriser le micro et les notifications, saisir son nom et le
   **code entreprise** (le même sur tous les téléphones).

Les collègues connectés apparaissent dans la liste ; toucher « Appeler ».

## Fonctions

- Découverte automatique des collègues, ou appel par adresse IP.
- Appels audio directs de téléphone à téléphone, sonnerie et notification en arrière-plan.
- Couper le micro, haut-parleur, refus, occupé, appel manqué.
- Voix chiffrée (ECDH éphémère + AES-GCM). Avec un code entreprise, un appelant qui ne le
  connaît pas est rejeté sans que le téléphone sonne.

## Limites

- Le Wi-Fi doit autoriser les appareils à communiquer entre eux. Les réseaux « invités » ou
  avec « isolation des clients » (AP isolation) bloquent les appels : désactiver cette option.
- Si la liste reste vide (diffusion filtrée), utiliser « Appeler par adresse IP ».
- La liste montre aussi les téléphones ayant un autre code ; l'appel est alors refusé.
- Un code court peut être deviné par quelqu'un de présent sur le réseau : choisir une phrase longue.
- L'application doit être ouverte une fois après chaque redémarrage du téléphone. Certains
  fabricants coupent les applications en arrière-plan : désactiver l'optimisation de batterie.
- Appels à deux uniquement (pas de conférence, vidéo ni appel vers le réseau téléphonique).

## Ports utilisés

UDP 45455 (découverte), TCP 45456 (signalisation), UDP dynamique (voix).

## Développement

- `core/` : protocole, chiffrement, audio G.711, gigue (Kotlin pur, testable sur PC).
- `app/` : interface Compose, service Android, micro et écouteur.

```
./gradlew :core:test :app:testDebugUnitTest :app:assembleRelease
```

L'APK fourni est signé avec une clé de développement. Avant une diffusion durable, le signer
avec une clé propre à l'entreprise (sinon une mise à jour peut exiger de désinstaller).
