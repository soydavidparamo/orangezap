#!/usr/bin/env bash
# ZapTV - instalación y permisos en el decodificador. NO ejecutar sin el OK de David.
# Uso:  ./install.sh [--dry-run] [--no-a11y] [--no-whitelist] [--launch] [--channels ruta/channels.json]
# Variables: DEVICE (def. 192.168.1.165:5555), ADB (def. adb), APK (def. out/zaptv-debug.apk)
# Qué hace (todo reversible con uninstall.sh):
#   1. adb install -r  del APK
#   2. appops SYSTEM_ALERT_WINDOW allow  (permiso de superposición)
#   3. settings secure enabled_accessibility_services  (añade el servicio, conserva los existentes)
#   4. dumpsys deviceidle whitelist +es.davidparamo.zaptv
#   5. (opcional) copia channels.json y lanza la app una vez
# No toca el launcher HOME ni ninguna app de Orange.
set -u
PKG=es.davidparamo.zaptv
SVC="$PKG/$PKG.ZapAccessibilityService"
DEVICE=${DEVICE:-192.168.1.165:5555}
ADB=${ADB:-adb}
HERE=$(cd "$(dirname "$0")" && pwd)
APK=${APK:-$HERE/out/zaptv-debug.apk}
STATE_DIR=$HERE/state
DRY=0; A11Y=1; WL=1; LAUNCH=0; CHANNELS=""
while [ $# -gt 0 ]; do
  case "$1" in
    --dry-run) DRY=1;; --no-a11y) A11Y=0;; --no-whitelist) WL=0;; --launch) LAUNCH=1;;
    --channels) shift; CHANNELS="$1";;
    *) echo "opción desconocida: $1"; exit 2;;
  esac; shift
done
run() { echo "+ $*"; [ "$DRY" = 1 ] || "$@"; }
sh_() { echo "+ adb shell $*"; [ "$DRY" = 1 ] || $ADB -s "$DEVICE" shell "$@"; }
get() { $ADB -s "$DEVICE" shell "$@" | tr -d '\r'; }

[ -f "$APK" ] || { echo "No existe $APK"; exit 1; }
run $ADB connect "$DEVICE"
mkdir -p "$STATE_DIR"

if [ "$DRY" = 1 ]; then PREV_SVC="<actual>"; PREV_EN="<actual>"; else
  PREV_SVC=$(get settings get secure enabled_accessibility_services)
  PREV_EN=$(get settings get secure accessibility_enabled)
  printf 'PREV_SVC=%q\nPREV_EN=%q\n' "$PREV_SVC" "$PREV_EN" > "$STATE_DIR/backup.env"
  echo "Copia de seguridad de ajustes en $STATE_DIR/backup.env (servicios='$PREV_SVC' habilitado='$PREV_EN')"
fi

run $ADB -s "$DEVICE" install -r "$APK" || { echo "Fallo en adb install"; exit 1; }
sh_ appops set $PKG SYSTEM_ALERT_WINDOW allow

if [ -n "$CHANNELS" ]; then
  DIR=/sdcard/Android/data/$PKG/files
  sh_ mkdir -p $DIR
  run $ADB -s "$DEVICE" push "$CHANNELS" $DIR/channels.json
fi

if [ "$A11Y" = 1 ]; then
  case "$PREV_SVC" in
    ""|null) NEW="$SVC";;
    *"$SVC"*) NEW="$PREV_SVC";;
    *) NEW="$PREV_SVC:$SVC";;
  esac
  sh_ settings put secure enabled_accessibility_services "$NEW"
  sh_ settings put secure accessibility_enabled 1
fi

[ "$WL" = 1 ] && sh_ dumpsys deviceidle whitelist +$PKG
[ "$LAUNCH" = 1 ] && sh_ am start -n $PKG/.MainActivity
echo "Hecho. Revertir con: ./uninstall.sh"
