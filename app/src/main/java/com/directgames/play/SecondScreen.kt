package com.directgames.play

import android.app.Presentation
import android.graphics.Color
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.directgames.R
import com.directgames.core.Settings
import com.directgames.ui.Floor
import com.directgames.ui.LocalFloor
import kotlinx.coroutines.delay

/**
 * The other screen: one a handheld has below its first (AYN Thor, Retroid Pocket Duo), or one that is plugged in.
 * It shows the [panel] beside the game, or, with the two swapped, the game itself: [stage] is all that belongs to
 * the game's picture and lies in [home] otherwise. The window there never takes the keys, so the controller stays
 * with the game. [moved]: the game is on another screen now.
 */
class SecondScreen(private val a: ComponentActivity, private val home: FrameLayout, private val stage: View, private val panel: @Composable () -> Unit, /** Belongs to the game, too, and lies below the panel wherever that is. */ private val under: View? = null, private val side: Side = Usual, /** Whether it is used: [AUTO], [ON] or [OFF]. */ private val mode: () -> String = { Settings.second }, private val moved: () -> Unit) {
    /** On which screen the game is, for one that is built in ([own]) and one that is plugged in. */
    interface Side { fun swapped(own: Boolean): Boolean; fun swapped(own: Boolean, v: Boolean) }
    object Usual : Side { override fun swapped(own: Boolean) = Settings.secondSwapped(own); override fun swapped(own: Boolean, v: Boolean) = Settings.setSecondSwapped(own, v) }

    /** What kind of screen it is. The first in this list is taken first. */
    enum class Kind { BUILT_IN, TOUCH, OTHER }

    companion object {
        const val AUTO = "auto"
        const val ON = "on"
        const val OFF = "off"

        /**
         * Which of the screens is used. By itself a second screen of the device, or one that can be touched (the
         * attachment for handhelds). A television goes on showing what the phone shows, unless the user says so.
         */
        fun pick(mode: String, kinds: List<Kind>): Int? = when (mode) {
            OFF -> null
            ON -> kinds.indices.minByOrNull { kinds[it] }
            else -> kinds.indices.filter { kinds[it] != Kind.OTHER }.minByOrNull { kinds[it] }
        }

        /** [type] as Android numbers it (1 = built in), null where it does not say. */
        fun kind(type: Int?, model: String, touch: Boolean): Kind = when {
            type == 1 || type == null && TWO.any { model.startsWith(it, true) } -> Kind.BUILT_IN
            touch -> Kind.TOUCH
            else -> Kind.OTHER
        }

        /** There is another screen now, used or not. */
        fun any(c: android.content.Context) = c.getSystemService(DisplayManager::class.java).getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).any { it.isValid }

