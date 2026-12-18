# OrangeZap — Validaciones de arranque de Orange TV en KAON e Infinity (B46)

_Análisis estático (jadx 1.5.0 con --show-bad-code, apktool) de com.orange.es.stb 7.12.14 (flavor **Suricata** en el KAON y **Hercules** en el Infinity), de com.kaon.orangecheckservice (servicio de sistema del KAON) y de SgcStbService / com.sagemcom.stb.jar (Infinity). No se ha tocado ningún deco, no se ha instalado nada y no se ha hecho ninguna llamada a servidores de Orange. Aquí solo hay nombres de clases y métodos, sin copiar código de Orange, y ni tokens, ni cookies, ni seriales._

_Fecha: 15-dic-2026 (Europe/Madrid). Material de trabajo: /workspace/kaon-re/startup/ (decompilado bad-code, no va al repo)._

Leyenda: **[C]** = confirmado leyendo el código · **[I]** = inferido (hay que verificarlo en el deco) · **[?]** = no se sabe.

---

## 0. Resumen en 6 líneas

1. Orange TV **es el launcher (HOME)** de los dos decos: NavigationActivity con MAIN+HOME (prioridad 2, preferida con mAlways=true en el Infinity). Al encender, Android abre Orange y Orange hace sus validaciones **dentro de NavigationActivity, en el SplashFragment** (la animación Lottie splash_progress). **[C]**
2. La secuencia es igual en los dos decos (núcleo común tv_core / domain-layer). Solo cambia la capa del fabricante: en el KAON pregunta a net.quber.settingservice + com.kaon.orangecheckservice, y en el Infinity a com.sagemcom.server/StbService. **[C]**
3. El final se marca con BootEvent INIT_APP → SplashFragment.startNormalApp() → WamConfig.setAppLoaded(true) → goToNavigationFragment → consentimientos/perfiles → preroll → loadHomeScene (MenuFragment + escena principal). **No se emite ningún broadcast, ajuste ni log público** que diga «arranque terminado». **[C]**
4. Para una app de terceros, lo único observable de forma fiable es **la UI**: el servicio de accesibilidad (que OrangeZap ya tiene) puede ver que desaparece com.orange.es.stb:id/splash_progress y se carga parent_menu_layout. **[C ids / I comportamiento]**
5. **Problema actual [I, muy probable]:** ZapAccessibilityService abre OrangeZap 2,5 s después de ver NavigationActivity (si el deco lleva menos de 180 s encendido), y eso **ocurre con el splash todavía en pantalla**. Orange sigue validando en segundo plano, pero no llega a startNormalApp() (appLoaded sigue en false) hasta que vuelve al frente. Además, en el KAON el directo de Orange se llama KaonActivity y OrangeZap solo reconoce HerculesActivity.
6. **Recomendación:** opción (a) mejorada, es decir, abrir OrangeZap cuando Orange haya terminado de verdad (detectado por accesibilidad mirando la UI) y, en el KAON, además esperar a la cookie del deco. No hacer que OrangeZap sea el HOME. La (b) solo es posible en parte en el KAON y nada en el Infinity.

---

## 1. Arranque del deco (antes de Orange)

### KAON (KSTB6130, Android 11)
| # | Componente | Qué hace | Estado |
|---|---|---|---|
| K0.1 | com.kaon.orangecheckservice → BootCompleteReceiver (BOOT_COMPLETED) | Arranca OrangeCheckService (proceso de sistema, uid system). | [C] |
| K0.2 | OrangeCheckService.onCreate | Registra un receiver para com.kaonmedia.STAND_BY / WAKE_UP (inyecta las teclas 223/224). | [C] |
| K0.3 | IAndroidTVA.registLogin(user, pw) → requestLoginServer | Login contra el BCG de Orange con las credenciales del deco. Guarda la cookie (PreferencesUtil + RMSProvider "Current_Cookie"), **avisa a los callbacks registrados** (mCallbackMap → IAndroidTVACallback.onCurrentCookie), manda el broadcast **protegido** com.kaon.orangecheckservice.action.LOGIN_STATUS **solo a net.quber.orangeftu** y pone isFirstRunning=false. | [C] (el cuerpo del bucle de callbacks no se decompila bien: que se llame a onCurrentCookie es [I]) |
| K0.4 | ¿Quién llama a registLogin al arrancar? | La librería de Orange lo llama en getNewCookie() (forceLogin). En frío, lo más probable es que sea net.quber.orangeftu / net.quber.settingservice. | [I] |
| K0.5 | net.quber.settingservice (IQuberSettingJavaService) | Guarda los flags de plataforma **isBootFinished (tx 29)** e **isWakeupFinished (tx 30)**, más la URL RTV/SB, el usuario/clave y la última cookie. | [C] interfaz / [?] quién los activa y si deja enlazar a terceros |

