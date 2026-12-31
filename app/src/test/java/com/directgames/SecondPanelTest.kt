package com.directgames

import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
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

/** What the other screen shows, in the sizes there are: AYN Thor, Retroid Pocket Duo, and the screen one can plug in. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class)
class SecondPanelTest {
    private val rule = createAndroidComposeRule<ComponentActivity>()
    private val known = object : ExternalResource() {
        override fun before() {
            val app = ApplicationProvider.getApplicationContext<android.app.Application>()
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
            com.directgames.core.Paths.init(app.apply { applicationInfo.nativeLibraryDir = "/tmp" })
        }
    }
    @get:Rule val rules: RuleChain = RuleChain.outerRule(known).around(rule)

    /** The pages read the app's settings; no other test need have run before. */
    @org.junit.Before fun folders() = com.directgames.core.Paths.init(org.robolectric.RuntimeEnvironment.getApplication().apply { applicationInfo.nativeLibraryDir = "/tmp" })

    private var page by mutableIntStateOf(SecondPage.NUMBERS)
    private val done = ArrayList<String>()
    private val floor = Floor()
    private var twin by mutableStateOf(false)
    private var sheet by mutableStateOf(false)
    /** Android's window here never has the keys: the panel decides itself whether it is touched. */
    private var mode by mutableStateOf(InputMode.Touch)

    private fun open() {
        val input = object : InputModeManager { override val inputMode get() = mode; override fun requestInputMode(inputMode: InputMode): Boolean { mode = inputMode; return true } }
        rule.setContent {
            AppTheme { CompositionLocalProvider(LocalInputModeManager provides input, LocalFloor provides floor) {
                Column(Modifier.fillMaxSize().background(Night).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PanelBar(page, { page = it }, { done += "swap" }, pages = listOfNotNull(SecondPage.GAME.takeIf { twin }, SecondPage.NUMBERS, SecondPage.MENU)) { done += "off" }
                    Box(Modifier.weight(1f)) {
                        NumbersView(58f, 51, List(80) { if (it == 60) 31f else 56f + it % 5 }, Numbers(0.46f, 61, 0.93f, 58, 6041, 7680, 71, 9.3f, false)) {
                            Quick("Frame limit", "60", true, { done += "more" }) { done += "limit" }
                            Quick("Frame generation", "LSFG ×2", true, {}) {}
                            Quick("Upscaling", "Off", false, {}) {}
                            Quick("Volume", "70 %", false, {}) {}
                        }
                    }
                }
                if (sheet) Sheet("Processor cores", { sheet = false }) { Line("One") { done += "one" } }
                Sheets(floor)
            } }
        }
        rule.waitForIdle()
    }

    private fun shot(name: String) = rule.runOnIdle {
        val v = rule.activity.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        File("build/shots").apply { mkdirs() }.resolve("$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    /** Everything is there, and nothing hangs over the edge. */
    private fun whole(name: String) {
        open(); shot("second-$name")
        val all = rule.onRoot().getUnclippedBoundsInRoot()
        for (t in listOf("58", "Processor", "93 %", "Battery", "Frame limit", "LSFG ×2", "70 %")) {
            val at = rule.onNodeWithText(t, useUnmergedTree = true).assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue("$name: $t at $at in $all", at.left >= all.left && at.right <= all.right && at.bottom <= all.bottom)
        }
        val bar = rule.onNodeWithContentDescription("Swap screens").getUnclippedBoundsInRoot()
        assertTrue("the bar can be hit", bar.bottom - bar.top >= 44.dp)
        assertTrue("the first row begins below the bar", rule.onNodeWithText("58", useUnmergedTree = true).getUnclippedBoundsInRoot().top >= bar.bottom)
    }

    @Config(qualifiers = "w472dp-h411dp-land-420dpi") @Test fun `on a Thor`() = whole("thor")
    @Config(qualifiers = "w640dp-h480dp-land-320dpi") @Test fun `on a Duo`() = whole("duo")
    @Config(qualifiers = "w960dp-h540dp-land-xhdpi") @Test fun `on one that is plugged in`() = whole("plugged")
    @Config(qualifiers = "w540dp-h960dp-port-xhdpi") @Test fun `on one that stands upright`() = whole("upright")

    @Config(qualifiers = "w472dp-h411dp-land-420dpi") @Test fun `touches do what they say, and a sheet lies in the same window`() {
        open()
        rule.onNodeWithText("Frame limit").performClick()
        rule.onNodeWithText("Frame limit").performTouchInput { longClick() }
        rule.onNodeWithContentDescription("Swap screens").performClick()
        rule.onNodeWithContentDescription("Off").performClick()
        assertEquals(listOf("limit", "more", "swap", "off"), done)
        rule.onNodeWithContentDescription("Settings").performClick()
        assertEquals(SecondPage.MENU, page)

        // A console with two screens has a button of its own for its second one.
        twin = true; rule.waitForIdle(); shot("second-twin")
        rule.onNodeWithContentDescription("Nintendo DS").performClick()
        assertEquals(SecondPage.GAME, page)
        twin = false

        sheet = true; rule.waitForIdle(); shot("second-sheet")
        assertEquals(null, org.robolectric.shadows.ShadowDialog.getLatestDialog())
        rule.onNodeWithText("One").performClick()
        assertEquals("one", done.last())
        rule.runOnIdle { floor.pieces.last().close() }; rule.waitForIdle()
        assertTrue(!sheet && floor.pieces.isEmpty())
    }

    private var deck by mutableStateOf(com.directgames.play.Deck.START)
    private val held = ArrayList<Set<Int>>()
    private fun page(content: @Composable () -> Unit) {
        val input = object : InputModeManager { override val inputMode get() = InputMode.Touch; override fun requestInputMode(inputMode: InputMode) = true }
        rule.setContent { AppTheme { CompositionLocalProvider(LocalInputModeManager provides input, LocalFloor provides floor) {
            Column(Modifier.fillMaxSize().background(Night).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PanelBar(SecondPage.KEYS, {}, {}, com.directgames.stores.StoreId.STEAM, listOf(SecondPage.NUMBERS, SecondPage.MENU, SecondPage.KEYS, SecondPage.BOARD, SecondPage.PAD, SecondPage.STORE)) {}
                Box(Modifier.weight(1f)) { content() }
            }
            Sheets(floor)
        } } }
        rule.waitForIdle()
    }

    @Config(qualifiers = "w472dp-h411dp-land-420dpi") @Test fun `big buttons are held, changed, moved and kept`() {
        val play = com.directgames.play.Deck; val act = com.directgames.play.Act
        page { DeckPage(deck, { held += it }) { deck = it } }; shot("second-keys")
        rule.onNodeWithText("M").performTouchInput { down(center) }; rule.waitForIdle()
        assertEquals(setOf(0x32), held.last())
        rule.onNodeWithText("M").performTouchInput { up() }; rule.waitForIdle()
        assertEquals(emptySet<Int>(), held.last())
        rule.onNodeWithContentDescription("Edit").performClick()
        rule.onNodeWithText("＋").performClick(); shot("second-keys-edit")
        assertEquals(play.START.size + 1, deck.size)
        rule.onNodeWithText("‹").performClick()
        assertEquals(play.START.last(), deck.last())
        rule.onNodeWithText("Delete").performClick()
        assertEquals(play.START, deck)
        // Kept as text with the game, names as in layout files; what is broken is as if there was nothing.
        val own = listOf(com.directgames.play.Big(listOf(0x2a, 0x32), "Map; big", 34), com.directgames.play.Big(listOf(act.LEFT)), com.directgames.play.Big(listOf(act.PAD + 3), "Y"))
        assertEquals(own, play.of(play.text(own))); assertEquals(play.START, play.of("[{")); assertEquals(play.START, play.of(null)); assertEquals(emptyList<Any>(), play.of("[]"))
        assertEquals("Shift + M", own[0].keys); assertEquals("Left button", own[1].name)
        assertEquals(listOf(3, 5, 1, 2), listOf(across(9, 470f, 330f), across(9, 900f, 330f), across(1, 470f, 330f), across(4, 470f, 330f)))
    }

    @Config(qualifiers = "w472dp-h411dp-land-420dpi") @Test fun `the keyboard types, and shift stays for one key`() {
        val sent = ArrayList<Int>()
        page { BoardPage(com.directgames.play.Touch({ f, _, _, _ -> sent += f }, { _, _ -> }, { 1f }), { held += it }) }; shot("second-board")
        fun tap(t: String) { rule.onNodeWithText(t).performTouchInput { down(center); up() }; rule.waitForIdle() }
        tap("Q"); assertTrue(setOf(0x10) in held); assertEquals(emptySet<Int>(), held.last())
        held.clear(); tap("⇧"); assertEquals(setOf(0x2a), held.last()); tap("A"); assertTrue(setOf(0x2a, 0x1e) in held); assertEquals(emptySet<Int>(), held.last())
        rule.onNodeWithText("123").performClick(); rule.waitForIdle(); shot("second-board-123"); held.clear(); tap("7"); assertTrue(setOf(0x08) in held)
        rule.onNodeWithContentDescription("Touchpad").performTouchInput { swipe(center, center + androidx.compose.ui.geometry.Offset(120f, 0f)) }; rule.waitForIdle()
        assertTrue(com.directgames.play.Screen.MOVE in sent)
    }

    @Config(qualifiers = "w640dp-h480dp-land-320dpi") @Test fun `the keyboard has other languages, and can be put away`() {
        val written = ArrayList<String>(); var phone = 0
        page { BoardPage(com.directgames.play.Touch({ _, _, _, _ -> }, { _, _ -> }, { 1f }), { held += it }, { written += it }, { phone++ }) }
        fun tap(t: String) { rule.onNodeWithText(t).performTouchInput { down(center); up() }; rule.waitForIdle() }
        // Nothing chosen yet and a phone that speaks English: the list comes up.
        rule.onNodeWithContentDescription("Language").performClick(); rule.waitForIdle(); shot("second-board-languages")
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Deutsch")); rule.onNodeWithText("Deutsch").performClick(); rule.waitForIdle(); shot("second-board-de")
        tap("Ü"); assertEquals(listOf("ü"), written)
        tap("⇧"); tap("Ö"); assertEquals("Ö", written.last()); assertEquals(emptySet<Int>(), held.last())
        // The letters a Windows game knows stay keys, wherever they lie.
        held.clear(); tap("Z"); assertTrue(setOf(0x2c) in held); assertEquals(2, written.size)
        rule.onNodeWithContentDescription("Language").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Ü").assertDoesNotExist()
        rule.onNodeWithContentDescription("Language").performTouchInput { longClick() }; rule.waitForIdle()
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Русский")); rule.onNodeWithText("Русский").performClick(); rule.waitForIdle(); shot("second-board-ru")
        tap("Й"); assertEquals("й", written.last())
        val small = rule.onNodeWithContentDescription("Touchpad").getUnclippedBoundsInRoot()
        rule.onNodeWithContentDescription("Keyboard").performClick(); rule.waitForIdle(); shot("second-pad-only")
        val large = rule.onNodeWithContentDescription("Touchpad").getUnclippedBoundsInRoot()
        assertTrue(large.bottom - large.top > (small.bottom - small.top) * 1.5f)
        rule.onNodeWithText("Й").assertDoesNotExist(); rule.onNodeWithContentDescription("left").assertIsDisplayed()
        rule.onNodeWithContentDescription("Keyboard").performClick()
        com.directgames.core.Settings.boardLanguage = ""; com.directgames.core.Settings.boardOther = false
    }

    @Test fun `every language's letters are written as they should be`() {
        val b = com.directgames.play.Board
        for ((id, rows) in b.others) {
            assertTrue(id, b.name(id).isNotEmpty() && rows.size == 3 && rows.all { it.length in 5..15 })
            val all = rows.joinToString(""); assertEquals("$id: a letter twice", all.length, all.toSet().size)
            for (c in all) { val t = b.text(c, id, false); if (t != null) assertEquals("$id $c", 1, t.length) }
        }
        assertEquals("ı", b.text('I', "tr", false)); assertEquals("i", b.text('İ', "tr", false)); assertEquals(null, b.text('Q', "tr", false))
        assertEquals("ẞ", b.text('ß', "de", true)); assertEquals("ς", b.text('ς', "el", false)); assertEquals("es", b.of("es-419")); assertEquals(null, b.of("ja"))
    }

    @Test fun `a game has its own choice for the other screen`() {
        val lib = com.directgames.core.Library
        val g = lib.read(org.json.JSONObject("""{"id":"a","name":"A","exe":"/a.exe"}"""))
        assertEquals(null, g.second)
        assertEquals("off", lib.read(lib.toJson(g.copy(second = "off"))).second)
        assertTrue(!lib.toJson(g).has("second"))
    }

    @Config(qualifiers = "w640dp-h480dp-land-320dpi") @Test fun `the controller can be changed`() {
        val lay = com.directgames.play.Layout; val set = com.directgames.core.Settings
        page { PadPage({}) {} }
        rule.onNodeWithContentDescription("Edit").performClick(); rule.waitForIdle(); shot("second-pad-choose")
        rule.onNodeWithText("One large stick").performScrollTo().performClick(); rule.waitForIdle(); shot("second-pad-stick")
        val stick = lay.of(set.padLayout); assertEquals(1, stick.items.size); assertTrue(stick.own)
        // It fits every screen, and is made only once.
        for ((w, h) in listOf(448f to 310f, 616f to 385f)) stick.controls(w, h, 1f).first { it.kind == com.directgames.play.Kind.STICK }.let { assertTrue("$w x $h: ${it.r}", it.y - it.r >= 0 && it.y + it.r <= h && it.r > 80) }
        assertEquals(stick.id, lay.stick().id)

        // Back to the usual one, and an own copy of that to be changed.
        rule.onNodeWithContentDescription("Edit").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Button layout").performClick(); rule.waitForIdle(); rule.onAllNodesWithText("Controller").onLast().performClick(); rule.waitForIdle()
        assertEquals(null, set.padLayout)
        rule.onNodeWithText("Make my own").performClick(); rule.waitForIdle(); shot("second-pad-edit")
        val own = lay.of(set.padLayout); assertTrue(own.own && own.items.size > 12)
        rule.onNodeWithText("Add").performClick(); rule.waitForIdle(); rule.onNodeWithText("Stick").performClick(); rule.waitForIdle()
        assertEquals(own.items.size + 1, lay.of(set.padLayout).items.size)
        rule.onNodeWithText("Delete").performClick(); rule.waitForIdle()
        assertEquals(own.items.size, lay.of(set.padLayout).items.size)
        rule.onNodeWithText("Done").performClick(); rule.waitForIdle()
        rule.onNodeWithContentDescription("Edit").assertIsDisplayed()
        lay.remove(own); lay.remove(stick); set.padLayout = null
    }

    @Config(qualifiers = "w472dp-h411dp-land-420dpi") @Test fun `a controller for who has none`() {
        val got = ArrayList<com.directgames.play.PadState?>(); page { PadPage({ got += it }) {} }; shot("second-pad")
        assertTrue(rule.onRoot().getUnclippedBoundsInRoot().bottom > 0.dp)
        // Nothing lies on anything else, however square the screen is.
        for ((w, h) in listOf(472f to 330f, 640f to 480f, 960f to 540f, 800f to 360f, 480f to 420f)) {
            val all = com.directgames.play.controls(w, h, 1f)
            for (i in all.indices) for (j in 0 until i) { val p = all[i]; val q = all[j]
                assertTrue("$w x $h: ${p.id} on ${q.id}", kotlin.math.hypot(maxOf(kotlin.math.abs(p.x - q.x) - p.wide - q.wide, 0f), p.y - q.y) >= p.r + q.r - 1f) }
        }
    }
}
