package es.davidparamo.zaptv

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random

/**
 * Reloj discreto (arriba a la izquierda o arriba al centro según Ajustes, estilo "Boton pastilla" en pequeño): solo la
 * hora del decodificador, HH:mm. Se actualiza solo al cambiar el minuto (ACTION_TIME_TICK, sin temporizadores
 * continuos) y al cambiar hora/zona. Protección OLED: texto blanco al 55 % sobre negro muy tenue, sin bloques
 * blancos; se desplaza 1–3 px al azar cada 3 min y baja su opacidad tras 2 min sin pulsar el mando ([poke] la recupera).
 */
class ClockPill(c: Context) : android.widget.TextView(c) {
    private val timeFmt = SimpleDateFormat("HH:mm", Locale("es", "ES"))
    private val ui = Handler(Looper.getMainLooper())
    private var registered = false
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) { update() }
    }
    private val shift = object : Runnable {
        override fun run() {
            translationX = Random.nextInt(-3, 4).toFloat(); translationY = Random.nextInt(-3, 4).toFloat()
            ui.postDelayed(this, 180_000)
        }
    }
    private val dim = Runnable { animate().alpha(IDLE_ALPHA).setStartDelay(0).setDuration(600).start() }

    private companion object { const val IDLE_ALPHA = 0.55f; const val IDLE_MS = 120_000L }

    init {
        // mismo texto y pastilla que el aviso "Cargando…/Sintonizando…" (StatusPill): Inter Bold 11 sp, 12/6 dp, radio 14
        textSize = 11f
        typeface = Ui.font(c, true) // res/font/inter_bold.ttf
        includeFontPadding = false
        setTextColor(0x8CFFFFFF.toInt())
        setPadding(c.dp(12), c.dp(6), c.dp(12), c.dp(6))
        background = Ui.rounded(0x40000000, Ui.PILL) // fondo negro tenue (OLED): el aviso usa 70 %, aquí 25 %
        gravity = android.view.Gravity.CENTER
        // Inter Bold de la app (res/font, el mismo Typeface que el aviso) con cifras de ancho fijo: la pastilla no
        // cambia de ancho al pasar el minuto. Sin fontFamily del tema ni monospace.
        fontFeatureSettings = Ui.TNUM
        maxLines = 1
        isFocusable = false
        update()
    }

    private fun update() {
        text = timeFmt.format(Date())
    }

    /** Pulsación del mando: opacidad normal y vuelve a contar el reposo. */
    fun poke() {
        ui.removeCallbacks(dim)
        if (alpha < 1f) animate().alpha(1f).setStartDelay(0).setDuration(150).start()
        ui.postDelayed(dim, IDLE_MS)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!registered) {
            val f = IntentFilter().apply {
                addAction(Intent.ACTION_TIME_TICK); addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_TIMEZONE_CHANGED)
            }
            // difusiones del sistema: se reciben también con NOT_EXPORTED (obligatorio indicar el flag con targetSdk 34)
            if (android.os.Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, f, Context.RECEIVER_NOT_EXPORTED)
            else context.registerReceiver(receiver, f)
            registered = true
        }
        update()
        ui.postDelayed(shift, 180_000)
        poke()
    }

    override fun onDetachedFromWindow() {
        if (registered) { try { context.unregisterReceiver(receiver) } catch (_: Exception) {}; registered = false }
        ui.removeCallbacksAndMessages(null)
        super.onDetachedFromWindow()
    }
}
