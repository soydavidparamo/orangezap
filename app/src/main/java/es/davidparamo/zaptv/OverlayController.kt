package es.davidparamo.zaptv

import android.content.Context
import android.graphics.PixelFormat
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.Toast

/**
 * Gestiona la miniguía superpuesta sobre el directo (TYPE_APPLICATION_OVERLAY, requiere SYSTEM_ALERT_WINDOW
 * concedido por el usuario). Franja inferior: el vídeo de Orange sigue visible y reproduciéndose encima.
 */
object OverlayController {
    private var view: ZapGuideView? = null
    private var wm: WindowManager? = null

    val isShowing get() = view != null

    fun canDraw(c: Context) = Settings.canDrawOverlays(c)

    fun toggle(c: Context) { if (isShowing) hide() else show(c) }

    fun show(ctx: Context, force: Boolean = false): Boolean {
        val c = ctx.applicationContext
        android.util.Log.d("ZapTV", "guide.show showing=$isShowing enabled=${Prefs.overlayEnabled(c)} canDraw=${canDraw(c)}")
        if (isShowing) return true
        if (!force && !Prefs.overlayEnabled(c)) return false
        if (!canDraw(c)) {
            Toast.makeText(c, "OrangeZap: falta el permiso de superposición", Toast.LENGTH_LONG).show()
            return false
        }
        val t0 = android.os.SystemClock.elapsedRealtime()
        val manager = c.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val guide = ZapGuideView(
            c,
            onZap = { ch ->
                if (!ch.usable) Toast.makeText(c, "${ch.name}: falta el id en channels.json", Toast.LENGTH_LONG).show()
                else { hide(); Zapper.play(c, ch) }
            },
            onClose = { hide() },
        )
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        )
        lp.gravity = Gravity.BOTTOM or Gravity.FILL_HORIZONTAL
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        return try {
            manager.addView(guide, lp)
            wm = manager
            view = guide
            guide.animateIn()
            android.util.Log.d("ZapTV", "guide mostrada en ${android.os.SystemClock.elapsedRealtime() - t0} ms")
            true
        } catch (e: Exception) {
            android.util.Log.e("ZapTV", "guide.addView fallo", e)
            Toast.makeText(c, "OrangeZap: no se pudo mostrar la miniguía", Toast.LENGTH_LONG).show()
            false
        }
    }

    fun hide() {
        val v = view ?: return
        view = null
        v.release()
        var removed = false
        val remove = { if (!removed) { removed = true; try { wm?.removeViewImmediate(v) } catch (_: Exception) {} } }
        v.animateOut { remove() }
        v.postDelayed({ remove() }, 500) // red de seguridad si la animación se cancela
    }

    private var bannerView: BannerView? = null

    /**
     * Banner propio de ZapTV sobre Orange tras zapear por delegación (VoicePortal). Orange muestra además su
     * propio banner: no se puede quitar sin modificar la app de Orange.
     */
    fun showBanner(ctx: Context, ch: Channel, ms: Long = 6000) {
        val c = ctx.applicationContext
        if (!canDraw(c)) return
        val manager = c.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        try { bannerView?.let { manager.removeViewImmediate(it) } } catch (_: Exception) {}
        val b = BannerView(c)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        )
        lp.gravity = Gravity.BOTTOM
        try {
            manager.addView(b, lp)
            bannerView = b
            b.show(ch, ms)
            b.postDelayed({ try { manager.removeViewImmediate(b) } catch (_: Exception) {}; if (bannerView === b) bannerView = null }, ms + 400)
        } catch (_: Exception) {}
    }
}
