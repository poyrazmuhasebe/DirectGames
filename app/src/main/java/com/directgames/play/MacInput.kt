package com.directgames.play

import com.K1rAQu.Machlator.MachlatorJni

/**
 * Touches, mouse and keys for a Mac game. They come as Windows would get them (see [Screen]) and leave as the
 * Mac's own events. [size]: how large the game's picture is on the display; [moved] says where the arrow is.
 */
class MacInput(private val size: () -> Pair<Int, Int>, private val points: Pair<Int, Int>, private val moved: (Float, Float) -> Unit) : Inputs.Taker {
    companion object {
        const val FREE = 1
        const val LOCKED = 2

        /** From a PC keyboard's scan codes (0x100 = "extended") to the numbers of a Mac's keys. */
        private val keys = HashMap<Int, Int>().apply {
            fun row(from: Int, vararg to: Int) = to.forEachIndexed { i, k -> put(from + i, k) }
            row(0x01, 53, 18, 19, 20, 21, 23, 22, 26, 28, 25, 29, 27, 24, 51, 48)
            row(0x10, 12, 13, 14, 15, 17, 16, 32, 34, 31, 35, 33, 30, 36, 59)
            row(0x1e, 0, 1, 2, 3, 5, 4, 38, 40, 37, 41, 39, 50, 56, 42)
            row(0x2c, 6, 7, 8, 9, 11, 45, 46, 43, 47, 44, 60, 67, 58, 49, 57)
            row(0x3b, 122, 120, 99, 118, 96, 97, 98, 100, 101, 109)
            row(0x47, 89, 91, 92, 78, 86, 87, 88, 69, 83, 84, 85, 82, 65)
            put(0x57, 103); put(0x58, 111)
            put(0x148, 126); put(0x150, 125); put(0x14b, 123); put(0x14d, 124)
            put(0x152, 114); put(0x153, 117); put(0x147, 115); put(0x14f, 119); put(0x149, 116); put(0x151, 121)
            put(0x11d, 62); put(0x138, 61); put(0x11c, 76); put(0x135, 75); put(0x15b, 55); put(0x15c, 54)
        }

        fun code(scan: Int): Int? = keys[scan]
    }

    /** Where the arrow is, in parts of the picture. */
    private var x = 0.5f
    private var y = 0.5f

    /** Puts the arrow where the game has its pointer: in the middle at the start, and again when the picture changes its size. */
    fun place() = moved(x, y)

    override fun pointer(flags: Int, x: Float, y: Float, wheel: Int) {
        val (w, h) = size()
        if (w <= 0 || h <= 0) return
        if (flags and Screen.MOVE != 0) {
            if (flags and Screen.ABSOLUTE != 0) {
                this.x = (x / w).coerceIn(0f, 1f); this.y = (y / h).coerceIn(0f, 1f)
                MachlatorJni.nativeMouseMoveTo(this.x, this.y)
            } else if (MachlatorJni.nativeGetCursorMode() == LOCKED) MachlatorJni.nativeMouseMove(x * points.first / w, y * points.second / h)
            else {
                // The game may have put its pointer somewhere itself.
                MachlatorJni.nativeTakeCursorWarp().takeIf { it != -1L }?.let { p ->
                    val (a, b) = Float.fromBits((p ushr 32).toInt()) to Float.fromBits(p.toInt())
                    if (a in 0f..1f && b in 0f..1f) { this.x = a; this.y = b }
                }
                val dx = x / w; val dy = y / h
                this.x = (this.x + dx).coerceIn(0f, 1f); this.y = (this.y + dy).coerceIn(0f, 1f)
                MachlatorJni.nativeMousePointer(this.x, this.y, dx, dy)
            }
            moved(this.x, this.y)
        }
        fun button(n: Int, down: Int, up: Int) {
            if (flags and down != 0) MachlatorJni.nativeMouseButton(n, true)
            if (flags and up != 0) MachlatorJni.nativeMouseButton(n, false)
        }
        button(0, Screen.LEFT_DOWN, Screen.LEFT_UP)
        button(1, Screen.RIGHT_DOWN, Screen.RIGHT_UP)
        button(2, Screen.MIDDLE_DOWN, Screen.MIDDLE_UP)
        button(if (wheel == 2) 4 else 3, Screen.SIDE_DOWN, Screen.SIDE_UP)
        if (flags and Screen.WHEEL != 0) MachlatorJni.nativeMouseScroll(0f, wheel / 120f)
    }

    override fun key(scan: Int, flags: Int) {
        val k = code(scan or if (flags and Screen.KEY_EXTENDED != 0) 0x100 else 0) ?: return
        MachlatorJni.nativeKey(k, flags and Screen.KEY_UP == 0)
    }

    override fun text(unit: Int) = MachlatorJni.nativeText(unit.toChar().toString())
}

/**
 * What fingers say, no quicker than a hand with a mouse: a menu that wants the pointer on an entry before it takes a
 * click may see both in one picture and take the entry before, and a tap was over before a game had looked.
 * Everything keeps its order. Not for a real mouse.
 */
class Unhurried(private val send: (flags: Int, x: Float, y: Float, wheel: Int) -> Unit, private val later: (Long, () -> Unit) -> Unit, private val now: () -> Long = android.os.SystemClock::uptimeMillis) {
    companion object {
        /** From the pointer's jump to the click, and from there to its end. */
        const val LOOK = 60L
        const val HOLD = 40L
        private const val DOWN = Screen.LEFT_DOWN or Screen.RIGHT_DOWN or Screen.MIDDLE_DOWN
        private const val UP = Screen.LEFT_UP or Screen.RIGHT_UP or Screen.MIDDLE_UP
        private const val PLACE = Screen.MOVE or Screen.ABSOLUTE
    }
    private class Said(val flags: Int, val x: Float, val y: Float, val wheel: Int)
    private val waiting = ArrayDeque<Said>()
    private var asleep = false
    private var placed = -LOOK
    private var pressed = -HOLD
    private var held = false
    private var atX = -1f; private var atY = -1f

