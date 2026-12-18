# OrangeZap 0.9.1 — Análisis de acceso OTT en los decos KAON e Infinity Homebox

_Ingeniería inversa comparada de `com.orange.es.stb` 7.12.14 en los dos decos de David. Trabajo de solo lectura sobre hardware propio, a petición explícita suya. Fragmentos de código mínimos; sin tokens, seriales ni credenciales en claro._

## 1. Objetivo

Determinar **cómo la app oficial de Orange obtiene el acceso a los canales OTT** (URL de stream + licencia DRM) y **qué valida el deco al arrancar**, para decidir si OrangeZap puede reutilizar esa validación propia del deco **sin el plugin de Kodi**, con un **único APK** que detecte el deco. Responder además si el mecanismo difiere entre el KAON y el Infinity (y por tanto si el APK único debe ramificar por `Build.MODEL`).

## 2. Entorno

| | Infinity Homebox | KAON |
|---|---|---|
| Fabricante / modelo (`Build`) | Sagemcom / **Orange ES VSB3918** (device `m393vsb_osp`) | KaonMedia / **KSTB6130** |
| Android | 14 | 11 |
| IP:puerto adb | 192.168.1.160:5555 | 192.168.68.53:5555 |
| App | com.orange.es.stb **7.12.14** (vc 7001214) | com.orange.es.stb **7.12.14** (vc 7001214) |
| APK sha256 | `126e1e6a…c952ddeba` (67 MB) | `2ad57bd4…591325c8` (71,9 MB) |
| "Flavor" interno | **Hercules** (`com.orange.es.hercules`) | **Suricata** (`com.orange.es.suricata`) |

Misma versión, binarios distintos: cada deco lleva su *flavor* (Hercules/Suricata) con la capa de proveedor propia; el resto del código (data-layer, player, tv_core) es común.

## 3. Metodología

1. **Copia de APKs** a la caja con CopyToBox desde el Mac (`~/zaptv-test/kaon-re/`), verificación de sha256 (coinciden con los apuntados).
2. **Herramientas en la caja (cloud):** OpenJDK 21 (apt), `jadx 1.5.0` (release de GitHub), `apktool 2.9.3`, `unzip`.
3. **Manifiestos:** `apktool d -s` → `AndroidManifest.xml`; `diff` entre ambos; extracción de componentes exportados y permisos.
4. **Decompilación:** `jadx --no-res --no-debug-info -j4` de ambos APKs (~25 000 clases c/u). Código ofuscado con R8, pero los `@Metadata` de Kotlin conservan nombres de clases, métodos y parámetros.
5. **Búsqueda dirigida** (grep) de endpoints `orangetv`, DRM/Widevine, provisión, token, certificado, serial; lectura de las clases clave (endpoints Retrofit, `DrmManager`, `DCS*Params`, servicios de proveedor).
6. **Comprobación en vivo por adb (solo lectura)** sobre los dos decos: `getprop`, `dumpsys package` de los servicios de proveedor, intento de lectura de `shared_prefs` de la app (denegado), `id`.

## 4. Hallazgos

### 4.1 Acceso a los canales OTT (URL + licencia)

- La app usa una API STB sobre `https://stb.orangetv.orange.es/stb/api/…` (hay también `pre-` de preproducción). Endpoints relevantes: `rtv/v1/` (canales/EPG/usuario), `rtv/v1/widevinedrm`, `rtv/v1/drm`, `rtv/v1/vodrm`, `sm/v1/` (sesión), `sa|sb/v1/`, `search`, `reco`. Es una API **distinta** de la `pc.orangetv…` que ya conocíamos (perfil "PC"/companion).
- El dato clave es el endpoint **getLivePlayingInfo** (interfaz `PlayerEndPoint`). Parámetros: `tsService, channelId, programId, recordingId, serialNumber, hasCasToken, json`. Devuelve `LivePlayingDto.LivePlaying` con campos: **`casToken`, `sourceType`, `url`, `thumbnailsUrl`, code, message**.
  → Es decir: con el **serial del terminal** (+ modelId para VOD) y una sesión válida, el backend devuelve la **URL del manifiesto** y un **casToken** de acceso condicional.
