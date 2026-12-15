# OrangeZap · CHANGELOG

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
