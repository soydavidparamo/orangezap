# OrangeZap

OrangeZap (antes ZapTV, renombrado el 24 nov 2026) es una capa de interfaz personal para Android TV, escrita en Kotlin por David Páramo, que se coloca sobre la app de Orange TV (`com.orange.es.stb`) en sus decodificadores. Paquete: `es.davidparamo.zaptv`. Uso personal.

Versión actual: **0.9.3.2** (versionCode 51), rama `v092`.

## Decodificadores

Un único APK detecta en qué decodificador se ejecuta (`Deco.isKaon` / `Deco.isInfinity`):

- **Infinity Homebox** (Sagemcom Orange ES VSB3918, Android 14). El directo OTT y las funciones de cuenta usan la cuenta de Orange TV que David introduce en Ajustes de OrangeZap.
- **KAON** (KaonMedia KSTB6130, Android 11). Desde la 0.9.1, OrangeZap usa la sesión del propio decodificador a través del servicio de sistema `com.kaon.orangecheckservice` (AIDL `IAndroidTVA`), sin cuenta de OrangeZap en Ajustes. En el Infinity ese servicio del proveedor no es accesible para una app instalada por sideload.

El análisis de los dos decodificadores está en [`docs/`](docs/):
- [`docs/kaon-infinity-ott-analysis.md`](docs/kaon-infinity-ott-analysis.md): cómo se accede a los canales OTT en cada deco y qué se hizo para el KAON.
- [`docs/startup-validations-kaon-infinity.md`](docs/startup-validations-kaon-infinity.md): validaciones de arranque de Orange TV (B46).
- [`docs/BACKLOG.md`](docs/BACKLOG.md): backlog, bugs y rondas de prueba.

El historial de cambios, versión a versión, está en [`CHANGELOG.md`](CHANGELOG.md).

## Funcionalidades (0.9.3.2)

Interfaz según la página Figma «Propuesta 0.9.2» del archivo «ZapTV – UI».

- **Arranque:** servicio de accesibilidad que abre OrangeZap con su tecla de activación. Solo se abre cuando Orange TV ha terminado sus validaciones de arranque; si Orange muestra un error, OrangeZap no se abre.
- **Inicio:** pestañas; fila de canales con tarjetas, número, nombre y programa en emisión con «Quedan N min»; miniguía al pulsar sobre un canal.
- **Canales:** numeración propia de OrangeZap: La Séptima 7, Telemadrid 8, LaOtra 9, Déjate 10. Los canales nuevos de Orange se añadieron en las posiciones de Orange, sin quitar canales. Marcación numérica de canal.
- **Directo:** IPTV primero y OTT si el canal no está en IPTV o el IPTV no da imagen (incluidos los canales HDR que el sintonizador IPTV no encuentra). Diferido en directo, retroceso, avance y «Desde el principio»; subtítulos apagados por defecto.
- **Banner de canal:** imagen, título, vista previa de la sinopsis, horario y fila de acciones (Favorito, Ver en PiP, Audio, Subtítulos, Grabar…), con las pistas de teclas en la línea del nombre del canal.
- **Cortina de cambio de canal:** logo del canal, cargador y «Cargando…».
- **Guía** y **Últimos 7 días**, con ficha de programa, días anteriores y siguientes, y reproducción de lo ya emitido.
- **Opciones:** panel con Audio, Subtítulos y Canal para PiP.
- **PiP (imagen en imagen):** segundo canal en una ventana pequeña según el diseño del Figma, en dos tallas; intercambiar, cambiar tamaño y cerrar con Atrás largo. La cabecera y las pistas se ocultan a los 10 s.
- **Pausa:** barra de pausa con «N min por detrás del directo»; Atrás = Ir al directo, OK = Reanudar.
- **VOD:** Cine, Series y Deportes con los catálogos bajo demanda de Orange, fila «En curso», fichas de película y serie, favoritos VOD y reproductor con la barra de pausa.
- **Ajustes:** reloj, tecla de OrangeZap, permisos y cuenta de Orange TV (solo longitudes de credenciales en el registro).
- **Textos:** el texto que no cabe se desplaza como un ticker, sin puntos suspensivos; las sinopsis largas se desplazan en vertical.
- **Errores con salida:** canal no incluido en la suscripción, error de VOD, PiP no disponible, «No llega imagen».

Pendiente conocido: en las capturas de la 0.9.3.2 la sinopsis del banner termina en puntos suspensivos. Los iconos de calificación por edad (B45) todavía no están implementados.

## Permisos y datos

- Permisos: SYSTEM_ALERT_WINDOW, INTERNET y servicio de accesibilidad (según el manifiesto). INTERNET solo para logos e imágenes de programa del CDN de Orange (https).
- Datos locales: `channels.json` (canales) y `epg.json` (ahora/después) en `/sdcard/Android/data/es.davidparamo.zaptv/files/`. Se generan con `tools/dump_channels_stetho.py --out channels.json --epg epg.json` (requiere `pip install websocket-client`).
- `install.sh` instala el APK y concede los permisos; `uninstall.sh` lo revierte. No tocan el lanzador HOME ni ninguna app de Orange. No ejecutar sin el OK de David.

## Compilar

Requisitos: JDK 17, Android SDK (compileSdk 34) y Gradle compatible con AGP 8.5.2. El proyecto no incluye el wrapper de Gradle.

1. Crear `local.properties` en la raíz con la ruta del SDK (no se guarda en el repositorio):
   ```
   sdk.dir=/ruta/al/android-sdk
   ```
2. La firma usa `keys/zaptv-debug.jks` (`app/build.gradle.kts`). Esa clave **no está en el repositorio**: hay que copiarla aparte o cambiar la configuración de firma por una clave propia. Si cambia la firma, `adb install -r` no puede actualizar una instalación anterior.
3. Compilar:
   ```
   gradle :app:assembleDebug
   ```
   El APK sale en `app/build/outputs/apk/debug/`.
4. Capturas de prueba en JVM con Paparazzi:
   ```
   gradle :app:verifyPaparazziDebug   # o recordPaparazziDebug para regenerarlas
   ```

## Qué no contiene este repositorio

Claves de firma, APKs, `local.properties`, APKs de Orange, código descompilado de Orange y la fuente ApercuMovistar.
