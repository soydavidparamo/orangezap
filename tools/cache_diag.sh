#!/bin/bash
# OrangeZap 0.8.12 · diagnóstico de almacenamiento del decodificador. SOLO LECTURA (no instala ni pulsa teclas).
# Uso en el Mac:  bash ~/zaptv-test/cache_diag.sh [ip:puerto]   -> guarda ~/zaptv-test/auto/cache-AAAAMMDD-HHMM.txt
D="${1:-192.168.1.165:5555}"
A="/opt/homebrew/bin/adb -s $D"
P=es.davidparamo.zaptv
OUT=~/zaptv-test/auto/cache-$(date +%Y%m%d-%H%M).txt
mkdir -p ~/zaptv-test/auto
/opt/homebrew/bin/adb connect "$D" >/dev/null
{
echo "== $(date) $D"
echo "== df"; $A shell df -h /data /sdcard /cache 2>/dev/null
echo "== dumpsys diskstats (resumen)"; $A shell dumpsys diskstats | head -12
echo "== diskstats: paquetes que más ocupan (app/datos/caché)"
$A shell dumpsys diskstats | python3 -c '
import sys,re,json
t=sys.stdin.read()
def arr(k):
    m=re.search(k+r": (\[.*?\])",t); return json.loads(m.group(1)) if m else []
n=arr("Package Names"); a=arr("App Sizes"); d=arr("App Data Sizes"); c=arr("Cache Sizes")
rows=sorted(zip(n,a,d,c),key=lambda r:-(r[1]+r[2]+r[3]))[:20]
for r in rows: print("%-45s app %7.1f MB  datos %7.1f MB  caché %7.1f MB"%(r[0],r[1]/1e6,r[2]/1e6,r[3]/1e6))
'
echo "== OrangeZap interno (run-as, APK debuggable)"
$A shell run-as $P du -k -d 2 . 2>&1 | sort -rn | head -20
echo "== OrangeZap externo"; $A shell du -k -d 2 /sdcard/Android/data/$P 2>&1 | sort -rn | head
echo "== Orange y TIF de Sagemcom (externo)"; $A shell du -k -s /sdcard/Android/data/com.orange.es.stb /sdcard/Android/data/com.sagemcom.stb.tvinput 2>&1
echo "== log de limpieza"; $A logcat -d -v time | grep "ZapTV-CACHE" | tail -10
} | tee "$OUT"
echo "Guardado en $OUT"
