# OrangeZap · Backlog (act. 12 dic 2026, 20:55 Europe/Madrid)
(reconstruido desde el historial de git + diagnóstico r906; el fichero original de 62207 bytes/394 líneas se truncó el 12 dic ~20:18 Europe/Madrid y no hubo copia en el Mac ni en el box)


## 0.9.1 (prototipo KAON OTT, branch v091) — SIN instalar aún
APK: `~/zaptv-test/orangezap-0.9.1.apk` (tras build). versionCode 41, versionName 0.9.1.
Hecho:
1. [x] AIDL `com.kaon.orangecheckservice.IAndroidTVA` (+ callback) con el orden de transacciones verificado en la prueba §8.
2. [x] `KaonOrangeCheck`: bind a `com.kaon.action.IOrangeCheckService` fuera del hilo principal; serial + cookie del deco (solo longitudes en log); GetLivePlayingInfo autenticado con esa sesión (Suricata BCG → PC API).
3. [x] `Deco.isKaon` / `Deco.isInfinity`; en KAON `OrangeApi.livePlayback` usa primero la sesión del deco; Infinity sigue con la cuenta ZapTV / camino anterior.
4. [x] `OttPlayer`: no registra terminal ZapTV propio si `Deco.isKaon`.
5. [x] Manifest `<queries>` para el servicio KAON; R8 keep de stubs AIDL.
Pendiente / a probar en el KAON (con OK de David + mando libre):
- [ ] Bind real + imagen OTT de un canal DRM (p. ej. sintonizar un canal que caiga a OTT o forzar OTT).
- [ ] Confirmar que cookie `identity`+`timestamp` (ms del reloj) la acepta BCG; si falla, puede hacer falta el timestamp del login del servicio (no expuesto por AIDL).
- [ ] `registLogin` no se usa (sesión existente del deco vía `getCurrentCookie`).
- [ ] Infinity: regresión — IPTV/OTT como en 0.9.0.4 (sin camino KAON).
Notas: el AIDL `getLivePlayingInfo()` del servicio pide canal fijo `50001` y solo devuelve `playingUrl` (sin casToken); el prototipo usa serial+cookie del deco para llamar GetLivePlayingInfo **por canal**. Fallback AIDL solo si channelId=50001.

---

## r905 — 0.9.1 instalada y probada en KAON (12 dic 2026 ~20:08 Europe/Madrid)
- APK sha256 `0f8ed433b838c56bc31062bf027e42504d11d918312a480c7204e5375b60c5e3` (vc41 / 0.9.1), commit `b304b96` branch `v091`.
- Install `-r` OK sin uninstall (firmas compatibles). Infinity **no** tocado.
- Fixes en la ronda: `canPlayOtt` (KAON sin cuenta ZapTV), TvInput Quber HW1, saltar `ensureDevice` en OttPlayer.
- IPTV-first OK: Antena 3 HD (1011) → `tv.onVideoAvailable`, PROBE `IPTV vídeo=true`, sin ZapTV-KAON.
- KAON OTT OK: Neox (1027) → bind serial=len=36 cookie=len=128; Suricata DNS falla; PC API OK url=len=136 token=len=192 MPEGDash; primer fotograma ~3,4 s; fotogramas>300; **sin** `respaldo cuenta`.
- Numeración OWN_LCN: Séptima=7, Telemadrid=8, LaOtra=9, Déjate=10.
- Evidencia: `~/zaptv-test/auto/r905/` y `/workspace/orangezap-notes/r905/`.
- Dejado en Antena 3 IPTV, app en primer plano, sin PiP.

Instalada en el Sagemcom (192.168.1.160:5555): 0.8.25, sha256 586d41e66bcb34cb96d4c3df6b399a86287836523807df7407563c1e09431bbe
Código: /workspace/apkfork/companion. APKs en out/ y (cuando el Mac esté en línea) ~/zaptv-test/. Capturas 0.8.25: /workspace/orangezap-captures/0825/
Procedimiento: compilar + sha256 al Mac, preguntar «¿Instalo y pruebo?», pruebas autónomas, dejar Antena 3 sin PiP, informe. Los comentarios de David durante pruebas = backlog, no parar.


## B32 / B33 / B34 — reportados por David en KAON 0.9.1 (12 dic 2026 ~20:12 Europe/Madrid, t140u)
Evidencia ocular + r906 (12 dic ~20:14 Europe/Madrid). App 0.9.1 vc41 commit b304b96 (v091). Infinity **no** tocado. Dejado en Antena 3 IPTV.
- **B32** [x verificado r907] Canales OTT HLS (BBC Series 11275, Runtime Series 11093) no se ven en KAON OTT; Neox/Cosmo MPEGDash sí.
  - Causa: `OttPlayer.play` necesita `api.channels()[id].externalUrl` para HLS externo; `channels()` → Bouquets → `cookie()` exige cuenta ZapTV (`OrangeAccount.user/pass`) y falla con «Inicia sesión en Ajustes > Cuenta Orange TV». Sin eso cae a `KaonOrangeCheck.livePlayback`, que para HLS devuelve URL tipo `…/std/externalURL` en host `live-hls-ntc.cdns.cdn.orangetv.orange.es` → **NXDOMAIN** (Mac y KAON). No es fallo de decodificador.
  - MPEGDash (1027 Neox, 11006 Cosmo): livePlayback da `.mpd` real en host resoluble → imagen OK (r905/r906).
  - Arreglo (junto B33/B34): en KAON, GetChannelList/Bouquets con sesión del deco (o cachear externalURL), y/o pedir a David sesión en Ajustes (atajo).
- **B33** [x verificado r907] Pausa / retroceso / Últimos 7 días / «desde el principio» ausentes en KAON 0.9.1.
  - Causa: candados `OrangeAccount.configured` en `switchToShiftSource`, `startOverAt`, `canRestart`, `U7d.offered` — no es que el OTT KAON no traiga ventana (PROBE en Cosmo/Neox: `ventana≈22s`, `startover=false` por el candado).
  - Arreglo: misma familia que B32/B34 — relajar gates cuando `Deco.isKaon` (sesión deco) o iniciar sesión Orange TV en Ajustes. Validar catch-up/U7D con cookie del deco (puede exigir entitlement de cuenta).
