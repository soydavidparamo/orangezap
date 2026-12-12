# OrangeZap · CHANGELOG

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
