#!/bin/bash
# ZapTV 0.8.10: barra U7D fuera de pausa, Guía en frío, PiP (códec máx). Requiere permiso de David para usar la tele.
A="adb -s 192.168.1.165:5555"; D=~/zaptv-test/auto/r810; mkdir -p $D
ui(){ # volcado FRESCO: se borra antes y se avisa si uiautomator no consigue el estado idle (antes leía el volcado anterior)
  $A shell rm -f /sdcard/u.xml; r=$($A shell uiautomator dump /sdcard/u.xml 2>&1)
  case "$r" in *ERROR*|*rror*) echo "$1: VOLCADO FALLIDO ($r)";; esac
  $A shell cat /sdcard/u.xml 2>/dev/null > $D/$1.xml
  python3 - "$1" $D/$1.xml <<'P'
import re,sys
s=open(sys.argv[2]).read(); o=[]
for n in re.findall(r'<node [^>]*>', s):
  t=re.search(r'text="([^"]*)"',n).group(1); b=re.search(r'bounds="([^"]*)"',n).group(1)
  if t and len(t)>1: o.append(t[:28]+b)
print(sys.argv[1]+':', ' | '.join(o)[:500])
P
  $A shell dumpsys activity top | grep -E "U7dBar|BannerView" | head -2 | sed "s/^/  $1 vista: /"; }
T=$(python3 -c "import datetime;print(int(datetime.datetime(2026,11,20,8,55,tzinfo=datetime.timezone(datetime.timedelta(hours=1))).timestamp()*1000))")
echo "== U7D"; $A logcat -c
$A shell am start -n es.davidparamo.zaptv/.PlayerActivity --es u7dPlay 1011:$T >/dev/null; sleep 22
$A shell input keyevent 23; sleep 1; ui ok; sleep 7
$A shell input keyevent 22; sleep 1; ui right; sleep 7
$A shell input keyevent 90; sleep 0.5; $A shell input keyevent 90; sleep 2; ui ff4
$A shell input keyevent 85; sleep 2; ui resume
$A shell input keyevent 85; sleep 1.5; ui pause; $A shell input keyevent 85; sleep 2
$A logcat -d | grep -E "barra U7D|FATAL" | cut -c1-200
$A shell input keyevent 4; sleep 6
echo "== Guía en frío"; $A shell am force-stop es.davidparamo.zaptv; $A logcat -c
$A shell am start -n es.davidparamo.zaptv/.PlayerActivity --es channelId 1011 >/dev/null; sleep 0.3; $A shell input keyevent 183; sleep 6
$A logcat -d | grep -E "Guía|datos listos" | cut -c1-160; ui guia_frio; $A shell input keyevent 4; sleep 2
echo "== PiP"; $A logcat -c
$A shell am start -n es.davidparamo.zaptv/.PlayerActivity --es pip 1010 >/dev/null; sleep 15
$A logcat -d | grep -E "PiP códec|decodificador|BERR|OUT_OF_DEVICE" | cut -c1-220
$A shell am start -n es.davidparamo.zaptv/.PlayerActivity --ez pipClose true >/dev/null; sleep 3
$A shell am start -n es.davidparamo.zaptv/.PlayerActivity --es channelId 1011 >/dev/null
