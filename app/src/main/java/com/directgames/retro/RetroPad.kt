package com.directgames.retro

import com.directgames.play.Pads

/** Controllers for an engine: ours by their place, so that the lower button is always the lower one of the console's. */
class RetroPad(private val game: RetroGame) : Pads.Way {
    companion object {
        /** Our buttons in the order of Pads.key, then the triggers and the directions. */
        val OURS = listOf("A", "B", "X", "Y", "L1", "R1", "Select", "Start", "L3", "R3", "L2", "R2", "D-pad up", "D-pad right", "D-pad down", "D-pad left")
        private val USUAL = intArrayOf(Consoles.B, Consoles.A, Consoles.Y, Consoles.X, Consoles.L, Consoles.R, Consoles.SELECT, Consoles.START, Consoles.L3, Consoles.R3, Consoles.L2, Consoles.R2, Consoles.UP, Consoles.RIGHT, Consoles.DOWN, Consoles.LEFT)
        const val NONE = -1
        val THEIRS = listOf("B", "Y", "Select", "Start", "Up", "Down", "Left", "Right", "A", "X", "L", "R", "L2", "R2", "L3", "R3")
        /** Consoles whose own controller has a stick; on the others it plays the directions. */
        private val STICK = setOf("ps2", "psp", "gamecube", "wii", "n64", "dreamcast", "saturn", "psx", "atari5200", "arcade")
        /** Where the lower button is not the one people expect there: a GameCube's large A. */
        private val OWN = mapOf("gamecube" to mapOf(0 to Consoles.A, 1 to Consoles.X, 2 to Consoles.B, 3 to Consoles.Y), "wii" to mapOf(0 to Consoles.A, 1 to Consoles.B, 2 to Consoles.X, 3 to Consoles.Y))

        fun usual(console: String, ours: Int): Int = OWN[console]?.get(ours) ?: USUAL[ours]
        fun map(console: String): IntArray { val own = RetroGames.keys(console); return IntArray(OURS.size) { own[it] ?: usual(console, it) } }

        fun mask(map: IntArray, buttons: Int, directions: Int, l2: Boolean, r2: Boolean): Int {
            var m = 0
            fun add(i: Int) { val t = map[i]; if (t >= 0) m = m or (1 shl t) }
            for (i in 0..9) if (buttons and (1 shl i) != 0) add(i)
            if (l2) add(10); if (r2) add(11)
            if (directions and 1 != 0) add(12); if (directions and 2 != 0) add(13); if (directions and 4 != 0) add(14); if (directions and 8 != 0) add(15)
            return m
        }
    }

    @Volatile var map = map(game.console)
    /** The left stick plays the directions, too. */
    @Volatile var cross = RetroGames.value(game.console, "cross")?.let { it == "on" } ?: (game.console !in STICK)
    fun again() { map = map(game.console); cross = RetroGames.value(game.console, "cross")?.let { it == "on" } ?: (game.console !in STICK) }

    /** What is pressed at the first controller, for the app's own shortcuts. */
    @Volatile var pressed = 0; private set
    var chord: (Int) -> Boolean = { false }

    override fun open(n: Int) {}
    override fun close(n: Int, opened: Boolean) { if (opened && Retro.loaded) Retro.pad(n, 0, 0f, 0f, 0f, 0f, 0f, 0f) }
    override fun tell(n: Int, buttons: Int, lx: Float, ly: Float, rx: Float, ry: Float, l2: Float, r2: Float, directions: Int) {
        var b = buttons
        if (n == 0) { val fresh = buttons and pressed.inv(); pressed = buttons; if (buttons and SELECT != 0 && fresh != 0 && chord(fresh)) taken = taken or fresh; taken = taken and buttons; b = b and taken.inv() }
        var d = directions
        if (cross) { if (ly < -0.45f) d = d or 1; if (lx > 0.45f) d = d or 2; if (ly > 0.45f) d = d or 4; if (lx < -0.45f) d = d or 8 }
        if (Retro.loaded) Retro.pad(n, mask(map, b, d, l2 > 0.35f, r2 > 0.35f), lx, ly, rx, ry, l2, r2)
    }
    private var taken = 0
}

internal const val SELECT = 1 shl 6