- **B34** [~ r908: PiP OK en 3 combos con pistaMinima; residual t145u posible en otros pares] PiP: candado cuenta arreglado en vc42 (r907 auto PLAYING Neox+A3); by-eye David «no hay segundo deco» = `PIP_NO_DECODER` (Broadcom/Quber). Mitigar UX / preferir software; no es el candado de cuenta.
  - Causa: `canPip` y `startPip` exigen `OrangeAccount.configured`; `startPip` sale con hint «Para el PiP inicia sesión…» antes de abrir segundo ExoPlayer. r906: intent pip sin logs `ZapTV-PIP` / `sin PiP estado=IDLE`. No se llegó a probar límite de 2.º decodificador Broadcom.
  - Arreglo: mismo candado que B33; tras abrirlo, PiP sigue siendo OTT (puede reutilizar fix B32 para HLS libres). Riesgo residual HW en KAON a confirmar en prueba con mando.

**Fixabilidad conjunta A/B/C (B32/B33/B34):** sí — un solo eje «cuenta ZapTV vs sesión deco KAON». **Implementado e instalado en KAON 0.9.1 vc42** (commit fe76bb7); **r907 verificó B32/B33/B34**. Evidencia r906: `~/zaptv-test/auto/r906/` + `/workspace/orangezap-notes/r906/`.

---

---


## r907 — 0.9.1 vc42 instalada y probada en KAON (12 dic 2026 ~21:03 Europe/Madrid)
- APK sha256 f1f6e6555700f36a2485dc189fd597a1fa2cad1922801da19084b1ebd11e1937 (vc42 / 0.9.1), commit fe76bb7 branch v091.
- Install -r OK. Infinity no tocado.
- B32 [x]: BBC Series 11275 y Runtime Series 11093 imagen (fotogramas>200). GetChannelList OK con sesion deco. Host HLS real amagi.tv (no live-hls-ntc).
- B33 [x]: pause paused=true; rewind catchup cdvr-dash startover=true; trick=x-4.
- B34 [x]: PiP 1011 sobre Neox 1027 PLAYING; sin PIP_NO_DECODER.
- Regresion Neox DASH OK. IPTV Antena 3 leave OK, sin PiP.
- Evidencia: ~/zaptv-test/auto/r907/.


## B35 — Grabar no disponible en KAON 0.9.1 vc42 (12 dic 2026 ~21:13 Europe/Madrid, t145u)
- **B35** [~ r908: UI OK; API nPVR exige cuenta ZapTV] Grabar: pill enabled sin cuenta; OrderRecording deco cookie → identification cookie / Please login (sin grabación creada). nPVR necesita login Ajustes.
  - Causa: candado ZapTV pendiente; nPVR cloud puede exigir cuenta de usuario (investigar si la sesión del deco basta para order_recording).
  - Evidencia: t145u (by-eye David).

## B34 update (mismo t145u)
- **B34** [~ residual HW] Candado de cuenta arreglado en vc42; al activar PiP a ojo → mensaje «no hay un segundo decodificador libre» = `PIP_NO_DECODER` (ERROR_CODE_DECODER_INIT_FAILED en el 2.º ExoPlayer). r907 auto marcó PiP PLAYING (Antena 3 sobre Neox); uso real de David confirma límite Broadcom/Quber.


## 0.9.1.1 · vc43 · (SIN instalar) — B35 Grabar + PiP HW UX
- Commit en v091; APK ~/zaptv-test/orangezap-0.9.1.1.apk
- Grabar: OrangeSession.available; API OrderRecording con cookie deco en KAON (si Orange rechaza nPVR STB, error claro).
- PiP: residual HW documentado; pista mínima en KAON; bloqueo tras NO_DECODER + reactivar en Ajustes.

## r908 — 0.9.1.1 vc43 instalada y probada en KAON (12 dic 2026 ~21:19 Europe/Madrid)
- sha256 51ae34d74fb98f126e1a0a8913af236015ad7c4352839cfb21c8dd9272a29a09; commit 6f4bc22; Infinity no tocado.
- **B34** PiP: A Neox+A3 PLAYING pistaMinima=true 640x360 software; B IPTV+Neox PiP PLAYING (principal IPTV vídeo=false mientras PiP); C Cosmo.secure+Neox PiP PLAYING. Sin PIP_NO_DECODER en estas pruebas. HW maxInstancias bcm=1.
- **B35** Grabar: pill enabled=true; ConfirmView «¿Grabar…?» → OrderRecording con sesión deco falla: «Got request without identification cookie. Please login.» (reintento igual). **No hay grabación creada.** nPVR requiere cuenta ZapTV.
- Regresión: Neox DASH OK; Antena 3 IPTV leave OK.
- Evidencia: ~/zaptv-test/auto/r908/
- Dejado Antena 3 IPTV sin PiP.

## B36 — barra negra traslúcida arriba al cambiar de canal (KAON 0.9.1.1, 12 dic 2026 ~21:30 Europe/Madrid, t146u)
- **B36** [~ fix en 0.9.1.2, pendiente by-eye] David: «barra negra traslúcida que se activa en la parte superior cuando cambias de canal».
  - Diagnóstico (sin tocar el deco, solo dumpsys/logcat de lectura): KAON sin ventanas StatusBar/NavigationBar (descartado system UI); principal en OTT (SurfaceView, TvView GONE); `clockBox` sin fondo; `Curtain` GONE tras reveal. Único elemento negro traslúcido arriba que se activa con el zapping: `StatusPill` (0xB3000000, arriba-derecha, bounds vistos 1663,56–1840,106) con «Cargando…» por avisos de búfer (onOttBuffering / onVideoUnavailable TUNING|BUFFERING) justo tras el primer fotograma o tardíos del canal anterior. Causa probable, no confirmada a ojo (logcat ya rotado).
  - Arreglo: `showBuffering()` no enseña la pastilla mientras la cortina tapa ni en los 4 s tras `tuneCurrent`; `status.show(null)` en cada tune (fuera «Canal N»/errores del canal anterior); `status.videoReady()` en `firstFrame`. Bug real secundario: `Curtain.message()` durante el fundido de salida acababa GONE (mensaje perdido) → arreglado.
  - Diagnóstico nuevo: log `ZapTV-TOP` 1,5 s tras cada zapping con las vistas visibles en los 160 dp superiores (clase, bounds, alfa, fondo, texto). Si David sigue viendo la barra, ese log dice qué es.
