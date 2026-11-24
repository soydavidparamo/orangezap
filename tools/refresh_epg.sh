#!/usr/bin/env bash
# Regenera epg.json desde la tabla program_v2 de la app de Orange (Stetho local, solo SELECT) y lo sube al deco.
# Si algo falla o el resultado no es válido, NO toca el epg.json que ya hay en el deco.
# Uso: ./refresh_epg.sh   (lo lanza launchd cada 30 min; ver install_epg_job.sh)
set -u
export PATH=/opt/homebrew/bin:/usr/local/bin:$PATH
HERE=$(cd "$(dirname "$0")" && pwd)
DEVICE=${DEVICE:-192.168.1.165:5555}
PKG=es.davidparamo.zaptv
DEST=/sdcard/Android/data/$PKG/files/epg.json
LOG=$HERE/epg-refresh.log
cd "$HERE" || exit 1
exec >>"$LOG" 2>&1
echo "== $(date '+%F %T')"
[ -f venv/bin/activate ] && source venv/bin/activate
adb connect "$DEVICE" >/dev/null 2>&1
adb -s "$DEVICE" get-state >/dev/null 2>&1 || { echo "deco no accesible"; exit 1; }
python3 dump_channels_stetho.py --device "$DEVICE" --out channels.tmp.json --epg epg.tmp.json --hours 12 || { echo "dump falló"; exit 1; }
python3 - <<'PY' || { echo "epg no válido, se conserva el anterior"; exit 1; }
import json,time,sys
d=json.load(open('epg.tmp.json')); now=time.time()*1000
ok=sum(1 for v in d['programs'].values() if any(p['start']<=now<p['end'] for p in v))
print('canales con programa ahora:',ok,'de',len(d['programs']))
sys.exit(0 if ok>=20 else 1)
PY
mv epg.tmp.json epg.json && rm -f channels.tmp.json
adb -s "$DEVICE" push epg.json "$DEST" && echo "epg.json subido"
