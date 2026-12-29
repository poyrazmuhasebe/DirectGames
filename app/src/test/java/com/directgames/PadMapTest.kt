package com.directgames

import android.os.Looper
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.test.core.app.ApplicationProvider
import com.directgames.core.Handling
import com.directgames.core.Paths
import com.directgames.core.Settings
import com.directgames.play.Act
import com.directgames.play.PadKeys
import com.directgames.play.PadMap
import com.directgames.play.PadState
import com.directgames.play.Pads
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** A controller whose buttons are keys and the mouse. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class PadMapTest {
    private class Told(val buttons: Int, val axes: List<Float>, val directions: Int)

    /** What the game's controller got last, and all keys: + pressed, - let go. */
    private var told = Told(0, List(6) { 0f }, 0)
    private val keys = ArrayList<String>()
    private var x = 0
    private var y = 0
    private lateinit var pads: Pads

    private val way = object : Pads.Way {
        override fun open(n: Int) {}
        override fun tell(n: Int, buttons: Int, lx: Float, ly: Float, rx: Float, ry: Float, l2: Float, r2: Float, directions: Int) { told = Told(buttons, listOf(lx, ly, rx, ry, l2, r2), directions) }
        override fun close(n: Int, opened: Boolean) {}
    }
    private val out = object : PadKeys.Out {
        override fun press(act: Int, on: Boolean) { keys += (if (on) "+" else "-") + act.toString(16) }
        override fun move(x: Int, y: Int) { this@PadMapTest.x += x; this@PadMapTest.y += y }
    }

    @Before fun begin() {
        Paths.init(ApplicationProvider.getApplicationContext<android.app.Application>().apply { applicationInfo.nativeLibraryDir = "/tmp" })
        Handling.now = Handling.app
        Settings.swapButtons = false; Settings.deadZone = 0; Settings.pointerSpeed = 100; Settings.padKeys = ""
        pads = Pads(ApplicationProvider.getApplicationContext(), way, keys = out)
    }

    @After fun end() { pads.close(); Settings.padKeys = ""; Settings.swapButtons = false; Settings.pointerSpeed = 120 }

    private fun map(vararg to: Pair<Int, List<Int>>) { Settings.padKeys = PadMap(mapOf(*to)).toString() }
    private fun down(code: Int) = assertTrue(pads.key(KeyEvent(KeyEvent.ACTION_DOWN, code)))
    private fun up(code: Int) = assertTrue(pads.key(KeyEvent(KeyEvent.ACTION_UP, code)))
    private fun axes(vararg to: Pair<Int, Float>, device: Int = -1) {
        val at = MotionEvent.PointerCoords().apply { for ((a, v) in to) setAxisValue(a, v) }
        val e = MotionEvent.obtain(0, 0, MotionEvent.ACTION_MOVE, 1, arrayOf(MotionEvent.PointerProperties()), arrayOf(at), 0, 0, 1f, 1f, device, 0, InputDevice.SOURCE_JOYSTICK, 0)
        pads.motion(e); e.recycle()
    }
    private fun left(x: Float, y: Float) = axes(MotionEvent.AXIS_X to x, MotionEvent.AXIS_Y to y)
    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    private fun keys(vararg what: String) { assertEquals(what.toList(), keys); keys.clear() }

    @Test fun `a button is a key and nothing else, the others stay`() {
        map(Act.PAD to listOf(0x39))
        down(KeyEvent.KEYCODE_BUTTON_A); keys("+39"); assertEquals(0, told.buttons)
        down(KeyEvent.KEYCODE_BUTTON_B); keys(); assertEquals(2, told.buttons)
        up(KeyEvent.KEYCODE_BUTTON_A); keys("-39"); assertEquals(2, told.buttons)
    }

    @Test fun `several keys come with Ctrl first and go with it last`() {
        map(Act.PAD to listOf(0x2e, 0x1d))
        down(KeyEvent.KEYCODE_BUTTON_A); keys("+1d", "+2e"); up(KeyEvent.KEYCODE_BUTTON_A); keys("-2e", "-1d")
    }

    @Test fun `a key two buttons hold goes with the last`() {
        map(Act.PAD to listOf(0x39), Act.CROSS to listOf(0x39))
        down(KeyEvent.KEYCODE_BUTTON_A); down(KeyEvent.KEYCODE_DPAD_UP); up(KeyEvent.KEYCODE_BUTTON_A); keys("+39"); assertEquals(0, told.directions)
        up(KeyEvent.KEYCODE_DPAD_UP); keys("-39")
    }

    @Test fun `a stick is four keys, two at a time`() {
        map(*Act.four(Act.STICK_L).zip(Act.WASD.map { listOf(it) }).toTypedArray())
        left(0.2f, -0.35f); keys()
        left(0.7f, -0.7f); keys("+11", "+20"); assertEquals(listOf(0f, 0f), told.axes.take(2))
        // It has to come back further than it had to go.
        left(0.35f, -0.35f); keys(); left(0.2f, -0.2f); keys("-20", "-11")
    }

    @Test fun `only one direction of a stick is taken`() {
        map(Act.STICK_L to listOf(0x11))
        left(0.5f, -1f); keys("+11"); assertEquals(listOf(0.5f, 0f), told.axes.take(2))
        left(0.5f, 0.6f); keys("-11"); assertEquals(listOf(0.5f, 0.6f), told.axes.take(2))
    }

    @Test fun `a trigger is a mouse button`() {
        map(Act.TRIGGER + 1 to listOf(Act.LEFT))
        axes(MotionEvent.AXIS_RTRIGGER to 0.2f); keys(); assertEquals(0f, told.axes[5])
        axes(MotionEvent.AXIS_RTRIGGER to 0.9f); keys("+1001"); axes(); keys("-1001")
    }

    @Test fun `buttons change places, whatever is swapped`() {
        Settings.swapButtons = true
        map(Act.PAD to listOf(Act.PAD + 3), Act.TRIGGER to listOf(Act.TRIGGER + 1), Act.TRIGGER + 1 to listOf(Act.TRIGGER))
        down(KeyEvent.KEYCODE_BUTTON_A); assertEquals(8, told.buttons); up(KeyEvent.KEYCODE_BUTTON_A)
        down(KeyEvent.KEYCODE_BUTTON_B); assertEquals(1, told.buttons); up(KeyEvent.KEYCODE_BUTTON_B)
        axes(MotionEvent.AXIS_LTRIGGER to 0.5f); assertEquals(listOf(0f, 0.5f), told.axes.drop(4)); keys()
    }

    @Test fun `a stick moves the pointer until it is let go`() {
        map(*Act.four(Act.STICK_L).zip(Act.four(Act.MOVE).map { listOf(it) }).toTypedArray())
        left(0.05f, 0f); pass(100); assertEquals(0 to 0, x to y)
        left(0.5f, 0f); pass(400); val slow = x; assertTrue("$slow", slow > 20); assertEquals(0, y)
        x = 0; left(1f, 0f); pass(400); assertTrue("$x after $slow", x > slow * 3 && x in 450..550)
        left(0f, -1f); x = 0; pass(100); assertTrue(y < 0 && x == 0)
        left(0f, 0f); y = 0; pass(100); assertEquals(0 to 0, x to y); keys()
    }

    @Test fun `nothing stays pressed`() {
        map(Act.PAD to listOf(0x39), Act.PAD + 1 to listOf(Act.MOVE))
        down(KeyEvent.KEYCODE_BUTTON_A); down(KeyEvent.KEYCODE_BUTTON_B); keys("+39")
        pads.release(); keys("-39"); y = 0; pass(100); assertEquals(0, y)
        down(KeyEvent.KEYCODE_BUTTON_A); keys("+39")
        // Other keys while one is held.
        map(Act.PAD + 1 to listOf(0x12)); down(KeyEvent.KEYCODE_BUTTON_X); keys("-39")
        up(KeyEvent.KEYCODE_BUTTON_A); up(KeyEvent.KEYCODE_BUTTON_X); down(KeyEvent.KEYCODE_BUTTON_B); keys("+12")
        // Another controller in the place of one that is gone.
        axes(device = 77); keys("-12")
        pads.key(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_B, 0, 0, 77, 0)); keys("+12")
        pads.close(); keys("-12")
    }

    @Test fun `the phone's keyboard is called once, later on the main thread`() {
        map(Act.PAD to listOf(Act.TYPE))
        down(KeyEvent.KEYCODE_BUTTON_A); keys(); pass(1); keys("+4000"); up(KeyEvent.KEYCODE_BUTTON_A); pass(1); keys()
    }

    @Test fun `the buttons on the screen are not mapped`() {
        map(Act.PAD to listOf(0x39))
        pads.screen(PadState().apply { buttons = 1 }); assertEquals(1, told.buttons); keys()
    }

    @Test fun `measuring holds the key the button for aiming is`() {
        val how = Handling.app; val before = how.gyroButton
        try {
            how.gyroButton = "l2"
            pads.force(0f); assertEquals("not mapped", 1f, told.axes[4]); pads.force(null); assertEquals(0f, told.axes[4])
            map(Act.TRIGGER to listOf(Act.RIGHT))
            pads.force(0f); assertEquals(0f, told.axes[4]); assertEquals(listOf("+1002"), keys)
            pads.force(null); assertEquals(listOf("+1002", "-1002"), keys)
        } finally { how.gyroButton = before }
    }

    @Test fun `a controller that is gone holds nothing`() {
        map(Act.PAD to listOf(0x39))
        // No such device.
        pads.key(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_A, 0, 0, 4242, 0)); assertEquals(listOf("+39"), keys)
        pads.gyro(false, 0); assertEquals(listOf("+39", "-39"), keys)
    }

    @Test fun `a stream has no keys`() {
        map(Act.PAD to listOf(0x39))
        val plain = Pads(ApplicationProvider.getApplicationContext(), way)
        plain.key(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_A)); assertEquals(1, told.buttons); keys(); plain.close()
    }
}