- **B34** PiP (0.9.1.2): sin bloqueo global en KAON (se limpia `pip_blocked_kaon` al arrancar); tras `PIP_NO_DECODER` 1 reintento a 1,5 s; si repite, el par principal|PiP se recuerda en la sesión (aviso inmediato, restauración tras zapping descartada); principal IPTV sin imagen con PiP abierto (r908 B) → cierra PiP, recuerda el par y resintoniza el principal. Residual HW (bcm maxInstancias=1, sobre todo DRM+DRM) sigue documentado.
- **B35** Grabar (0.9.1.2): botón pulsable si el programa no ha terminado; sin `OrangeAccount.configured` → aviso «Para grabar, inicia sesión de Orange TV en Ajustes de ZapTV» (no se abre confirmación). `OrderRecording` usa SOLO la cookie de la cuenta ZapTV (`accountCookie`), nunca la sesión del deco; «Please login»/«identification cookie» → mismo aviso. Timeshift/PiP siguen con `OrangeSession.available`.

## 0.9.1.2 · vc44 · commit 0c6ee90 · (SIN instalar) — B36 barra + PiP + Grabar
- APK: `~/zaptv-test/orangezap-0.9.1.2.apk` (+ .sha256) y `/workspace/orangezap-notes/orangezap-0.9.1.2.apk`
- sha256 `283090be72c6375c7def781de5d0a327e29b618577438c77f01601689100b444` (assembleDebug con R8, mismo build que 0.9.1.1; firma CN=ZapTV debug ebdc6804…)
- Pendiente: instalar en KAON con OK de David + by-eye zapping (barra), PiP en pares, Grabar sin cuenta; después probar en Infinity; si todo va bien, crear el repo.

## r909 — 0.9.1.2 vc44 en KAON: PARCIAL (12 dic 2026 ~21:44–22:08 Europe/Madrid)
- Instalada en KAON (sha256 283090be…, versionName 0.9.1.2 / vc44, mismo cert). Verificado antes: 0.9.1.1 vc43.
- B36 zapping con `capture`+screencap: solo salió la captura t1 de los zaps 1 y 2 (Neox y BBC Series con cortina de carga: arriba solo el reloj, sin barra). A partir del 2.º screencap (t2, 12 KB negro) los siguientes salieron de 0 bytes y el KAON **se cayó de la red** (adb offline, ARP incompleto, ping sin respuesta; sin recuperarse en +25 min). Causa desconocida; sospecha: ráfaga de `screencap` (3 por zap) o reinicio/standby del deco. Sin logcat de ZapTV-TOP del KAON (adb murió antes del grab).
- B34/B35 en KAON: NO probados en 0.9.1.2. Pendiente cuando el KAON vuelva (con mando libre y SIN ráfagas de screencap).
- Evidencia: ~/zaptv-test/auto/r909/ (2 capturas) y /workspace/orangezap-notes/r909/.
- **B37** [ ] KAON se desconecta durante screencap repetido sobre vídeo (posible caída del deco). No usar screencap en bucle en KAON; preferir uiautomator dump / logs.

## r910 — 0.9.1.2 vc44 instalada y probada en INFINITY (Sagemcom 192.168.1.160), 12 dic 2026 22:08–22:21 Europe/Madrid
- Antes: 0.9.0.4 vc40, firma a5f2049f; tras `adb install -r` (sin desinstalar): 0.9.1.2 vc44, misma firma. sha256 APK 283090be72c6375c7def781de5d0a327e29b618577438c77f01601689100b444. KAON no tocado en esta ronda (sigue offline).
- Detección: logs «play … deco=Infinity», sin rutas KaonOrangeCheck; PiP sin pistaMinima forzada (=false), decodificador c2.android.avc.decoder, bcm maxInstancias=2. Comportamiento Infinity sin cambios.
- **B36** [~ OK por log, pendiente by-eye] 6 zaps (A3→Neox→BBC Series→A3→Runtime Series→Neox→A3). `ZapTV-TOP` 1,5 s tras cada primer fotograma: solo `BannerView` (degradado, es el banner de canal intencionado, transparente arriba, empieza en y=246) y `FrameLayout` del reloj (bg=-, y=56–106); cortina GONE (8/0.00). Ningún StatusPill ni capa traslúcida arriba. «búfer (ott) en zapping: sin pastilla» registrado 1 vez (la supresión actuó). Captura t1 de zap 1 (cortina Neox): arriba solo reloj. Capturas posteriores salieron vacías (screencap devuelve 0 bytes con vídeo; mismo síntoma que en KAON) → evidencia del estado post-cortina solo por ZapTV-TOP.
- **B34** [x en Infinity] A Neox(OTT)+A3 PiP PLAYING; B A3 IPTV+Neox PiP PLAYING (principal vídeo=true, fotogramas crecen); C Cosmo+Neox PLAYING; D BBC Series+Neox PLAYING; E zapping con PiP abierto (A3→Cosmo): PiP liberado antes del tune y restaurado (PLAYING), principal con fotogramas. Sin PIP_NO_DECODER; principal nunca negro. El reintento PIP_NO_DECODER y los pares recordados son rutas solo-KAON: no ejercitadas en Infinity.
- **B35** [x] Con cuenta (la de Infinity): Grabar abre «¿Grabar «Wonder»?» con foco en Cancelar; se cerró con Atrás, **sin confirmar, sin grabación**. Sin cuenta (user/pass quitados temporalmente de orange_account.xml, copia en el propio directorio de la app, restaurada con md5 idéntico d191af7c… y borrada la copia): pulsar Grabar muestra «Para grabar, inicia sesión de Orange TV en Ajustes de ZapTV» (en el dump UI + log «Grabar sin cuenta ZapTV: aviso de login») y NO se abre confirmación. Cuenta restaurada.
- Regresión [x]: A3 IPTV vídeo=true ts=true; Neox OTT fotogramas crecen; pausa OTT (paused=true, pos fija 241 fotogramas) y reanudar OK; pausa en A3 IPTV paused=true con vídeo=true y tsCurrent congelado.
- Estado final: Antena 3 IPTV en directo, sin PiP, app en primer plano, 0.9.1.2 vc44.
- Evidencia: ~/zaptv-test/auto/r910/ y /workspace/orangezap-notes/r910/ (+ scripts r910_*.sh en ~/zaptv-test/auto/).
- Pendiente by-eye (David): zapping en Infinity y KAON sin barra negra arriba; PiP en KAON (retry/par recordado); Grabar en KAON sin cuenta.

