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
        }
    }
    @get:Rule val rules: RuleChain = RuleChain.outerRule(known).around(rule)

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
                    Box(Modifier.weight(1f)) {
                        NumbersView(58f, 51, List(80) { if (it == 60) 31f else 56f + it % 5 }, Numbers(0.46f, 61, 0.93f, 58, 6041, 7680, 71, 9.3f, false)) {
                            Quick("Frame limit", "60", true, { done += "more" }) { done += "limit" }
                            Quick("Frame generation", "LSFG ×2", true, {}) {}
                            Quick("Upscaling", "Off", false, {}) {}
                            Quick("Volume", "70 %", false, {}) {}
                        }
                    }
                    PanelBar(page, { page = it }, { done += "swap" }, twin) { done += "off" }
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
        assertTrue("the last row ends above the bar", rule.onNodeWithText("70 %", useUnmergedTree = true).getUnclippedBoundsInRoot().bottom <= bar.top)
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
}
