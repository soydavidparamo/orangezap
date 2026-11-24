# ZapTV (es.davidparamo.zaptv)
Capa de zapping estilo Apple TV sobre Orange TV (com.orange.es.stb). Uso personal.
- Permisos: SYSTEM_ALERT_WINDOW, FGS specialUse, BOOT_COMPLETED, INTERNET (solo logos/imágenes de programa del CDN de imágenes de Orange, https, anónimo).
- Datos locales: channels.json (ids/logos reales) y epg.json (ahora/después) en /sdcard/Android/data/es.davidparamo.zaptv/files/.
  Se generan con tools/dump_channels_stetho.py --out channels.json --epg epg.json (SELECT sobre channel_v2/program_v2 vía Stetho; requiere `pip install websocket-client`).
- Sin vídeo en directo en la vista previa (ver informe): el panel muestra programa actual/siguiente + carátula.
- Prueba/atajo sin mando: adb shell am start -n es.davidparamo.zaptv/.ShowOverlayActivity
