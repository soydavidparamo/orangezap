#!/bin/bash
# Pruebas automáticas ZapTV en la tele (Mac -> adb). Uso: auto.sh <run> [tests...]
# tests: zap la12 rewiptv rewott pip nav  (por defecto todas)
A="/opt/homebrew/bin/adb -s 192.168.1.165:5555"
RUN=${1:-r1}; shift
TESTS=${@:-zap la12 rewiptv rewott pip nav}
OUT=~/zaptv-test/auto/$RUN; mkdir -p $OUT
PKG=es.davidparamo.zaptv
act(){ $A shell am start -n $PKG/.PlayerActivity "$@" >/dev/null 2>&1; }
key(){ $A shell input keyevent $1; }
lc_start(){ $A logcat -c; }
lc_save(){ $A logcat -d -v time -s 'ZapTV:*' 'ZapTV-KEY:*' 'ZapTV-OTT:*' 'ZapTV-PIP:*' 'ZapTV-PROBE:*' 'ZapTV-PERF:*' 'StbTvInputSession:D' > $OUT/$1.log; }
focus(){ $A shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; $A shell cat /sdcard/u.xml | tr '>' '\n' | grep 'focused="true"' | grep -o 'bounds="[^"]*"' | head -1; }
shot(){ $A exec-out screencap -p > $OUT/$1.png 2>/dev/null; }
audio(){ $A shell dumpsys audio | grep -A8 "  players:" | grep -E "AudioPlaybackConfiguration" > $OUT/$1.audio.txt; }

for T in $TESTS; do case $T in
zap)
  lc_start; act --es channelId 1011 --ez probe true; sleep 14
  for i in 1 2 3 4; do key 166; sleep 7; done
  for i in 1 2 3 4; do key 167; sleep 7; done
  act --es channelId 1027; sleep 14
  for i in 1 2 3; do key 166; sleep 8; done
  for i in 1 2 3; do key 167; sleep 8; done
  lc_save zap ;;
la12)
  lc_start; act --es channelId 1010 --ez probe true; sleep 18; act --es channelId 1062; sleep 18; act --es channelId 1010; sleep 18
  lc_save la12 ;;
rewiptv)
  lc_start; act --es channelId 1011 --ez probe true; sleep 20
  key 89; sleep 12                     # pasa a OTT y empieza x2
  key 89; sleep 4; key 89; sleep 8     # x4, x8
  key 85; sleep 10                     # play en diferido
  key 90; sleep 3; key 90; sleep 3; key 90; sleep 20   # avance hasta el directo
  lc_save rewiptv ;;
rewott)
  lc_start; act --es channelId 1027 --ez probe true; sleep 20
  key 89; sleep 3; key 89; sleep 3; key 89; sleep 3; key 89; sleep 25   # x16: llega al inicio de la ventana -> startover
  key 85; sleep 12
  key 89; sleep 3; key 89; sleep 3; key 89; sleep 3; key 89; sleep 3; key 89; sleep 15  # x32 dentro del startover
  key 85; sleep 8
  key 90; sleep 2; key 90; sleep 2; key 90; sleep 2; key 90; sleep 2; key 90; sleep 2; key 90; sleep 30 # x64 hasta el directo
  lc_save rewott ;;
pip)
  lc_start
  act --es channelId 1011 --ez probe true; sleep 15
  audio base_iptv; act --es pip 11094; sleep 20; audio pip_iptv_hls; act --ez pipClose true; sleep 4
  act --es pip 1027; sleep 25; audio pip_iptv_drm
  act --ez pipSwap true; sleep 25; audio pip_swap; act --ez pipClose true; sleep 4
  act --es channelId 1027; sleep 15
  act --es pip 11094; sleep 20; audio pip_ott_hls; act --ez pipClose true; sleep 4
  act --es pip 1030; sleep 25; audio pip_ott_drm
  act --es pip 11094; sleep 3; key 4; sleep 6     # cierre con Atrás (modo control)
  lc_save pip ;;
nav)
  lc_start; act --es channelId 1011 --ez probe true --ez home true; sleep 15
  echo "inicio $(focus)" > $OUT/nav.txt; shot nav_01
  for i in 1 2 3; do key 22; sleep 1.2; echo "der$i $(focus)" >> $OUT/nav.txt; done
  key 21; sleep 1.2; echo "izq $(focus)" >> $OUT/nav.txt
  key 20; sleep 1.2; echo "abajo $(focus)" >> $OUT/nav.txt; shot nav_btn
  key 22; sleep 1.2; echo "der_btn $(focus)" >> $OUT/nav.txt
  key 19; sleep 1.2; echo "arriba $(focus)" >> $OUT/nav.txt
  for i in 1 2 3 4 5 6 7 8; do key 20; sleep 1; echo "abajo_$i $(focus)" >> $OUT/nav.txt; done; shot nav_pills
  key 22; sleep 1; echo "pill_der $(focus)" >> $OUT/nav.txt; shot nav_pills2
  key 4; sleep 1; key 4; sleep 2
  lc_save nav ;;
esac; done
act --es channelId 1011 --ez probe false --ez capture false; sleep 3; act --ez pipClose true
echo "fin $RUN"