## Changelog (reconstruido desde `git log` en companion)

### 0.9.1 · branch v091 · vc42 · commit fe76bb7 (12 dic 2026) — SIN instalar aún
APK: `~/zaptv-test/orangezap-0.9.1.apk` (+ copia en `/workspace/orangezap-notes/`)  
sha256 `f1f6e6555700f36a2485dc189fd597a1fa2cad1922801da19084b1ebd11e1937`  
- [x] PATH 1: en KAON la sesión del deco (`KaonOrangeCheck`) es la identidad Orange (`OrangeApi.cookie` / Bouquets / GetChannelList).
- [x] HLS externo: marcador `…/std/externalURL` (host sin DNS) → URL real de GetChannelList.
- [x] Timeshift / start-over / U7D / PiP: `OrangeSession.available` = `Deco.isKaon || OrangeAccount.configured` (Infinity sin cambios).
- [x] PiP: aviso/log distinto si falla el 2.º decodificador (HW) vs candado de cuenta.
- [x] r907: instalado+probado en KAON (B32/B33/B34 OK). David: comprobar por ojo PiP/U7D/BBC.

### 0.9.1 vc41 · b304b96 (instalada en KAON, r905)
- canPlayOtt / Quber HW1 / skip ensureDevice en KAON; Neox OTT OK; Antena 3 IPTV-first OK.

### 0.9.0.4 · v0901 · vc40 · 8e3e9d8
- **B31** [x] Ticker dibuja la línea completa (StaticLayout) en vez del Layout recortado; descripción del banner ya no se corta.

### 0.9.0.3 · 5aeec7a
- Banner: vista previa de sinopsis en una línea (Figma); ticker Bloomberg; layout horario/«A continuación».

### 0.9.0.2 · 92e3ded
- Canales nuevos Orange (BBC Food 77, Escapa TV 80, Stingray Naturescape 86, Stingray DJAZZ 176) + LCN desplazados; no se quita ninguno.

### 0.9.0.1 · 3d1e43d
- PiP ciclo de vida único; no arranca solo ni durante zapping; liberación de decodificador; DECODER_INIT_FAILED limpio.

### 0.9.0 · f88634c
- **B28** [x] PiP reescrito según Figma 49:374 (PipSpec).
- **B30** [x] Velo del destacado bajo las filas.

### 0.8.26 · 9b56656
- **B24/B27** [x] Ticker sin capa hardware.
- **B22** [x] Velo VOD hasta el fotograma + OSD.
- **B23** [x] Hueco Recientes (ancho fijo).
- **B25** [x] Paneles PiP detrás con relleno.
- **B26** [x] Filas VOD bajo el destacado.
- **B8** [x] OK largo del PiP.

### 0.8.25 · 65a488d (instalada en Infinity / referencia)
- **B13/B18** [x] VOD loader state-driven.
- **B11/B16/B17/B19** [x] Filas recortadas y velo hasta el borde.
- **B14/B15/B20** [x] PiP 90 px y Atrás largo.
- **B21/B12** [x] Ticker y hueco Recientes.

### 0.8.24 · c9705ab
- **B6** [x] Fila de canales sin tarjeta cortada a la izquierda.
- **B10** [x] «En curso» sin títulos retirados.

### 0.8.23 · a278017
- Animación PiP Figma; sin parpadeo VOD; progreso en onPause; OK largo 400 ms; pestañas Figma 49:402 + Guía.

### 0.8.22 · 595b59e
- Reproductor VOD estilo U7D; fila «En curso»; subtítulos apagados por defecto.

### 0.8.21 → 0.8.11 (resumen)
- 0.8.21: VOD sin túnel primero (BERR).
- 0.8.20: reintento VOD sin túnel; nombres filas series.
- 0.8.19: OrderVideo bajo suscripción; episodios BACKGROUND.
- 0.8.18: VOD tipo Netflix; Atrás hasta inicio.
- 0.8.17: pastilla fija Figma 28-933 y=800.
- 0.8.16: sonda VOD GetUnifiedList.
- 0.8.15: barrido en directo / startover / pastilla pausa.
- 0.8.14: diferido + marco Figma; numeración Séptima 7 / Telemadrid 8 / LaOtra 9 / Déjate 10.
- 0.8.13: pastilla Figma 28-1002.
- 0.8.12: La 1 UHD IPTV; PiP software; CacheJanitor; U7D en diferido.
- Rebrand OrangeZap (logo Figma 42-445).
- 0.8.11 base desde zip de David.

---

## Bugs (reconstruidos desde el historial)

### PiP / UI
- **B1** [x] (reconstruido) PiP: paneles encima del vídeo — ClipBox en dispatchDraw.
- **B2** [x] (reconstruido) Franjas canal/programa vs Figma 54:1033.
- **B3** [x] (reconstruido) Texto PiP talla S sin escalar tipografía.
- **B4** [~] (reconstruido) Líneas PiP / verde = modo capture DRM; comprobar sin diagnóstico.
- **B6** [x] (reconstruido) Fila canales cortada a la izquierda — 0.8.24.
- **B8** [x] (reconstruido) OK largo PiP — 0.8.26.
- **B14/B15/B20** [x] (reconstruido) PiP 90 px / Atrás largo — 0.8.25.
- **B25** [x] (reconstruido) Paneles PiP detrás — 0.8.26.
- **B28** [x] (reconstruido) PiP Figma 49:374 — 0.9.0.