- **Pipeline DRM:** `com.orange.es.player.drm.DrmManager.createDrmSessionManager(licenseUrl, token, drm, isDash, looper)`. Es **Media3/ExoPlayer puro**: `FrameworkMediaDrm` + `DefaultDrmSessionManager` + `HttpMediaDrmCallback(licenseUrl)`. El `casToken`:
  - PlayReady → se inyecta como `PLAYREADY_CUSTOM_DATA_KEY`.
  - Widevine/DASH → la autorización viaja en la `licenseUrl` (endpoint `widevinedrm`), no como custom data.
  No hay DRM nativa propia: usa el Widevine/PlayReady del **sistema de cada deco** (por eso el APK de Orange no trae `.so` de DRM).

### 4.2 Validación en el arranque (lo que hace falta para tener sesión)

- La sesión no sale de usuario/contraseña: el deco se autentica con un **certificado de dispositivo** que firma un servicio **privilegiado del proveedor**. La app sólo delega.
- Abstracción común `com.orange.es.wasabi.dcs.DCSParams` con dos implementaciones:
  - **KAON → `DCSSuricataParams`** usa `com.kaon.orangecheckservice_library.OrangeCheckManager`. `getSerialNumber()` y `getResponseWithCertificate(VoiceRequest)` / `getResponseWithCertificateV2(url, payload)` → devuelven un `TokenAuthResponse(status, data)` (el token firmado). Internamente **se enlaza (bindService) al servicio del sistema** con `Intent action "com.kaon.action.IOrangeCheckService"`, paquete `com.kaon.orangecheckservice` (AIDL `IAndroidTVA`). También enlaza `net.quber.settingservice`.
  - **Infinity → `DCSHerculesParams`** usa `com.sagemcom.stb.orangeChecker.orangeCheckerManager` (vía `com.sagemcom.stb.StbManager` y `com.sagemcom.stb.certificate.CertificateManager`), con `getResponseWithCertificate(url, payload)`.
- El token firmado alimenta el flujo de autenticación del broker de Orange (`VP_TOKEN_AUTH_URL = https://osp-auth.prod.vpi.liveservices.fr/v2/token`) y la sesión resultante (SESSION_COOKIE) se usa en las llamadas `stb.orangetv…`.
- **¿El token queda legible para reutilizar?** No para una app normal: los `shared_prefs`/`files` de `com.orange.es.stb` no son accesibles desde adb shell (uid `shell`, SELinux: *Permission denied*), ni habría acceso desde otra app sin root. No hay atajo de "leer el token cacheado".

### 4.3 Diferencias KAON vs Infinity que importan

- **Librerías nativas: idénticas** en ambos APKs (mismos nombres y tamaños, sólo `armeabi-v7a`): `libquickjs`, `libepgsimd`, `libbroadpeak-motorjs`, crashlytics, etc. **No hay `.so` atada al chip** que obligue a duplicar nada. (Corrige la hipótesis previa de "capa nativa distinta Broadcom/KaonMedia": la diferencia real es de *flavor* y servicios de proveedor, no de `.so` en la app.)
- La diferencia de tamaño (72 vs 67 MB) es por recursos/assets del *flavor* (p. ej. `SuricataWording.json` vs `HerculesWording.json`), no por código nativo.
- **Capa de proveedor (lo único que de verdad difiere):**
  - KAON: servicio `com.kaon.orangecheckservice` (en `/system/priv-app`, UID `android.uid.system`). Su `OrangeCheckService` resuelve `com.kaon.action.IOrangeCheckService` **sin permiso declarado en el filtro** → en principio enlazable por una app de terceros (a confirmar si el servicio valida el UID/paquete del llamante).
  - Infinity: servicio `com.sagemcom.server/.StbService` protegido por **`com.sagemcom.server.BIND_STB_SERVICE` con `prot=signature|privileged`** → **sólo** apps firmadas con la plataforma o instaladas como privilegiadas pueden enlazarlo. Una app de usuario (sideload) **no puede**.
- Manifiestos: `uses-library com.sagemcom.stb` y permiso `com.sagemcom.server.BIND_STB_SERVICE` sólo en Hercules; `XrayService` de KaonMedia y `INJECT_EVENTS` sólo en Suricata. No hay ningún `ContentProvider`/servicio de la app de Orange exportado que entregue URLs OTT a terceros.
- **El resto del acceso OTT (endpoints RTV/player, `DrmManager`, Media3) es común** a los dos decos.

