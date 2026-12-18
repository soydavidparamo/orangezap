#!/bin/bash
# Pruebas 0.8.9 (Mac -> adb). Uso: t89.sh <fase>
A="/opt/homebrew/bin/adb -s 192.168.1.165:5555"
OUT=~/zaptv-test/auto/r89; mkdir -p $OUT
PKG=es.davidparamo.zaptv
act(){ $A shell am start -n $PKG/.PlayerActivity "$@" >/dev/null 2>&1; }
key(){ $A shell input keyevent $1; }
lc_start(){ $A logcat -c; }
lc_save(){ $A logcat -d -v time > $OUT/$1.full.log; grep -E "ZapTV|BERR|OUT_OF_DEVICE|nexus.*rror|secure|green" $OUT/$1.full.log > $OUT/$1.log; }
ui(){ $A shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; $A shell cat /sdcard/u.xml > $OUT/$1.xml; }
sf(){ $A shell dumpsys SurfaceFlinger | grep -E "^\+|Layer|composition|DEVICE|CLIENT|SIDEBAND" | grep -iE "zaptv|SurfaceView|TextureView|sideband|DEVICE|CLIENT" | head -40 > $OUT/$1.sf.txt; }
case $1 in
green)
  lc_start
  act --es channelId 1089 --ez probe true; sleep 15
  act --es pipSize M; sleep 1; act --es pip 1010; sleep 20; sf green_1089_M
  act --es pipSize S; sleep 15; sf green_1089_S
  act --ez pipClose true; sleep 3
  act --es channelId 1011; sleep 15; act --es pip 1010; sleep 20; sf green_1011
  act --ez pipClose true; sleep 3
  act --es channelId 11195; sleep 15; act --es pip 1010; sleep 20; sf green_11195
  act --ez pipClose true; sleep 3
  act --es pip 11168; sleep 25; sf green_sky
  act --ez pipClose true; sleep 3
  act --es pipSize M; sleep 1
  lc_save green ;;
stable)
  lc_start
  act --es channelId 1011 --ez probe true; sleep 12
  act --es pip 1010; sleep 300; sf stable
  act --ez pipSwap true; sleep 25
  act --es pipSize S; sleep 15; act --es pipSize M; sleep 15
  act --ez pipClose true; sleep 5
  lc_save stable ;;
guide)
  lc_start
  act --es channelId 1011 --ez probe true; sleep 14
  key 183; sleep 0.6; ui guide_loading; sleep 4; ui guide_today
  key 165; sleep 1.5; ui guide_buttons; key 4; sleep 1
  key 23; sleep 3                                  # OK en emisión -> directo (cierra)
  key 183; sleep 4; key 21; sleep 5; ui guide_yday
  key 23; sleep 25                                 # emitido -> U7D
  key 90; sleep 2; key 90; sleep 3; ui u7d_x4; sleep 4; key 85; sleep 4; key 85; sleep 3
  key 4; sleep 8                                   # salir de U7D
  key 183; sleep 4; key 22; sleep 5; ui guide_tomorrow; key 23; sleep 2
  key 166; sleep 5; ui guide_ch_up; key 19; sleep 1; key 19; sleep 1; key 19; sleep 1; ui guide_chbox; key 22; sleep 5; ui guide_ch_right
  key 4; sleep 2
  key 183; sleep 4; key 165; sleep 1.5; key 22; sleep 1; ui guide_restart_focus; key 23; sleep 20   # desde el principio
  lc_save guide ;;
banner)
  lc_start
  act --es channelId 1011 --ez probe true; sleep 12
  key 165; sleep 2; ui banner_btn
  for i in 1 2 3 4 5 6 7 8 9; do key 22; sleep 0.7; done; ui banner_btn_end
  key 4; sleep 1; key 4; sleep 1
  key 23; sleep 2; ui mini; key 20; sleep 1; ui mini_btn; key 4; sleep 1; key 4; sleep 1
  act --es channelId 1011 --ez home true; sleep 6; ui home; key 4; sleep 2
  lc_save banner ;;
u7d)
  lc_start
  act --es channelId 1011 --ez probe true; sleep 12
  key 183; sleep 9; ui g_open; key 21; sleep 6; ui g_yday; key 23; sleep 22; ui u7_play
  key 85; sleep 2; ui u7_pause; key 85; sleep 3
  key 90; sleep 1; key 90; sleep 2; ui u7_ff; key 85; sleep 3
  key 23; sleep 2; ui u7_ok; sleep 7; key 22; sleep 2; ui u7_right
  key 4; sleep 8
  lc_save u7d ;;
reg)
  lc_start
  act --es channelId 1011 --ez probe true; sleep 12
  for i in 1 2 3; do key 166; sleep 7; done; for i in 1 2 3; do key 167; sleep 7; done
  act --es channelId 1027; sleep 14
  key 89; sleep 3; key 89; sleep 3; key 89; sleep 10; key 85; sleep 8
  key 90; sleep 2; key 90; sleep 2; key 90; sleep 15
  act --es channelId 1011; sleep 10
  key 183; sleep 5; key 165; sleep 1.5; key 22; sleep 1; key 23; sleep 15
  key 4; sleep 4
  lc_save reg ;;
esac
echo "fin $1"