### VOD / inicio
- **B10** [x] (reconstruido) «En curso» títulos — 0.8.24.
- **B11/B16/B17/B19** [x] (reconstruido) Filas/velo VOD — 0.8.25.
- **B12/B21/B23** [x] (reconstruido) Ticker / hueco Recientes — 0.8.25/0.8.26.
- **B13/B18** [x] (reconstruido) VOD loader — 0.8.25.
- **B22** [x] (reconstruido) Velo VOD hasta fotograma — 0.8.26.
- **B24/B27** [x] (reconstruido) Ticker sin capa hardware — 0.8.26.
- **B26** [x] (reconstruido) Filas VOD bajo destacado — 0.8.26.
- **B29** [ ] (reconstruido) Máquina de estados VOD (plan 0.9.1; aún pendiente en Infinity).
- **B30** [x] (reconstruido) Velo destacado bajo filas — 0.9.0.

### Banner / texto
- **B31** [x] (reconstruido) Descripción del banner se cortaba — 0.9.0.4.

### KAON 0.9.1 (ver sección B32/B33/B34 arriba)
- **B32** [x] HLS externos — GetChannelList con sesión deco; BBC Series/Runtime Series imagen OK (r907).
- **B33** [x] Timeshift/start-over — pause + rewind catchup cdvr-dash OK (r907).
- **B34** [x] PiP — STARTING→PLAYING Neox+Antena3 (r907); sin PIP_NO_DECODER.

### Otros / abiertos conocidos (reconstruido, incompleto)
- **B4** [~] Comprobar PiP DRM sin modo capture (David).
- **B29** [ ] VOD state machine.
- Detalle Figma pendiente (54:1019 / 54:1021 / 49:721) si no se cerró en 0.8.23.
- Numeración OWN_LCN: Séptima=7, Telemadrid=8, LaOtra=9, Déjate=10 (mantener).

---

## ⚠ Truncación
12 dic 2026 ~20:18 Europe/Madrid: `writeFile` tras `read` parcial borró B1–B31 históricos (62207 → ~6k). Mac (`~/zaptv-test`, mdfind, Trash, Time Machine local): **sin copia**. Box: sin copia. Este fichero es la reconstrucción. Evidencia del incidente: `/workspace/orangezap-notes/r906/BACKLOG_TRUNCATION.md`.

Procedimiento: compilar + sha256 al Mac, preguntar «¿Instalo y pruebo?», pruebas autónomas solo con OK + mando libre, dejar Antena 3 sin PiP, informe. Código: `/workspace/apkfork/companion`. Infinity no tocado en la ronda KAON.

---

## 0.9.2 (vc45, branch v092) — interfaz validada en Figma · COMPILADA, SIN instalar (12 dic 2026, 22:40 Europe/Madrid)
- APK `orangezap-0.9.2.apk` sha256 `c971822a44efd3054386fbce13f04ef7460e5a176dce75612802420158c708e4`; cert debug igual que vc44. Commits `5225cd1`…`7de9f4d`. Detalle en `companion/CHANGELOG.md`.
- Cambios de David en Figma aplicados: cabecera con lockup «OrangeZap» (el código ya coincidía), chips de día que abrazan el texto, aro completo en la tarjeta con foco.
- Nodo 262-1029 (M3) aprobado por David 22:27 → implementado (`VScrollBox`) y Figma actualizado a «Aprobado».
- [x] Tokens y foco sin rebote, seleccionado = barra naranja; [x] etiquetas al enfocar iconos; [x] tamaños mínimos (14 sp números); [x] errores con salida (no incluido; cuenta → Ajustes) ; [x] «Requiere cuenta» en Grabar; [x] PiP carga larga / no disponible; [x] píldora de estado; [x] M1, M2, M3, M6; [x] pausa «N min por detrás».
- [ ] r911 en Infinity (plan `r911-plan.md`) — pendiente OK de David + mando libre.
- Diferido 0.9.3: Reintentar en VOD; cabecera única/pista persistente del PiP (M8); «Ir al directo» y marca de directo; HintKey; aro de pulsación larga (M9); cola de avisos; auditoría de zona segura con medidas reales.

---

## r911 — 0.9.2 (vc45) instalada y probada en Infinity (12 dic 2026, 22:39–22:56 Europe/Madrid)
- Instalada con `install -r` desde 0.9.1.2 vc44 (sin desinstalar, cuenta intacta). sha256 APK `c971822a…08e4`. Proceso nuevo 22:39:34 (tras lastUpdateTime 22:39:24). Cuenta ZapTV no tocada; pruebas «sin cuenta» SKIPPED (David).
- Infinity: Sagemcom VSB3918, pantalla 1920×1080 (override de 3840×2160), densidad 320 → **1 dp = 2 px; el Figma (1920×1080 px) se convierte con px/2 = dp**.
- Evidencia: `/workspace/orangezap-notes/r911/` y `~/zaptv-test/auto/r911/`. Capturas: `screencap` devuelve 0 bytes en el Infinity con vídeo (IPTV y OTT) → 0 capturas válidas; se usó uiautomator + logs.
- Resultado: ver informe. Hallazgos:
  - [ ] **B38** Guía (GuideView): chips de día desbordan por la derecha (Mar 15 en [1910..1824], fuera de la zona segura); falta scroll/ajuste.
  - [ ] **B39** «En directo / N min por detrás» de la barra de pausa no se refrescaba (tras 65 s seguía «En directo»). Corregido en 0.9.2.1.
  - [ ] **B40** Pausa: reloj bajo el tirador termina en y=1032 (> 1026 = 1080−54, zona segura 54).
  - [ ] **B41** CPU del proceso ≈ 62–67 % con la Guía abierta y sinopsis con scroll vertical, frente a ≈ 31 % sin Guía (OTT Neox). Revisar coste (postOnAnimation continuo).
  - [ ] **B42** El panel de Inicio (ZapBarView) solo sale con Atrás ×2 → salida de la app; con ZapBar abierto Atrás no vuelve al directo (se hace con OK en una tarjeta). Revisar si es intencionado.
  - [ ] **B43** Pastilla «Canal N · Nombre» (M1) no aparece en el volcado uiautomator (¿no es visible/accesible o es más breve que el volcado?). Mirar a ojo.
- Fin de ronda: Antena 3 IPTV en directo, sin PiP, ZapTV en primer plano.

