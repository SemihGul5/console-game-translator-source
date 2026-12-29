// SPDX-License-Identifier: AGPL-3.0-only
// Telefonun kendi ağının (Wi-Fi ya da kablo) kopması; CouchSubs' DeviceNetwork.kt'den uyarlandı (docs/couchsubs-alinanlar.md).
// Ours: one instance per Xbox session, which also listens to the system itself; the PS5's session does not use it.
package com.abrebostudio.consolegametranslator.xbox

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * Bu cihazın ev ağı koptu mu, ne zaman döndü ve konsol bağlantısının kopması bundan mı.
 *
 * Telefonun Wi-Fi'ı kısa süre gidip gelince uygulama "Xbox bağlantısı koptu, Xbox'ı kabloyla bağla" diyor, sessiz yeniden
 * bağlanma hakkını ağ henüz dönmeden harcıyor ve yayını durduruyordu. Karar görüntü kesildikten ~12 sn sonra verilir, ağ o
 * ana kadar dönmüş olabilir; bu yüzden son kesintinin başı ve sonu saklanır.
 */
class DeviceNetworkState {
    /** [returnedMs]: ağ döndüyse anı; hâlâ yoksa null. */
    data class Outage(val lostMs: Long, val returnedMs: Long? = null) {
        fun seconds(nowMs: Long): Long = ((returnedMs ?: nowMs) - lostMs).coerceAtLeast(0) / 1000
    }

    sealed class RetryStep {
        data object Ready : RetryStep()
        data class Wait(val ms: Long) : RetryStep()
        data object GiveUp : RetryStep()
    }

    /** Son kesinti. Kesintiler sırayla geldiği için karar yalnız sonuncuya bakar: o ilgisizse öncekiler de ilgisizdir. */
    var outage: Outage? = null
        private set

    /** Ağ en az bir kez görüldü. Adresi hiç okunamayan cihazda (ör. telefonun kendi erişim noktası) "ağ yok" denmez. */
    private var seen = false

    val isOffline: Boolean get() = outage?.let { it.returnedMs == null } ?: false

    /** [online]: cihazın ev ağında adresi var. Durum değiştiyse true. */
    fun update(online: Boolean, atMs: Long): Boolean {
        if (online) {
            seen = true
            if (!isOffline) return false
            outage = outage?.copy(returnedMs = atMs)
            return true
        }
        if (!seen || isOffline) return false
        outage = Outage(atMs)
        return true
    }

    /**
     * Bu kopma cihazın kendi ağından mı; öyleyse kesinti. [lastFrameMs]: bağlantının son karesi (kare gelmediyse ya da
     * [attemptMs]ten eskiyse sayılmaz), [attemptMs]: bağlantı denemesinin başı. Görüntü geldiyse kesinti son kare
     * sıralarında ya da sonra başlamış olmalı; gelmediyse deneme sürerken ağ yok olmalı.
     */
    fun cause(lastFrameMs: Long?, attemptMs: Long): Outage? {
        val last = outage ?: return null
        if (lastFrameMs == null || lastFrameMs < attemptMs)
            return last.takeIf { (it.returnedMs ?: Long.MAX_VALUE) >= attemptMs }
        if (last.lostMs >= lastFrameMs - LEAD_MS) return last
        // Görüntü "ağ yok" derken de geldi: okunan adresler konsola giden yolu göstermiyor. Ağ yeniden görülene dek sayılmaz.
        if (last.returnedMs == null) {
            outage = null
            seen = false
        }
        return null
    }

    /** Yeniden denemeden önce: ağ varsa hemen, yoksa dönene kadar (en çok [MAX_WAIT_MS]) beklenir. */
    fun retryStep(waitingSinceMs: Long, nowMs: Long): RetryStep {
        val last = outage ?: return RetryStep.Ready
        val returned = last.returnedMs
            ?: return if (nowMs - waitingSinceMs >= MAX_WAIT_MS) RetryStep.GiveUp else RetryStep.Wait(POLL_MS)
        val left = returned + RETURN_SETTLE_MS - nowMs
        return if (left > 0) RetryStep.Wait(left) else RetryStep.Ready
    }

