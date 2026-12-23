#!/bin/bash
# Vérifie le DMG : somme, image, signature, lancement depuis le volume, auto-test et export PDF.
# Usage : scripts/verify_dmg.sh <dossier de résultats>
# Lecture seule pour le Mac ; seul un fichier temporaire de benchmark est créé puis supprimé.
set -uo pipefail
cd "$(dirname "$0")/.."
OUT="$(mkdir -p "$1" && cd "$1" && pwd)"
FAIL=0
step() { echo; echo "== $1"; }
check() { "$@" || { echo "ÉCHEC : $*"; FAIL=1; }; }

step "Environnement"
sw_vers
uname -m
sysctl -n hw.model

step "Somme SHA-256"
(cd dist && shasum -a 256 -c OPTI_MAC_CHECK.dmg.sha256) || FAIL=1

step "Intégrité de l'image"
check hdiutil verify -quiet dist/OPTI_MAC_CHECK.dmg

step "Montage en lecture seule"
MOUNT="$(mktemp -d /tmp/omc-mount.XXXXXX)"
check hdiutil attach dist/OPTI_MAC_CHECK.dmg -readonly -nobrowse -mountpoint "$MOUNT"
APP="$MOUNT/OPTI MAC CHECK.app"
BIN="$APP/Contents/MacOS/OPTI MAC CHECK"
check codesign --verify --deep --strict "$APP"
codesign -dv "$APP" 2>&1
lipo -archs "$BIN"
echo "Évaluation Gatekeeper (un refus est attendu sans Developer ID) :"
spctl --assess --type execute -vv "$APP" 2>&1 || true

step "Auto-test depuis le volume"
"$BIN" --self-test "$OUT" &
PID=$!
( sleep 240; kill "$PID" 2>/dev/null ) &
WATCHDOG=$!
wait "$PID" || { echo "ÉCHEC : auto-test"; FAIL=1; }
kill "$WATCHDOG" 2>/dev/null
check test -s "$OUT/rapport.pdf"

step "Lancement par LaunchServices"
check open -n "$APP"
sleep 8
APP_PID="$(pgrep -n -f 'OPTI MAC CHECK.app/Contents/MacOS' || true)"
if [ -n "$APP_PID" ]; then
  echo "Application active (PID $APP_PID) après 8 s."
  kill "$APP_PID"
else
  echo "ÉCHEC : application non active"
  FAIL=1
fi
sleep 2
hdiutil detach "$MOUNT" -quiet || hdiutil detach "$MOUNT" -force -quiet

step "Résultat"
[ "$FAIL" = 0 ] && echo "VÉRIFICATION : OK" || echo "VÉRIFICATION : ÉCHEC"
exit "$FAIL"
