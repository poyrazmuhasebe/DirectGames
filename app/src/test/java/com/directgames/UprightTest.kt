package com.directgames

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View.MeasureSpec
import com.directgames.core.Paths
import com.directgames.core.Settings
import com.directgames.play.Act
import com.directgames.play.Fingers
import com.directgames.play.Kind
import com.directgames.play.Layout
import com.directgames.play.OnScreen
import com.directgames.play.PadState
import com.directgames.play.Touch
import com.directgames.retro.Consoles
import com.directgames.retro.RetroGames
import com.directgames.retro.RetroPad
import com.directgames.retro.Upright
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/** Old consoles with the phone held upright: the picture at the top, the console's own buttons below it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-port-xhdpi", application = android.app.Application::class)
class UprightTest {
    private lateinit var a: Activity
    @Before fun start() { a = Robolectric.buildActivity(Activity::class.java).setup().get(); a.applicationInfo.nativeLibraryDir = "/tmp"; Paths.init(a); RetroGames.open(a) }

    @Test fun `no button lies on another, on the picture or beside the display`() {
        for (c in Consoles.all) for (core in c.cores) for ((w, h) in listOf(411f to 891f, 360f to 640f, 540f to 960f, 480f to 853f, 673f to 841f)) for (size in listOf(0.7f, 1f, 1.2f)) {
            val kit = Upright.of(c.id, core); val top = h - kit.room(w, size); val what = "${c.id} $core $w x $h, $size"
            val all = kit.controls(c.id, w, h, size, max(top, h / 3))
            for (b in all) {
                assertTrue("$what: ${b.id} beside the display", b.x - b.r - b.wide >= 0 && b.x + b.r + b.wide <= w && b.y + b.r <= h)
                assertTrue("$what: ${b.id} on the picture", b.y - b.r >= max(top, h / 3) - 0.5f)
            }
            for (i in all.indices) for (j in 0 until i) {
                val p = all[i]; val q = all[j]
                val apart = hypot(max(abs(p.x - q.x) - p.wide - q.wide, 0f), p.y - q.y)
                assertTrue("$what: ${p.id} on ${q.id}", apart >= p.r + q.r - 0.5f)
            }
            assertEquals(what, all.size, all.map { it.id }.toSet().size)
        }
        assertTrue("half a phone is left for the picture", Upright.of("gb").room(411f, 1f) < 891f / 2)
    }

    @Test fun `each button presses what its name says`() {
        for (c in Consoles.all) {
            var s = PadState()
            val all = Upright.of(c.id).controls(c.id, 411f, 891f, 1f, 400f); val f = Fingers(all, { s = it })
            for (b in all.filter { it.kind == Kind.BUTTON }) {
                assertTrue(f.down(1, b.x, b.y))
                val got = RetroPad.mask(RetroPad.map(c.id), s.buttons, s.cross, s.axes[4] > 0, s.axes[5] > 0)
                assertEquals("${c.id}: ${b.label}", 1 shl b.id.toInt(), got)
                f.up(1)
            }
        }
        // The user has put the A of a Game Boy on X: the button on the screen still is A.
        RetroGames.keys("gb", 1, RetroPad.NONE); RetroGames.keys("gb", 2, Consoles.A)
        assertEquals(listOf(Act.PAD + 2), Upright.of("gb").controls("gb", 411f, 891f, 1f, 400f).first { it.label == "A" }.acts)
        RetroGames.keys("gb", 1, null); RetroGames.keys("gb", 2, null)
    }

    @Test fun `pictures of it, and a finger on the picture`() {
        Settings.touchOpacity = 100
        val d = a.resources.displayMetrics.density; val w = (411 * d).toInt(); val h = (891 * d).toInt()
        for ((id, shape) in listOf("gb" to 10f / 9, "gba" to 1.5f, "snes" to 4f / 3, "genesis" to 4f / 3, "ps2" to 4f / 3, "n64" to 4f / 3, "gamecube" to 4f / 3, "saturn" to 4f / 3, "nds" to 2f / 3, "psp" to 16f / 9, "virtualboy" to 12f / 7, "3do" to 4f / 3)) {
            val room = Upright.of(id).room(411f, 1f); val high = minOf(411f / shape, 891f - room)
            val v = OnScreen(a, {}, Touch({ _, _, _, _ -> }, { _, _ -> }), { false }) {}
            fun lay() { v.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)); v.layout(0, 0, w, h) }
            a.setContentView(v); lay(); shadowOf(android.os.Looper.getMainLooper()).idle()
            v.layout = Upright.layout(id, "") { high }; lay()
            assertTrue(v.layout.pad)
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            Canvas(b).apply { drawColor(Color.BLACK); val wide = high * shape * d; drawRect((w - wide) / 2, 0f, (w + wide) / 2, high * d, Paint().apply { color = 0xFF4A6072.toInt() }); v.draw(this) }
            File("build/shots").apply { mkdirs() }.resolve("upright-$id.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
            // What is no button goes to the console's own screen.
            val at = ArrayList<Triple<Float, Float, Boolean>>(); v.direct = { x, y, down -> at += Triple(x, y, down) }
            for (e in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP)) v.onTouchEvent(MotionEvent.obtain(0, 10, e, w / 2f, 40f, 0))
            assertEquals(listOf(true, true, false), at.map { it.third }); assertEquals(w / 2f, at[0].first)
        }
    }

    /** Nothing beside the display or on each other, and nothing on the picture. */
    private fun apart(what: String, all: List<com.directgames.play.Control>, w: Float, h: Float, top: Float) {
        for (b in all) assertTrue("$what: ${b.id} at ${b.x} ${b.y}", b.x - b.r - b.wide >= -0.5f && b.x + b.r + b.wide <= w + 0.5f && b.y + b.r <= h + 0.5f && b.y - b.r >= top - 0.5f)
        for (i in all.indices) for (j in 0 until i) {
            val p = all[i]; val q = all[j]
            // Bars are boxes, so that is what is looked at.
            assertTrue("$what: ${p.id} on ${q.id}", max(abs(p.x - q.x) - p.wide - q.wide - p.r - q.r, abs(p.y - q.y) - p.r - q.r) >= -0.5f || hypot(max(abs(p.x - q.x) - p.wide - q.wide, 0f), p.y - q.y) >= p.r + q.r - 0.5f)
        }
        assertEquals(what, all.size, all.map { it.id }.toSet().size)
    }

    @Test fun `a PC game upright has a whole controller, or a touchpad and keys`() {
        for ((w, h) in listOf(411f to 891f, 360f to 640f, 540f to 960f, 480f to 853f, 673f to 841f)) for (size in listOf(0.7f, 1f, 1.2f)) {
            val top = max(h - Upright.pc.room(w, size), h / 3); apart("pad $w x $h, $size", Upright.pc.controls("", w, h, size, top), w, h, top)
            val low = max(h - com.directgames.play.keysUpRoom(w, size), h / 3); apart("keys $w x $h, $size", com.directgames.play.keysUp(w, h, size, low), w, h, low)
        }
        var s = PadState()
        val f = Fingers(Upright.pc.controls("", 411f, 891f, 1f, 400f), { s = it })
        fun press(id: String): PadState { val b = f.controls.first { it.id == id }; assertTrue(f.down(1, b.x, b.y)); return s }
        for ((id, bit) in listOf("0" to 0, "1" to 1, "2" to 2, "3" to 3, "4" to 4, "5" to 5, "6" to 6, "7" to 7, "8" to 8, "9" to 9)) { assertEquals(id, 1 shl bit, press(id).buttons); f.up(1) }
        assertEquals(1f, press("16").axes[4]); f.up(1); assertEquals(1f, press("17").axes[5]); f.up(1)
        // The touchpad is no button: a finger there is a mouse's.
        val k = Fingers(com.directgames.play.keysUp(411f, 891f, 1f, 400f), { s = it }); val pad = k.controls.first { it.area }
        assertFalse(k.down(1, pad.x, pad.y))
        val left = k.controls.first { it.id == "left" }; assertTrue(k.down(1, left.x, left.y)); assertEquals(setOf(Act.LEFT), s.keys); k.up(1)
        // A picture of 4:3 leaves both all the room they want.
        assertTrue(411f * 3 / 4 + Upright.pc.room(411f, 1f) < 891f && 411f * 3 / 4 + com.directgames.play.keysUpRoom(411f, 1f) < 891f)
        val screen = OnScreen(a, {}, Touch({ _, _, _, _ -> }, { _, _ -> }), { false }) {}
        val d = a.resources.displayMetrics.density; val w = (411 * d).toInt(); val h = (891 * d).toInt(); Settings.touchOpacity = 100
        fun lay() { screen.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)); screen.layout(0, 0, w, h) }
        a.setContentView(screen); lay(); shadowOf(android.os.Looper.getMainLooper()).idle()
        for ((name, l) in listOf("pc" to Upright.pc { 308f }, "pc-keys" to Upright.pcKeys { 308f })) {
            screen.layout = l; lay()
            assertEquals(name == "pc", l.pad)
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            Canvas(b).apply { drawColor(Color.BLACK); drawRect(0f, 0f, w.toFloat(), 308 * d, Paint().apply { color = 0xFF4A6072.toInt() }); screen.draw(this) }
            File("build/shots").apply { mkdirs() }.resolve("upright-$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
        }
    }

    @Test fun `beside the picture a finger is no mouse, on it it counts from its corner`() {
        val sent = ArrayList<List<Float>>(); val d = a.resources.displayMetrics.density
        val screen = OnScreen(a, {}, Touch({ f, x, y, _ -> sent += listOf(f.toFloat(), x, y) }, { _, _ -> }), { false }) {}
        screen.measure(MeasureSpec.makeMeasureSpec(822, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(1782, MeasureSpec.EXACTLY)); screen.layout(0, 0, 822, 1782)
        val picture = android.view.View(a).apply { layout(0, 60, 822, 676) }
        screen.layout = Upright.pc { 676 / d }; screen.picture = picture
        fun finger(x: Float, y: Float) { for (e in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) screen.onTouchEvent(MotionEvent.obtain(0, 10, e, x, y, 0)) }
        finger(400f, 20f); assertTrue("above the picture", sent.isEmpty())
        finger(400f, 160f); assertEquals(listOf(400f, 100f), sent.first().drop(1))
    }

    @Test fun `the HUD finds room below the picture only where no button moves up into it`() {
        for ((w, h) in listOf(411f to 891f, 360f to 640f, 540f to 960f)) for (high in listOf(w * 9 / 16, w * 3 / 4)) {
            val left = h - high - Upright.pc.room(w, 1f); if (left < 0) continue
            val first = Upright.pc.controls("", w, h, 1f, high).minOf { it.y - it.r }
            assertTrue("$w x $h, $high: ${Upright.gap(left, true)} free, the first button at $first", high + Upright.gap(left, true) <= first + 12)
        }
        assertEquals(200f, Upright.gap(200f, false))
    }

    @Test fun `a picture can be pressed into 4 to 3 and 16 to 9, and that is kept with the game`() {
        val g = com.directgames.core.GameEntry; assertEquals(listOf(null, null, null, 4f / 3, 16f / 9), g.SHAPES.indices.map { g.ratio(it) })
        assertEquals("4:3" to "16:9", g.SHAPES[3] to g.SHAPES[4])
        val lib = com.directgames.core.Library
        val kept = com.directgames.core.GameEntry("shape-test", "S", "/s.exe", shape = 4, turn = "up", layoutUp = "keys"); lib.put(kept)
        try { lib.load().single { it.id == "shape-test" }.let { assertEquals(listOf(4, "up", "keys"), listOf(it.shape, it.turn, it.layoutUp)) } } finally { lib.remove(kept, false) }
    }

    @Test fun `the recommended size follows the screen and how it is held`() {
        val game = com.directgames.core.GameEntry("x", "X", "/x.exe"); val run = com.directgames.core.Runner; val phone = com.directgames.core.Phone
        // AYANEO Pocket Vert, Retroid Pocket Classic, Anbernic RG 406V; a usual phone, a tablet of 3:2.
        assertEquals(listOf(true, true, true, false, false), listOf(1600 to 1440, 1240 to 1080, 960 to 720, 1080 to 1920, 2160 to 1440).map { (w, h) -> phone.square(w, h) })
        assertEquals("1280x720", run.size(game)); assertEquals("1024x768", run.size(game.copy(turn = "up"))); assertEquals("1280x720", run.size(game.copy(turn = "auto")))
        try { phone.square = true; assertEquals("1024x768", run.size(game)); assertEquals("1920x1080", run.size(game.copy(size = "1920x1080"))) } finally { phone.square = false }
        Settings.gameTurn = "up"; assertEquals("1024x768", run.size(game)); assertEquals("1280x720", run.size(game.copy(turn = "across"))); assertEquals("a Mac game is never held upright", "1280x720", run.size(game.copy(mac = true)))
        Settings.gameTurn = "across"
    }

    @Test fun `a layout of the user's own keeps the console's names`() {
        val mine = Layout.copy(Upright.layout("ps2", "") { 400f }, 411f, 891f)
        try {
            val again = Layout.of(mine.id); assertTrue(again.own)
            assertTrue(again.items.map { it.label }.containsAll(listOf("✕", "○", "□", "△")))
            val now = again.controls(411f, 891f, 1f).filter { it.kind != Kind.MENU }; val was = Upright.of("ps2").controls("ps2", 411f, 891f, 1f, 400f).filter { it.kind != Kind.MENU }
            for (c in was) assertTrue(c.id, now.any { it.acts == c.acts && abs(it.x - c.x) < 1 && abs(it.y - c.y) < 1 && abs(it.r - c.r) < 1 })
        } finally { Layout.remove(mine) }
    }
}
