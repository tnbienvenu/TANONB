#!/bin/bash
# Construit l'application Release (universelle) puis dist/OPTI_MAC_CHECK.dmg et sa somme SHA-256.
# Signature ad hoc par défaut. Pour distribuer : DEVELOPER_ID="Developer ID Application: …"
# et NOTARY_PROFILE=<profil créé avec « xcrun notarytool store-credentials »>.
set -euo pipefail
cd "$(dirname "$0")/.."

BUILD="$(mktemp -d "${TMPDIR:-/tmp}/optimaccheck.XXXXXX")"
APP="$BUILD/products/Release/OPTI MAC CHECK.app"
DMG="dist/OPTI_MAC_CHECK.dmg"

xcodebuild -project OptiMacCheck.xcodeproj -target OptiMacCheck -configuration Release \
  SYMROOT="$BUILD/products" OBJROOT="$BUILD/obj" \
  ARCHS="arm64 x86_64" ONLY_ACTIVE_ARCH=NO build

if [ -n "${DEVELOPER_ID:-}" ]; then
  codesign --force --options runtime --timestamp \
    --entitlements Support/OptiMacCheck.entitlements --sign "$DEVELOPER_ID" "$APP"
fi
codesign --verify --deep --strict --verbose=2 "$APP"

STAGE="$BUILD/stage"
mkdir -p "$STAGE" dist
ditto "$APP" "$STAGE/OPTI MAC CHECK.app"
cp Support/LISEZ-MOI.txt "$STAGE/"
hdiutil create -volname "OPTI MAC CHECK" -srcfolder "$STAGE" -fs HFS+ -format UDZO -ov "$DMG"

if [ -n "${DEVELOPER_ID:-}" ]; then
  codesign --timestamp --sign "$DEVELOPER_ID" "$DMG"
  if [ -n "${NOTARY_PROFILE:-}" ]; then
    xcrun notarytool submit "$DMG" --keychain-profile "$NOTARY_PROFILE" --wait
    xcrun stapler staple "$DMG"
  fi
fi

(cd dist && shasum -a 256 OPTI_MAC_CHECK.dmg > OPTI_MAC_CHECK.dmg.sha256 && cat OPTI_MAC_CHECK.dmg.sha256)
echo "DMG créé : $DMG (dossier de travail : $BUILD)"