### Infinity (Sagemcom VSB3918, Android 14)
| # | Componente | Qué hace | Estado |
|---|---|---|---|
| I0.1 | com.sagemcom.server/.StbService (protegido por BIND_STB_SERVICE, signature\|privileged) | Expone IStbManager → IorangeCheckerManager, ICertificateManager, HdmiManager, etc. | [C] |
| I0.2 | orangeCheckerService (m.f en SgcStbService) | is_boot_finished / is_wakeup_finished empiezan en false. setBootFinished(true) lo llama **otro cliente por binder**: no está ni en la app de Orange ni en las APK extraídas. getNewCookie hace el login y el registro del terminal dentro del propio servicio. Log tag: srv_orangeCheckerService. | [C] / [?] quién activa el flag |

---

## 2. Secuencia de validaciones de Orange al abrirse (común, con lo que cambia por deco)

Punto de entrada: Android lanza HOME → **NavigationActivity.onCreate** → observeInitApp().

| Paso | Clase / método | Qué comprueba | KAON (Suricata) | Infinity (Hercules) |
|---|---|---|---|---|
| 0 | Application: SuricataApplication / HerculesApplication | DI (Koin), Firebase/Crashlytics. | [C] | [C]. HerculesManager hace bindService(StbManager.getStbServiceIntent()) al construirse. |
| 1 | NavigationActivity.observeInitApp | ¿Se puede iniciar ya? | DCSSuricataParams.canInitApp() = **true**: sigue sin esperar. [C] | canInitApp() = false: **espera a InitAppObserver**, que se pone en true en HerculesManager.onServiceConnected cuando se ha enlazado StbService (y además desactiva la audiodescripción y fija el fader). [C] |
| 2 | NavigationActivity$handleInitApp$1 | dcsParams.initObjectCheckManager(); si **!WamConfig.isAppLoaded()** → goToSplash(). | Crea OrangeCheckManager (enlaza IOrangeCheckService, QUBERSETTINGSERVICE, rmsservice y voiceassistant). [C] | initCheckManager(): toma stbManager.getorangeCheckerManager() y lee el EDID por HdmiManager. [C] |
| 3 | SplashFragment.init → setUpView → restartBoot | Borra el PIN del reproductor y obtiene el advertisingId. | [C] | [C] |
| 4 | BaseSplashViewModel.initAppStatus → InitLocalFilesUseCase | Ficheros locales, wording y estilos. | [C] | [C] |
| 5 | **PreBootUseCase** → SuricataPreBootBusinessLogic / HerculesPreBootBusinessLogic | (a) **Hay red**: ConnectivityKt.isNetworkAvailable, reintento cada 1 s. (b) Inicia el checker. (c) **El deco ha terminado de arrancar**: getBootCompletedInfo() / getBootCompleted() → isBootFinished(), reintento cada 1 s **sin límite**. | isBootFinished = settingservice tx 29. [C] | isBootFinished = IorangeCheckerManager (StbService). [C] |
| 6 | **OrangeCheckerUseCase(forceLogin=false)** → ReDoOrangeCheckerBusinessLogic → IDeviceManager.initOrangeChecker → DCS*Params.getOrangeCheckInfo | (a) awaitNetworkAvailable. (b) **isWakeupFinished**, reintento cada 1 s. (c) Lee RTV_URL, SB_URL, USERNAME, PASSWORD y **RTV_COOKIE** del servicio del fabricante (getLastAuthCookie, o getNewCookie si forceLogin). (d) Comprueba que no falta ninguno. (e) Fija userName, appBrand y EDID. Si falla → BLOCK_NOT_LOGGED / BLOCK_COMPATIBILITY. | getRtvUrl/getSbUrl/getUserID/getUserPW/getLastAuthCookie|getNewCookie (este último llama a registLogin de OrangeCheckService). [C] | getRtvUrl/getSBUrl/getLogin/getPassword/getCookieLastAuthentification|getNewCookie. [C] |
| 7 | **BootUseCase** → (SuricataBootDeviceBusinessLogic: vuelve a hacer initObjectCheckManager) → **BootDeviceBusinessLogic.execute** | Ver 7.1–7.7. | [C] | [C] (sin override; se usa la base) |
| 7.1 | InitializePlatformConfigBusinessLogic | Config de plataforma/TCS de Orange y **compatibilidad** (mensaje o bloqueo: versión, bouquet, etc.). | [C] | [C] |
| 7.2 | Credenciales | Usa la cookie RTV del deco o el usuario/clave (de DCS o de las prefs cifradas). Si no hay → bloqueo («no logado»). | [C] | [C] |
| 7.3 | ApplyTcsConfigBusinessLogic | Aplica la config (bouquet 1_PRO, marca). | [C] | [C] |
| 7.4 | LoginRightTvBusinessLogic | Login RTV → LoginStatus.LOGGED_RIGHT_TV. | [C] | [C] |
| 7.5 | isTerminalRegistered (GetTerminalListBusinessLogic, compara getSerialId) → si no está: isMaxTerminals (CheckMaxTerminalsBusinessLogic) → ReDoOrangeChecker(forceLogin=true, 1) → otra vez isTerminalRegistered | **Registro del terminal** y **límite de terminales**. | [C] | [C] |
| 7.6 | RefreshUserConfigBusinessLogic | Perfil, oferta y derechos. Los errores STATUS_STB_ACCESS_DENIED / BOUQUET_NO_COMPATIBLE / LIMIT_STB_TERMINALS hacen que se bloquee. | [C] | [C] |
| 7.7 | initNavigation (incluye SyncNPVRRecordings) + Events.eventStart / STARTING_APP / REBOOT(electrical) | Sincroniza las grabaciones y manda analítica. | [C] | [C] |
| 8 | BaseSplashViewModel.bootDevice$lambda → BootEvent | Traduce el resultado a INIT_APP o BLOCK_* (COMPATIBILITY, NOT_LOGGED, MAX_TERMINALS, BOOT_TIMEOUT, BOUQUET_OR_SP_NO_COMPATIBLE, LIMIT_STB_TERMINALS). | [C] | [C] |
| 9 | SplashFragment.observeViewModel (INIT_APP con compatibilidad OK) | **initMQTT()** + **startNormalApp()**. | [C] | [C] |
| 10 | NavigationActivity.goToNavigationFragment → ActivityViewModel.launchNextScreen | Consentimientos Didomi → SetupScreen (Consent, Compass errors, ProfileIntro, ProfileSelection, KidsDialog, Home). | [C] | [C] |
| 11 | loadNextScreen → withPreroll (StartupPrerollOrchestrator, anuncio de arranque) → **loadHomeScene** | Añade MenuFragment en parent_menu_layout y navega a la escena mainEntryPoint. | [C] | [C] |