    fun take(flags: Int, x: Float, y: Float, wheel: Int) { waiting += Said(flags, x, y, wheel); if (!asleep) go() }

    private fun go() {
        while (true) {
            val s = waiting.firstOrNull() ?: return
            val wait = when { s.flags and DOWN != 0 -> placed + LOOK; s.flags and UP != 0 -> pressed + HOLD; else -> 0 } - now()
            if (wait > 0) { asleep = true; later(wait) { asleep = false; go() }; return }
            waiting.removeFirst()
            if (s.flags and PLACE == PLACE) { if (!held && (s.x != atX || s.y != atY)) placed = now(); atX = s.x; atY = s.y }
            if (s.flags and DOWN != 0) { pressed = now(); held = true }
            if (s.flags and UP != 0) held = false
            send(s.flags, s.x, s.y, s.wheel)
        }
    }
}

/** The controller of a Mac game. The Mac knows one; a game that does not listen to it gets a mouse and keys instead. */
class MacPad(private val input: Inputs.Taker, private val moved: () -> Unit = {}, private val later: (Runnable, Long) -> Unit) : Pads.Way {
    companion object {
        /** Our buttons (Pads.key) by the numbers the Mac side gives them. */
        private val BUTTONS = intArrayOf(0, 1, 2, 3, 4, 5, 13, 12, 6, 7)

        fun buttons(ours: Int, directions: Int): Int {
            var b = 0
            for ((i, to) in BUTTONS.withIndex()) if (ours and (1 shl i) != 0) b = b or (1 shl to)
            if (directions and 1 != 0) b = b or (1 shl 8)
            if (directions and 4 != 0) b = b or (1 shl 9)
            if (directions and 8 != 0) b = b or (1 shl 10)
            if (directions and 2 != 0) b = b or (1 shl 11)
            return b
        }

        /** For a game without controllers: W A S D, the arrows, and what most such games know. */
        private val AS_KEYS = mapOf(2 to 0x12, 3 to 0x39, 4 to 0x10, 5 to 0x13, 6 to 0x0f, 7 to 0x01, 8 to 0x2a, 9 to 0x21)
        private const val PACE = 14f
    }

    /** The game has looked at a controller, or the user wants it so. */
    @Volatile var plain = true
        set(v) { if (field != v) { field = v; told = null; if (v) letGo() else MachlatorJni.nativeSetGamepadState(0, 0f, 0f, 0f, 0f, 0f, 0f) } }

    @Volatile private var told: List<Number>? = null
    private val held = HashSet<Int>()
    private var x = 0f
    private var y = 0f
    private var running = false

    override fun open(n: Int) { if (n == 0) MachlatorJni.nativeSetControllerPresent(true) }
    override fun close(n: Int, opened: Boolean) { if (n == 0 && opened) letGo() }

    override fun tell(n: Int, buttons: Int, lx: Float, ly: Float, rx: Float, ry: Float, l2: Float, r2: Float, directions: Int) {
        // With several controllers the last one that is used plays.
        if (plain) {
            // A finger that rests on a button says the same again and again; the game is told once.
            val now = listOf(buttons(buttons, directions), lx, -ly, rx, -ry, l2, r2)
            if (now != told) { told = now; MachlatorJni.nativeSetGamepadState(now[0] as Int, lx, -ly, rx, -ry, l2, r2) }
            return
        }
        val want = HashSet<Int>()
        for ((b, k) in AS_KEYS) if (buttons and (1 shl b) != 0) want += k
        if (ly < -0.4f) want += 0x11; if (ly > 0.4f) want += 0x1f; if (lx < -0.4f) want += 0x1e; if (lx > 0.4f) want += 0x20
        if (directions and 1 != 0) want += 0x148; if (directions and 4 != 0) want += 0x150; if (directions and 8 != 0) want += 0x14b; if (directions and 2 != 0) want += 0x14d
        if (buttons and 1 != 0 || r2 > 0.4f) want += LEFT
        if (buttons and 2 != 0 || l2 > 0.4f) want += RIGHT
        for (k in held - want) tell(k, false)
        for (k in want - held) tell(k, true)
        held.clear(); held += want
        x = rx; y = ry
        if ((x != 0f || y != 0f) && !running) { running = true; later(push, 0) }
    }

    private val push = object : Runnable {
        override fun run() {
            if (x == 0f && y == 0f || plain) { running = false; return }
            // Slowly near the middle, fast at the edge.
            val far = kotlin.math.hypot(x, y)
            moved(); input.pointer(Screen.MOVE, x * far * PACE, y * far * PACE, 0)
            later(this, 8)
        }
    }

    private fun tell(k: Int, on: Boolean) = when (k) {
        LEFT -> input.pointer(if (on) Screen.LEFT_DOWN else Screen.LEFT_UP, 0f, 0f, 0)
        RIGHT -> input.pointer(if (on) Screen.RIGHT_DOWN else Screen.RIGHT_UP, 0f, 0f, 0)
        else -> input.key(k and 0xff, (if (k and 0x100 != 0) Screen.KEY_EXTENDED else 0) or if (on) 0 else Screen.KEY_UP)
    }

    private fun letGo() { for (k in held) tell(k, false); held.clear(); x = 0f; y = 0f }
}

private const val LEFT = 0x1001
private const val RIGHT = 0x1002
