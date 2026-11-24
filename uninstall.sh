#!/usr/bin/env bash
# ZapTV - revierte todo lo que hizo install.sh. Uso: ./uninstall.sh [--dry-run]
set -u
PKG=es.davidparamo.zaptv
DEVICE=${DEVICE:-192.168.1.165:5555}
ADB=${ADB:-adb}
HERE=$(cd "$(dirname "$0")" && pwd)
STATE_DIR=$HERE/state
DRY=0; [ "${1:-}" = "--dry-run" ] && DRY=1
run() { echo "+ $*"; [ "$DRY" = 1 ] || "$@"; }
sh_() { echo "+ adb shell $*"; [ "$DRY" = 1 ] || $ADB -s "$DEVICE" shell "$@"; }

run $ADB connect "$DEVICE"
# 1) Ajustes de accesibilidad: restaurar el valor previo guardado (o borrar si no había)
PREV_SVC=null; PREV_EN=0
[ -f "$STATE_DIR/backup.env" ] && . "$STATE_DIR/backup.env"
case "$PREV_SVC" in
  ""|null) sh_ settings delete secure enabled_accessibility_services;;
  *) sh_ settings put secure enabled_accessibility_services "$PREV_SVC";;
esac
case "$PREV_EN" in
  ""|null) sh_ settings delete secure accessibility_enabled;;
  *) sh_ settings put secure accessibility_enabled "$PREV_EN";;
esac
# 2) Lista blanca de energía y appops
sh_ dumpsys deviceidle whitelist -$PKG
sh_ cmd appops reset $PKG
# 3) Parar y desinstalar (borra también sus datos y channels.json en /sdcard/Android/data)
sh_ am force-stop $PKG
run $ADB -s "$DEVICE" uninstall $PKG
echo "Revertido. Comprueba: adb shell pm list packages $PKG (debe salir vacío)"
