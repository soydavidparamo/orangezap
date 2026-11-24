package es.davidparamo.zaptv

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

/**
 * Cambio de canal mediante la interfaz que la propia app de Orange expone (exportada) para el asistente
 * de voz: VoicePortalActivity, con queryIntent=SWITCH_CHANNEL y externalId=<channel_v2.id>.
 * No toca el reproductor, la sesión ni el DRM: Orange resuelve el canal y sintoniza por su camino habitual.
 */
object Zapper {
    const val ORANGE_PKG = "com.orange.es.stb"
    const val VOICE_PORTAL_CLASS = "com.orange.es.voiceportal.stream.google_assistant.VoicePortalActivity"
    const val VOICE_PORTAL_ACTION = "com.orange.es.stb.VOICE_PORTAL"

    fun orangeInstalled(c: Context): Boolean = try {
        c.packageManager.getPackageInfo(ORANGE_PKG, 0); true
    } catch (_: PackageManager.NameNotFoundException) { false }

    fun buildIntent(externalId: String): Intent =
        Intent(VOICE_PORTAL_ACTION)
            .setComponent(ComponentName(ORANGE_PKG, VOICE_PORTAL_CLASS))
            .putExtra("queryIntent", "SWITCH_CHANNEL")
            .putExtra("externalId", externalId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Abre la home de Orange sin que ZapTV se vuelva a poner delante durante un rato. */
    fun openOrange(c: Context): Boolean {
        val i = c.packageManager.getLaunchIntentForPackage(ORANGE_PKG) ?: return false
        ZapState.suppress(120_000)
        c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }

    fun switchChannel(c: Context, ch: Channel): Boolean {
        if (!ch.usable) return false
        return try {
            c.startActivity(buildIntent(ch.id))
            Prefs.pushRecent(c, ch.id)
            Prefs.setCurrent(c, ch.id)
            ZapState.liveId = ch.id; ZapState.hideBannerUntil = ZapState.now() + 12_000; ZapState.bannerBacks = 0
            ZapState.suppress(20_000) // el cambio de canal puede pasar un instante por la home de Orange: no relanzar ZapTV
            true
        } catch (e: Exception) {
            false
        }
    }

    /** Canales reproducibles ordenados por número, para CH+/CH- desde el modo visor. */
    fun neighbour(c: Context, fromId: String?, dir: Int): Channel? {
        val l = ChannelStore.load(c).filter { it.usable }.sortedBy { it.lcn ?: Int.MAX_VALUE }
        if (l.isEmpty()) return null
        val i = l.indexOfFirst { it.id == fromId }
        return l[((if (i < 0) 0 else i + dir) % l.size + l.size) % l.size]
    }

    /** ¿Se reproduce dentro de ZapTV? IPTV siempre (TvView); OTT si hay sesión de Orange TV (ExoPlayer + Widevine). */
    fun inApp(c: Context, ch: Channel) = Prefs.ownPlayer(c) && ch.usable && (!ch.ott || OrangeAccount.configured(c))

    /** Reproduce un canal "como ZapTV": IPTV por TvView, OTT con el reproductor propio; sin sesión, delega en Orange. */
    fun play(c: Context, ch: Channel) {
        if (inApp(c, ch)) {
            ZapState.liveId = null
            c.startActivity(Intent(c, PlayerActivity::class.java).putExtra("channelId", ch.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } else if (switchChannel(c, ch)) OverlayController.showBanner(c, ch, 6000)
    }
}
