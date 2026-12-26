package com.abrebostudio.consolegametranslator

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.random.Random

/**
 * "Ekranı karart" while translating: the screen turns black at the lowest brightness but the phone stays awake.
 * A locked phone keeps translating too, but some phones give a sleeping app far less speed (a read took 50-75 ms
 * awake and 155-300 ms asleep on a Xiaomi, 26 December). A tap, stopping translation or leaving the app brings the
 * screen back; the brightness belongs to this window, so the phone's own setting is never touched. Main thread.
 */
internal class ScreenDimmer {
    private var dialog: Dialog? = null

    /** True once the screen is black. */
    fun dim(activity: Activity, wakeText: String): Boolean {
        if (dialog != null) return true
        if (activity.isFinishing || activity.isDestroyed) return false
        val made = Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        made.setContentView(content(activity, wakeText))
        made.setOnDismissListener {
            if (dialog === made) {
                dialog = null
                isDimmed = false
                SessionLog.add("ekran", "karartma bitti")
            }
        }
        made.window?.let { window ->
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            window.setWindowAnimations(0)
            window.attributes = window.attributes.apply {
                screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_OFF
                if (Build.VERSION.SDK_INT >= 28) {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
        }
        dialog = made
        return runCatching { made.show() }.onSuccess {
            hideBars(made)
            isDimmed = true
            SessionLog.add("ekran", "karartıldı")
        }.onFailure { dialog = null }.isSuccess
    }

    fun wake() {
        dialog?.let { runCatching { it.dismiss() } }
    }

    private fun content(activity: Activity, wakeText: String): View = FrameLayout(activity).apply {
        setBackgroundColor(Color.BLACK)
        contentDescription = wakeText
        setOnClickListener { wake() }
        val side = (24 * resources.displayMetrics.density).toInt()
        addView(
            TextView(activity).apply {
                text = wakeText
                textSize = 15f
                gravity = Gravity.CENTER
                setTextColor(Color.argb(90, 255, 255, 255))
                // OLED: the text is not always at the same place.
                translationY = resources.displayMetrics.heightPixels * (Random.nextFloat() * 0.6f - 0.3f)
            },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
                .apply { setMargins(side, 0, side, 0) },
        )
    }

    private fun hideBars(shown: Dialog) {
        val window = shown.window ?: return
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.apply {
                systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsets.Type.systemBars())
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
    }

    companion object {
        /** For [HeatLog]. */
        @Volatile var isDimmed = false
            private set
    }
}