## 5. Veredicto de viabilidad

**El pipeline de reproducción es 100% reutilizable y OrangeZap ya lo hace** (Media3/ExoPlayer + Widevine/PlayReady del sistema; sin `.so` propias; minSdk 28 cubre Android 11 y 14). Detectar el deco por `Build.MANUFACTURER/MODEL` ("KaonMedia/KSTB6130" vs "Sagemcom/Orange ES VSB3918") es trivial.

**El cuello de botella es la validación de arranque (el certificado de dispositivo), y aquí sí difiere por deco:**

- **KAON — VIABLE sin Kodi (confirmado en vivo, §8).** Bind de terceros a `com.kaon.action.IOrangeCheckService` **aceptado**; sin `SecurityException`; el servicio **no** valida UID/firma del caller. Una app sideload obtiene `getSerialNumber`, `getCurrentCookie` y `getLivePlayingInfo` (URL de reproducción). El paquete `com.kaonmedia.service.voiceassistant` **no está instalado** en este KAON, así que el camino `getResponseWithCertificate` de la librería Suricata no aplica aquí; la sesión útil sale del propio `OrangeCheckService` (cookie + live info).
- **Infinity — NO viable para un APK de usuario.** El servicio Sagemcom exige `BIND_STB_SERVICE` (`signature|privileged`). Sin firma de plataforma ni instalación como `priv-app`, OrangeZap no puede obtener el certificado/token. Opciones: (a) seguir dependiendo del plugin/entorno Kodi que sí tiene ese acceso; (b) instalar OrangeZap como app privilegiada firmada (requiere acceso de sistema al deco, no es un sideload normal); (c) que el deco siga sirviendo IPTV/multicast local y OrangeZap consuma eso en vez del OTT autenticado.

**Conclusión:** sí a "un único APK que detecta el deco", pero **debe ramificar por `Build.MODEL`** en la parte de validación: rama KaonMedia (bind a OrangeCheckService) y rama Sagemcom (bind al StbService, sólo con privilegios). El acceso OTT en sí (endpoints + DRM) es idéntico y compartido. No hay forma de "leer un token ya cacheado": la clave privada vive en el servicio de proveedor y hay que pedirle que firme.

## 6. Preguntas abiertas / pendientes de David

- ~~Prueba real de bind en el KAON~~ → **hecha (§8).** Bind OK; serial + cookie + livePlayingInfo (URL) entregados a app de terceros. Pendiente de diseño 0.9.1: cablear cookie/URL en el player OrangeZap y decidir si hace falta `registLogin` fresco vía `net.quber.settingservice` cuando no haya sesión.
- **Infinity:** decidir vía (plugin Kodi / app privilegiada firmada / IPTV local). ¿Tenemos forma de firmar/instalar OrangeZap como `priv-app` en el Sagemcom? Probablemente no sin soporte del operador.
- Confirmar nivel Widevine (se espera L1 por hardware en ambos); `dumpsys media.drm` no fue legible desde adb shell (sin permisos). No bloquea el diseño.
- No se han extraído ni se extraerán el certificado, serial ni tokens: sólo se ha analizado el mecanismo.

---
_Generado el 12-dic-2026. Análisis de solo lectura; no se modificó la app de Orange ni se instaló nada en este trabajo._


## 7. Validación del caller en Infinity (profundización)

_Ampliación pedida por David (t134u). Solo lectura: dumpsys/adb pull + decompilación de `SgcStbService.apk` y `com.sagemcom.stb.jar` del propio Infinity. Sin instalar nada. Certificados, seriales, cookies, logins y passphrases: redactados._

### 7.1 Cadena exacta que usa Orange (Hercules)

1. `HerculesManager` (ctor) hace `context.bindService(StbManager.getStbServiceIntent(), this, BIND_AUTO_CREATE)`.
2. Intent fijo: action = nombre de la interfaz `com.sagemcom.stb.IStbManager`, component = `com.sagemcom.server/.StbService`.
3. En `onServiceConnected`: `new StbManager(IBinder)` → wrappers Java sobre el AIDL.
4. `DCSHerculesParams.initCheckManager()` toma `stbManager.getorangeCheckerManager()`.
5. Token de arranque: `orangeCheckerManager.getResponseWithCertificate(url, payload)` → respuesta JSON → `TokenAuthResponse(status, data)` hacia `VP_TOKEN_AUTH_URL`.
6. Serial: `getCustomerSerialNumber()` (AIDL remoto). Identidad de dispositivo adicional: `getDeviceId()` / firma mTLS leen el PKCS12 del deco (ver 7.4).

