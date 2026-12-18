package es.davidparamo.zaptv

import android.content.Context
import android.view.KeyEvent

/** Ajustes locales. Todo vive en SharedPreferences privadas; nada sale del aparato. */
object Prefs {
    private const val FILE = "zaptv"
    /**
     * Tecla para abrir la miniguía sobre el directo de Orange: por defecto la amarilla (185). Las teclas multimedia
     * quedan reservadas al timeshift y nunca se usan como disparador (petición de David). OK largo no sirve: un
     * servicio de accesibilidad no puede reinyectar el OK corto a Orange.
     */
    const val DEFAULT_TRIGGER_KEY = KeyEvent.KEYCODE_PROG_YELLOW // 185
    const val LEGACY_TRIGGER_KEY = KeyEvent.KEYCODE_PROG_YELLOW // 185

    private fun sp(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** Miniguía superpuesta sobre el directo de Orange (solo cuando se pulsa la tecla). */
    /** Solo para las capturas JVM (en layoutlib las preferencias no se pueden escribir). */
    internal var testOverlay: Boolean? = null
    /** Solo pruebas JVM (layoutlib no escribe preferencias): Recientes de la barra. */
    internal var testRecents: List<String>? = null
    fun overlayEnabled(c: Context) = testOverlay ?: sp(c).getBoolean("overlayEnabled", true)
    fun setOverlayEnabled(c: Context, v: Boolean) = sp(c).edit().putBoolean("overlayEnabled", v).apply()

    /** ZapTV como pantalla principal: se abre al llegar a la home de Orange (tras arrancar o al pulsar HOME/Atrás). */
    fun zapHome(c: Context) = sp(c).getBoolean("zapHome", true)
    fun setZapHome(c: Context, v: Boolean) = sp(c).edit().putBoolean("zapHome", v).apply()

    /** Reproducir dentro de ZapTV (TvView contra el input de Sagemcom). Si falla, se delega en Orange (VoicePortal). */
    fun ownPlayer(c: Context) = sp(c).getBoolean("ownPlayer", true)
    fun setOwnPlayer(c: Context, v: Boolean) = sp(c).edit().putBoolean("ownPlayer", v).apply()

    /** Tecla extra para abrir la miniguía en directo (0 = ninguna). Opcional: p. ej. OK o Arriba. */
    fun extraKey(c: Context) = sp(c).getInt("extraKey", 0)
    fun setExtraKey(c: Context, v: Int) = sp(c).edit().putInt("extraKey", v).apply()

    /** Último canal sintonizado desde ZapTV (Orange no expone el canal actual a otras apps). */
    fun current(c: Context): String? = sp(c).getString("current", null)
    fun setCurrent(c: Context, id: String) = sp(c).edit().putString("current", id).apply()

    fun onlyInOrange(c: Context) = sp(c).getBoolean("onlyInOrange", true)
    fun setOnlyInOrange(c: Context, v: Boolean) = sp(c).edit().putBoolean("onlyInOrange", v).apply()

    fun startOnBoot(c: Context) = sp(c).getBoolean("startOnBoot", true)
    fun setStartOnBoot(c: Context, v: Boolean) = sp(c).edit().putBoolean("startOnBoot", v).apply()

    fun triggerKey(c: Context): Int {
        val v = sp(c).getInt("triggerKey", DEFAULT_TRIGGER_KEY)
        return if (isMediaKey(v)) DEFAULT_TRIGGER_KEY else v
    }
    fun isMediaKey(k: Int) = k == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || k == KeyEvent.KEYCODE_MEDIA_PLAY || k == KeyEvent.KEYCODE_MEDIA_PAUSE ||
        k == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD || k == KeyEvent.KEYCODE_MEDIA_REWIND || k == KeyEvent.KEYCODE_MEDIA_NEXT ||
        k == KeyEvent.KEYCODE_MEDIA_PREVIOUS || k == KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD || k == KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD ||
        k == KeyEvent.KEYCODE_MEDIA_STEP_FORWARD || k == KeyEvent.KEYCODE_MEDIA_STEP_BACKWARD
    fun setTriggerKey(c: Context, v: Int) = sp(c).edit().putInt("triggerKey", v).apply()

    /** Esquina del PiP: 0 arriba-izq. · 1 arriba-der. (por defecto) · 2 abajo-izq. · 3 abajo-der. */
    fun pipCorner(c: Context) = sp(c).getInt("pipCorner", 3) // 0.9.3: Figma 6.2A, abajo a la derecha
    fun setPipCorner(c: Context, v: Int) = sp(c).edit().putInt("pipCorner", v).apply()
    /** Talla del PiP: false = M (320×180 dp), true = S (224×126 dp). */
    fun pipSmall(c: Context) = sp(c).getBoolean("pipSmall", false)
    fun setPipSmall(c: Context, v: Boolean) = sp(c).edit().putBoolean("pipSmall", v).apply()

    /** Canales cuyo PiP necesita decodificador seguro (SurfaceView); el resto va a TextureView. Se aprende al usarlo. */
    fun pipSecure(c: Context, id: String) = sp(c).getStringSet("pipSecure", emptySet())!!.contains(id)

    /** 0.9.1.1: en KAON, tras PIP_NO_DECODER se desactiva el PiP (límite HW); se puede reactivar borrando datos o desde Ajustes. */
    fun pipBlockedKaon(c: Context) = Deco.isKaon && sp(c).getBoolean("pip_blocked_kaon", false)
    fun setPipBlockedKaon(c: Context, v: Boolean) { if (Deco.isKaon) sp(c).edit().putBoolean("pip_blocked_kaon", v).apply() }
    fun setPipSecure(c: Context, id: String) {
        val s = HashSet(sp(c).getStringSet("pipSecure", emptySet())!!); if (s.add(id)) sp(c).edit().putStringSet("pipSecure", s).apply()
    }

    /** Última actualización automática del EPG público (ms). */
    /** 0.9.3.2: canales IP que el input IPTV no encuentra (M LALIGA HDR…): la próxima vez se pasa antes a OTT. */
    fun iptvMiss(c: Context, id: String) = sp(c).getStringSet("iptvMiss", emptySet())!!.contains(id)
    fun setIptvMiss(c: Context, id: String, v: Boolean) {
        val s = HashSet(sp(c).getStringSet("iptvMiss", emptySet())!!); if (if (v) s.add(id) else s.remove(id)) sp(c).edit().putStringSet("iptvMiss", s).apply()
    }
    fun epgRefreshedAt(c: Context) = sp(c).getLong("epgRefreshedAt", 0L)
    fun setEpgRefreshedAt(c: Context, v: Long) = sp(c).edit().putLong("epgRefreshedAt", v).apply()

    fun showClock(c: Context) = sp(c).getBoolean("showClock", true)
    fun setShowClock(c: Context, v: Boolean) = sp(c).edit().putBoolean("showClock", v).apply()
    /** Posición del reloj: false = arriba izquierda (por defecto), true = arriba centro. */
    fun clockCenter(c: Context) = sp(c).getBoolean("clockCenter", false)
    fun setClockCenter(c: Context, v: Boolean) = sp(c).edit().putBoolean("clockCenter", v).apply()

    fun autoHideSeconds(c: Context) = sp(c).getInt("autoHideSeconds", 10)

    /** Últimos canales lanzados desde la barra (más reciente primero). */
    fun recents(c: Context): List<String> = testRecents ?:
        sp(c).getString("recents", "")!!.split('\n').filter { it.isNotBlank() }

    fun pushRecent(c: Context, id: String) {
        val l = recents(c).toMutableList()
        l.remove(id)
        l.add(0, id)
        sp(c).edit().putString("recents", l.take(12).joinToString("\n")).apply()
    }

    fun keyName(code: Int): String =
        KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_") + " ($code)"
}
