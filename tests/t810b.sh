A="adb -s 192.168.1.165:5555"; D=~/zaptv-test/auto/r810; mkdir -p $D
k(){ $A shell input keyevent $1; }
act(){ $A shell am start -n es.davidparamo.zaptv/.PlayerActivity "$@" >/dev/null 2>&1; }
$A install -r ~/zaptv-test/zaptv-0.8.10.apk | tail -1; $A shell dumpsys package es.davidparamo.zaptv | grep -m1 versionName
$A logcat -c; act --es channelId 1011 --ez probe true; sleep 10; k 4; sleep 1
echo "== zapping"; k 166; sleep 6; k 166; sleep 6; k 167; sleep 6; k 167; sleep 6
echo "== OTT retroceso/avance"; act --es channelId 1027; sleep 12
k 89; sleep 3; k 89; sleep 8; k 85; sleep 6; k 90; sleep 2; k 90; sleep 10; k 85; sleep 4
echo "== banner botones"; k 165; sleep 1.5; for i in 1 2 3 4 5 6; do k 22; sleep 0.6; done; sleep 1
$A shell dumpsys activity top | grep -E "EdgeFadeScroll" | head -2; k 4; sleep 1; k 4; sleep 1
echo "== guía + desde el principio"; act --es channelId 1011; sleep 8; k 183; sleep 5
for i in 1 2 3 4 5 6 7 8 9 10; do k 22; sleep 0.4; done; sleep 2; $A shell dumpsys activity top | grep -E "EdgeFadeScroll" | head -2
k 21; k 21; k 21; k 21; k 21; k 21; k 21; k 21; k 21; k 21; sleep 3; k 165; sleep 1.5; k 22; sleep 1; k 23; sleep 14
$A logcat -d > $D/b.log
grep -E "ZapTV" $D/b.log | grep -v -E "PROBE|trick OTT x|Guia" | cut -c1-190
grep -E "AndroidRuntime|FATAL" $D/b.log | head -5
echo "== final"; k 4; sleep 2; act --es channelId 1011; sleep 3; act --ez pipClose true; sleep 4
$A logcat -d | grep PROBE | tail -1 | cut -c1-200