## 0.9.2.1 (vc46) — PARCIAL, compilada, sin instalar (12 dic 2026, 22:57)
APK `orangezap-0.9.2.1.apk` sha256 `d8c529e68228e7bbd07a1bf3ac6438f61797be712a5e8ab5b6fe0dda13b77cab`, commit `f031089`. Medidas de botones de acción del banner según Figma, pausa final 1,5 s del ticker, refresco del retraso en la barra de pausa.
Pendiente (David pide fidelidad pixel a pixel + microinteracciones + todo lo diferido): Reintentar VOD, M8 cabecera única PiP, «Ir al directo» + marca en vivo en la pista, HintKey, anillo de pulsación larga M9, cola de avisos, márgenes 96/54 en todos los paneles, chips de día con scroll (B38), etiquetas OTT/HD/«En directo»/«Requiere cuenta» literales del Figma, cabecera de Inicio y fila de pestañas con medidas del Figma, #11/#12/#14.


## B44 — ficha de la guía: sinopsis encima de la fecha/estado, textos fuera por la derecha, botones planos (Infinity 0.9.2, foto de David 12 dic 2026 23:09 Europe/Madrid)
Programa de Últimos 7 días (Gran Hermano VIP T9 E04): la sinopsis se pintaba sobre «Jueves 10 de diciembre · 21:50–02:00 · 4 h 10 min» y sobre «Disponible en Últimos 7 días hasta el jue 17 a las 21:50»; sinopsis, fecha y estado se salían por el borde derecho; botones ★/PiP/audio/subs/«▶ Ver» como píldoras gris claro de poco contraste.
Causa probable: la columna de la ficha tenía clipChildren=false (TickerText dibuja la línea completa y VScrollBox desplaza la sinopsis) y la sinopsis también se animaba con el escalonado de la ficha.
- [x] Corregido en 0.9.2.1 vc47: la ficha recorta a su caja, flujo vertical sin desplazamientos fijos, 760 px desde x = 1064 hasta 1824 (zona segura 96 px), fecha y estado con ticker (sin «…»), sinopsis envuelta 3 líneas + desplazamiento vertical con recorte propio, botones ActionButton v092 (64 px, foco blanco/negro, 1,06) con «Requiere cuenta» en Grabar, fila de botones desplazable si no cabe. Render Paparazzi G_render. **Verificar en r912.**

## 0.9.2.1 (vc47) — COMPLETA, compilada, SIN instalar (12 dic 2026, 23:15 Europe/Madrid)
APK `orangezap-0.9.2.1-vc47.apk` sha256 `da14583cff576e22c7a2a1f2f116f89392575bbece28ffaa827f2da0a20a08e0` (CN=ZapTV debug, ebdc6804…74c831). Ver CHANGELOG. Bugs: B41 [x], B42 [x] (Atrás en Inicio con canal = cerrar y volver al directo), B44 [x], B38 [x] (día centrado), B39 [x]. B43 sigue abierto (mirar en r912). Pendiente de r912.


## 0.9.2.1 (vc48) — cierra lo abierto de la vc47, compilada, SIN instalar (12 dic 2026, ~23:40 Europe/Madrid)
APK `orangezap-0.9.2.1-vc48.apk` sha256 `dabc611eeb7cf1540e1c94b2563d2776f09ef5216468c7958e2c0aef2241150c` (CN=ZapTV debug, ebdc6804…74c831). Ver CHANGELOG.
- Pausa: Atrás = Ir al directo (decisión de David 23:17), OK = Reanudar, ▼ atajo.
- **B42 revertido** (David 23:18): Atrás en el Inicio sale como antes (doble Atrás → Orange TV). Pista «Atrás Salir». B42 queda cerrado como «comportamiento deseado».
- A Inicio (tarjetas, número en círculo, OTT, punto en directo), D1 PiP (cabecera única, indicador de carga, pistas v092), M9 anillo, cola de avisos + pasada de ticker, 12 s en paneles interactivos, B2 ActionNotice, banner sin degradado, #12, #14, fila 1,02, insignias audio/subs en la ficha, holgura de foco en la ficha.
- Abierto: B43 (mirar a ojo en r912). Sin verificar en aparato: todo lo anterior (solo render Paparazzi).