Fuera del flujo bloqueante: EPG, lista de canales, websocket del portal de voz, MQTT (topics), WatchNext, notificaciones. No hay un paso de «firmware/update» ni de provisión DRM en el arranque. La licencia DRM se pide al reproducir (DrmManager). **[C]**

### 2.1 Lo que pide cada decisión
- Sin red → espera indefinida (paso 5a).
- Deco sin terminar de arrancar → espera indefinida (5c).
- Sin wakeup → espera indefinida (6b).
- Falta credencial o cookie → BLOCK_NOT_LOGGED (diálogo de error de login).
- Máximo de terminales → pantalla de dispositivos (openTerminalConfFragment).

---

## 3. ¿Qué marca el final y quién puede verlo?

| Señal | Dónde | ¿La puede ver una app de terceros? |
|---|---|---|
| WamConfig.setAppLoaded(true) | Memoria del proceso de Orange | **No**. [C] |
| BootEvent INIT_APP (LiveData) | Memoria | **No**. [C] |
| Broadcast de «fin de arranque» | **No existe**. Orange solo manda broadcasts implícitos internos (anh_action_refresh, anh_action_screen_on/off, etc.) en eventos de HDMI y standby. | No hay señal de fin. [C] |
| LOGIN_STATUS (KAON) | Broadcast **protegido** (protected-broadcast) y con setPackage(net.quber.orangeftu) | **No**. [C] |
| IAndroidTVACallback.onCurrentCookie (KAON) | AIDL de OrangeCheckService. **Cualquier app puede llamar a registCallback(paquete, callback)**. | **Sí** (el bind ya se confirmó en vivo el 12-dic). Marca el fin del **login del deco**, no el de la app de Orange. [C bind / I callback] |
| getCurrentCookie() la primera vez tras el arranque (KAON) | Si isFirstRunning, **se queda bloqueado** hasta que termina el login del deco. Hay que llamarlo fuera del hilo principal. | **Sí**. Sirve como «esperar a la verificación del deco». [C] |
| isBootFinished / isWakeupFinished (KAON) | net.quber.settingservice tx 29/30 | [?] Falta comprobar si el servicio deja enlazar a terceros (sin el manifiesto no se sabe). |
| isBootFinished (Infinity) | StbService | **No**: signature\|privileged. [C] |
| Logcat (srv_orangeCheckerService en el Infinity, OrangeCheckService con TRACE solo si ro.debuggable=1) | logd | Solo con READ_LOGS (se concede con adb pm grant). En Android 13+ el sistema pide confirmar al usuario. Es frágil. [I] |
| **UI**: NavigationActivity al frente, **sin** com.orange.es.stb:id/splash_progress y **con** parent_menu_layout lleno (o KaonActivity/HerculesActivity en directo) | AccessibilityService con canRetrieveWindowContent (OrangeZap ya lo tiene) | **Sí**. Es la señal más fiable de que «Orange ya terminó». [ids C, comportamiento I] |

