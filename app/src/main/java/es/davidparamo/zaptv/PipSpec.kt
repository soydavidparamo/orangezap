package es.davidparamo.zaptv

import android.view.animation.Interpolator
import android.view.animation.PathInterpolator

/**
 * 0.9.0: TODAS las medidas del PiP salen de aquí, copiadas del Figma y0Ke8OA8ASO40F2dMqZZQ7, página 49:374, prototipo
 * 54-1033 (6.1A 140:1299 → 6.1B 54:1043 → 6.2A 54:1033 → 6.2B 140:1283). Unidades: px del diseño 1920×1080
 * (en el Sagemcom, densidad 2: 1 px del diseño = 1 px de pantalla). Leídas con use_figma el 2 dic 2026.
 */
object PipSpec {
    // ── Ventana («Ventana PiP», marco con auto layout y relleno 8) ──
    const val WIN_W = 656f
    const val WIN_H = 376f
    const val PAD = 8f                     // relleno de la ventana hasta el vídeo
    const val VIDEO_W = 640f
    const val VIDEO_H = 360f
    const val FILL = 0xFF14161B.toInt()    // relleno de la ventana
    const val R_FOCUS = 28f                // radio exterior en 6.1A / 6.1B (enfocado, cargando)
    const val R_LIVE = 24f                 // radio exterior en 6.2A / 6.2B (sobre el directo)
    const val R_VIDEO = 20f                // radio del vídeo (y del velo «Cargando…»)
    /** Borde EXTERIOR (strokeAlign OUTSIDE en el Figma): no ocupa el 656×376, va por fuera. */
    const val BORDER_FOCUS = 6f            // blanco 100 %
    const val BORDER_LIVE = 2f             // blanco 35 %
    const val BORDER_FOCUS_A = 1f
    const val BORDER_LIVE_A = 0.35f
    /** Sombra paralela 0/0, desenfoque 12, extensión 4, negro 31 %. */
    const val SHADOW_BLUR = 12f
    const val SHADOW_SPREAD = 4f
    const val SHADOW_COLOR = 0x4F000000    // 0,31 × 255 = 79
    /** Talla S: la misma especificación escalada (el Figma solo dibuja la M). */
    const val SMALL = 0.7f

    // ── Velo «Cargando…» y botón de audio ──
    const val VEIL_COLOR = 0xFF101218.toInt()
    const val VEIL_TEXT_PX = 28f // 0.9.2 (#4/#15): 11 → 14 dp
    const val VEIL_TEXT_COLOR = 0xB3FFFFFF.toInt()
    const val AUDIO = 52f
    const val AUDIO_INSET = 24f            // desde el borde superior y derecho de la ventana

    // ── Paneles detrás de la ventana (orden del Figma: canal < teclas < programa < ventana) ──
    const val PANEL_R = 16f                // esquinas superiores de canal/programa; las 4 de las teclas
    const val PANEL_PAD_X = 20f
    const val PANEL_PAD_Y = 8f
    const val PANEL_DARK = 0xCC000000.toInt()  // 0.9.2.1 (Figma D1 258-640): negro 80 %
    const val PANEL_LIGHT = 0xFFFFFFFF.toInt()
    /** Texto del Figma: Inter Bold 20 px. En la tele se pidió más grande (B20): 28 px (14 sp). */
    const val TEXT_FIGMA_PX = 20f
    const val TEXT_PX = 28f
    const val KEY_PX = 28f                 // tecla (Figma 22 px)
    const val ACTION_PX = 26f              // acción (Figma 20 px)
    /** Los desplazamientos y rellenos verticales de los paneles crecen con el texto (28/20), para que no se pisen ni se corten. */
    const val TEXT_K = TEXT_PX / TEXT_FIGMA_PX

    /**
     * Borde superior de cada panel respecto al borde superior de la ventana, por estado (6.1A, 6.1B, 6.2A, 6.2B).
     * Canal 617−622, 578−624, 541−624, 589−592; programa 622−622, 638−624, 578−624, 602−592.
     */
    val CHANNEL_Y = floatArrayOf(-5f, -46f, -83f, -3f)
    val PROGRAM_Y = floatArrayOf(0f, 14f, -46f, 10f)
    /** Teclas: borde superior del panel (267 px de alto) respecto al de la ventana: 741−622, 709−624, 777−624, 705−592. */
    val KEYS_Y = floatArrayOf(119f, 85f, 153f, 113f)
    const val FIGMA_PANEL_H = 267f
    /** Ventana respecto a 6.2A (624): 6.1A 622, 6.1B 624, 6.2A 624, 6.2B 592 (sube 32 px). */
    val WIN_Y = floatArrayOf(-2f, 0f, 0f, -32f)
    /** Posición en 6.2A, esquina inferior derecha: x 1180 (84 px al borde derecho), y 624 (80 px al inferior). */
    const val MARGIN_X = 84f
    const val MARGIN_Y = 80f

    // ── Animación: Smart Animate «Ease in and out back», 500 ms ──
    val BACK: Interpolator = PathInterpolator(0.7f, -0.4f, 0.4f, 1.4f)
    const val ANIM_MS = 500L
    const val T_TITLE = 800L               // 6.1A → 6.1B («After delay» 800 ms)
    const val T_HOLD = 2000L               // 6.2A → 6.2B, 2 s después
}