**AIDL relevante (descriptor → métodos):**

| Interfaz | `DESCRIPTOR` | Métodos usados para auth |
|---|---|---|
| `IStbManager` | `com.sagemcom.stb.IStbManager` | `getorangeCheckerManager()` (tx 20), `getCertificateManager()` (tx 17), … |
| `IorangeCheckerManager` | `com.sagemcom.stb.orangeChecker.IorangeCheckerManager` | `getCustomerSerialNumber`, MACs, boot flags, cookie helpers (la firma mTLS del token **no** va por este AIDL; ver 7.4) |
| `ICertificateManager` | `com.sagemcom.stb.certificate.ICertificateManager` | `getSecureCertificate(String)`, `getSecureCertificateAndPassphrase(String)` → `Bundle` con keys `certificate` / `passphrase` |

### 7.2 Control de acceso del servicio (lo que corta a OrangeZap)

Declaración en el manifiesto de `com.sagemcom.server` (`/system/app/SgcStbService`):

- Permiso `com.sagemcom.server.BIND_STB_SERVICE` con **`protectionLevel="system|signature"`** (en `dumpsys` aparece como **`prot=signature|privileged`**: mismo bit `PRIVILEGED` / antiguo `SYSTEM`).
- Servicio `com.sagemcom.server.StbService`: **`android:exported="true"`** pero **`android:permission="com.sagemcom.server.BIND_STB_SERVICE"`** + intent-filter action `com.sagemcom.stb.IStbManager`.

**Quién puede hacer bind:** apps firmadas con la **misma firma** que `com.sagemcom.server`, **o** apps instaladas como **privilegiadas** (`priv-app` / flag `PRIVILEGED`).

**Comprobación en código del servicio:** `StbService.onBind()` **solo** devuelve el `IStbManager.Stub`. **No** hay `checkCallingPermission`, `getCallingUid` ni chequeo de firma del caller en el bind del STB. El corte es **100 % el permiso del manifiesto a nivel PackageManager** (el bind falla antes de entrar). (Hay `checkCallingPermission` en otros managers del mismo APK —p. ej. DVR/TV provider—; no aplican al camino del token.)

### 7.3 Firmas: ¿Orange comparte certificado con Sagemcom / plataforma?

Comparación por digest corto de `dumpsys` / KeySets (**valores no reproducidos aquí; solo igualdad**):

| Paquete | KeySet | ¿Misma firma que platform (`android`)? | Flags relevantes |
|---|---|---|---|
| `android` (plataforma) | 1 | — | `sharedUserId=android.uid.system` |
| `com.sagemcom.server` | 1 | **Sí** (mismo digest que platform) | `SYSTEM` (en `/system/app`, **no** marcado `PRIVILEGED`) |
| `com.orange.es.stb` | **7** | **No** | `SYSTEM` + **`PRIVILEGED`** + `UPDATED_SYSTEM_APP`; base en `/system/priv-app/OSP`, update en `/data/app` |

Conclusión: Orange **no** entra por firma compartida con Sagemcom. Entra porque es **`PRIVILEGED`**: `BIND_STB_SERVICE: granted=true` vía la mitad *privileged* de `signature|privileged`. Una app sideload autofirmada (p. ej. `es.davidparamo.zaptv`) **no** tiene ni la firma de plataforma ni el flag privilegiado → **el permiso no se concede** → `bindService` a `StbService` falla.

Todos los paquetes que hoy tienen `BIND_STB_SERVICE: granted=true` en el Infinity son system/priv-app (tvinput, partnerinterface, OSP, setup wizard, etc.). Ninguno es una app de usuario.

### 7.4 Dónde vive realmente el material de firma (y por qué “replicar el token” no salva)

Detalle importante del JAR `com.sagemcom.stb`:

