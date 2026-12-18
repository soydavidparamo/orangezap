package es.davidparamo.zaptv

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast

/**
 * Pantalla principal de ZapTV (la abre el servicio de accesibilidad al llegar a la home de Orange, o se lanza desde el menú de apps): fondo oscuro, barra de canales a pantalla
 * completa. Al elegir un canal lo envía a Orange y se cierra para volver a su reproductor.
 */
class MainActivity : Activity() {
    private var bar: ZapBarView? = null

    private var sig = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Con reproductor propio, la pantalla principal es un panel sobre el directo (PlayerActivity): el canal se sigue
        // viendo detrás. "standalone" (lo pone PlayerActivity cuando no puede reproducir) evita cualquier bucle.
        if (Prefs.ownPlayer(this) && !intent.getBooleanExtra("standalone", false) &&
            ChannelStore.file(this).length() > 2) { // sin parsear aquí (arranque rápido): PlayerActivity carga los canales en segundo plano
            startActivity(Intent(this, PlayerActivity::class.java).putExtra("home", true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP))
            finish(); overridePendingTransition(0, 0)
            return
        }
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
        val root = FullRedrawFrame(this).apply { setBackgroundColor(Ui.BG_DARK) }
        val b = ZapBarView(
            this,
            onZap = { ch ->
                if (Zapper.inApp(this, ch)) {
                    startActivity(Intent(this, PlayerActivity::class.java).putExtra("channelId", ch.id)); finish()
                } else if (Zapper.switchChannel(this, ch)) { OverlayController.showBanner(this, ch); finish() } // Orange pasa al directo
                else Toast.makeText(this, if (ch.usable) "No se pudo cambiar a ${ch.name}" else "${ch.name}: falta el id en channels.json", Toast.LENGTH_LONG).show()
            },
            onClose = { Toast.makeText(this, "Para salir de ZapTV, pulsa Inicio", Toast.LENGTH_SHORT).show() }, // Atrás nunca sale
            onOrange = { if (Zapper.openOrange(this)) finish() },
            onSettings = { startActivity(Intent(this, SettingsActivity::class.java)) },
            autoHideMs = 0,
            topPadDp = 24,
            onVod = { sec -> startActivity(Intent(this, VodActivity::class.java).putExtra(VodActivity.EXTRA_SECTION, sec.toString())) },
        )
        root.addView(b, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        bar = b
        sig = b.signature()
        setContentView(root)
        b.animateIn()
    }

    override fun onResume() {
        super.onResume()
        // No se reconstruye al volver: solo si cambiaron recientes/favoritos, y conservando la tarjeta seleccionada.
        bar?.let { val n = it.signature(); if (n != sig) { sig = n; it.rebuild() } }
    }

    private fun estado(): String {
        val ov = if (OverlayController.canDraw(this)) "overlay permitido" else "overlay SIN permiso"
        val ac = if (ZapAccessibilityService.enabledInSettings(this)) "tecla ${Prefs.keyName(Prefs.triggerKey(this))} activa" else "accesibilidad desactivada"
        return "Orange ${if (Zapper.orangeInstalled(this)) "ok" else "NO detectado"} · $ov · $ac"
    }

    /** Atrás nunca sale de ZapTV: solo Inicio (HOME). */
    @Deprecated("Atrás no cierra la actividad")
    override fun onBackPressed() {}

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        ZapState.frontStart()
    }

    override fun onStop() {
        ZapState.frontStop()
        super.onStop()
    }

    override fun onPause() {
        bar?.release()
        super.onPause()
    }
}
