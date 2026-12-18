#!/bin/bash
# OrangeZap: pruebas autónomas en la tele (Mac -> adb). Reescrito en 0.9.0.1 tras la ronda r900 contaminada:
#  - cada paso ESPERA la pantalla/estado esperado (sonda ZapTV-PROBE, actividad en primer plano) antes de mandar teclas;
#  - sin OK de más: Series/Cine se abren con --es vod S|C, el modo control del PiP con --ez pipControl true;
#  - el PiP solo cuenta como visto con SU primera imagen («ZapTV-PIP … imagen: canal X») y la sonda «PiP X listo=true»,
#    nunca con el primer fotograma del principal (ZapTV-PERF); antes de cada flecha, talla o Atrás se comprueba de nuevo;
#  - la ronda se ABORTA en el primer fallo (logs + captura del paso) y la tele queda en Antena 3 sin PiP.
# Uso: tests/auto.sh <run> [pruebas...]   pruebas: boot zap rew pip vod b8   (por defecto todas, en ese orden)
# Variables: DEV (192.168.1.160:5555), ADB (/opt/homebrew/bin/adb)
set -u
ADB=${ADB:-/opt/homebrew/bin/adb}; DEV=${DEV:-192.168.1.160:5555}
A="$ADB -s $DEV"
RUN=${1:-r$(date +%m%d%H%M)}; [ $# -gt 0 ] && shift
TESTS=${*:-boot zap rew pip vod b8}
OUT=~/zaptv-test/auto/$RUN; mkdir -p "$OUT"; RES=$OUT/results.txt
P=es.davidparamo.zaptv
MAIN=1011            # Antena 3 HD (IPTV)
STEP=inicio

log(){ echo "[$(date +%H:%M:%S)] $*" | tee -a "$RES"; }
act(){ $A shell am start -n $P/.PlayerActivity "$@" >/dev/null 2>&1; }
key(){ $A shell input keyevent "$1" >/dev/null 2>&1; }
longkey(){ $A shell input keyevent --longpress "$1" >/dev/null 2>&1; }
lc_clear(){ $A logcat -c >/dev/null 2>&1; }
lc_dump(){ timeout 20 $A logcat -d -v time -s 'ZapTV:*' 'ZapTV-KEY:*' 'ZapTV-OTT:*' 'ZapTV-PIP:*' 'ZapTV-PROBE:*' 'ZapTV-PERF:*' 'ZapTV-VOD:*' 2>/dev/null; }
lc_save(){ lc_dump > "$OUT/$1.log"; }
shot(){ timeout 15 $A exec-out screencap -p > "$OUT/$1.png" 2>/dev/null; }
uidump(){ timeout 20 $A shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1 && timeout 10 $A shell cat /sdcard/u.xml > "$OUT/$1.xml" 2>/dev/null; }
pid(){ $A shell pidof $P 2>/dev/null | tr -d '\r'; }
top(){ $A shell dumpsys activity activities 2>/dev/null | grep -m1 -E "topResumedActivity|mResumedActivity" | tr -d '\r'; }
probe_last(){ lc_dump | grep -a "ZapTV-PROBE" | tail -1; }

# espera hasta $1 s a que el log filtrado contenga la regex $2
wait_log(){ local t=$1 re=$2 i=0; while [ $i -lt $t ]; do lc_dump | grep -aqE "$re" && return 0; sleep 1; i=$((i+1)); done; return 1; }
# espera hasta $1 s a que la ÚLTIMA línea de la sonda cumpla la regex $2
wait_probe(){ local t=$1 re=$2 i=0; while [ $i -lt $t ]; do probe_last | grep -aqE "$re" && return 0; sleep 1; i=$((i+1)); done; return 1; }
# espera hasta $1 s a que la actividad $2 esté en primer plano
wait_top(){ local t=$1 name=$2 i=0; while [ $i -lt $t ]; do top | grep -q "$name" && return 0; sleep 1; i=$((i+1)); done; return 1; }
# principal $2 con imagen: IPTV vídeo=true u OTT con fotogramas > 0
wait_main(){ wait_probe "$1" "ZapTV-PROBE\( *[0-9]+\): $2 .*(IPTV vídeo=true|fotogramas=[1-9])"; }
# PiP del canal $2 con SU primera imagen y la sonda en listo=true
wait_pip(){ wait_log "$1" "ZapTV-PIP.*imagen: canal $2 " && wait_probe 6 "\| PiP $2 listo=true"; }
pip_visible(){ wait_probe 3 "\| PiP $1 listo=true"; }
no_pip(){ probe_last | grep -aqE "\| sin PiP"; }

restore(){
  log "restaurar: Antena 3 a pantalla completa sin PiP"
  act --ez pipClose true; sleep 1
  if [ -z "$(pid)" ]; then $A shell am force-stop $P; sleep 1; fi
  act --es channelId $MAIN --ez probe true --ez capture false
  wait_main 25 $MAIN || log "AVISO: Antena 3 sin imagen tras restaurar"
  act --ez pipClose true; sleep 2
  no_pip || log "AVISO: sigue un PiP abierto"
  act --es channelId $MAIN --ez probe false --ez capture false
  $A shell dumpsys window 2>/dev/null | grep -E "mCurrentFocus" | tr -d '\r' | tee -a "$RES"
}
fail(){
  log "FALLO [$STEP]: $*"
  lc_save "FALLO_$STEP"; shot "FALLO_$STEP"; uidump "FALLO_$STEP"
  probe_last | tee -a "$RES"
  restore
  log "==== RONDA ABORTADA en $STEP ===="
  exit 1
}
alive(){ [ -n "$(pid)" ] || return 1; ! timeout 20 $A logcat -d 2>/dev/null | grep -aqE "ANR in $P|FATAL EXCEPTION.*$P"; }
# en cada paso: la app viva y ningún PiP sin pedirlo
guard(){ alive || fail "la app no está viva o hay ANR/FATAL"; }
no_unasked_pip(){ lc_dump | grep -aqE "ZapTV-PIP.*(inicio \(|lista PiP: [0-9]+ canales)" && fail "PiP o lista PiP SIN pedirlo: $(lc_dump | grep -aE 'ZapTV-PIP.*(inicio \(|lista PiP)' | head -2)"; return 0; }

start_main(){ # canal principal con sonda, esperando su imagen
  act --es channelId "$1" --ez probe true --ez capture false
  wait_main "${2:-25}" "$1" || fail "principal $1 sin imagen en ${2:-25} s"
}

t_boot(){
  STEP=boot; log "==== $STEP ===="
  lc_clear; act --ez pipClose true; start_main $MAIN
  wait_probe 6 "\| sin PiP" || fail "hay un PiP al arrancar"
  guard
}

t_zap(){
  STEP=zap; log "==== $STEP: 1011 -> 1027 (OTT) -> 1011 -> 1062 -> 1011, sin PiP ===="
  for ch in 1027 1011 1062 1011; do
    lc_clear; start_main $ch 25; no_unasked_pip; guard; log "zap $ch OK"
  done
  STEP=zap_pip; log "==== $STEP: PiP 1027 sobre 1011, zapping a 1062: se libera y vuelve ===="
  lc_clear; act --es pip 1027
  wait_pip 20 1027 || fail "PiP 1027 sin su primera imagen"
  lc_clear; act --es channelId 1062
  wait_log 5 "ZapTV-PIP.*zapping a 1062: libero el PiP 1027" || fail "no se liberó el PiP antes del zapping"
  wait_main 25 1062 || fail "1062 sin imagen con el PiP liberado"
  wait_pip 20 1027 || fail "el PiP 1027 no volvió tras el zapping"
  act --ez pipClose true; wait_probe 6 "\| sin PiP" || fail "pipClose no cerró el PiP"
  start_main $MAIN; guard
}

t_rew(){
  STEP=rew; log "==== $STEP: retroceso en Antena 3 ===="
  lc_clear; start_main $MAIN
  key 89
  wait_probe 12 "trick=x-[0-9]+" || fail "REW no puso velocidad negativa"
  sleep 3
  key 85
  wait_probe 12 "trick=x0 paused=false" || fail "PLAY no reanudó"
  start_main $MAIN; no_unasked_pip; guard
}

run_pip(){
  local ch=$1 label=$2
  STEP="pip_$ch"; log "==== $STEP ($label) ===="
  lc_clear; start_main $MAIN; act --ez pipClose true; wait_probe 6 "\| sin PiP" || fail "no se pudo partir sin PiP"
  act --es pip "$ch"
  sleep 0.3; shot "${STEP}_61A"; sleep 0.7; shot "${STEP}_61B"
  wait_pip 20 "$ch" || fail "PiP $ch sin SU primera imagen en 20 s"
  shot "${STEP}_62A"; uidump "${STEP}_62A"; sleep 2.5; shot "${STEP}_62B"; uidump "${STEP}_62B"
  # esquinas: solo con el PiP visible y en modo control
  for k in 21 20 22 19; do
    pip_visible "$ch" || fail "el PiP $ch ya no está antes de la flecha $k"
    act --ez pipControl true; wait_probe 4 "control=true" || fail "no entra en modo control"
    key $k; sleep 0.8; shot "${STEP}_k$k"
    pip_visible "$ch" || fail "el PiP $ch desapareció tras la flecha $k"
  done
  pip_visible "$ch" || fail "PiP $ch no visible antes de la talla S"
  lc_clear; act --es pipSize S; wait_pip 20 "$ch" && wait_probe 4 "talla=S" || fail "talla S sin imagen del PiP"
  shot "${STEP}_S"
  lc_clear; act --es pipSize M; wait_pip 20 "$ch" && wait_probe 4 "talla=M" || fail "talla M sin imagen del PiP"
  shot "${STEP}_M"
  # Atrás corto: el PiP sigue
  pip_visible "$ch" || wait_probe 4 "\| PiP $ch listo=true" || fail "PiP $ch no visible antes de Atrás"
  act --ez pipControl true; wait_probe 4 "control=true" || fail "no entra en modo control (Atrás)"
  key 4; sleep 1.5
  pip_visible "$ch" || fail "Atrás corto cerró el PiP"
  # aguante 60 s
  local i=0; while [ $i -lt 60 ]; do sleep 15; i=$((i+15)); guard; pip_visible "$ch" || fail "PiP $ch perdido a los $i s"; done
  log "$label: aguante 60 s OK pid=$(pid)"
  # Atrás largo: cierra
  longkey 4; wait_probe 6 "\| sin PiP" || fail "Atrás largo no cerró el PiP"
  wait_main 10 $MAIN || fail "Antena 3 sin imagen tras cerrar el PiP"
  lc_save "$STEP"; guard
}
t_pip(){ run_pip 1062 "La 2 (DRM, decodificador seguro)"; run_pip 1027 "Neox (DRM)"; }

t_vod(){
  for sec in S C; do
    STEP="vod_$sec"; log "==== $STEP (B30 «En curso») ===="
    lc_clear; start_main $MAIN
    act --es vod $sec
    wait_top 10 VodActivity || fail "no se abrió VodActivity $sec"
    wait_log 25 "ZapTV-VOD.*sección .*filas" || fail "la sección $sec no cargó filas"
    sleep 2; shot "${STEP}"; uidump "${STEP}"
    lc_dump | grep -aE "ZapTV-VOD.*fila En curso" | tail -1 | tee -a "$RES"
    if lc_dump | grep -aqE "fila En curso: [1-9]"; then
      grep -q 'text="En curso"' "$OUT/${STEP}.xml" || fail "«En curso» con tarjetas pero no está en el árbol"
      log "$STEP: «En curso» en el árbol (comprobar a ojo en ${STEP}.png que no la tapa el velo)"
    else log "$STEP: sin elementos en curso en esta sección (la fila no se crea)"; fi
    key 4
    wait_top 10 PlayerActivity || fail "Atrás no volvió a PlayerActivity"
    guard
  done
  start_main $MAIN
}

t_b8(){
  STEP=b8; log "==== $STEP: OK largo cambia la talla ===="
  lc_clear; start_main $MAIN; act --es pipSize M; act --es pip 1062
  wait_pip 20 1062 || fail "PiP 1062 sin su primera imagen"
  act --ez pipControl true; wait_probe 4 "control=true" || fail "no entra en modo control"
  lc_clear; longkey KEYCODE_DPAD_CENTER
  wait_log 6 "ZapTV-PIP.*OK largo: talla" || fail "OK largo no cambió la talla"
  wait_pip 20 1062 || fail "tras OK largo el PiP no volvió a tener imagen"
  act --es pipSize M; act --ez pipClose true; wait_probe 6 "\| sin PiP" || fail "no se cerró el PiP"
  guard
}

log "==== $RUN en $DEV: $TESTS ===="
$A connect "$DEV" >/dev/null 2>&1
[ -n "$(pid)" ] || act --es channelId $MAIN
for T in $TESTS; do case $T in
  boot) t_boot ;; zap) t_zap ;; rew) t_rew ;; pip) t_pip ;; vod) t_vod ;; b8) t_b8 ;;
  *) log "prueba desconocida: $T" ;;
esac; done
STEP=fin; restore
lc_save 99_final
log "==== FIN $RUN: todo OK pid=$(pid) ===="
