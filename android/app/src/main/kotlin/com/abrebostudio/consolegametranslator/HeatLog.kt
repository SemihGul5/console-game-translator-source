package com.abrebostudio.consolegametranslator

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.util.Log
import java.util.Locale

/**
 * How warm the phone gets while translating: a line a minute in logcat, every fifth one also in [SessionLog], where
 * "Sorun bildir" finds it without the other lines being pushed out. Reads only; it changes nothing in the translation.
 */
internal class HeatLog(private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private var startedAt = 0L
    private var lastWall = 0L
    private var lastCpu = 0L
    private var count = 0
    private val tick = object : Runnable {
        override fun run() {
            write()
            handler.postDelayed(this, INTERVAL_MS)
        }
    }

    fun start() {
        if (startedAt != 0L) return
        startedAt = SystemClock.elapsedRealtime()
        lastWall = startedAt
        lastCpu = Process.getElapsedCpuTime()
        count = 0
        write()
        handler.postDelayed(tick, INTERVAL_MS)
    }

    fun stop() {
        if (startedAt == 0L) return
        handler.removeCallbacks(tick)
        write(last = true)
        startedAt = 0L
    }

    private fun write(last: Boolean = false) {
        val line = runCatching { read() }.getOrNull() ?: return
        if (last || count++ % SESSION_EVERY == 0) SessionLog.add("ısı", line) else Log.i("GameTranslateSession", "ısı: $line")
    }

    private fun read(): String {
        val now = SystemClock.elapsedRealtime()
        val cpu = Process.getElapsedCpuTime()
        val share = if (now - lastWall < 1_000) null else ((cpu - lastCpu) * 100 / (now - lastWall)).toInt()
        lastWall = now
        lastCpu = cpu
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val power = context.getSystemService(PowerManager::class.java)
        return line(
            minutes = (now - startedAt) / 60_000,
            batteryTenths = battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0,
            level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1,
            charging = (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0,
            status = if (Build.VERSION.SDK_INT >= 29) power?.currentThermalStatus else null,
            headroom = if (Build.VERSION.SDK_INT >= 30) power?.getThermalHeadroom(0)?.takeIf { !it.isNaN() } else null,
            cpuShare = share,
            screenOn = power?.isInteractive == true,
            dimmed = ScreenDimmer.isDimmed,
        )
    }

    companion object {
        private const val INTERVAL_MS = 60_000L
        private const val SESSION_EVERY = 5

        /**
         * [status] is Android's 0 (cool) to 6; [headroom] nears 1 when the phone is about to slow itself down;
         * [cpuShare] counts one whole core as 100.
         */
        fun line(minutes: Long, batteryTenths: Int, level: Int, charging: Boolean, status: Int?, headroom: Float?,
                 cpuShare: Int?, screenOn: Boolean, dimmed: Boolean = false): String = listOfNotNull(
            "$minutes dk",
            String.format(Locale.ROOT, "pil %.1f°C", batteryTenths / 10f),
            "%$level" + if (charging) " şarjda" else "",
            status?.let { "ısı durumu $it" },
            headroom?.let { String.format(Locale.ROOT, "ısı payı %.2f", it) },
            cpuShare?.let { "işlemci %$it" },
            if (!screenOn) "ekran kapalı" else if (dimmed) "ekran karartılmış" else "ekran açık",
        ).joinToString(", ")
    }
}