## B45 — iconos de calificación por edad (petición de David, 13 dic 2026 09:15 Europe/Madrid) — NO HACER TODAVÍA
- [ ] Mostrar la calificación de edad de cada programa con **los SVG originales de Wikipedia, sin reinterpretarlos** (David 09:16: «en vez de interpretarlos, sácalos de esta url y pon los mismos»). Fuente: [Wikipedia: Sistema de clasificación de películas, España](https://es.wikipedia.org/wiki/Sistema_de_clasificaci%C3%B3n_de_pel%C3%ADculas#Espa%C3%B1a).
- Versiones actuales descargadas de Wikimedia Commons el 13 dic 2026 en `refs/calificacion-edad/actual/`: Calf-tp.svg (CC BY-SA 4.0), Calf-7.svg (CC BY-SA 4.0), Calf-12.svg (CC BY-SA 4.0), Calf-13.svg (dominio público), Calf-16.svg (CC BY-SA 4.0), Calf-18.svg (dominio público). El 14 no tiene imagen en Wikipedia. Al meterlos en la app, convertirlos a VectorDrawable sin cambiar formas ni colores y citar autoría/licencia CC BY-SA en el README.
- **Versión elegida (David 09:19): la de 1 abr 2017 (subidas por Itspaablooo), más bold.** Guardadas en `refs/calificacion-edad/v2017/`: Calf-tp, Calf-7, Calf-12, Calf-16, Calf-18 (versiones de archivo de Commons del 2017-04-01). El TP de 2017 es verde vivo con letras negras (no el verde oscuro con letras blancas actual). El 13 no tiene versión de 2017: su primera versión es del 24 feb 2022 (Sarangbot), mismo estilo bold; guardada como `Calf-13-2022-02-24.svg`. Vista previa: `refs/calificacion-edad/preview-v2017.png`. **+13 descartado (David 09:22: «obvia el +13 o reconstrúyelo»)**: se omite, porque en televisión en España se usan TP, 7, 12, 16 y 18, y reconstruirlo obligaría a inventar el 3 en esa tipografía. Si algún programa llega con edad 13, no se muestra icono y se consulta con David. Set final: TP, 7, 12, 16, 18 (2017). Pista de David (09:25): la tipografía de los iconos podría ser ApercuMovistar, la que usa movistarplus.es (sin verificar). Descargada de movistarplus.es (13 dic 09:27, proyecto privado, decisión de David) en `refs/fuentes-privado/apercu-movistar/`: Regular, Bold y Black en woff2, woff y ttf. **No subir al repo (ORA-7).** Reconstruir el +13 con ella SOLO cuando David lo ordene. Las versiones actuales quedan en `refs/calificacion-edad/actual/` solo como referencia.
- Al implementarlo: importar los mismos SVG al Figma «ZapTV – UI» (página «Propuesta 0.9.2», como componentes) y colocarlos ahí primero, porque el Figma es la fuente de verdad.
- Pendiente de decidir con David: dónde se ven (banner, ficha de la guía, tarjetas, PiP) y de qué campo de la EPG de Orange sale la edad.
- Captura de referencia: `refs/B45-calificacion-edad-wikipedia.png`.

## B46 — Plan de David (15 dic 2026, 19:04–19:05)
- 19:04: completar en Figma TODA la interfaz en la página «Propuesta 0.9.2» (254-292), con las recomendaciones de esa página, ANTES de actualizar la app. Esa página es la buena, pero le faltan todas las pantallas.
- 19:05: después del diseño, hacer toda la actualización de la app e instalar la primera interfaz en el KAON (no en el Infinity). Sigue haciendo falta el OK de David y «Sí, he dejado el mando» antes de instalar.
- 19:05, tarea importante: «que se abra la app una vez se haya hecho la verificación, o ver si es posible añadir la verificación a nuestra app, o que esté siempre abierta». Interpretación pendiente de confirmar con David: probablemente la validación de arranque del deco (certificado de dispositivo, OrangeCheckService en el KAON), y que OrangeZap arranque sola después, o haga esa validación ella misma, o se quede siempre abierta (p. ej. como lanzador).
- 19:10: David: «el PIP debe tener este diseño» node 258-717 de ZapTV – UI.
- 19:10: David: «y hay que plantear una versión S». Pendiente de que aclare qué es la versión S.
- 19:19: David citó la opción (a): «Que OrangeZap se abra cuando termine la verificación…». David lo confirmó con «Si» a las 19:19. Se aplica en la actualización de la app después de revisar el Figma: abrir OrangeZap solo cuando desaparezca splash_progress y esté cargado el menú o el directo de Orange, sin abrir si Orange muestra un error; en el KAON, esperar además getCurrentCookie con timeout. Corregir también la detección de KaonActivity.
- 19:26: David: «Se ocultan tras 10 segundos» + enlace a la página Propuesta 0.9.2 (254-292). No dice qué se oculta; se busca en la página.
- 19:27: David adjunta imagen del PiP: la cabecera «canal · programa» y las pistas (OK Intercambiar, Atrás largo Cerrar, OK largo Tamaño) se ocultan tras 10 segundos.
- 19:32: David: «Me vale» — en el PiP, cualquier tecla dirigida al PiP vuelve a mostrar cabecera y pistas otros 10 s.
- 19:33: David: «Ojo lo de minimo indispensable no es para esas pantallas» / «eliminalas no tiene sentido». Se borra la sección Versión S (299:2017). Pendiente saber qué debe ser la versión S.

- 15 dic 21:44, David, fotos de la 0.9.3.1 en el Infinity: al desplazarse a la derecha, la estrella se monta sobre la tarjeta del canal enfocado (canal 6). El degradado no está bien. En una foto, «Últimos 7 días» sale partido por una franja negra vertical y el trozo derecho sigue viéndose. Jerarquía a las 21:45, foco en Subtítulos: estrella [350,836][320,900], tarjeta del canal 6 [96,783][314,905], fila de acciones desde x=350. La estrella queda fuera por la izquierda de la fila y se sigue pintando. En la captura de prueba con el foco al final, la estrella queda a la izquierda de la tarjeta del canal y los iconos de PiP y audio se pintan encima de la tarjeta. Sin instalar nada nuevo.

- 15 dic 22:00, David: «tienes que solucionarlo» (estrella sobre la tarjeta del canal y degradado). 22:00 «espera». 22:00 «para». Parado, sin corrección ni instalación.
- 15 dic 22:04, David: enlace al frame Figma 256-344. 22:05: «solo apunta ese cambio». No implementar.
- Cambio en Figma 256-344 «DESPUÉS · 1.3 Banner de canal 0.9.2 (foco en PiP)», comparado con la exportación de las 21:46 del mismo día:
  - Las pistas de teclas (▲▼ Canal, ◀▶ Acciones, OK Elegir, Atrás Cerrar) ya no están debajo de la fila de acciones. Ahora están en la primera línea de la cabecera, a la derecha de «3 · Antena 3 HD». En el frame, el grupo «Pistas (1.ª vez por sesión, M11)» (306:3045) está en esa línea, alto 37.
  - El bloque del banner baja. BannerView 0.9.2 (256:432) está en y 725. La fila de acciones queda debajo, sin las pistas bajo ella.
  - La tira de canales no se mueve: la tarjeta enfocada sigue en la misma zona.
  - El fondo del placeholder del frame es el mismo degradado suave de antes. Este cambio no añade un degradado nuevo.
  - Exportación actual guardada en /workspace/orangezap-notes/0.9.3.1-star/figma-b1-now.png. La anterior es figma-b1.png.

- 15 dic 22:12, David: enlace al frame Figma 297-2017. Misma tanda que «solo apunta ese cambio»: solo apuntar, no implementar.
- Cambio en Figma 297-2017 «DESPUÉS · 6.3 Cortina de cambio de canal 0.9.2 (0–4 s, sin «Cargando…»)», comparado con la exportación de las 21:09 (/workspace/orangezap-notes/figma-0.9.2/completas-vigentes/V-6.3-cortina.png):
  - Antes: marca OrangeZap (logo + palabra, 360×60) arriba de la columna.
  - Ahora: en su lugar, el logo del canal (Antena 3), capa «Logo (FIT, márgenes 16/8 dp)» 306:3104, 263×160, en x 368,5 dentro de la columna.
  - Debajo del canal «3 · Antena 3 HD» hay un cargador: pista de 280×4 y barra de barrido de 88×4, animada 1,1 s, más la etiqueta «Cargando…». Grupo 306:3106 en y 234.
  - El nombre del frame dice «sin «Cargando…»», pero en la exportación se lee «Cargando…». La nota antigua 297-2078 decía que la cortina muestra marca, canal y programa en lugar de «Cargando…», y que B36/M12 prohíben ese texto.
  - Siguen el canal en naranja, «Sueños de libertad» y «15:55 – 17:00».
  - La columna «Cortina (centrada)» pasa de y 380 y alto 285 a y 332 y alto 416. El fondo degradado del frame no cambia.
  - Exportación actual: /workspace/orangezap-notes/0.9.3.1-star/figma-297-2017-now.png.

- 15 dic 22:14, David: enlace al frame Figma 259-647 y «en la apk falta los min». Solo apuntar, no implementar.
- 259:647 es «Programa en emisión (protagonista)», dentro de Inicio 1.1 (257:521), fila Recientes. Muestra «Sueños de libertad», «15:55 – 17:00 · Quedan 38 min» y la barra de progreso de 420×6.
- David dice que en la APK faltan los minutos.
- En las capturas Paparazzi de Inicio de 0.9.3.1 sí aparece «20:25 – 21:30 · Quedan 0 min». En la miniguía aparece «20:15 – 23:30 · Quedan 2 h 00 min».
- En el volcado del Infinity 02-inicio.xml (21:23, 0.9.3) aparece «21:20 – 21:33 · Quedan 10 min».
- Código FocusFicha.bind en CardRow.kt: añade « · Quedan … min» solo si la hora actual está dentro del programa (`nowMs in start until end`). Si no, solo salen las horas.
- A las 22:15 el Infinity está en 0.9.3.1 vc50, PlayerActivity, y el volcado no muestra Inicio, así que no se ha podido ver ahora si faltan los minutos en pantalla. No se han pulsado teclas.

- 15 dic 22:16, David: enlace al frame Figma 261-742. Solo apuntar, no implementar.
- 261:742 es «Canal (enfocable: ◀ ▶ cambia)», cabecera de la Guía 3.2 (261:741).
- Cambio: la pista bajo «3 · Antena 3 HD» pasa de «◀ ▶ cambiar de canal» a «CH + / −  Cambiar de canal». Antes, spec de las 19:49 y exportación de las 21:09. Ahora, nodo 306:3111, ancho 310 frente a 257.
- El logo, «Guía» y «3 · Antena 3 HD» se ven igual. El bloque sigue en 96,48, 612×150.
- En el código, GuideView.kt línea 183 sigue con «◀ ▶ cambiar de canal». U7d.kt línea 202 también usa ese texto antiguo.

- 15 dic 22:19, David: enlace al frame Figma 286-1065 y «aqui en degradado falta también el degradado». Solo apuntar, no implementar.
- 286:1065 es «LiveShiftView 0.9.2», la barra de retroceso, dentro de «DESPUÉS · 2.2 Retroceso ×2 0.9.2» (286:1062).
- La exportación actual de 286:1062 es idéntica a la de las 21:09 (J-2.2-retroceso.png): 0 píxeles distintos. No hay una capa de degradado nueva en Figma. El fondo es el placeholder de vídeo, degradado vertical de #223044 arriba a negro abajo.
- En el código, LiveShiftView no tiene DitherGradient. Los velos restaurados en 0.9.3.1 están en el banner, Inicio, la miniguía y la cortina.
- David dice que en esta pantalla también falta el degradado en la APK.

- 15 dic 22:39, David: «Los canales HDR se quedan con el Cargando». Solo apuntar, no corregir ni instalar. No se han pulsado teclas.
- Canales: 11227 M LALIGA HDR (111) y 11228 M LALIGA 2 HDR (122), ambos source IP.
- En el Infinity, cada sintonía IPTV de esos dos ids responde `StbTvInputSession: ! channel not found` y `! channel not found with setUriForIptv()`. En el registro conservado: 11227 a las 21:50:34, 21:50:56, 21:53:40, 22:35:49, 22:35:59, 22:36:08, 22:38:24, 22:38:31 y 22:38:40; 11228 a las 21:50:48, 21:50:52 y 21:54:07. Ningún otro id sale con ese aviso.
- 22:38:31 sintonía de 11227. A las 22:38:40: `IPTV 11227 M LALIGA HDR: sin imagen 9000 ms; re-tune`. El re-tune vuelve a IPTV y otra vez «channel not found». A las 22:38:43 pasa a 11026, antes del segundo plazo de 9 s, así que no hay paso a OTT registrado para el HDR.
- La cortina se quita en el primer fotograma (`onVideoAvailable` → `firstFrame` → `curtain.reveal`). Si IPTV no encuentra el canal, no llega imagen y la cortina sigue con «Cargando…».
- A las 22:41 el Infinity seguía en 0.9.3.1 vc50, PlayerActivity, cortina GONE y banner GONE. No estaba parado en «Cargando» en ese momento.

- 16 dic 09:20, 0.9.3.2 vc51 (commit b6369f8 en v092, sin instalar): APK /workspace/orangezap-notes/orangezap-0.9.3.2.apk, sha256 9e6d687b27f03b3fac6320b9cbbe368ac816ffb17c0e0e4a7c6c02756527496c.
  1 estrella sobre la tarjeta: el HorizontalScrollView con relleno 0 no se recortaba; ahora recorta su marco (actionsFrame.clipChildren). 2 franja negra: fuera el fundido opaco #0B0C12; fundido de borde de 160 px a transparente, solo a la derecha. 3 pistas en la línea de «3 · Antena 3 HD» (cabecera en y≈725). 4 cortina: logo del canal 263×160 + cargador 280×4/88×4 + «Cargando…», columna en y 332. 5 «Quedan N min» caía a una 2.ª línea oculta (420 px, alto 34): una línea y ajuste de tamaño si no cabe. 6 «CH + / −  Cambiar de canal» en Guía y 7 días. 7 velo DitherGradient en LiveShiftView. 8 HDR: si el input no responde nada en 9 s (channel not found) o el canal ya falló, OTT directo sin re-tune; se recuerda (Prefs iptvMiss) y la próxima vez OTT a los 4 s; se olvida si vuelve imagen IPTV. Sin probar en deco.
