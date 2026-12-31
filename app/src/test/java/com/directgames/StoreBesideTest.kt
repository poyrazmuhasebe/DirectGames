package com.directgames

import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.directgames.core.Paths
import com.directgames.core.Settings
import com.directgames.stores.StoreId
import com.directgames.ui.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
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

/** Steam and GOG on the other screen, beside their game. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w640dp-h480dp-land-320dpi", application = android.app.Application::class)
class StoreBesideTest {
    private val rule = createAndroidComposeRule<ComponentActivity>()
    private val known = object : ExternalResource() {
        override fun before() {
            val app = ApplicationProvider.getApplicationContext<android.app.Application>()
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
            app.applicationInfo.nativeLibraryDir = "/tmp"; Paths.init(app)
        }
    }
    @get:Rule val rules: RuleChain = RuleChain.outerRule(known).around(rule)

    private val asked = ArrayList<String>()
    private val was = askStore
    private var page by mutableIntStateOf(SecondPage.STORE)
    @After fun end() { askStore = was }

    private fun answers() {
        askStore = { s, what, args ->
            synchronized(asked) { asked += "$s $what ${args.optString("id")}" }
            fun o(vararg p: Pair<String, Any?>) = JSONObject().apply { for ((k, v) in p) put(k, v ?: JSONObject.NULL) }
            when (what) {
                "friends" -> JSONArray(listOf(o("id" to "1", "name" to "Mia", "state" to "game", "game" to "Left 4 Dead 2"), o("id" to "2", "name" to "Jonas", "state" to "online"), o("id" to "3", "name" to "Leo", "state" to "offline")))
                "achievements" -> JSONArray((1..101).map { o("name" to "Number $it", "text" to "Do it", "time" to if (it <= 34) 1000L + it else 0L, "percent" to 12.5) })
                "guides" -> JSONArray(listOf(o("id" to "77", "title" to "All gnome places", "author" to "Somebody", "rating" to 5), o("id" to "78", "title" to "Map with shortcuts", "author" to "Else", "rating" to 4)))
                "guide" -> o("html" to "<h1>Chapter 1</h1><p>Text</p>")
                else -> o()
            }
        }
    }

    private fun open(place: SteamPlace, app: String?) {
        rule.setContent { AppTheme { Column(Modifier.fillMaxSize().background(Night).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f)) { if (page == SecondPage.STORE) StoreBeside(StorePage(place, app, "Left 4 Dead 2"), Modifier.fillMaxSize()) }
            PanelBar(page, { page = it }, {}, store = place.store) {}
        } } }
        rule.waitForIdle()
    }
    private fun comes(text: String) = rule.waitUntil(8_000) { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    private fun shot(name: String) = rule.runOnIdle {
        val v = rule.activity.window.decorView; val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(Canvas(b))
        File("build/shots").apply { mkdirs() }.resolve("$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    @Test fun `a guide is there again where it was left`() {
        answers(); val place = SteamPlace(store = StoreId.STEAM); open(place, "550")
        comes("34 of 101"); comes("2  ·  Online"); shot("beside-steam-new")
        rule.onNodeWithText("Go on where you stopped").assertDoesNotExist()
        rule.onNodeWithText("Guides").performClick(); comes("All gnome places"); shot("beside-steam-guides")
        rule.onNodeWithText("All gnome places").performClick(); rule.waitForIdle()
        rule.waitUntil(8_000) { place.guide?.html != null }
        rule.runOnIdle { place.guide!!.part = 0.62f }; rule.waitForIdle(); shot("beside-steam-guide")
        // Larger letters, for all guides.
        rule.onNodeWithContentDescription("A+").performClick(); assertEquals(115, Settings.guideZoom)
        rule.onNodeWithContentDescription("A−").performClick(); assertEquals(100, Settings.guideZoom)
        // To the numbers and back: still the same guide, and it is not loaded again.
        rule.onNodeWithContentDescription("Performance").performClick(); rule.waitForIdle()
        assertEquals(SecondPage.NUMBERS, page)
        assertEquals(Triple("77", "All gnome places", 0.62f), Settings.guide("550"))
        rule.onNodeWithContentDescription("Steam").performClick(); rule.waitForIdle()
        rule.onNodeWithText("All gnome places").assertIsDisplayed(); assertEquals(0.62f, place.guide!!.part)
        assertEquals(1, synchronized(asked) { asked.count { it == "STEAM guide 77" } })
        // Out of it, and in again from the list or from the first line.
        rule.onNodeWithContentDescription("Back").performClick(); comes("Map with shortcuts")
        rule.onNodeWithText("All gnome places").performClick(); rule.waitForIdle(); assertEquals(0.62f, place.guide!!.part)
        rule.onNodeWithContentDescription("Back").performClick(); comes("Guides"); rule.onNodeWithText("Guides", substring = true).performClick()
        comes("Go on where you stopped"); shot("beside-steam")
        rule.onNodeWithText("Go on where you stopped").performClick(); rule.waitForIdle(); assertEquals("77", place.guide!!.id)
    }

    @Test fun `GOG has friends and achievements, but no guides`() {
        answers(); open(SteamPlace(store = StoreId.GOG), "123")
        comes("34 of 101"); shot("beside-gog")
        rule.onNodeWithText("Guides").assertDoesNotExist(); rule.onNodeWithText("Go on where you stopped").assertDoesNotExist()
        rule.onNodeWithContentDescription("GOG").assertExists()
        rule.onNodeWithText("Friends").performClick(); comes("Mia")
    }

    @Test fun `only the guides of thirty games are remembered`() {
        for (i in 1..35) Settings.guide("g$i", "$i", "T$i", 0.5f)
        assertEquals(null, Settings.guide("g5")); assertEquals("6", Settings.guide("g6")!!.first); assertEquals("35", Settings.guide("g35")!!.first)
    }
}
