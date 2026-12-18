# OrangeZap · CHANGELOG

## 0.9.3.2 (versionCode 51) — 16 dic 2026 · branch v092 (commit original b6369f8)
Correcciones de lo que David vio en el Infinity con la 0.9.3.1 y de los cambios que dejó apuntados en Figma. Revisada solo en capturas de prueba (Paparazzi), no en el televisor.
- **Estrella sobre la tarjeta:** al desplazarse a la derecha en la fila de acciones del banner, la estrella (y otros iconos) se pintaba encima de la tarjeta del canal. La fila ahora se recorta en su marco (`actionsFrame.clipChildren`).
- **Franja oscura del borde derecho:** se quita el fundido opaco (#0B0C12); los botones se desvanecen con un fundido de 160 px hacia transparente, solo a la derecha.
- **Pistas de teclas del banner** en la línea del nombre del canal, a la derecha de «N · Canal» (Figma 256-344).
- **Cortina de cambio de canal (Figma 297-2017):** logo del canal (263×160) en lugar de la marca OrangeZap, y debajo el cargador (pista 280×4, barrido 88×4) con «Cargando…».
- **Minutos en Inicio (Figma 259-647):** «Quedan N min» caía a una segunda línea oculta; ahora va en la misma línea que el horario, reduciendo el tamaño si no cabe.
- **Guía y Últimos 7 días (Figma 261-742):** la pista pasa a «CH + / −  Cambiar de canal».
- **Barra de retroceso (Figma 286-1065):** velo `DitherGradient` en `LiveShiftView`.
- **Canales HDR en «Cargando»:** en M LALIGA HDR (111) y M LALIGA 2 HDR (122) el sintonizador IPTV responde «channel not found», no llega imagen y la cortina se queda en «Cargando…» porque solo se quita con el primer fotograma. Ahora, si el IPTV no da imagen y el sintonizador no responde en 9 s, se pasa a OTT sin reintentar el IPTV; si el canal ya falló antes, se intenta OTT a los 4 s (`Prefs iptvMiss`, se olvida si vuelve imagen IPTV). Sin comprobar en el deco si los HDR llegan a verse por OTT.
- **Instalación:** instalada en el Infinity el 16 dic 2026. El KAON respondía «unauthorized» por adb (faltaba aceptar la depuración USB en su pantalla), así que allí no se instaló.

### Pendiente conocido
- La sinopsis del banner termina en puntos suspensivos en las capturas de la 0.9.3.2.
- Iconos de calificación por edad (B45): todavía no implementados. David pidió usar los iconos originales (versión de Wikimedia del 1 abr 2017: TP, 7, 12, 16 y 18), primero en Figma y después en la app.

## 0.9.3.1 — 15 dic 2026 · branch v092
Dos commits del 15 dic 2026, con el versionName sin cambiar en el código (seguía en 0.9.3, versionCode 49); el APK instalado figuraba como vc50. Instalada en el Infinity para que David informara de fallos.
- Velo `DitherGradient` de Inicio y miniguía restaurado (como en 0.9.2.1).
- Degradado del banner restaurado con los colores de la 0.9.2 vc45 (`DitherGradient` transparente → 0xCC000000 → 0xF0000000), también en el banner con sinopsis (I 1.4).
- Aire de 32 px en la fila de acciones del banner; píldora sin icono centrada al enfocar con etiqueta.
- Capturas Paparazzi sobre directo claro.
- David informó después de que la estrella se montaba sobre la tarjeta al desplazarse a la derecha y de que el degradado seguía sin estar bien (corregido en 0.9.3.2).


## 0.9.3 (versionCode 49) — 15 dic 2026 · branch v092 · SIN instalar
versionName 0.9.2.1 → 0.9.3; versionCode 48 → 49. Interfaz de la página Figma «Propuesta 0.9.2» (secciones A–V y 0b) con las medidas de los nodos (1 px Figma = 0,5 dp). Renders Paparazzi comparados pantalla por pantalla en /workspace/orangezap-notes/0.9.3-compare/.
- **Arranque (B46, opción a):** puerta de accesibilidad: OrangeZap solo arranca/se ofrece con el servicio de accesibilidad activo; sin él, aviso que lleva a activarlo.
- **PiP:** cabecera y pistas se ocultan a los 10 s; cualquier tecla las vuelve a mostrar. Atrás corto no cierra el PiP; Atrás largo sí.
- **INFO / sinopsis:** las sinopsis largas (Guía, VOD) se desplazan en vertical despacio (pausa 2 s, 12 dp/s), sin «…». La descripción del banner es un ticker de una línea sin «…».
- **Pistas de tecla:** J (banner) y Pausa (OK Reanudar · Atrás Ir al directo) según el Figma; Inicio con «Atrás Salir».
- **Miniguía e Inicio** ajustados al Figma (pestañas, fila, cabecera).
- **Guía 3.3 / 3.4:** estado «Ya emitido · en Últimos 7 días hasta …» con «Ver en Últimos 7 días»; cabecera de canal enfocable (fondo blanco) con pistas «OK Ver canal · ◀ ▶ Canal · ▼ Programas»; píldoras de día de 65 px y nota «Últimos 7 días ◀ · Próximos días ▶»; esqueleto de carga de la ficha.
- **Últimos 7 días 3.5 / 3.5b:** cabecera, píldoras y ficha con las medidas de la Guía, botones «Reproducir» y favorito; la reproducción U7D usa la barra de Pausa (LiveShiftView): OK = Pausa, ◀ ▶ −/+ 10 s, ▼ = Desde el principio, «Volver al directo».
- **Opciones 3.6:** panel nuevo (filas 616×100, radio 20, foco blanco con escala 1,02 según la nota del Figma, nota y pistas). Quitados «Retroceder/Avanzar 30 s» e «Inicio ZapTV». Selectores de Audio/Subtítulos («La elegida lleva ✓») y Canal para PiP con el programa actual.
- **Ajustes 3.7:** pantalla en dos columnas (840 px, ◀ ▶ cambia de columna), interruptores 72×40, Reloj (izquierda → centro → no), grupo «Avanzado» solo con «Tecla de OrangeZap» (no está en el Figma, pero es la única forma de cambiar la tecla); «Permisos del sistema» solo aparece si falta alguno y la reactivación PiP del KAON solo si está bloqueada. Quitados la lista de favoritos, la tecla extra y la línea Widevine.
- **Cuenta 3.8:** formulario 1000 px, campos 80 px con anillo blanco, tarjeta de estado a la derecha; OK largo/INFO = detalles técnicos. Solo se registran las longitudes de las credenciales.
- **6.3 Cortina de cambio de canal:** marca OrangeZap 60 px, «N · Canal» Bold 28 naranja, programa Bold 44, horario Bold 28 blanco 80 %.
- **6.6 Confirmar grabación:** tarjeta 1100 px (borde blanco 20 %, radio 24), velo 60 %, «… Se guarda en tus grabaciones de Orange TV.», foco inicial en «Grabar programa».
- **Interlineado exacto:** V092.t fija el alto de línea del Figma (setLineHeight).
- **VOD Q 4.1–4.3 (Cine, Series, Deportes):** VodBrowseView nuevo: cabecera «OrangeZap · Sección» y pistas, destacado 1060×700 con velos, título 60/meta/sinopsis con scroll vertical, filas de pósters 240×360 (foco 269×403, anillo 8 px, radio 16/18; episodios 384×216 → 430×242), barra de progreso, sin nombres de proveedor.
- **R 4.4a / 4.4b:** esqueleto de carga y aviso «Cargando X…» a los 4 s; estado vacío con ErrorPattern (icono info, «Ir a …», «Volver al directo», «Atrás vuelve al inicio»). Icono ic_grid nuevo.
- **S 4.5 / 4.6 (fichas):** película con título 68, sinopsis con fundido, «Te quedaste en …», Reanudar/Reproducir, «Desde el principio» (solo con progreso) y favorito; serie con chips de temporada, «N episodios», fila de episodios y pistas «◀ ▶ Episodio · ▲ Temporada · OK Ver · Atrás Volver». Favoritos VOD guardados en local; cola de episodios al reproductor.
- **T 5.1 / 5.2 (reproductor VOD):** pantalla de carga negra (spinner naranja, título 44, «Cargando…» a los 4 s); OSD con la barra de Pausa en modo VOD: chip de estado (En pausa / Reproduciendo / −10 s / +10 s) que se oculta 4,5 s después de reanudar, ◀ ▶ −/+ 10 s (antes 30), ▼ = Siguiente episodio (o Desde el principio en películas), ▲ = Desde el principio en series, MEDIA_NEXT = siguiente, Atrás = volver a la ficha.
- **Botones y chips sin escala:** el foco ya no los agranda un 6 % (V092.SCALE_BUTTON = 1); en el Figma no crecen (6.6 incluido).
- **Últimos 7 días:** pista «◀ ▶ cambiar de canal» en la cabecera; la cabecera es enfocable y ◀ ▶ cambia a otro canal con U7D; ▼ va a los días. Duraciones exactas en horas como «1 h» (CatchupStore.span).
- **Guía:** las píldoras de día se recortan en su contenedor; ficha en emisión con icono de directo, sin favorito, y PiP/Audio/Subtítulos solo cuando aplican (siguen en Opciones).
- **Capturas Paparazzi:** 37 pantallas con datos de prueba iguales a los del Figma (sesión iniciada, género, días); ganchos de prueba OrangeAccount.testConfigured y Prefs.testOverlay (solo JVM).
- **Revisión de posiciones (20:5x):** Últimos 7 días 3.5 y Guía: lista de 720 px (y 296–1016) con fundido inferior de 56 px, primera fila a 10 px (y 306), fila enfocada centrada +16 px (base en y 616) y, en Hoy, 168 px libres bajo la última fila (queda en y 736 con la anterior en 612 y la cortada y difuminada en 240). Inicio 1.1: cabecera en y 516 y pestañas en y 640 (marco «Pestañas» de 72 px), fila de nombre de 41 px pegada a la tarjeta (círculo del número 24 px, nombre en y 929), número de la tarjeta en x 93/195 y 2 px bajo el borde, hora de la ficha 34 px (barra en y 910), pistas de tecla con caja de 60 px para «OK» (borde 2 + relleno 10).
- **Indicador de carga:** SpinnerView propio (arco 270°, 0,9 s por vuelta; naranja en las pastillas de aviso y el reproductor VOD); sustituye al ProgressBar indeterminado y se ve en las capturas JVM. Icono de error naranja rojizo #FF5A4E (6.4 / 5.3).
- **Capturas:** A 1.1 con la pestaña y la fila Recientes (gancho Prefs.testRecents); B2 con el banner debajo del aviso y sin anillo; P 3.8 con la contraseña enmascarada; M 3.5 con el día completo (8 programas antes de 12:45). Nuevas: PiP 6.1 «Cargando…» (0–4 s, Telemadrid), 6.2A «Sigue cargando…» (> 4 s) y «PiP no disponible con este canal». Figma exportado de nuevo (completas-vigentes, idéntico al de la tarde salvo ≤ 0,35 % en H, L 3.4 y M 3.5b).
- No incluidos: iconos de edad B45 ni «versión S».

## 0.9.2.1 (versionCode 48) — 12 dic 2026 · branch v092 (desde beb16c1) · SIN instalar
versionName sigue «0.9.2.1»; versionCode 47 → 48. Cierra lo que la vc47 dejó abierto.
- **Pausa (David 23:17):** Atrás = «Ir al directo» (cierra la barra y vuelve al punto en directo); OK = Reanudar; ▼ sigue como atajo. Pistas: «OK Reanudar · Atrás Ir al directo · ◀ ▶ −/+ 10 s».
- **B42 revertido (David 23:18):** Atrás en el Inicio vuelve a salir como antes (doble Atrás → Orange TV), también con canal. Pista «Atrás Salir».
- **A Inicio:** tarjetas 195×109 px (CardMetrics ya daba 195×109 a 1920 px; comprobado), número Bold 28 px blanco 80 %, borde 2 px blanco 20 %; insignia OTT Bold 16 px (antes 20 px) negro 60 % radio 8 abajo a la derecha (8/10 px); punto «en directo» naranja ≈ 10 px arriba a la derecha (4/10 px); el canal actual lleva siempre bajo la tarjeta el número en círculo blanco 15 % y el nombre Bold 26,88 px.
- **D1 PiP cargando (M8):** una sola cabecera «canal · programa» negro 80 % (la barra blanca del programa ya no sale); velo #101218 con indicador de 40 px, «Cargando…» / «Sigue cargando…» Bold 28 y «Puede que este canal no pueda ir en el PiP con {canal principal} en grande.» Regular 24; pistas con teclas v092 (borde) «OK Intercambiar · Atrás largo Cerrar · OK largo Tamaño», barras negro 80 %.
- **M9 anillo de pulsación larga:** 96 px, umbral único 400 ms (0 / 200 / 400 ms → acción + confirmación con destello), aparece a los 80 ms. En Atrás largo (cerrar PiP), OK largo (tamaño del PiP), OK largo (Opciones, antes 450 ms sin indicación) y OK largo del error VOD (detalles técnicos).
- **Cola de avisos real (M10/M12):** un solo aviso visible, cola por prioridad (fijo > carga > info, luego el más antiguo); lo de menor prioridad espera y sale al irse el actual; dos informativos seguidos: el segundo espera ≥ 1,5 s; informativo 4,5 s ampliable a una pasada completa del ticker (1,2 s + desbordamiento a 48 px/s + 1,5 s, tope 12 s).
- **12 s sin teclas cierra todo panel interactivo** (Guía, Opciones, lista PiP, inicio con canal detrás, avisos con acción…); no los errores (fijos hasta una acción) ni el inicio sin vídeo.
- **B2 «Grabar requiere tu cuenta»:** ActionNotice del Figma (1100 px en x 350 / y 296, candado 36 px, título 40, texto del Figma, «Abrir Ajustes de cuenta» con foco y «Ahora no»); también para Pausa y PiP sin cuenta. D2 usa el mismo componente.
- **Banner:** sin degradado propio (Figma 256-344 no tiene fondo detrás del banner, solo el vídeo).
- **Crítica #12 (Ajustes):** interruptor visible a la derecha (pista naranja «Sí» / gris «No»), título corto y la explicación entre paréntesis como descripción gris, indicador de scroll.
- **Crítica #14 (Series):** temporada activa con relleno 12 % + barra naranja.
- **Escala de fila 1,02 (M4/M5):** Guía y Últimos 7 días ya en 1,02 (sin sombra ahora); Opciones 1,03 + rebote → 1,02 FOSI 160/120 ms; Ajustes 1,03 + sombra → 1,02 sin sombra.
- **Ficha de la Guía:** Audio y Subtítulos muestran su insignia («ES»…) como texto del botón; holgura de 16/12 px alrededor de la fila de botones para la escala 1,06 sin recorte (el foco no lleva sombra, M5).

## 0.9.2.1 (versionCode 47) — 12 dic 2026 · branch v092 · COMPLETA (fidelidad Figma «Propuesta 0.9.2»), SIN instalar
versionName se mantiene «0.9.2.1»; el versionCode sube de 46 a 47 (sustituye a la 0.9.2.1 parcial).
Medidas: 1920×1080 px a densidad 320 (1 dp = 2 px). Zona segura 96/54 px. Componentes nuevos en `V092.kt`: tokens, KeyHint (PistaTecla), ChipV, ActionButton (Boton accion con chip «Requiere cuenta»), AvisoView (Cargando/Info/Fijo), ErrorPattern/ErrorPanel, PipNotice.
### Pantallas reconstruidas
- **H Pausa** (261-822): LiveShiftView reescrita: estado («En pausa», «Retroceso ×N»…), título 40 px, «EN DIRECTO hh:mm», barra 56 px con marcador de directo naranja, «hh:mm · N min por detrás del directo», botones «Ir al directo» (principal) y «Desde el principio», pistas «OK Reanudar» y «◀ ▶ −/+ 10 s». ▼ = Ir al directo.
- **C1 Canal no incluido** (257-597): error a pantalla completa con «Siguiente canal», «Abrir en Orange TV» y «Volver a {canal anterior}»; nota «CH + / − sigue funcionando».
- **C2 Error VOD** (257-603): «No se puede reproducir…» con «Reintentar» (foco) y «Volver a la ficha»; OK largo (≥ 400 ms) = detalles técnicos (el UP que lo cierra ya no pulsa el botón).
- **E Avisos** (258-674): píldora v092 arriba a la derecha dentro de la zona segura; Cargando (indicador), Info (i), Fijo (error + «OK Reintentar»); información 4,5 s; «Sigue cargando…» a los 8 s; B36 intacto.
- **D2 PiP no disponible** (258-653, B34): panel con «Entendido» (foco) y «Elegir otro canal» en lugar del texto de 5 s; Atrás = Entendido; se cierra a los 12 s sin teclas.
- **B Banner** (256-344): márgenes 96 px, imagen→textos 36 px, horario 28 px, fila de acciones con «peek» de 160 px, fila de pistas «▲ ▼ Canal · ◀ ▶ Acciones · OK Elegir · Atrás Cerrar» las 3 primeras veces por sesión (M11), «Requiere cuenta» como chip negro 80 % con candado.
- **A Inicio** (257-521): cabecera lockup + pistas de tecla, pestañas tipo chip (solo texto, indicador naranja si está seleccionada), título de sección 30 px, bloque protagonista (título 40 px, «hh:mm – hh:mm · quedan N min»); zona segura inferior 54 px.
- **G Guía** (261-741): pistas «OK Ver · ◀ ▶ Día · INFO Acciones» + «Últimos 7 días ◀ · Próximos días ▶», día elegido centrado (B38), ficha de 760 px en x = 1064, botones ActionButton.
### Bugs
- **B44** Ficha de la guía (programa de Últimos 7 días): la sinopsis se pintaba encima de la fecha y del estado naranja y las líneas se salían por la derecha; los botones eran píldoras grises planas. Ahora la ficha recorta a su caja y todo va en flujo vertical (sin desplazamientos fijos) hasta x = 1824 px; fecha y estado en una línea con ticker (sin «…»); sinopsis envuelta (3 líneas con desplazamiento vertical); botones ActionButton v092 (64 px, foco blanco con escala 1,06) con «Requiere cuenta» en Grabar.
- **B41** VScrollBox barato en reposo: solo pide fotogramas mientras desplaza; en las pausas, una llamada diferida.
- **B42** Atrás en el Inicio con un canal en pantalla cierra el Inicio y vuelve al directo (Figma «Atrás Cerrar»); sin vídeo sigue el doble Atrás para salir a Orange TV.
- **B39** (ya en la parcial) refresco del retraso de la barra de pausa cada 5 s.

## 0.9.2.1 (versionCode 46) — 12 dic 2026 · branch v092 · PARCIAL (primer paso de fidelidad al Figma)
Medido contra el Figma (1920×1080 px = 960×540 dp, densidad 2,0 del Infinity: 1 dp = 2 px).
- Botones de acción del banner (v092/Boton accion): relleno 14/16 dp (28/32 px), icono 16 dp (32 px), hueco 7 dp (14 px), texto 14 sp (28 px), alto 32 dp (64 px); icono solo = 46 dp (92 px) y con foco se expande con etiqueta con el mismo relleno. Antes: relleno 20 dp, icono 18 dp, texto 13 sp.
- Ticker (Figma «Fin: parada 1,5 s y repite»): pausa de 1,5 s al cerrar cada vuelta (inicio 1,2 s ya estaba).
- Barra de pausa: «N min por detrás del directo» se actualiza solo cada 5 s (en r911 se quedaba en «En directo» tras 65 s).
- NO hecho todavía (ver informe): Reintentar VOD, M8 cabecera única PiP, «Ir al directo», HintKey, anillo M9, cola de avisos, márgenes 96/54 en todos los paneles, chips de día con scroll, etiquetas OTT/HD/«En directo» una a una.

## 0.9.2 (versionCode 45) — 12 dic 2026 · branch v092 (desde v091 0c6ee90)
Interfaz validada por David en Figma «ZapTV – UI», página «Propuesta 0.9.2». Sin cambios de reproducción.

### Sistema de foco y tokens
- Tokens nuevos en `Ui`: ACCENT_ON_FOCUS #B34700, SELECTED_FILL 12 %, NOTICE_BG, ERROR, FOCUS_OUT_MS 120, LONG_PRESS_MS 400.
- Foco sin rebote (M4): entrada 160 ms / salida 120 ms con FOSI.
- Seleccionado ≠ foco (#1/#10): relleno blanco 12 % + barra naranja de 20×2,5 dp bajo el texto (pestañas de la barra y días de la Guía).
- Texto naranja «En emisión» sobre fila con foco en #B34700 (#7) en Guía y Últimos 7 días.
- Ajustes: las filas visitadas ya no se atenúan al 60 % (M6).

### Acciones con etiqueta y tamaños mínimos
- Botones solo-icono del banner (Favorito, Ver en PiP, Audio, Subtítulos) se expanden con su etiqueta al enfocarse (#3).
- Números de canal en tarjetas 10 → 14 sp; badge OTT 8 → 10 sp; logos vecinos del banner 9/10 → 12/14 sp (#4).
- Vecinos del banner legibles: opacidad 0,5/0,6/0,7 (antes 0,10/0,25/0,40) (#13).
- Pista de la barra superior más legible (TEXT_SOFT, «◀ ▶ elegir · OK cambiar · Atrás cerrar»).
- Píldora de estado 12 sp, fondo de avisos; a los ≈ 8 s de carga: «Sigue cargando… · Atrás para cancelar» (M7/M12). B36 (ZAP_QUIET_MS) intacto.

### Errores con salida y cuenta
- «Requiere cuenta» con candado en Grabar del banner cuando no hay cuenta ZapTV (M14), antes de pulsar.
- Grabar / Pausar / PiP sin cuenta: panel con «Abrir Ajustes de cuenta» (abre Ajustes de ZapTV) y «Ahora no» (antes, texto de 4,5 s).
- Canal no contratado: panel «Este canal no está en tu suscripción» con «Siguiente canal» (foco) y «Volver» (canal anterior); CH +/− lo cierran y siguen zapeando.
- «Sin señal (código)» / «Sin imagen en X» → «No llega imagen de X» (el código va solo al log).
- Marcación numérica (M1): «Canal 8 · Telemadrid», OK confirma al momento y confirma solo a los 0,6 s si ningún LCN más largo empieza así.

### PiP
- Velo 22 → 28 px; a los 4 s: «Sigue cargando… / Puede que este canal no pueda ir en el PiP a la vez que el principal».
- No disponible (KAON B34): «No hay un segundo decodificador libre con X en grande · Prueba con otro canal en el PiP» (5 s).

### Guía, VOD y ticker
- M3 (aprobado por David el 12/12, 22:27): sinopsis larga sin «…»: `VScrollBox` muestra 3/4/6 líneas y desplaza en vertical a 12 dp/s tras 2 s, para 3 s al final y vuelve arriba. En ficha de Guía, rejilla de Guía, Últimos 7 días y VOD (cabecera y ficha).
- M2: el ticker horizontal hace una pausa de 1,2 s con el principio visible al empezar y en cada vuelta (sigue sin «…»; descripción del banner sigue en una línea estilo Bloomberg).

### Pausa
- Barra de pausa: «N min por detrás del directo» / «En directo» junto al canal; horas 13 → 14 sp; hora del tirador 10 → 12 sp.

### Sin cambios (regresión a vigilar)
IPTV-first con OTT de respaldo, OTT KAON solo en camino OTT, detección multideco, B34/B35/B36, Atrás corto no cierra el PiP (largo sí), LCN Séptima 7 / Telemadrid 8 / LaOtra 9 / Déjate 10, cabecera «OrangeZap» (lockup de marca).

### Pendiente (0.9.3)
Botón «Reintentar» en VOD, cabecera única y pista persistente del PiP (M8), botón «Ir al directo» y marca de directo en la pista, componente HintKey, aro único de pulsación larga (M9), cola de avisos unificada, revisión de zona segura de todos los paneles con medidas en el deco.

## 0.9.1.2 (versionCode 44) — 12 dic 2026 · branch v091
- B36: sin pastilla «Cargando…» mientras la cortina tapa ni 4 s tras sintonizar; registro `ZapTV-TOP` de lo visible arriba tras cada zapping.
- PiP KAON: sin bloqueo global; 1 reintento a 1,5 s tras `PIP_NO_DECODER`; par principal|PiP recordado en sesión; si el principal IPTV se queda sin imagen con PiP, se cierra el PiP y se resintoniza.
- Grabar solo con cuenta ZapTV (B35): aviso «Para grabar, inicia sesión de Orange TV en Ajustes de ZapTV» sin cuenta.

## 0.9.1.1 (versionCode 43) — 12 dic 2026 · branch v091
- Grabar con la sesión del deco en KAON (B35).
- PiP KAON: mensaje claro tras `PIP_NO_DECODER` y opción en Ajustes para reactivar el PiP.

## 0.9.1 (versionCode 41 y 42) — 12 dic 2026 · branch v091
Compatibilidad con el KAON, usando la validación del propio deco para los canales OTT.
- Prototipo OTT en KAON vía `OrangeCheckService` (sesión del deco): AIDL `IAndroidTVA` y `KaonOrangeCheck`; `Deco.isKaon` decide el camino; el Infinity sigue con la cuenta ZapTV.
- En KAON, OTT en directo sin cuenta ZapTV; también en el paso de IPTV a OTT cuando el IPTV se atasca.
- En KAON, TvInput Quber HW1 (IPTV) además del Sagemcom.
- `OttPlayer` no registra terminal propio cuando es KAON.
- vc42: en KAON la sesión del deco es la identidad Orange (B32/B33/B34): canales HLS externos, diferido, «Desde el principio», Últimos 7 días y PiP sin exigir cuenta ZapTV.

## 0.9.0.4 — 12 dic 2026 · branch v0901
- B31: el ticker dibuja la línea completa en vez del texto recortado al ancho de la vista; desde 0.8.26 el texto largo se desplazaba ya cortado.

## 0.9.0.3 — 12 dic 2026 · branch v0901
- Banner de canal con vista previa de la sinopsis en una línea (Figma 49:465 / 250:766); si no cabe, ticker. Horario y «A continuación» en la columna de textos.

## 0.9.0.2 — 5 dic 2026
- Cuatro canales nuevos de Orange (BBC Food 77, Escapa TV 80, Stingray Naturescape 86, Stingray DJAZZ 176) y los canales que Orange desplazó para dejarles sitio (Love Wine 79, MTV España 81, DKISS 82, Vivir con gatos 83, Vivir con perros 84, Inglés total 85). No se quita ningún canal.

## 0.9.0.1 — 2 dic 2026
- PiP con ciclo de vida único; nunca arranca solo ni durante un zapping; el decodificador del PiP se libera antes de sintonizar el principal; si el principal se queda sin imagen se cierra el PiP y se recupera; fallo de decodificador del PiP cerrado sin reintentos. `tests/auto.sh` reescrito.

## 0.9.0 — 2 dic 2026 · branch master
- B28: PiP reescrito como un componente según Figma 49:374 (borde exterior, radios, sombra, paneles recortados).
- B30: velo del destacado bajo las filas. TickerText sin doble relleno superior.

## 0.8.26 — 1 dic 2026
- B24/B27: ticker sin capa hardware. B22: velo VOD hasta el fotograma y OSD. B23: hueco de Recientes por ancho fijo. B25: paneles del PiP detrás con relleno. B26: filas VOD bajo el destacado. B8: OK largo del PiP.

## Versiones anteriores a la 0.8.26

## 0.8.25 — 1 dic 2026
- B13/B18: cargador VOD según estado. B11/B16/B17/B19: filas recortadas y velo hasta el borde. B14/B15/B20: PiP 90 px y Atrás largo. B21/B12: ticker y hueco de Recientes.

## 0.8.24 — 1 dic 2026
- B6: fila de canales sin tarjeta cortada a la izquierda. B10: «En curso» sin títulos retirados.

## 0.8.23 — 1 dic 2026
- PiP con la animación del Figma (140:1299 → 54:1043 → 54:1033 → 140:1283) en tallas M y S (S = ×0,7); sin parpadeo VOD; progreso en pausa; OK largo 400 ms; caché por descargas; pestañas del Figma 49:402 con iconos y Guía.

## 0.8.22 — 26 nov 2026
- Reproductor VOD estilo U7D (carga, controles con la barra de pausa en modo VOD, reanudación desde donde se dejó); fila «En curso» al principio de cada sección; aviso si la película no está contratada.
- Subtítulos apagados por defecto (OTT e IPTV).
- PiP: OK largo cambia la talla.

## 0.8.21 — 24 nov 2026
- VOD sin túnel primero (evita BERR); OSD tras reintento.

## 0.8.20 — 24 nov 2026
- VOD: reintento sin túnel si falla el decodificador; nombres de las filas de series.

## 0.8.19 — 24 nov 2026
- VOD sin ticket: pedido bajo suscripción si el SVOD está contratado; imágenes de episodios; foco a episodios; error legible sin ids.

## 0.8.18 — 24 nov 2026
- VOD tipo Netflix (Cine/Series/Deportes); Atrás hasta inicio; canal de arranque; liberar decodificadores.

## 0.8.17 — 24 nov 2026
- Pastilla fija en x=874/y=800 del Figma 28-933; cambio de velocidad continuo; hora del barrido monótona.

## 0.8.16 — 24 nov 2026
- Sonda VOD de solo lectura (GetUnifiedList) con la sesión propia.

## 0.8.15 — 24 nov 2026
- Barrido en directo con reloj monótono; teclas durante la carga; startover directo; pastilla de pausa solo icono; subtítulos sobre la pastilla.

## 0.8.14 — 24 nov 2026
- Diferido en directo con marco Figma 28-933 + pastilla 28-1002.
- Numeración propia: La Séptima 7, Telemadrid 8, LaOtra 9, Déjate 10.

## 0.8.13 — 24 nov 2026
- Diferido en directo solo con la pastilla Figma 28-1002 (x2 / hora de reloj), sin barra.

## 0.8.12 — 24 nov 2026
- CacheJanitor, barra de Últimos 7 días en directo en diferido, pestañas en la pantalla principal.
- La 1 UHD mantiene IPTV tras reason 9 (como Orange); PiP con decodificador software primero.

## Rebrand OrangeZap — 24 nov 2026
- Nombre visible OrangeZap y logo del Figma 42-445 (icono, banner TV, splash, cortina).

## 0.8.11 — 24 nov 2026
- Base desde el zip de David.

## Decisiones de David

- **Numeración propia (24 nov 2026):** La Séptima 7, Telemadrid 8, LaOtra 9, Déjate 10 (0.8.14).
- **Subtítulos apagados por defecto** (26 nov 2026; 0.8.22).
- **Texto que no cabe** (1 dic 2026): cualquier texto que no quepa —PiP, títulos de películas y series, programas, miniguía y tarjetas— se desplaza en bucle como un ticker, sin puntos suspensivos.
- **IPTV primero y OTT si no hay IPTV** (12 dic 2026): la app distingue canales IPTV y OTT y carga la versión OTT cuando el canal no está en IPTV, como ya hacía la 0.9.0.4.
- **Canales nuevos de Orange** (5 dic 2026): añadirlos en las mismas posiciones que en Orange, sin quitar canales (0.9.0.2).
- **Ramas y APK único** (12 dic 2026): mantener la línea 0.9.0.X separada de la 0.9.1; un único APK que detecte el decodificador.
- **Arranque (15 dic 2026, B46):** OrangeZap solo se abre cuando Orange ha terminado de verdad sus validaciones, y no se abre si Orange muestra un error, para que David pueda verlo (0.9.3).
- **PiP (15 dic 2026):** según el nodo 258-717 del Figma; la cabecera y las pistas se ocultan a los 10 s (0.9.3).
- **Pausa (12 dic 2026):** Atrás = Ir al directo, OK = Reanudar (0.9.2.1 vc48).
- **Atrás en Inicio (12 dic 2026):** Atrás en el Inicio sale como antes (doble Atrás → Orange TV).
- **Iconos de edad (B45, 13 dic 2026):** pedidos, pero todavía no implementados.
- **Repositorio privado (12 dic 2026):** repo privado con documentación de funcionalidades y changelog; el análisis del KAON como documento Markdown; fuera las APKs de Orange y el código descompilado. **13 dic 2026:** la fuente ApercuMovistar no se sube al repo.