- `getResponseWithCertificate(url, payload)` **no** pide al servicio que firme por Binder: en el proceso del **cliente** abre el PKCS12 en **`/data/vendor/osp/cert.p12`**, monta un `KeyManager` y hace POST HTTPS con certificado de cliente (mTLS) al `url` de auth.
- `getDeviceId()` también lee ese PKCS12 (CN del subject).
- `ICertificateManager.getSecureCertificate*` sí va por Binder (mismo muro `BIND_STB_SERVICE`).

Inspección en el deco (solo metadatos):

- El directorio `/data/vendor/osp/` lista nombres (`cert.p12`, `cert2.p12`, `cert3.p12`, …) pero **abrir/stat de `cert.p12` → Permission denied** para el uid `shell` (DAC/SELinux `vendor_data_file`). Una app de usuario queda igual de bloqueada.
- Existe un `/system/etc/certs/sana/oge-VSB3918-osp-9G01.p12.enc` legible en nombre, pero **cifrado** (`.enc`); no sustituye al PKCS12 en claro bajo `/data/vendor/osp/`.
- Prefs/files de `com.orange.es.stb` y `com.sagemcom.server`: inaccesibles desde adb shell / `run-as` (no debuggable).

**Atajo del ContentProvider de login (no es el token de dispositivo):**

- Authority `com.sagemcom.authentification.provider` → `com.sagemcom.stb.partnerinterface/.orangeChecker.authentificationContentProvider`.
- Manifiesto del APK: **`android:exported="true"`**, **`android:enabled="false"`** (deshabilitado en estático), y **sin** `readPermission`/`writePermission`. En runtime el provider **sí estaba registrado y respondía** (algo del sistema/partner lo habilita o lo sirve igual): desde adb shell, `content query` **devuelve filas** (cookie de sesión / login / password de la app Orange). **Valores omitidos a propósito**; no se usan ni se reutilizan (regla de OrangeZap: no reusar identidad/sesión/contraseña Orange).
- Eso **no** entrega el PKCS12 ni un token firmado por el deco para `osp-auth`. Como mucho filtra credenciales de cuenta STB, que además no debemos manejar. No abre el camino OTT “como el deco”.

`DeviceInfoProvider` (`com.sagemcom.stb.factorydata`) sí exige `READ_INFO_DATA` (`signature|preinstalled`) → shell/user app denegados.

### 7.5 ¿Alguna ruta no-system viable en Infinity?

| Ruta | ¿Viable para OrangeZap sideload? | Bloqueo |
|---|---|---|
| Bind a `StbService` + `getorangeCheckerManager` / `CertificateManager` | **No** | `BIND_STB_SERVICE` = `signature\|privileged` |
| Leer `/data/vendor/osp/cert.p12` y firmar mTLS en proceso propio | **No** | DAC/SELinux vendor; sin root / contexto vendor |
| Reutilizar cookie del provider de autenticación | **No** (y prohibido por reglas del proyecto) | No es el cert de dispositivo; expone cuenta; no autoriza el pipeline OTT de deco |
| Token cacheado en prefs de Orange | **No** | `/data/data/com.orange.es.stb` inaccesible |
| TvInput / canal IPTV vía stack Sagemcom (`StbView`) | **No** sin privilegios | El player Hercules enlaza el mismo `StbManager`; TvInput es priv-app con `BIND_STB_SERVICE` |
| `content://android.media.tv/channel` desde shell | Sin filas útiles aquí | Además suele exigir permisos TV/EPG |

**Rutas reales que quedan (igual que el veredicto §5):**

1. **Plugin / entorno Kodi** (u otro componente que ya tenga el acceso que OrangeZap no tiene).
2. **Instalar OrangeZap como `priv-app` firmada por el operador / plataforma** (firma Orange de OSP **o** firma platform + privilegio) — requiere acceso de sistema al deco (no sideload normal). Firmando solo con la clave de David **no** basta.
3. **IPTV/multicast local** si se obtiene la URL por otro medio que no pase por el cert de dispositivo (fuera del alcance de este bind; no aparece un helper exportado que la regale).

### 7.6 Respuesta directa

**¿Puede una app autofirmada de usuario obtener un token de dispositivo válido en el Infinity?** **No.**

**Mecanismo que lo bloquea (en orden):**