Ojo: **NavigationActivity aparece en primer plano desde el primer segundo**, porque el splash es un fragment suyo. Mirar solo el nombre de la actividad **no sirve** para saber que ha terminado. [C]

---

## 4. ¿Puede OrangeZap hacer la verificación por sí misma? (opción b)

### KAON — en parte
- **Sí**: bind a com.kaon.action.IOrangeCheckService (probado el 12-dic) → getSerialNumber, **getCurrentCookie** (espera al login del deco), getLivePlayingInfo y registCallback. Es justo lo que Orange usa en los pasos 6 y 7.2. OrangeZap ya lo hace en KaonOrangeCheck.
- **registLogin(user, pw)**: técnicamente se puede llamar, pero las credenciales del deco están en net.quber.settingservice (no sabemos si es accesible). Además, cada login o registro de más **puede gastar plazas de terminal** (LIMIT_STB_TERMINALS / MAX_TERMINALS) o pisar la sesión de Orange. **No recomendado.** [I]
- Los pasos 7.1 y 7.3–7.7 son llamadas al backend de Orange con la cookie. OrangeZap solo necesita la parte de canales, EPG y LivePlayingInfo, y **no debe** registrar terminales ni repetir LoginRightTv. [I]
- Riesgo: getCurrentCookie **no tiene timeout** en el servicio. KaonOrangeCheck solo limita el bind (8 s), así que justo después de arrancar puede bloquear su hilo mucho tiempo. Hay que envolverlo con un timeout propio. [C]

### Infinity — no
- El certificado, la cookie y los flags están detrás de StbService (BIND_STB_SERVICE, signature|privileged). Una app instalada por sideload **no puede enlazarlo** (confirmado, §7 del análisis OTT). Solo sería posible siendo priv-app o con la firma de plataforma, y eso no es viable. [C]
- Lo que sí puede hacer OrangeZap es usar su propia cuenta ZapTV/OrangeAccount (API «PC») para el OTT, como ahora. Eso no sustituye a la validación del deco: es otra sesión distinta.

---

## 5. Las tres opciones de David

### (a) OrangeZap se abre sola cuando termina la verificación de Orange — **VIABLE (recomendada)**
- **Mecanismo**: ZapAccessibilityService (ya existe). Los servicios de accesibilidad están **exentos de la restricción de abrir actividades en segundo plano** en Android 10–14. Además, OrangeZap declara SYSTEM_ALERT_WINDOW, que es otra exención si se concede. [C plataforma]
- **Cambio necesario** [I, diseño]:
  1. Después de arrancar (uptime < ~5 min) y con Orange al frente, **no abrir hasta** que, por TYPE_WINDOW_CONTENT_CHANGED, se cumplan estas condiciones: no hay ningún nodo com.orange.es.stb:id/splash_progress, parent_menu_layout tiene hijos (o Orange ya está en directo) y no hay ningún diálogo de error de Orange (BLOCK_*) en pantalla. Margen de 1–2 s. Timeout de seguridad de ~120 s. Pasado ese tiempo, si sigue el splash o hay un error, **no abrir** y dejar Orange visible para que David vea el error.
  2. Solo en el KAON, además: getCurrentCookie() en un hilo aparte con timeout (por ejemplo 60 s) antes de empezar el OTT de OrangeZap.
  3. Corregir la detección del directo: añadir **KaonActivity** además de HerculesActivity (ZapAccessibilityService.isLive y ZapState).
