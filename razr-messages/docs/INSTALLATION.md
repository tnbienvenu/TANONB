# Installation et retour arrière

## Avant
- Gardez votre application de messagerie actuelle installée.
- Désactivez-y le RCS (« fonctionnalités de chat »), sinon des messages peuvent ne plus arriver.
- Ayez un second téléphone pour les essais.

## Installer
1. Copiez `RAZR_MESSAGES_1.0.0-test.apk` sur le téléphone et ouvrez-le (autorisez « installer des applications inconnues »).
2. Essayez d'abord le **mode démonstration** (aucun SMS, aucune donnée lue).
3. Touchez « Définir comme application SMS », choisissez RAZR MESSAGES, confirmez.

Si Android grise l'option (« paramètre restreint ») : Réglages > Applications > RAZR MESSAGES > menu ⋮ > Autoriser les paramètres restreints.

## Premiers essais (dans cet ordre)
SMS reçu, SMS envoyé, SMS long avec accents et emoji, envoi depuis chaque SIM, réponse depuis la notification,
photo MMS envoyée puis reçue (données mobiles activées), fermeture et ouverture du Razr avec un brouillon.

## Revenir en arrière
Réglages Android > Applications > Applications par défaut > Application de SMS > votre ancienne application.
Les SMS et MMS restent dans le téléphone. Seuls les favoris, dossiers et brouillons de RAZR MESSAGES sont propres à l'application.

## Signature
L'APK de test est signé avec une clé de test temporaire. Une version signée avec une autre clé demandera de désinstaller
celle-ci d'abord : favoris, dossiers et brouillons seront perdus, les messages conservés.
Pour une version durable, créez votre clé et un fichier `keystore.properties` non versionné
(`storeFile`, `storePassword`, `keyAlias`, `keyPassword`), puis `./gradlew assembleRelease`.