    companion object {
        /**
         * Kesinti son kareden en çok bu kadar önce başlamış olabilir: son kareler arabellekten gelir, sistem bildirimi de
         * geciktiği için zamanlar tam örtüşmez.
         */
        const val LEAD_MS = 5000L

        /** Ağ döndükten sonra yeniden denemeden önce beklenen süre (adres var, yönlendirme ve DNS henüz hazır olmayabilir). */
        const val RETURN_SETTLE_MS = 2000L

        /** Ağ yokken adreslere bu aralıkla yeniden bakılır. */
        const val POLL_MS = 1000L

        /** Ağ bu sürede dönmezse yeniden bağlanma bırakılır. */
        const val MAX_WAIT_MS = 900_000L

        /**
         * Kopma bu cihazın ağından olduğunda sessiz yeniden bağlanma sınırı: [RETRY_WINDOW_MS] (30 dk) içinde en çok bu
         * kadar. Sınırsız değildir, her deneme Xbox'ta "uzaktan yürütme" bildirimi çıkarır.
         */
        const val MAX_RETRIES = 10
        const val RETRY_WINDOW_MS = 1_800_000L

        /** Kopma cihazın ağından: süre, ağın dönüp dönmediği ve kaçıncı yeniden bağlanma olduğu. */
        fun dropLine(seconds: Long, offline: Boolean, attempt: Int): String =
            "bu cihazın ağı koptu ($seconds sn${if (offline) ", henüz dönmedi" else ""}), kopma nedeni: cihazın ağı; " +
                "sessiz yeniden bağlanma hakkından düşülmedi ($attempt/$MAX_RETRIES)"

        fun returnedLine(seconds: Long): String = "bu cihazın ağı döndü ($seconds sn sonra); yeniden bağlanılıyor"

        const val LIMIT_LINE = "bu cihazın ağı ${RETRY_WINDOW_MS / 60_000} dk içinde $MAX_RETRIES kezden çok koptu: yeniden denenmiyor, yayın durdu"
        const val WAIT_LIMIT_LINE = "bu cihazın ağı ${MAX_WAIT_MS / 60_000} dk içinde dönmedi: yeniden denenmiyor, yayın durdu"
    }
}

/**
 * The phone's network during one Xbox session. [watch] tells it of every change; each question looks at the addresses
 * again too, as the system's notice can come some seconds late.
 */
class DeviceNetwork(
    private val clock: () -> Long = { android.os.SystemClock.elapsedRealtime() },
    private val read: () -> List<String> = ::homeAddresses,
) {
    /** Kesintinin süresi (sn) ve ağ hâlâ yok mu. */
    data class Cause(val seconds: Long, val offline: Boolean)

    private val state = DeviceNetworkState()
    private var manager: ConnectivityManager? = null
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var closed = false

    /** Without the system's notices the addresses are still read at every question. */
    @Synchronized fun watch(context: Context) {
        if (closed || callback != null) return
        refresh()
        val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val watching = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = refresh()
            override fun onLost(network: Network) = refresh()
            override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) = refresh()
        }
        runCatching { connectivity.registerDefaultNetworkCallback(watching) }.onSuccess {
            manager = connectivity
            callback = watching
        }
    }

    @Synchronized fun close() {
        closed = true
        callback?.let { watching -> runCatching { manager?.unregisterNetworkCallback(watching) } }
        callback = null
        manager = null
    }

    @Synchronized fun refresh() {
        state.update(runCatching(read).getOrDefault(emptyList()).isNotEmpty(), clock())
    }

    /** Bu kopma cihazın kendi ağından mı (bkz. [DeviceNetworkState.cause]). */
    @Synchronized fun cause(lastFrameMs: Long?, attemptMs: Long): Cause? {
        refresh()
        return state.cause(lastFrameMs, attemptMs)?.let { Cause(it.seconds(clock()), it.returnedMs == null) }
    }

    @Synchronized fun retryStep(waitingSinceMs: Long): DeviceNetworkState.RetryStep {
        refresh()
        return state.retryStep(waitingSinceMs, clock())
    }

    val isOffline: Boolean @Synchronized get() = state.isOffline

    /** Son kesintinin süresi (sn). */
    val lastOutageSeconds: Long @Synchronized get() = state.outage?.seconds(clock()) ?: 0

    val nowMs: Long get() = clock()

    companion object {
        /** Mobile data and VPN do not lead to the console at home. */
        private val NOT_HOME = listOf("rmnet", "ccmni", "tun")

        /** Açık bağdaştırıcıların özel (ev ağı) IPv4 adresleri; hücresel ve VPN sayılmaz. */
        fun homeAddresses(): List<String> = NetworkInterface.getNetworkInterfaces().toList()
            .filter { adapter -> adapter.isUp && !adapter.isLoopback && NOT_HOME.none(adapter.name::startsWith) }
            .flatMap { it.inetAddresses.toList() }
            .filter { it is Inet4Address && it.isSiteLocalAddress }
            .mapNotNull { it.hostAddress }
    }
}