1. **Primario:** permiso `com.sagemcom.server.BIND_STB_SERVICE` con nivel **`signature|privileged`**. Sin firma de `com.sagemcom.server`/platform y sin ser `PRIVILEGED`, el bind a `StbService` no se concede. Orange entra por ser privilegiada, **no** por compartir firma.
2. **Secundario (aunque se “saltara” el bind):** el PKCS12 de cliente en `/data/vendor/osp/cert.p12` es ilegible para apps de usuario; sin él no hay mTLS de `getResponseWithCertificate`.
3. **No hay** chequeo extra de UID en `onBind`, pero tampoco hace falta: el permiso del servicio basta. **No hay** helper exportado que entregue el cert/token a terceros.

**Qué necesitaría David para que funcionara en Infinity:** firma/instalación como app privilegiada del operador (o root/vendor context para el PKCS12 — no aplicable en uso normal), o seguir con Kodi / IPTV local. Replicar la “estructura” AIDL en OrangeZap **no cambia nada**: el muro está en PackageManager + SELinux, no en la forma del cliente.

---
_§7 añadido 12-dic-2026 (Europe/Madrid). Análisis de solo lectura; no se instaló nada; no se reutilizan credenciales observadas._

## 8. Prueba de bind en KAON (en vivo)

_Pedido por David (t131u «Adelante con la prueba en el KAON», t135u «acaba la prueba en el KAON»). App throwaway `es.davidparamo.kaonprobe` (no OrangeZap), firmada con la clave de debug de David. Solo KAON (`192.168.68.53`). Infinity no tocado. Valores (serial, cookie, URL) **nunca** registrados: solo forma/longitud._

### 8.1 Contrato AIDL real (corrección respecto al nombre del paper)

El **intent-filter action** es `com.kaon.action.IOrangeCheckService`, pero la interfaz Binder que devuelve el servicio **no** se llama `IOrangeCheckService`. Es:

| Campo | Valor |
|---|---|
| Intent action | `com.kaon.action.IOrangeCheckService` |
| Package | `com.kaon.orangecheckservice` |
| Component | `com.kaon.orangecheckservice/.OrangeCheckService` |
| AIDL DESCRIPTOR | `com.kaon.orangecheckservice.IAndroidTVA` |
| Callback DESCRIPTOR | `com.kaon.orangecheckservice.IAndroidTVACallback` |

**Métodos y códigos de transacción** (`IAndroidTVA.Stub`):

| tx | Método | Params → return |
|---|---|---|
| 1 | `registLogin` | `(String userId, String password) → String` (cookie; hace red; **no** llamar en main) |
| 2 | `getSerialNumber` | `() → String` (terminalId) |
| 3 | `getCurrentCookie` | `() → String` (hace red/wait en cold start; **no** main) |
| 4 | `registCallback` | `(String packageName, IAndroidTVACallback) → void` |
| 5 | `getLivePlayingInfo` | `() → String` (URL de live; hace red si cache vacía; **no** main) |

**Cómo lo usa Suricata (`DCSSuricataParams` / `OrangeCheckManager`):**

- Bind: `Intent(action=com.kaon.action.IOrangeCheckService).setPackage("com.kaon.orangecheckservice")` (`ServiceInstance.bindService`).
- `getSerialId()` en DCS llama `OrangeCheckManager.getSerialNumber()`, que en la librería lee el ContentProvider CAS (`net.quber.tvinput…/terminal`) — **pero** el AIDL `IAndroidTVA.getSerialNumber()` del servicio de sistema también entrega el terminalId (probado).
- `getResponseWithCertificate(url, mac, deviceId, houseHoldId, authSessionId, …)` construye un `VoiceRequest` y llama a **otro** servicio: `com.kaonmedia.service.voiceassistant` / `IVoiceAssistantService.getResponseWithCertificate` (tx 4) o V2 (tx 6). **Ese paquete no está instalado en este KAON** (`pm list` sin `com.kaonmedia.service.voiceassistant`).

**Manifiesto del servicio en el deco** (`/system/priv-app/OrangeCheckService`, v0.3.7, `sharedUserId=android.uid.system`):

- `OrangeCheckService`: intent-filter `com.kaon.action.IOrangeCheckService`, **sin** `android:permission`, sin chequeo de caller.
- `onBind()` solo `return this.binder`. **0** usos de `getCallingUid` / `checkCallingPermission` en el paquete (jadx del APK del dispositivo).

