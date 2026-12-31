package com.directgames.play

import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.InputDevice
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import com.directgames.core.Settings
import com.directgames.ui.AppTheme
import com.directgames.ui.Beside
import com.directgames.ui.SecondPage
import com.directgames.ui.SecondPanel
import com.directgames.ui.Sheets

/** What every screen with a running game has: the other screen beside it (SecondScreen.kt), the HUD, and a menu that may lie there. */
abstract class PlayScreen : ComponentActivity(), Beside {
    final override lateinit var second: SecondScreen; private set
    /** All that belongs to the game's picture; it goes from screen to screen as a whole. */
    protected lateinit var stage: FrameLayout; private set
    /** What lies over the game: its start, its end, our menu. It stays on the first screen. */
    protected lateinit var cover: ComposeView; private set
    protected val laid get() = ::second.isInitialized
    protected val typist by lazy { TypingView(this) }

    /** What has the keys while the game is played. */
    protected abstract val gameView: View
    protected val hand: View get() = if (second.swapped) typist else gameView
    protected val writes: Typist? get() = hand as? Typist
    /** Where the menu is. */
    protected val menuPlace: View get() = second.ear ?: cover

    /** [over]: belongs to the game, but has to stay where the keys are. */
    protected fun lay(stage: FrameLayout, over: List<View> = emptyList(), under: View? = null, side: SecondScreen.Side = SecondScreen.Usual, overlay: @Composable () -> Unit) {
        this.stage = stage
        cover = ComposeView(this)
        val home = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(stage, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(typist, FrameLayout.LayoutParams(1, 1))
            for (v in over) addView(v, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(cover, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
        typist.isFocusable = false
        second = SecondScreen(this, home, stage, { AppTheme { SecondPanel(this); Sheets(second.floor) } }, under, side, { secondOwn ?: Settings.second }, ::moved)
        cover.setContent(overlay)
        setContentView(home)
    }

    /** The game is on another screen than before. */
    protected open fun moved() {
        hud?.again(second.swapped)
        dress()
        writes?.let { if (it.typing) it.typing = false }
        // Where nobody can touch the game, and with nothing else to play with, the controller comes by itself.
        if (second.far && noPad && !twin) page = SecondPage.PAD
    }

    // ---- what is played with on the other screen

    override fun useSecond(v: String?) { secondOwn = v; second.refresh() }
    /** The screen's controller plays together with a real one. */
    override val padHere get() = true
    override fun write(text: String) { for (c in text) Inputs.text(c.code) }
    override val noPad get() = InputDevice.getDeviceIds().none { Pads.isPad(InputDevice.getDevice(it)) }
    private val presser by lazy { Presser(::pad, ::typeHere) }
    override fun hold(acts: Set<Int>) = presser.set(acts)
    /** The phone's own keyboard is wanted. */
    override fun typeHere() {}
    private val later = Handler(Looper.getMainLooper())
    override val pointer: Touch? by lazy { if (deck == null) null else Touch(::point, { ms, then -> later.postDelayed(then, ms) }) }
    /** Moves the pointer from over there. */
    protected open fun point(flags: Int, x: Float, y: Float, wheel: Int) = Inputs.pointer(flags, x, y, wheel)

    override fun onStart() { super.onStart(); if (laid) second.start() }
    override fun onStop() { super.onStop(); if (laid) second.stop() }
    override fun onDestroy() { if (laid) second.close(); super.onDestroy() }

    // ---- the HUD

    protected var hud: Hud? = null
    /** The HUD belongs over the game now. It stays away while the other screen shows the same numbers. */
    protected var hudOn = false
        set(v) { field = v; dress() }
    protected fun dress() {
        val to = if (hudOn && !(second.open && !second.dark && !menu && page == SecondPage.NUMBERS)) View.VISIBLE else View.GONE
        hud?.holder?.let { if (it.visibility != to) it.visibility = to }
    }

    // ---- the display the game is on

    protected fun readModes(): List<Display.Mode> { val now = second.display?.mode; return second.display?.supportedModes.orEmpty().filter { it.physicalWidth == now?.physicalWidth && it.physicalHeight == now.physicalHeight } }

    /** Asks for one of its modes, 0 = whatever Android likes. */
    protected fun prefer(mode: Int) {
        val there = second.gameWindow
        if (there !== window && window.attributes.preferredDisplayModeId != 0) window.attributes = window.attributes.apply { preferredDisplayModeId = 0 }
        if (there.attributes.preferredDisplayModeId != mode) there.attributes = there.attributes.apply { preferredDisplayModeId = mode }
    }

    // ---- the menu

    /** Gives the keys to the menu, or back to the game: after a screenshot or a touch Android hands them to the first view that wants them. */
    protected fun keysTo(menu: Boolean) {
        for (v in listOf(gameView, typist)) { v.isFocusable = !menu && v === hand; v.isFocusableInTouchMode = v.isFocusable }
        if (menu) menuPlace.requestFocus() else hand.requestFocus()
    }

    /** A sheet on the other screen has no window that would get the keys by itself. */
    protected val sheetThere get() = menu && second.ear != null && second.floor.pieces.isNotEmpty()
    /** A key for the menu on the other screen; false: the menu is here. */
    protected fun menuThere(e: KeyEvent) = menu && second.ear != null && e.keyCode != KeyEvent.KEYCODE_VOLUME_UP && e.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN
}