- **Alternativa sin accesibilidad**: un receiver de BOOT_COMPLETED más un sondeo. Pero no podría ver el splash, así que solo sabría «esperar X segundos», y para abrir la actividad necesitaría SYSTEM_ALERT_WINDOW concedido (appops por adb). Es peor.
- **Permisos**: la accesibilidad hay que activarla una vez. En Android 13+ (Infinity), si la APK no se instaló por sesión, aparecen los «ajustes restringidos». Con adb install no pasa. Se puede activar con settings put secure enabled_accessibility_services (por adb, con OK de David). [I]
- **Riesgos**: si se abre antes de tiempo, Orange se queda con appLoaded=false. Entonces, si después se delega un canal en Orange, handleInitApp → goToSplash vuelve a lanzar todo el arranque. Puede haber bucles con el HOME de Orange (ya hay antirrebote de 4 s). No toca la app de Orange ni el deco.

### (b) OrangeZap hace la verificación — **KAON en parte / Infinity no** (ver §4)
Sirve para que OrangeZap **espere** a la sesión del deco (KAON), pero no para **sustituir** el arranque de Orange. Orange se seguirá abriendo como HOME y validando de todas formas.

### (c) OrangeZap siempre abierta — **NO RECOMENDADA como HOME/kiosco**
- **HOME**: se podría declarar MAIN+HOME y fijarlo con cmd package set-home-activity (Android 11 y 14). **Riesgos serios**: Orange dejaría de abrirse al arrancar y su validación (login RTV, registro del terminal, MQTT, sync de grabaciones, gestión de standby/screen-on, botón HOME del mando, enrutado de teclas a Alexa en el Infinity, FTU en el KAON) no se haría hasta que alguien la abriera. Si OrangeZap falla al arrancar, la pantalla se queda en negro o en FallbackHome, y para arreglarlo hace falta adb. Además, una actualización de Orange (UPDATED_SYSTEM_APP) puede volver a ponerse como preferida. [I]
- **Kiosco / lock task**: necesita device owner (dpm set-device-owner), que no se puede poner en un deco ya provisionado con cuentas, y sería muy invasivo. **No.** [C plataforma]
- **«Volver siempre al frente»** con accesibilidad: es la variante suave de (a). Viable, pero solo si se respeta que David abra Orange a propósito (ajustes, Netflix, apps). Si no, se pelea con él.
- Un servicio en primer plano mantendría vivo el proceso, pero no la pantalla. No resuelve el problema.

---

## 6. Recomendación

1. **(a) mejorada**: abrir OrangeZap **solo cuando Orange ha terminado su arranque**, detectado por accesibilidad con los ids splash_progress y parent_menu_layout, más un timeout y sin abrir si hay un error de Orange. En el KAON, además, esperar a getCurrentCookie (con timeout). Orange sigue siendo el HOME y hace sus validaciones sin que nadie la interrumpa: **cero riesgo para el deco**.
2. Corregir ya, en la próxima versión: KaonActivity en la detección del directo, y timeout en KaonOrangeCheck.getCurrentCookie.
3. Antes de programarlo, **verificar en el deco** (solo lectura, con uiautomator dump en un arranque en frío, sin capturas de pantalla seguidas) que esos ids aparecen y desaparecen como se espera, y medir cuánto tarda el splash. Primero en el KAON, cuando vuelva a estar en línea, porque es la primera instalación de la nueva interfaz (B46).
4. Descartar (c) como HOME o kiosco. Dejar (b) en el KAON solo como «esperar a la sesión del deco».

## 7. Preguntas abiertas para David
- Cuando dices «verificación», ¿te refieres a lo que se ve en pantalla (la animación de Orange hasta que sale el menú o el directo) o a que fallen los canales si OrangeZap se abre demasiado pronto? El análisis apunta a lo segundo como causa probable.
- Después de arrancar, ¿OrangeZap debe abrirse en directo (PlayerActivity) o en su pantalla principal?
- Si Orange se queda en un error (sin login, demasiados terminales), ¿prefieres que OrangeZap no se abra para que veas el error? Es lo que propongo.
- ¿Me das permiso para hacer un uiautomator dump de solo lectura en un arranque en frío del Infinity (y del KAON cuando vuelva) para confirmar los ids?