### 8.2 Método de la prueba

1. Extraer AIDL del flavor Suricata (`src-KAON`) + confirmar manifiesto del APK del sistema en el KAON.
2. Proyecto mínimo en `/workspace/orangezap-notes/analysis/kaonprobe/` (`applicationId=es.davidparamo.kaonprobe`), AIDL idéntico, Activity que hace bind + llamadas; tag logcat `KaonProbe`; `shape()` solo length/kind.
3. `<queries>` para `com.kaon.orangecheckservice` (Android 11 package visibility).
4. Instalar **solo** en KAON (`adb -s 192.168.68.53:5555`, guard de manufacturer/model), `am start`, recoger logcat, **desinstalar** y verificar `pm list packages es.davidparamo.kaonprobe` vacío.

### 8.3 Resultado (redactado) — 12-dic-2026 Europe/Madrid

| Paso | Resultado |
|---|---|
| Package visibility | `com.kaon.orangecheckservice` **VISIBLE** |
| `com.kaonmedia.service.voiceassistant` | **NOT INSTALLED/VISIBLE** |
| `bindService` | **returned=true** |
| `onServiceConnected` | **sí** → `ComponentInfo{com.kaon.orangecheckservice/…OrangeCheckService}` |
| SecurityException / rechazo por firma/UID | **ninguno** |
| `getSerialNumber` | **OK** — `len=36` `kind=uuid-like` |
| `getCurrentCookie` | **OK** — `len=128` `kind=base64-like` |
| `getLivePlayingInfo` | **OK** (en worker thread) — `len=154` `kind=url-like` (no JSON; string URL) |
| `registCallback` | **OK** (sin excepción) |
| `registLogin` | **no llamado** (sin credenciales en la sonda) |
| Primera pasada `getLivePlayingInfo` en main | falló (`NetworkOnMainThreadException` / el Stub exige background) → corregido |

Fuente del servicio (jadx): `getLivePlayingInfo` devuelve cache `mLivePlayingInfo` o llama `requestLivePlayingInfo(bcgUrl, mLoginCookie, mLoginTimestemp)`. Con sesión ya abierta por el sistema, un tercero obtiene la URL sin login propio.

### 8.4 Conclusión para OrangeZap 0.9.1 (rama KAON)

**Sí: OrangeZap puede reutilizar la sesión del deco en el KAON sin Kodi**, enlazando `OrangeCheckService` con el AIDL `IAndroidTVA` e invocando al menos:

1. `getSerialNumber()` — identidad de dispositivo  
2. `getCurrentCookie()` — cookie de sesión BCG/OTT  
3. `getLivePlayingInfo()` — URL de live (y presumiblemente token embebido en la URL; forma `url-like`, ~154 chars en la prueba)

**No hace falta** ser `priv-app` ni compartir firma con Kaon. **Sí hace falta** llamar fuera del main thread.

**Matices:**

- `getResponseWithCertificate` vía VoiceAssistant **no está disponible** en este firmware (paquete ausente). Si 0.9.1 necesita un token VP fresco firmado por cert (flujo Voice Portal), hay que mapear cómo lo hace hoy `com.orange.es.stb` Suricata en este build (¿solo cookie BCG? ¿otro endpoint?). Para reproducción live OTT vía BCG, cookie + `getLivePlayingInfo` bastan según esta prueba.
- `registLogin` (login fresco) no se probó; las credenciales las lee Orange de `net.quber.settingservice` — posible siguiente sonda si la cookie viene vacía tras reboot en frío.
- Infinity sigue **bloqueado** (§7); esta prueba no cambia eso.

### 8.5 Limpieza

- `adb uninstall es.davidparamo.kaonprobe` → Success  
- `pm list packages es.davidparamo.kaonprobe` → **vacío**  
- Código de la sonda: `/workspace/orangezap-notes/analysis/kaonprobe/`  
- APK de sistema del KAON (análisis): `/workspace/kaon-re/OrangeCheckService-from-device.apk` (no va al repo)

---
_§8 añadido 12-dic-2026 (Europe/Madrid). Prueba en hardware propio con OK explícito de David; sin secretos en claro; sonda desinstalada._
