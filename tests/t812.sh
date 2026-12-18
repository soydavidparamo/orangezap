#!/bin/bash
# OrangeZap 0.8.12 · tanda de pruebas en el Sagemcom. SOLO con el OK de David ("¿Instalo y pruebo la 0.8.12?").
# Uso en el Mac: bash ~/zaptv-test/t812.sh     (deja la tele en Antena 3 sin PiP)
ADB=/opt/homebrew/bin/adb; DEV=192.168.1.165:5555; A="$ADB -s $DEV"; D=~/zaptv-test/auto/r812; mkdir -p $D
APK=~/zaptv-test/orangezap-0.8.12.apk; P=es.davidparamo.zaptv
k(){ $A shell input keyevent $1; }
act(){ $A shell am start -n $P/.PlayerActivity "$@" >/dev/null 2>&1; }
ifconfig | grep "inet " ; ping -c2 -t2 192.168.1.165 >/dev/null || { echo "Sin red hacia 192.168.1.165: avisar a David"; exit 1; }
$ADB connect $DEV; $ADB devices
shasum -a 256 $APK   # debe ser 634aec1480de813f92252b5109a89c4faac9c34c23a538bbb412578520d87f62
echo "== caché ANTES"; bash ~/zaptv-test/cache_diag.sh $DEV > $D/cache_antes.txt; tail -25 $D/cache_antes.txt
$A install -r $APK | tail -1; $A shell dumpsys package $P | grep -m2 -E "versionName|versionCode"
$A logcat -c
echo "== 1 caché: arranque y limpieza a los 8 s"; act --es channelId 1011 --ez probe true; sleep 14
$A logcat -d | grep ZapTV-CACHE | tail -2
echo "== 2 barra U7D en directo: pausa, retroceso x2/x4, play"; act --es channelId 1027; sleep 12
k 85; sleep 4; k 89; sleep 4; k 89; sleep 5; k 85; sleep 5
echo "   IPTV (pasa a fuente OTT para diferido)"; act --es channelId 1011; sleep 12; k 85; sleep 8; k 89; sleep 5; k 85; sleep 5
$A logcat -d | grep -E "barra U7D en diferido|velocidad x|fin velocidad" | cut -c19-220 | tail -14
echo "== 3 pestañas: abrir pantalla principal y recorrerlas"; $A shell am start -n $P/.MainActivity >/dev/null; sleep 4
k 19; sleep 1; for i in 1 2 3 4; do k 22; sleep 1.2; done; k 20; sleep 1.5; k 19; sleep 1; k 4; sleep 2
echo "== 4 La 1 UHD 60 s (reason 9 -> ¿se mantiene IPTV?)"; act --es channelId 1010 --ez probe true; sleep 60
$A logcat -d | grep -E "1010|reason=9|CAS|se mantiene IPTV|paso transparente" | grep -v nx-klog | cut -c19-220 | tail -12
echo "== 5 PiP La 1 UHD sobre IPTV y OTT x5 (BERR / verde)"
for i in 1 2 3 4 5; do act --es channelId 1011 --es pip 1010; sleep 10; act --ez pipClose true; sleep 3; done
act --es channelId 1027 --es pip 1010; sleep 10; act --ez pipClose true; sleep 2
$A logcat -d | grep -E "ZapTV-PIP.*decodificador|BERR_OUT_OF_DEVICE_MEMORY" | cut -c19-200 | sort | uniq -c | head
$A logcat -d > $D/all.log; grep -E "AndroidRuntime|FATAL" $D/all.log | head -3
echo "== final"; act --es channelId 1011; sleep 3   # 1011 = Antena 3 HD según channels.json (el PDF lo llama La 1: comprobar)
echo "== caché DESPUÉS"; bash ~/zaptv-test/cache_diag.sh $DEV > $D/cache_despues.txt; tail -12 $D/cache_despues.txt
echo "Ya puede coger el mando."
