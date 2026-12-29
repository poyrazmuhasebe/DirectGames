package com.directgames

import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.core.app.ApplicationProvider
import com.directgames.core.Look
import com.directgames.core.Load
import com.directgames.core.Task
import com.directgames.ui.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Walks through the menu's lines as a controller does, and looks at what is on screen after each step. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w800dp-h450dp-land-xhdpi", application = android.app.Application::class)
class MenuTest {
    private val rule = createAndroidComposeRule<ComponentActivity>()
    private val known = object : ExternalResource() {
        override fun before() {
            val app = ApplicationProvider.getApplicationContext<android.app.Application>()
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
        }
    }
    @get:Rule val rules: RuleChain = RuleChain.outerRule(known).around(rule)

    private val picks = Picks()
    private val place = ListPlace()
    private var look by mutableStateOf(Look())
    private var shape by mutableIntStateOf(0)
    private var shows by mutableStateOf(setOf("Graph", "Processor", "Graphics", "Memory", "Temperatures", "Power"))

    /** [touch]: the menu is moved with a finger, not with a controller. */
    private fun open(touch: Boolean = false, lines: @Composable () -> Unit) {
        val finger = object : androidx.compose.ui.input.InputModeManager { override val inputMode = InputMode.Touch; override fun requestInputMode(inputMode: InputMode) = false }
        rule.setContent {
            val input = LocalInputModeManager.current
            val first = remember { FocusRequester() }
            LaunchedEffect(Unit) {
                input.requestInputMode(InputMode.Keyboard)
                repeat(20) { withFrameNanos { }; if (runCatching { first.requestFocus() }.getOrDefault(false)) return@LaunchedEffect }
            }
            AppTheme {
                CompositionLocalProvider(LocalPicks provides picks, LocalInputModeManager provides if (touch) finger else input) {
                    Column(Modifier.testTag("menu").width(390.dp).heightIn(max = 290.dp).background(Color(0xF2121828)).padding(10.dp)) {
                        Lines(place, Modifier.testTag("list").weight(1f, fill = false).focusRequester(first).focusGroup()) { lines() }
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun picture() = open { PictureLines(shape, look, { shape = it }) { look = it } }

    private fun hud() = open {
        Pick("Style", listOf("Off", "Full", "Tiles", "Pill", "Minimal", "Mega", "Bar").map { Option(it, it) }, "Bar") {}
        PickSome("Shows", listOf("Graph", "Processor", "Graphics", "Memory", "Temperatures", "Power", "Network", "Clock", "Details").map { Option(it, it) }, shows) { shows = if (it in shows) shows - it else shows + it }
        Pick("Size", percents(60, 80, 100), 60) {}
        Pick("Opacity", percents(60, 80, 100), 80) {}
        Line("Locked in place", "Off") {}
    }

    private fun press(key: Key, times: Int = 1) = repeat(times) { rule.onRoot().performKeyInput { pressKey(key) }; rule.waitForIdle() }

    private fun focused() = rule.onNode(isFocused())
    private fun title(name: String) = focused().assert(hasText(name) or hasAnyDescendant(hasText(name)))

    /** The selected line is whole, the top line is whole, and there is no hole below. */
    private fun tidy(step: String) {
        val list = rule.onNodeWithTag("list").getUnclippedBoundsInRoot()
        val at = focused().getUnclippedBoundsInRoot()
        assertTrue("$step: the selected line is cut: $at in $list", at.top >= list.top - 1.dp && at.bottom <= list.bottom + 1.dp)
        assertTrue("$step: the top line is cut at ${place.scroll.value} of ${place.tops}", place.tops.any { kotlin.math.abs(it - place.scroll.value) <= 1 })
        val density = rule.density
        val all = place.content!!.size.height
        val hole = place.scroll.value + place.room - all
        if (all > place.room) assertTrue("$step: $hole empty below", hole <= with(density) { 60.dp.roundToPx() })
        else assertEquals("$step: scrolled away without need", 0, place.scroll.value)
    }

    private fun shot(name: String) = rule.runOnIdle {
        val v = rule.activity.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        File("build/shots").apply { mkdirs() }.resolve("$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    /** A sheet is a window of its own. */
    private fun sheet(name: String) = rule.runOnIdle {
        val v = org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        File("build/shots").apply { mkdirs() }.resolve("$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    @Test fun `up and down through all lines`() {
        picture()
        tidy("start"); shot("picture")
        repeat(8) { press(Key.DirectionDown); tidy("down $it") }
        shot("picture-end")
        repeat(8) { press(Key.DirectionUp); tidy("up $it") }
        title("Shape")
    }

    @Test fun `every list opens, keeps the controller and gives the place back`() {
        picture()
        for (n in 0 until 6) {
            val before = place.scroll.value
            press(Key.Enter)
            assertTrue("list $n is open", picks.open != null || picks.unfolded.isNotEmpty())
            if (picks.open != null) {
                tidy("open $n"); shot("open-$n")
                val name = picks.open!!
                press(Key.DirectionDown, 12); tidy("$name, its end")
                assertEquals(name, picks.open)
                shot("open-$n-end")
                press(Key.DirectionUp, 12); tidy("$name, its start")
                press(Key.ButtonB)
                assertEquals(null, picks.open)
                title(name); tidy("closed $n")
                assertEquals("$name: the menu stands where it stood", before, place.scroll.value)
            }
            press(Key.DirectionDown); tidy("after $n")
        }
        shot("colours")
    }

    @Test fun `several things in a list are switched without closing it`() {
        hud()
        press(Key.DirectionDown); press(Key.Enter)
        assertEquals("Shows", picks.open)
        press(Key.Enter)
        assertEquals("Shows", picks.open)
        assertTrue("Graph" !in shows)
        press(Key.DirectionDown, 3); tidy("inside"); shot("hud")
        press(Key.ButtonB); title("Shows"); tidy("closed")
        press(Key.DirectionDown, 3); press(Key.DirectionUp, 4); title("Style"); tidy("back at the top")
        assertEquals(0, place.scroll.value)
    }

    @Test fun `the frame limit goes up and down one by one`() {
        var limit by mutableStateOf<Int?>(0)
        open { LimitPick(limit, null, Look(), 0, listOf(60f, 120f)) { limit = it }; Line("Other") {} }
        press(Key.Enter); title("Off"); shot("limit")
        press(Key.DirectionUp); title("Custom"); tidy("custom")
        press(Key.DirectionLeft, 3); assertEquals(57, limit)
        press(Key.DirectionRight, 4); assertEquals(61, limit)
        // Past a usual one it stays the custom one.
        press(Key.DirectionLeft); assertEquals(60, limit); title("Custom"); assertEquals("Frame limit", picks.open); shot("limit-custom")
        press(Key.DirectionLeft, 60); assertEquals(20, limit)
        press(Key.Enter); assertEquals(null, picks.open); title("Frame limit"); title("20 FPS")
        // What is chosen from the list is no custom one.
        press(Key.Enter); press(Key.DirectionDown, 2); title("30 FPS"); press(Key.Enter); assertEquals(30, limit)
        press(Key.Enter); title("30 FPS"); press(Key.DirectionUp, 5); press(Key.Enter); assertEquals(30, limit)
    }

    @Test fun `the frame limit by touch`() {
        var limit by mutableStateOf<Int?>(0)
        open { LimitPick(limit, null, Look(), 0, listOf(60f, 120f)) { limit = it } }
        press(Key.Enter); press(Key.DirectionUp)
        rule.onNodeWithText("›", useUnmergedTree = true).performTouchInput { down(center); up() }; rule.waitForIdle()
        assertEquals(61, limit); assertEquals("Frame limit", picks.open)
        rule.onNodeWithText("‹", useUnmergedTree = true).performTouchInput { down(center); advanceEventTime(1000); up() }; rule.waitForIdle()
        assertTrue("held: $limit", limit!! < 60)
    }

    @Test fun `choosing changes the line and closes the list`() {
        picture()
        press(Key.DirectionDown); press(Key.Enter); press(Key.DirectionDown); press(Key.Enter)
        assertEquals(3, look.scaling)
        assertEquals(null, picks.open)
        // Sharpness has come in below.
        title("Upscaling"); tidy("chosen"); shot("chosen")
    }

    /** As in a game: the lines get the same things each time, so only the settings themselves can tell that one has changed. */
    @Test fun `a change of the controls is seen at once`() {
        com.directgames.core.Paths.init(ApplicationProvider.getApplicationContext<android.app.Application>().apply { applicationInfo.nativeLibraryDir = "/tmp" })
        val how = com.directgames.core.Handling.app
        how.gyro = "stick"; how.gyroSpeed = 200; how.gyroReversed = false; how.vibration = 100
        open { var version by remember { mutableIntStateOf(0) }; ControlLines(how, null, true, version, { version++ }, {}, {}, {}) {} }
        fun tap(t: String) { rule.onNodeWithText(t).performScrollTo().performClick(); rule.waitForIdle() }
        fun line(name: String, value: String) = rule.onNode(hasText(name) and hasText(value)).assertExists("$name does not say $value")
        tap("Vibration"); tap("50 %"); line("Vibration", "50 %")
        line("Gyro", "Right stick"); tap("Gyro"); line("Speed", "2x")
        tap("Speed"); tap("3x"); line("Speed", "3x"); assertEquals(300, how.gyroSpeed)
        tap("Reverse up and down"); line("Reverse up and down", "On"); shot("gyro")
        tap("Aiming"); tap("Mouse"); line("Aiming", "Mouse"); line("Gyro", "Mouse")
        how.gyro = "off"; how.gyroSpeed = 200; how.gyroReversed = false; how.vibration = 100
    }

    @Test fun `only with two displays the second one is asked about`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        com.directgames.core.Paths.init(app.apply { applicationInfo.nativeLibraryDir = "/tmp" })
        val how = com.directgames.core.Handling.app
        var version by mutableIntStateOf(0)
        var keys by mutableStateOf(true)
        open { ControlLines(how, null, true, version, { version++ }, {}, {}, {}, keys = keys) {} }
        rule.onAllNodesWithText("Second screen").assertCountEquals(0)
        val id = org.robolectric.shadows.ShadowDisplayManager.addDisplay("w400dp-h400dp-xhdpi")
        shadowOf(app.getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(id)).setFlags(android.view.Display.FLAG_PRESENTATION)
        version++; rule.waitForIdle()
        fun line(value: String) = rule.onNode(hasText("Second screen") and hasText(value)).assertExists("not $value")
        line("Off"); rule.onNodeWithText("Second screen").performScrollTo().performClick(); rule.waitForIdle(); shot("second-screen")
        rule.onNode(hasTextExactly("Touchpad") and hasClickAction()).performScrollTo().performClick(); rule.waitForIdle()
        line("Touchpad"); assertEquals("touchpad", com.directgames.core.Settings.secondScreen)
        keys = false; rule.waitForIdle(); rule.onAllNodesWithText("Second screen").assertCountEquals(0)
        com.directgames.core.Settings.secondScreen = "off"
    }

    @Test fun `a direction that is held is no arrow key`() {
        com.directgames.core.Paths.init(ApplicationProvider.getApplicationContext<android.app.Application>().apply { applicationInfo.nativeLibraryDir = "/tmp" })
        val told = ArrayList<Int>()
        val pads = com.directgames.play.Pads(ApplicationProvider.getApplicationContext(), object : com.directgames.play.Pads.Way {
            override fun open(n: Int) {}
            override fun tell(n: Int, buttons: Int, lx: Float, ly: Float, rx: Float, ry: Float, l2: Float, r2: Float, directions: Int) { told += buttons or (directions shl 16) }
            override fun close(n: Int, opened: Boolean) {}
        })
        fun key(code: Int, action: Int, again: Int = 0) = pads.key(android.view.KeyEvent(0, 0, action, code, again))
        val down = android.view.KeyEvent.ACTION_DOWN; val up = android.view.KeyEvent.ACTION_UP
        assertTrue(key(android.view.KeyEvent.KEYCODE_DPAD_UP, down)); assertTrue(key(android.view.KeyEvent.KEYCODE_BUTTON_B, down))
        val held = told.last(); val times = told.size
        // What is not taken here goes to Windows as a key.
        for (i in 1..5) { assertTrue(key(android.view.KeyEvent.KEYCODE_DPAD_UP, down, i)); assertTrue(key(android.view.KeyEvent.KEYCODE_BUTTON_B, down, i)) }
        assertEquals("still held", held, told.last()); assertEquals(times, told.size); assertEquals(2 or (1 shl 16), held)
        assertTrue(key(android.view.KeyEvent.KEYCODE_DPAD_UP, up)); assertTrue(key(android.view.KeyEvent.KEYCODE_BUTTON_B, up)); assertEquals(0, told.last())
        pads.close()
    }

    /** A game that looks for a controller only once, at its start, would miss one that comes with the first touch. */
    @Test fun `the buttons on the screen are a controller before they are touched`() {
        com.directgames.core.Paths.init(ApplicationProvider.getApplicationContext<android.app.Application>().apply { applicationInfo.nativeLibraryDir = "/tmp" })
        val told = ArrayList<String>()
        fun pads() = com.directgames.play.Pads(ApplicationProvider.getApplicationContext(), object : com.directgames.play.Pads.Way {
            override fun open(n: Int) { told += "open $n" }
            override fun tell(n: Int, buttons: Int, lx: Float, ly: Float, rx: Float, ry: Float, l2: Float, r2: Float, directions: Int) { told += "$n: $buttons" }
            override fun close(n: Int, opened: Boolean) {}
        })
        pads().apply { connect(); assertEquals("nothing to play with", emptyList<String>(), told); close() }
        pads().apply {
            connect(first = true); assertEquals(listOf("open 0", "0: 0"), told)
            screen(com.directgames.play.PadState().also { it.buttons = 1 }); assertEquals("the same controller", listOf("open 0", "0: 0", "0: 1"), told)
            screen(null); assertEquals("let go, still there", "0: 0", told.last()); close()
        }
        val wanted = com.directgames.play.OnScreen.Companion::wanted
        assertTrue(wanted("auto", false) { false }); assertTrue(!wanted("auto", true) { false }); assertTrue(!wanted("auto", false) { true })
        assertTrue(wanted("on", true) { true }); assertTrue(!wanted("off", false) { false })
        assertTrue(com.directgames.play.Layout.of(null).pad)
    }

    @Test fun `logs of old consoles lie by console and game`() {
        com.directgames.core.Paths.init(ApplicationProvider.getApplicationContext<android.app.Application>().apply { applicationInfo.nativeLibraryDir = "/tmp" })
        val Settings = com.directgames.core.Settings; val Logs = com.directgames.core.Logs
        val was = Settings.logPlace; val at = java.nio.file.Files.createTempDirectory("logs-here").toFile(); Settings.logPlace = at.path
        try {
            fun put(path: String, start: String) = File(Logs.root, "$path/current/info.txt").apply { parentFile!!.mkdirs(); writeText("== App\n\n== Start\n$start\nEngine: x\n") }
            put("Okami", "PlayStation 2"); put("Portal 2", "DirectGames 0.8.1"); File(Logs.root, "Okami/2026-12-29_07-00-00").mkdirs()
            Logs.sort(setOf("PlayStation 2", "NES")); Logs.sort(setOf("PlayStation 2", "NES"))
            assertTrue(File(Logs.root, "Retro/PlayStation 2/Okami/current/info.txt").isFile); assertTrue(File(Logs.root, "Retro/PlayStation 2/Okami/2026-12-29_07-00-00").isDirectory)
            assertTrue(!File(Logs.root, "Okami").exists()); assertTrue(File(Logs.root, "Portal 2/current/info.txt").isFile)
            assertEquals(File(Logs.root, "Retro/PlayStation 2/Okami"), Logs.of("Okami", "x", "PlayStation 2")); assertEquals(null, Logs.of("Okami", "x"))
            assertEquals(setOf("Okami", "Portal 2"), Logs.games().map { it.name }.toSet())
        } finally { Settings.logPlace = was; at.deleteRecursively() }
    }

    /** For all games and for one alone; seen in the line, and still there when read again. */
    @Test fun `the opacity of the buttons stays as chosen`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        com.directgames.core.Paths.init(app.apply { applicationInfo.nativeLibraryDir = "/tmp" })
        val settings = com.directgames.core.Settings; val library = com.directgames.core.Library
        settings.touchOpacity = 60
        val game = library.add(File(app.filesDir, "opacity.exe"), "Opacity")
        var how by mutableStateOf(com.directgames.core.Handling.app)
        open { var version by remember { mutableIntStateOf(0) }; ControlLines(how, null, true, version, { version++ }, {}, {}, {}) {} }
        fun choose(v: String) { rule.onNodeWithText("Button opacity").performScrollTo().performClick(); rule.waitForIdle(); rule.onNode(hasTextExactly(v)).performScrollTo().performClick(); rule.waitForIdle() }
        fun line(v: String) = rule.onNode(hasText("Button opacity") and hasText(v)).assertExists("not $v")
        choose("70 %"); line("70 %"); assertEquals(70, org.json.JSONObject(com.directgames.core.Paths.settings.readText()).getInt("touchOpacity"))
        how = com.directgames.core.Handling.of(game); rule.waitForIdle(); line("70 %")
        choose("100 %"); line("100 %")
        assertEquals(100, com.directgames.core.Handling.of(library.load().first { it.id == game.id }).touchOpacity)
        assertEquals("the others keep theirs", 70, settings.touchOpacity)
        settings.touchOpacity = 60
    }

    @Test fun `a controller's buttons become keys`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        com.directgames.core.Paths.init(app.apply { applicationInfo.nativeLibraryDir = "/tmp" })
        val settings = com.directgames.core.Settings; val library = com.directgames.core.Library
        val keys = com.directgames.play.PadMap.KEYS; val a = com.directgames.play.Act.PAD
        settings.padKeys = ""
        val game = library.add(File(app.filesDir, "keys.exe"), "Keys")
        var how by mutableStateOf(com.directgames.core.Handling.app)
        open { PadKeysLine(how) {} }
        fun click(what: SemanticsMatcher) { rule.onNode(what and hasClickAction()).performClick(); rule.waitForIdle() }
        fun preset(name: String) { click(hasText("Preset")); rule.onNode(hasTextExactly(name) and hasClickAction()).performScrollTo().performClick(); rule.waitForIdle() }
        fun line(name: String, value: String) = rule.onNode(hasText(name) and hasText(value)).assertExists("$name does not say $value")
        line("Buttons as keys", "Off"); click(hasText("Buttons as keys")); line("Preset", "Off"); line("A", "Unchanged")
        // The pointer's speed only where something moves it.
        rule.onAllNodesWithText("Pointer speed").assertCountEquals(0)
        preset("Keyboard and mouse"); line("Preset", "Keyboard and mouse"); line("A", "Space"); assertEquals(keys.toString(), settings.padKeys)
        val speed = settings.pointerSpeed
        line("Pointer speed", "$speed %"); click(hasText("Pointer speed")); rule.onNode(hasTextExactly("60 %") and hasClickAction()).performScrollTo().performClick(); rule.waitForIdle()
        line("Pointer speed", "60 %"); assertEquals(60, settings.pointerSpeed); settings.pointerSpeed = speed
        click(hasText("A") and hasText("Space")); click(hasText("Enter")); click(hasText("Done"))
        line("A", "Enter"); line("Preset", "Own"); sheet("keys"); assertEquals(keys.with(a, listOf(0x1c)).toString(), settings.padKeys)
        click(hasText("A") and hasText("Enter")); sheet("keys-action"); click(hasText("Restore"))
        line("A", "Unchanged"); val left = keys.with(a, emptyList()).toString(); assertEquals(left, settings.padKeys)
        click(hasText("✕")); line("Buttons as keys", "${keys.acts.size - 1} changed")
        // A game follows the app until it has its own; its own may be none at all.
        how = com.directgames.core.Handling.of(game); rule.waitForIdle(); assertEquals(left, how.padKeys)
        click(hasText("Buttons as keys")); preset("Off"); line("A", "Unchanged"); click(hasText("✕")); line("Buttons as keys", "Off")
        assertEquals("", com.directgames.core.Handling.of(library.load().first { it.id == game.id }).padKeys)
        assertEquals("the others keep theirs", left, settings.padKeys)
        settings.padKeys = ""
    }

    @Test fun `buttons as keys are offered only where there are keys`() {
        com.directgames.core.Paths.init(ApplicationProvider.getApplicationContext<android.app.Application>().apply { applicationInfo.nativeLibraryDir = "/tmp" })
        val how = com.directgames.core.Handling.app
        var keys by mutableStateOf(true)
        open { ControlLines(how, null, true, 0, {}, {}, {}, keys = keys) {} }
        rule.onAllNodesWithText("Buttons as keys").assertCountEquals(1)
        keys = false; rule.waitForIdle()
        rule.onAllNodesWithText("Buttons as keys").assertCountEquals(0); rule.onAllNodesWithText("Swap A/B and X/Y").assertCountEquals(1)
    }

    @Test fun `a picture size of one's own`() {
        var size by mutableStateOf<String?>(null)
        var typing by mutableStateOf(false)
        rule.setContent { AppTheme { CompositionLocalProvider(LocalPicks provides picks) {
            if (typing) SizeSheet(size ?: "1280x720", { typing = false }) { size = it; typing = false }
            else Column(Modifier.width(390.dp).background(Color(0xF2121828)).padding(10.dp)) { SizePick(size, "1280x720", { typing = true }) { size = it } }
        } } }
        fun tap(t: String) { rule.onNodeWithText(t).performClick(); rule.waitForIdle() }
        tap("Picture size"); tap("Custom")
        rule.onNodeWithText("Width").performTextReplacement("1600"); rule.onNodeWithText("Height").performTextReplacement("72"); rule.waitForIdle()
        rule.onNodeWithText("Done").performClick(); rule.waitForIdle(); assertEquals("too low to be drawn", null, size)
        rule.onNodeWithText("Height").performTextReplacement("7 20"); rule.waitForIdle()
        shot("size")
        rule.onNodeWithText("Done").performClick(); rule.waitForIdle()
        assertEquals("1600x720", size)
        rule.onNode(hasText("Picture size") and hasText("1600x720")).assertExists()
        if (picks.open == null) tap("Picture size")
        rule.onNodeWithText("1920x1080").performScrollTo().performClick(); rule.waitForIdle(); assertEquals("1920x1080", size)
    }

    @Test fun `the button below a list stays in sight and is reached by the controller`() {
        var asked = 0; var driver by mutableStateOf("Recommended")
        val names = listOf("Recommended", "Phone's own") + List(9) { "Driver $it" }
        open {
            Pick("Graphics driver", names.map { Option(it, it) }, driver, onAdd = { asked++ }) { driver = it }
            Pick("DirectX 12", listOf("Recommended", "None").map { Option(it, it) }, "Recommended", onAdd = { asked += 10 }) {}
            repeat(4) { Line("Line $it") {} }
        }
        fun inSight() = rule.onNodeWithText("Add").getUnclippedBoundsInRoot().let { b ->
            val list = rule.onNodeWithTag("list").getUnclippedBoundsInRoot()
            assertTrue("the button at $b in $list", b.top >= list.top - 1.dp && b.bottom <= list.bottom + 1.dp)
        }
        press(Key.Enter); inSight(); shot("add")
        press(Key.DirectionDown, names.size - 1); title(names.last()); inSight()
        press(Key.DirectionDown); title("Add"); shot("add-chosen")
        // It is the last one, and the way back leads into the list.
        press(Key.DirectionDown); title("Add")
        press(Key.Enter); assertEquals(1, asked)
        press(Key.DirectionUp); title(names.last())
        press(Key.Enter); assertEquals(names.last(), driver); assertEquals(null, picks.open)
        press(Key.DirectionDown); press(Key.Enter); inSight(); shot("add-short")
        press(Key.DirectionDown, 2); title("Add"); press(Key.ButtonB); title("DirectX 12")
        press(Key.Enter); rule.onNodeWithText("Add").performTouchInput { click() }; rule.waitForIdle()
        assertEquals(11, asked)
    }

    @Test fun `by touch`() {
        hud()
        rule.onNodeWithText("Shows").performTouchInput { click() }; rule.waitForIdle()
        shot("touch-open")
        assertEquals("Shows", picks.open)
        rule.onNodeWithTag("list").performTouchInput { swipeUp() }; rule.waitForIdle()
        shot("touch-swiped")
        rule.onNodeWithTag("list").performTouchInput { swipeDown(); swipeDown() }; rule.waitForIdle()
        shot("touch-back")
        rule.onNodeWithText("Shows").performTouchInput { click() }; rule.waitForIdle()
        assertEquals(null, picks.open)
        assertEquals(0, place.scroll.value)
    }

    /** A list whose lines open a sheet in its place, as the shared layouts do. By touch: in this test's pop-ups nothing can be selected. */
    @Composable
    private fun Swapping(search: String, onClose: () -> Unit) {
        var look by remember { mutableStateOf<Int?>(null) }
        val seen = look
        if (seen != null) Sheet("Seen $seen", { look = null }) { Line("Add") { look = null } }
        else Sheet("List", onClose, scroll = false, part = search) { SheetList { items(60) { i -> Line("Line $i") { look = i } } } }
    }

    @Test fun `a list keeps its place while another sheet is shown`() {
        var open by mutableStateOf(true)
        var search by mutableStateOf("")
        rule.setContent { AppTheme { if (open) Swapping(search) { open = false } } }
        fun settle() { rule.waitForIdle(); rule.mainClock.advanceTimeBy(500); rule.waitForIdle() }
        fun at(n: Int) = rule.onNodeWithText("Line $n").getUnclippedBoundsInRoot().top.value
        settle()
        val first = at(0)
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(41); settle()
        val before = at(41)
        rule.onNodeWithText("Line 41").performTouchInput { click() }; settle()
        rule.onNodeWithText("Seen 41").assertExists()
        rule.onNodeWithText("Add").performTouchInput { click() }; settle()
        assertEquals("the list stands where it stood", before, at(41), 2f)
        // Another search is another list, and opened anew it begins at the top.
        rule.runOnIdle { search = "x" }; settle()
        assertEquals(first, at(0), 2f)
        rule.runOnIdle { search = "" }; settle()
        assertEquals(before, at(41), 2f)
        rule.runOnIdle { open = false }; settle()
        rule.runOnIdle { open = true }; settle()
        assertEquals(first, at(0), 2f)
    }

    @Test fun `programs can be ended and started`() {
        var ended = 0; var asked = ""; var started = emptyList<String>()
        var tasks by mutableStateOf(listOf(Task(100, "explorer.exe", 76, 0f, true), Task(200, "TheMessenger.exe", 580, 0.123f, false), Task(300, "Launcher.exe", 1536, 0.004f, false)))
        open { TaskList(tasks, { t -> ended = t.pid; tasks = tasks - t }, { asked = it }, { started = it }) }
        title("New task")
        rule.onNodeWithText("12 % · 580 MB").assertExists()
        rule.onNodeWithText("0.4 % · 1.5 GB").assertExists()
        rule.onNodeWithText("explorer.exe").assertDoesNotExist()
        press(Key.DirectionDown, 2); press(Key.DirectionCenter); press(Key.DirectionDown)
        title("End task"); tidy("open"); shot("tasks")
        press(Key.DirectionCenter)
        assertEquals(300, ended)
        rule.onNodeWithText("Launcher.exe").assertDoesNotExist()
        // Windows' own programs as well.
        rule.onNodeWithText("In the background").performClick(); rule.waitForIdle()
        rule.onNodeWithText("explorer.exe").performClick(); rule.waitForIdle()
        shot("tasks-windows")
        rule.onNodeWithText("End task").performClick(); rule.waitForIdle()
        assertEquals(100, ended)
        rule.onNodeWithText("New task").performClick(); rule.waitForIdle()
        shot("tasks-new")
        rule.onNodeWithText("Choose a file").performClick(); rule.waitForIdle()
        assertEquals("file", asked)
        rule.onNodeWithText("New task").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Command Prompt").performScrollTo().performClick(); rule.waitForIdle()
        assertEquals(listOf("C:\\windows\\system32\\cmd.exe"), started)
    }

    @Test fun `the phone's load and what the game runs with`() {
        var page by mutableIntStateOf(1)
        val cores = listOf(41 to 2550, 38 to 2550, 22 to 2550, 19 to 2550, 12 to 1960, 9 to 1960, 87 to 4090, 100 to 4320).map { (p, m) -> Load.Core(p / 100f, m) }
        val load = Load(0.36f, 61, cores, "Adreno 830", 0.97f, 1100, 58, 3891, 9830, 15155)
        val bare = Load(null, null, List(8) { Load.Core(null, 0) }, "Mali-G720 MC7", null, null, null, 900, 7000, 11264)
        open {
            TaskTabs(listOf("Programs", "Performance", "Details"), page) { page = it }
            when (page) {
                0 -> LoadCards(bare)
                1 -> LoadCards(load)
                else -> FactLines(listOf("Draws with" to "D3D11", "Resolution" to "1280 × 720 → 1920 × 1080 · 120 Hz", "Program" to "GoW.exe · x86-64", "Proton" to "DroidDeck-Proton 11-19.1 · ARM64EC", "Graphics driver" to "Banners-Turnip AIO 20261216-r2", "Windows components" to "Visual C++ 2022, .NET 9, DirectX 9, XAudio, XNA 4.0, PhysX"))
            }
        }
        rule.onNodeWithText("8 cores · 61 °C").assertExists()
        rule.onNodeWithText("4.32 GHz").assertExists()
        shot("load"); press(Key.DirectionDown, 3); shot("load-below")
        rule.runOnIdle { page = 0 }; rule.waitForIdle(); shot("load-bare")
        rule.runOnIdle { page = 2 }; rule.waitForIdle(); shot("facts")
        rule.onNodeWithText("GoW.exe · x86-64").assertExists()
        // Scrolled by a finger it stays there.
        rule.onNodeWithTag("list").performTouchInput { swipeUp() }; rule.waitForIdle()
        val at = place.scroll.value
        assertTrue("$at", at > 0)
        rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
        assertTrue("$at, then ${place.scroll.value}", place.scroll.value > 0)
    }

    /** A tester's (Mali-G720): the processor's card is taller than what lies below it, and the page sprang back up to it. */
    @Test fun `a page moved to its end with a finger stays there`() {
        open(touch = true) { TaskTabs(listOf("Programs", "Performance", "Details"), 1) {}; LoadCards(Load(null, null, List(8) { Load.Core(null, 0) }, "Mali-G720 MC7", null, null, null, 900, 7000, 11264)) }
        rule.onNodeWithTag("list").performTouchInput { swipeUp() }; rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1500); rule.waitForIdle(); shot("load-end")
        assertTrue("${place.scroll.maxValue}", place.scroll.maxValue > 0); assertEquals("lines at ${place.tops}, room ${place.room}", place.scroll.maxValue, place.scroll.value)
        rule.onNodeWithText("Memory").assertIsDisplayed()
    }

    @Test fun `cards come in over the game and leave by themselves`() {
        val notes = mutableStateListOf(
            Note("Knee-Deep in the Dead", "Complete the first episode", "", earned = true), Note("adam", "Coop in five minutes?", null),
            Note("A very long name of an achievement that does not fit", "And a description that goes on for so long that it needs more than two lines on a card as narrow as this one is", "", earned = true), Note("The fourth", "waits", null),
        )
        rule.mainClock.autoAdvance = false
        rule.setContent { AppTheme { Box(Modifier.fillMaxSize().background(Color(0xFF3A4A30))) { Notes(notes) } } }
        rule.mainClock.advanceTimeBy(900)
        rule.onAllNodesWithText("Achievement unlocked").assertCountEquals(2)
        rule.onNodeWithText("The fourth").assertDoesNotExist()
        shot("notes")
        rule.mainClock.advanceTimeBy(5200)
        rule.onNodeWithText("The fourth").assertExists()
        rule.mainClock.advanceTimeBy(6000)
        assertEquals(0, notes.size)
    }
}
