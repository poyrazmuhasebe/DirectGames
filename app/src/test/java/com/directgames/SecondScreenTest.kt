package com.directgames

import android.app.Presentation
import android.content.ComponentName
import android.view.Display
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.directgames.core.Handling
import com.directgames.core.Library
import com.directgames.core.Paths
import com.directgames.core.Settings
import com.directgames.play.Screen
import com.directgames.play.SecondScreen
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowDisplayManager
import org.robolectric.shadows.ShadowLooper
import java.io.File

/** A device with two displays: the second one is a touchpad while a game is played. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h450dp-land-xhdpi", application = android.app.Application::class)
class SecondScreenTest {
    private val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val told = ArrayList<Triple<Int, Float, Float>>()
    private var touches = 0
    private lateinit var scene: ActivityScenario<ComponentActivity>
    private lateinit var second: SecondScreen

    @Before fun start() {
        Paths.init(app.apply { applicationInfo.nativeLibraryDir = "/tmp" })
        Settings.secondScreen = "touchpad"; Settings.pointerSpeed = 100; Handling.now = Handling.app
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
        scene = ActivityScenario.launch(ComponentActivity::class.java)
        scene.onActivity { second = SecondScreen(it, { f, x, y, _ -> told += Triple(f, x, y) }) { touches++ } }
    }

    @After fun end() { scene.close(); Settings.secondScreen = "off"; Settings.pointerSpeed = 120 }

    private fun attach(presents: Boolean = true): Int {
        val id = ShadowDisplayManager.addDisplay("w400dp-h400dp-xhdpi")
        val d = app.getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(id)
        shadowOf(d).setFlags(if (presents) Display.FLAG_PRESENTATION else 0)
        return id
    }
    private fun look(there: Boolean = true, works: Boolean = true) { scene.onActivity { second.look(there, works) }; ShadowLooper.idleMainLooper() }
    private fun pad() = (ShadowDialog.getLatestDialog() as? Presentation)?.takeIf { it.isShowing }
    private fun touch(action: Int, x: Float, y: Float, at: Long) = MotionEvent.obtain(1000, at, action, x, y, 0).let { e -> pad()!!.window!!.decorView.dispatchTouchEvent(e); e.recycle() }

    @Test fun `it is there only with a second display and the choice`() {
        look(); assertEquals(null, pad()); scene.onActivity { assertEquals(null, SecondScreen.of(it)) }
        attach(presents = false); look(); assertEquals("not every display takes windows", null, pad())
        val id = attach(); Settings.secondScreen = "off"; look(); assertEquals(null, pad())
        Settings.secondScreen = "touchpad"; look(there = false); assertEquals(null, pad())
        look(); val p = pad()!!; assertEquals(id, p.display.displayId)
        val flags = p.window!!.attributes.flags
        assertTrue("controller and keyboard stay with the game", flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE != 0)
        look(); assertTrue("the same one", pad() === p)
        look(works = false); assertTrue("it stays under the menu", pad() === p)
        Settings.secondScreen = "off"; look(); assertEquals("switched off while playing", null, pad())
    }

    @Test fun `it goes with the game's screen and with its display`() {
        val id = attach(); look(); assertNotNull(pad())
        scene.moveToState(Lifecycle.State.CREATED); ShadowLooper.idleMainLooper(); assertEquals("another app is in front", null, pad())
        scene.moveToState(Lifecycle.State.RESUMED); look(); assertNotNull(pad())
        ShadowDisplayManager.removeDisplay(id); ShadowLooper.idleMainLooper(); look(); assertEquals(null, pad())
        attach(); look(); assertNotNull("plugged in again", pad())
    }

    @Test fun `a finger moves the pointer and clicks, but not under the menu`() {
        attach(); look()
        touch(MotionEvent.ACTION_DOWN, 100f, 100f, 1000); touch(MotionEvent.ACTION_MOVE, 150f, 120f, 1050); touch(MotionEvent.ACTION_UP, 150f, 120f, 1400)
        assertEquals(listOf(Triple(Screen.MOVE, 50f, 20f)), told); assertEquals(3, touches)
        told.clear(); touch(MotionEvent.ACTION_DOWN, 100f, 100f, 3000); touch(MotionEvent.ACTION_UP, 100f, 100f, 3050); ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(listOf(Screen.LEFT_DOWN, Screen.LEFT_UP), told.map { it.first })
        // Tapped and held: the button goes up as soon as the menu opens, and nothing more comes through.
        told.clear(); touch(MotionEvent.ACTION_DOWN, 100f, 100f, 3200); assertEquals(listOf(Screen.LEFT_DOWN), told.map { it.first })
        look(works = false); assertEquals(listOf(Screen.LEFT_DOWN, Screen.LEFT_UP), told.map { it.first })
        told.clear(); touch(MotionEvent.ACTION_MOVE, 200f, 100f, 3300); touch(MotionEvent.ACTION_UP, 200f, 100f, 3400); assertEquals(emptyList<Int>(), told.map { it.first })
        // A finger that was on it all the time does nothing until it comes anew.
        look(); touch(MotionEvent.ACTION_MOVE, 300f, 100f, 3500); assertEquals(emptyList<Int>(), told.map { it.first })
    }

    /** As on an Odin 2: a display nobody sees has the name of the first. */
    @Test fun `the real second display is taken, not one that only seems to be there`() {
        val dm = app.getSystemService(android.hardware.display.DisplayManager::class.java)
        val same = attach(); shadowOf(dm.getDisplay(same)).setName(dm.getDisplay(Display.DEFAULT_DISPLAY).name)
        val off = attach(); shadowOf(dm.getDisplay(off)).setName("Off"); shadowOf(dm.getDisplay(off)).setState(Display.STATE_OFF)
        fun picked() = SecondScreen.of(app)?.displayId
        assertEquals("nothing else is there", same, picked())
        val real = attach(); shadowOf(dm.getDisplay(real)).setName("Lower"); assertEquals(real, picked())
        look(); assertEquals(real, pad()!!.display.displayId)
        val said = SecondScreen.said(app); assertTrue(said, "\n$real: " in said && "$same: called like the first" in said && "Lower" !in said && "Touchpad on: $real" in said)
    }

    @Test fun `a television that is plugged in later does not take the touchpad over`() {
        val dm = app.getSystemService(android.hardware.display.DisplayManager::class.java)
        val lower = attach(); shadowOf(dm.getDisplay(lower)).setName(dm.getDisplay(Display.DEFAULT_DISPLAY).name); look(); val p = pad()!!
        val tv = attach(); shadowOf(dm.getDisplay(tv)).setName("Television"); look(); assertTrue("the same one", pad() === p)
        look(there = false); look(); assertEquals("also after a pause", lower, pad()!!.display.displayId)
        ShadowDisplayManager.removeDisplay(lower); ShadowLooper.idleMainLooper(); look(); assertEquals("nothing else is left", tv, pad()!!.display.displayId)
    }

    @Test fun `a game has its own choice`() {
        val g = Library.add(File(app.filesDir, "two.exe"), "Two")
        Settings.secondScreen = "off"; attach()
        val how = Handling.of(g); assertEquals("off", how.secondScreen); how.secondScreen = "touchpad"
        assertEquals("off", Settings.secondScreen)
        Handling.now = Handling.of(Library.load().first { it.id == g.id }); look(); assertNotNull(pad())
        Handling.now = Handling.app; look(); assertEquals(null, pad())
    }
}
