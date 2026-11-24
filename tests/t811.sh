A="adb -s 192.168.1.165:5555"; D=~/zaptv-test/auto/r811; mkdir -p $D
k(){ $A shell input keyevent $1; }
act(){ $A shell am start -n es.davidparamo.zaptv/.PlayerActivity "$@" >/dev/null 2>&1; }
ui(){ $A shell rm -f /sdcard/u.xml; r=$($A shell uiautomator dump /sdcard/u.xml 2>&1); case "$r" in *rror*) echo "$1: VOLCADO FALLIDO";; esac
  $A shell cat /sdcard/u.xml 2>/dev/null > $D/$1.xml
  python3 - "$1" $D/$1.xml <<'P'
import re,sys
s=open(sys.argv[2]).read(); o=[]
for n in re.findall(r'<node [^>]*>', s):
  t=re.search(r'text="([^"]*)"',n).group(1); b=re.search(r'bounds="([^"]*)"',n).group(1)
  if t: o.append(t[:22]+b)
print(sys.argv[1]+':', ' | '.join(o)[:900])
P
}
shasum -a 256 ~/zaptv-test/zaptv-0.8.11.apk
$A install -r ~/zaptv-test/zaptv-0.8.11.apk | tail -1; $A shell dumpsys package es.davidparamo.zaptv | grep -m1 versionName
$A logcat -c; act --es channelId 1011 --ez probe true; sleep 10; k 4; sleep 1
echo "== banner subir/bajar"
k 166; sleep 1.2; ui chup1; sleep 6; k 167; sleep 1.2; ui chdown1; sleep 6
k 19; sleep 1.2; ui up1; sleep 7
echo "== tras ocultarse, nueva apertura (fila al principio)"; k 19; sleep 1.2; ui up2; sleep 7
echo "== botones con foco"; k 165; sleep 1.5; ui btn0; for i in 1 2 3 4 5 6 7 8; do k 22; sleep 0.6; done; sleep 1; ui btnEnd
$A shell dumpsys activity top | grep -A3 "HorizontalScrollView" | head -4
k 4; sleep 1; k 4; sleep 6; k 19; sleep 1.2; ui up3; sleep 6
echo "== guía"; k 183; sleep 5; ui guia; for i in 1 2 3 4 5 6 7 8 9; do k 22; sleep 0.5; done; sleep 1.5; ui guiaFin; k 4; sleep 2
echo "== OTT retroceso/avance + desde el principio hasta el final"; act --es channelId 1027; sleep 12
k 89; sleep 3; k 89; sleep 6; k 85; sleep 4; k 90; sleep 2; k 90; sleep 6; k 85; sleep 40
echo "== U7D"; T=$(python3 -c "import datetime;print(int(datetime.datetime(2026,11,20,8,55,tzinfo=datetime.timezone(datetime.timedelta(hours=1))).timestamp()*1000))")
act --es u7dPlay 1011:$T; sleep 20; k 23; sleep 2; k 90; sleep 2; k 85; sleep 2; k 85; sleep 2; k 85; sleep 2; k 4; sleep 6
$A logcat -d > $D/all.log
grep -E "ZapTV" $D/all.log | grep -v -E "PROBE|trick OTT x|Guia|U7D: |PIP: c2|OMX" | cut -c19-200 | grep -E "KEY|fin del|primer fotograma|desde|AndroidRuntime" 
grep -E "AndroidRuntime|FATAL" $D/all.log | head -3
echo "== final"; act --es channelId 1011; sleep 3; act --ez pipClose true; sleep 4; $A logcat -d | grep PROBE | tail -1 | cut -c1-200
