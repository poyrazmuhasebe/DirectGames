package com.directgames.play

import android.app.Presentation
import android.content.Context
import android.graphics.Color
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.directgames.R
import com.directgames.core.Handling
import com.directgames.core.Words

/**
 * The second display of a device as a touchpad, while the game is on the first. Its window never takes the
 * focus, so that controller and keyboard stay with the game. [touched]: a finger is on it.
 */
class SecondScreen(private val home: ComponentActivity, send: (flags: Int, x: Float, y: Float, wheel: Int) -> Unit, private val touched: () -> Unit) {
    private val ui = Handler(Looper.getMainLooper())
    private var pad: Pad? = null
    private var works = false
    /** Fingers here and on the game's own display have nothing to do with each other. */
    private val finger = Touch(send, { ms, then -> ui.postDelayed(then, ms) }) { pad?.face?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }

    init {
        home.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) = hide()
            override fun onDestroy(owner: LifecycleOwner) = hide()
        })
    }

    /** Asked again and again: the choice, the displays and the game change. [there]: it is being played; [works]: and no menu is open. */
    fun look(there: Boolean, works: Boolean) {
        if (this.works && !works) finger.cancel()
        this.works = works
        val on = if (there && Handling.now.secondScreen == TOUCHPAD) of(home, last) else null
        if (pad?.isShowing == true && pad?.display?.displayId == on?.displayId) return
        hide()
        if (on == null) { refusedAt = 0L; return }
        val now = SystemClock.uptimeMillis()
        if (refusedAt != 0L && now - refusedAt < 3000) return
        // A display can go at any moment, and some take no windows of others.
        runCatching { Pad(on).also { it.show() } }.onSuccess { pad = it; last = on.displayId; refusedAt = 0L }.onFailure { refusedAt = now; android.util.Log.w("DirectGames", "second screen", it) }
    }

    /** The display the touchpad was on: a television that comes later does not take it over. */
    private var last: Int? = null

    /** When a display did not take our window: it may be waking up, but is not asked ten times a second. */
    private var refusedAt = 0L

    private fun hide() {
        finger.cancel()
        pad?.let { p -> runCatching { p.dismiss() } }
        pad = null
    }

    private inner class Pad(d: Display) : Presentation(home, d, R.style.Game) {
        lateinit var face: TextView
        override fun onCreate(state: Bundle?) {
            super.onCreate(state)
            window?.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_FULLSCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            // Dark, as it lies beside the picture and stays the same for hours.
            face = TextView(context).apply {
                setBackgroundColor(Color.BLACK); setTextColor(0xFF2A3040.toInt()); textSize = 18f; gravity = Gravity.CENTER
                text = Words.of("Touchpad")
                setOnTouchListener { v, e -> touch(e, minOf(v.width, v.height)); true }
            }
            setContentView(face)
        }
    }

    private fun touch(e: MotionEvent, side: Int) {
        if (!works) return
        touched()
        finger.touch(e, true, side.toFloat())
    }

    companion object {
        const val OFF = "off"
        const val TOUCHPAD = "touchpad"

        /**
         * A display beside the one [c] is on that takes windows of apps. Some devices with one display (Odin 2)
         * always have a second that nobody sees, called like the first: such a one only if there is no other. [before]: the one that is used already stays.
         */
        fun of(c: Context, before: Int? = null): Display? {
            val here = runCatching { c.display?.displayId }.getOrNull() ?: Display.DEFAULT_DISPLAY
            val all = c.getSystemService(DisplayManager::class.java).displays
            val first = all.firstOrNull { it.displayId == Display.DEFAULT_DISPLAY }?.name
            return all.filter { it.displayId != here && it.isValid && it.state == Display.STATE_ON && it.flags and Display.FLAG_PRESENTATION != 0 && it.flags and Display.FLAG_PRIVATE == 0 }.minByOrNull { if (it.displayId == before) 0 else if (it.name == first) 2 else 1 }
        }

        /** All displays as Android tells of them, for the logs; without their names, a television's may be its owner's. */
        fun said(c: Context) = "\n== Displays\n" + c.getSystemService(DisplayManager::class.java).displays.let { all -> all.joinToString("\n") { d ->
            "${d.displayId}: ${if (d.displayId != Display.DEFAULT_DISPLAY && d.name == all[0].name) "called like the first, " else ""}${d.mode.physicalWidth}x${d.mode.physicalHeight}, state ${d.state}, flags 0x${Integer.toHexString(d.flags)}"
        } } + "\nTouchpad on: ${of(c)?.displayId ?: "none"}\n"
    }
}