        private val TWO = listOf("Retroid Pocket Duo", "AYN Thor")
        private val type = runCatching { Display::class.java.getMethod("getType") }.getOrNull()
    }

    /** There is another screen, used or not. */
    var there by mutableStateOf(false); private set
    /** It is in use. */
    var open by mutableStateOf(false); private set
    /** The game is on the other screen, the panel on the first. */
    var swapped by mutableStateOf(false); private set
    /** The panel is switched off until it is touched. */
    var dark by mutableStateOf(Settings.secondDark); private set

    /** Panels over the panel. */
    val floor = Floor()

    private var other: Other? = null
    private var kind = Kind.OTHER
    private var away = true
    private var closed = false
    private var typing = false
    private var light = true
    private val ui = Handler(Looper.getMainLooper())
    private val displays = a.getSystemService(DisplayManager::class.java)
    private val inputs = a.getSystemService(InputManager::class.java)

    private val seen = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) = soon()
        override fun onDisplayRemoved(id: Int) = soon()
        override fun onDisplayChanged(id: Int) = soon()
    }
    /** The touch panel of a screen that is plugged in comes a little after its picture. */
    private val touched = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(id: Int) = soon()
        override fun onInputDeviceRemoved(id: Int) = soon()
        override fun onInputDeviceChanged(id: Int) {}
    }

    init {
        displays.registerDisplayListener(seen, ui)
        inputs.registerInputDeviceListener(touched, ui)
    }

    private val look = Runnable { refresh() }
    private fun soon() { ui.removeCallbacks(look); ui.postDelayed(look, 300) }

    /** The app is in front, or has gone. */
    fun start() { away = false; ui.removeCallbacks(look); ui.post(look) }
    fun stop() { away = true; ui.removeCallbacks(look); leave() }
    fun close() {
        closed = true
        stop()
        displays.unregisterDisplayListener(seen)
        inputs.unregisterInputDeviceListener(touched)
    }

    private fun kindOf(d: Display): Kind {
        val touch = InputDevice.getDeviceIds().any { InputDevice.getDevice(it)?.let { i -> !i.isVirtual && i.isExternal && i.supportsSource(InputDevice.SOURCE_TOUCHSCREEN) } == true }
        return kind(runCatching { type?.invoke(d) as? Int }.getOrNull(), Build.MODEL, touch)
    }

    fun refresh() {
        if (away || closed) return
        val own = a.display?.displayId ?: Display.DEFAULT_DISPLAY
        val all = displays.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).filter { it.isValid && it.displayId != own }
        there = all.isNotEmpty()
        val kinds = all.map(::kindOf)
        val at = pick(mode(), kinds)
        val want = at?.let { all[it] }
        if (want?.displayId == other?.display?.displayId) return
        leave()
        if (want != null) enter(want, kinds[at])
    }

    private fun enter(d: Display, k: Kind) {
        val w = Other(d)
        // Gone again already, or one that takes no windows.
        if (runCatching { w.show() }.onFailure { android.util.Log.w("DirectGames", "second screen", it) }.isFailure) return
        other = w
        kind = k
        swapped = side.swapped(k == Kind.BUILT_IN)
        // Android takes the window away with its screen.
        w.setOnDismissListener { if (other === w) { leave(); soon() } }
        android.util.Log.i("DirectGames", "second screen: ${d.name}, $k, ${d.mode.physicalWidth}x${d.mode.physicalHeight}, swapped $swapped")
        fill()
        open = true
        moved()
    }

    private fun fill() {
        val w = other ?: return
        w.empty()
        if (swapped) { put(stage, w.root); w.whole(); under?.let { put(it, home) } } else { put(stage, home); w.panel(); under?.let { put(it, w.root) } }
        lit()
    }

    private fun put(v: View, into: FrameLayout) {
        if (v.parent === into) return
        (v.parent as? ViewGroup)?.removeView(v)
        // At home the menu lies above it.
        into.addView(v, 0, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    private fun leave() {
        val w = other ?: return
        other = null
        open = false
        swapped = false
        floor.pieces.clear()
        w.empty()
        under?.let { (it.parent as? ViewGroup)?.removeView(it) }
        put(stage, home)
        runCatching { w.dismiss() }
        lit()
        if (!closed) moved()
    }

    fun swap() {
        if (other == null) return
        swapped = !swapped
        side.swapped(kind == Kind.BUILT_IN, swapped)
        floor.pieces.clear()
        fill()
        moved()
    }

    fun sleep(on: Boolean) { dark = on; Settings.secondDark = on }

    /** The panel's screen gives light, or is as dark as it can be. */
    fun light(on: Boolean) { light = on; lit() }
    private fun lit() {
        fun set(w: Window?, on: Boolean) { val to = if (on) WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_OFF; if (w != null && w.attributes.screenBrightness != to) w.attributes = w.attributes.apply { screenBrightness = to } }
        set(a.window, light || other == null || !swapped)
        set(other?.window, light || swapped)
    }

    /** The game is where nobody can touch it, on a television: buttons on the screen are no use there. */
    val far get() = swapped && kind == Kind.OTHER

    /** Where the game's picture is. */
    val display: Display? get() = other?.takeIf { swapped }?.display ?: a.display
    val gameWindow: Window get() = other?.takeIf { swapped }?.window ?: a.window

    /** What hears the controller while the menu is on the other screen. */
    val ear: View? get() = other?.takeIf { !swapped }?.panel

    /** Hands a key to the panel. What it does not want of a controller's buttons Android then offers once more as an ordinary key. */
    fun press(e: KeyEvent): Boolean {
        val v = ear ?: return false
        used.requestInputMode(InputMode.Keyboard)
        if (!v.hasFocus()) v.requestFocus()
        val back = e.keyCode == KeyEvent.KEYCODE_BUTTON_B || e.keyCode == KeyEvent.KEYCODE_BACK || e.keyCode == KeyEvent.KEYCODE_ESCAPE
        if (v.dispatchKeyEvent(e)) return true
        if (back) { if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) floor.pieces.lastOrNull()?.close?.invoke(); return true }
        return !KeyEvent.isGamepadButton(e.keyCode)
    }

    /** Whether the panel is used by touch or with the controller; Android only knows this of the window that has the keys. */
    private class Mode : InputModeManager {
        private var now by mutableStateOf(InputMode.Touch)
        override val inputMode get() = now
        override fun requestInputMode(inputMode: InputMode): Boolean { now = inputMode; return true }
    }
    private val used = Mode()

    private inner class Other(d: Display) : Presentation(a, d, R.style.Game) {
        val root = FrameLayout(context)
        var panel: ComposeView? = null; private set

        override fun onCreate(state: Bundle?) {
            super.onCreate(state)
            setCancelable(false)
            root.setBackgroundColor(Color.BLACK)
            val w = window ?: return
            w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            keys(false)
            w.setDecorFitsSystemWindows(false)
            w.attributes = w.attributes.apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS }
            setContentView(root)
            w.decorView.apply {
                defaultFocusHighlightEnabled = false
                setViewTreeLifecycleOwner(a)
                setViewTreeViewModelStoreOwner(a)
                setViewTreeSavedStateRegistryOwner(a)
            }
            w.whole()
        }

        fun whole() { window?.whole() }

        /** Both flags together also keep Android's keyboard above this window, where that comes up on this screen. */
        private fun keys(on: Boolean) {
            val both = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
            typing = on
            if (on) window?.clearFlags(both) else window?.addFlags(both)
        }

        /** Only while something is written here the window has the keys; Android gives no keyboard to one without. */
        @OptIn(ExperimentalComposeUiApi::class)
        private val writing = PlatformTextInputInterceptor { request, next ->
            try {
                keys(true)
                for (i in 0 until 20) { if (window?.decorView?.hasWindowFocus() == true) break; delay(30) }
                next.startInputMethod(request)
            } finally { keys(false) }
        }

        @OptIn(ExperimentalComposeUiApi::class)
        fun panel() {
            val v = ComposeView(context).apply {
                defaultFocusHighlightEnabled = false
                setContent { CompositionLocalProvider(LocalInputModeManager provides used, LocalFloor provides floor) { InterceptPlatformTextInput(writing) { this@SecondScreen.panel() } } }
            }
            panel = v
            root.addView(v, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }

        fun empty() { panel?.disposeComposition(); panel = null; root.removeAllViews() }

        override fun dispatchTouchEvent(e: MotionEvent): Boolean {
            if (e.actionMasked == MotionEvent.ACTION_DOWN) used.requestInputMode(InputMode.Touch)
            return super.dispatchTouchEvent(e)
        }

        override fun dispatchKeyEvent(e: KeyEvent): Boolean {
            if (!typing || Pads.isPad(e.device)) return a.dispatchKeyEvent(e)
            if (super.dispatchKeyEvent(e)) return true
            if (e.keyCode == KeyEvent.KEYCODE_BACK && e.action == KeyEvent.ACTION_UP) panel?.clearFocus()
            return true
        }

        override fun dispatchGenericMotionEvent(e: MotionEvent) = if (e.source and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK) a.dispatchGenericMotionEvent(e) else super.dispatchGenericMotionEvent(e)
    }
}
