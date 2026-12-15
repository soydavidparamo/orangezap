package es.davidparamo.zaptv

import android.os.SystemClock

/** Estado efímero compartido por el servicio de accesibilidad y las pantallas (mismo proceso). */
object ZapState {
    /** 0.8.18: al volver de VOD/Ajustes con Atrás, PlayerActivity abre la pantalla de inicio (barra de 5-122). */
    @Volatile var wantHome = false
    /** No relanzar ZapTV al volver a la home de Orange hasta este instante (elapsedRealtime). */
    @Volatile var suppressUntil = 0L
    @Volatile var lastLaunch = 0L
    /** Orange muestra el reproductor en directo (HerculesActivity en el Infinity, KaonActivity en el KAON). */
    @Volatile var inLive = false
    /** Pantallas de ZapTV visibles (contador: al pasar de una a otra no parpadea a false). */
    @Volatile private var frontCount = 0
    val zapFront get() = frontCount > 0
    @Synchronized fun frontStart() { frontCount++ }
    @Synchronized fun frontStop() { if (frontCount > 0) frontCount-- }

    /** Canal que ZapTV delegó en Orange y que Orange está reproduciendo (modo "visor ZapTV sobre Orange"). */
    @Volatile var liveId: String? = null
    /** Tras delegar, durante unos segundos se cierra el infobar de Orange (BACK, solo si su vista está presente). */
    @Volatile var hideBannerUntil = 0L
    @Volatile var bannerBacks = 0

    fun now() = SystemClock.elapsedRealtime()
    fun suppress(ms: Long) { suppressUntil = now() + ms }
}
