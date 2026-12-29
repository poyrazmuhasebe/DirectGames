package com.directgames.play

import android.os.Handler
import android.os.Looper
import com.directgames.core.Handling
import kotlin.math.hypot

/** Does what a [PadMap] says: takes the mapped buttons of the real controllers away from the game's controller and presses their keys. */
class PadKeys(private val out: Out) {
    /** Where keys, mouse buttons and the pointer's steps go. */
    interface Out {
        /** [act]: anything of [Act] that is no controller's and no movement. */
        fun press(act: Int, on: Boolean)
        fun move(x: Int, y: Int)
    }

    /** To the game that is played; [moved] hears that the pointer moves, [type] calls the phone's keyboard, both on the main thread. */
    class ToGame(private val moved: () -> Unit = {}, private val type: () -> Unit) : Out {
        override fun press(act: Int, on: Boolean) = if (act == Act.TYPE) { if (on) type() else Unit } else Inputs.press(act, on)
        override fun move(x: Int, y: Int) { moved(); Inputs.pointer(Screen.MOVE, x.toFloat(), y.toFloat(), 0) }
    }

    private companion object {
        /** A stick or trigger counts as pressed from here on, and as let go below the second. */
        const val ON = 0.4f
        const val OFF = 0.3f
        /** A stick that does not quite rest must not move the pointer. */
        const val REST = 0.1f
        /** The pointer's steps at the edge of a stick, and how far a button counts as one. */
        const val PACE = 10f
        const val BUTTON = 0.6f
        const val EVERY = 8L
        /** Shift, Ctrl, Alt. */
        val FIRST = setOf(0x2a, 0x36, 0x1d, 0x11d, 0x38, 0x138)
    }

    private class Place { val on = HashSet<Int>(); var keys = emptySet<Int>(); var x = 0f; var y = 0f }

    private val places = Array(Pads.PLACES) { Place() }
    private val held = LinkedHashSet<Int>()
    private var text = ""
    private var map = PadMap.NONE
    private var closed = false
    private val main = Handler(Looper.getMainLooper())

    /**
     * [real] is what controller [n] does; what is mapped is taken out of it. Sticks and triggers that are given
     * other work of the controller go into it, its buttons come back, so that they are not swapped.
     */
    @Synchronized fun apply(n: Int, real: PadState): Int {
        val now = Handling.now.padKeys
        if (now != text) { letGo(); text = now; map = PadMap.of(now) }
        if (map.empty || closed) return 0
        val far = FloatArray(map.acts.size)
        // All are read before any is changed: two may have changed places.
        map.acts.keys.forEachIndexed { i, from -> far[i] = push(from, real) }
        for (from in map.acts.keys) takeOut(from, real)
        val p = places[n]
        val keys = LinkedHashSet<Int>()
        var buttons = 0
        p.x = 0f; p.y = 0f
        var i = 0
        for ((from, to) in map.acts) {
            val f = far[i++]
            val smooth = from in Act.TRIGGER until Act.CROSS
            val on = f > if (from in p.on) OFF else ON
            if (on) p.on += from else p.on -= from
            for (a in to) when {
                a in Act.MOVE..Act.MOVE + 3 -> {
                    val step = if (!smooth) f * BUTTON else if (from < Act.STICK_L && f < REST) 0f else f
                    when (a and 3) { 0 -> p.y -= step; 1 -> p.x += step; 2 -> p.y += step; else -> p.x -= step }
                }
                !Act.isPad(a) -> if (on) keys += a
                a >= Act.CROSS -> if (on) real.cross = real.cross or (1 shl (a and 3))
                a >= Act.STICK_L -> {
                    val at = axis(a)
                    real.axes[at] = (real.axes[at] + if (a and 3 == 0 || a and 3 == 3) -f else f).coerceIn(-1f, 1f)
                }
                a >= Act.TRIGGER -> real.axes[4 + (a and 1)] = maxOf(real.axes[4 + (a and 1)], f)
                on -> buttons = buttons or (1 shl (a and 0xf))
            }
        }
        p.keys = keys
        tell()
        if (places.any { it.x != 0f || it.y != 0f }) { if (!pushing) { pushing = true; main.post(push) } }
        return buttons
    }

    /** Lets go of everything until the next button. */
    @Synchronized fun letGo() {
        for (p in places) { p.on.clear(); p.keys = emptySet(); p.x = 0f; p.y = 0f }
        tell()
        main.removeCallbacks(push); pushing = false; restX = 0f; restY = 0f
    }

    @Synchronized fun close() { letGo(); closed = true }

    /** The direction's part of its two sticks' axes. */
    private fun axis(a: Int) = (if (a >= Act.STICK_R) 2 else 0) + if (a and 1 == 0) 1 else 0

    /** How far [from] is pressed, 0 to 1. */
    private fun push(from: Int, s: PadState): Float = when {
        from >= Act.CROSS -> if (s.cross and (1 shl (from and 3)) != 0) 1f else 0f
        from >= Act.STICK_L -> {
            val at = axis(from)
            val v = if (from and 3 == 0 || from and 3 == 3) -s.axes[at] else s.axes[at]
            if (hypot(s.axes[at and 2], s.axes[(at and 2) + 1]) < REST) 0f else v.coerceIn(0f, 1f)
        }
        from >= Act.TRIGGER -> s.axes[4 + (from and 1)]
        else -> if (s.buttons and (1 shl (from and 0xf)) != 0) 1f else 0f
    }

    private fun takeOut(from: Int, s: PadState) {
        when {
            from >= Act.CROSS -> s.cross = s.cross and (1 shl (from and 3)).inv()
            from >= Act.STICK_L -> axis(from).let { at -> s.axes[at] = if (from and 3 == 0 || from and 3 == 3) maxOf(s.axes[at], 0f) else minOf(s.axes[at], 0f) }
            from >= Act.TRIGGER -> s.axes[4 + (from and 1)] = 0f
            else -> s.buttons = s.buttons and (1 shl (from and 0xf)).inv()
        }
    }

    /** A key stays down as long as anything holds it, on any controller. */
    private fun tell() {
        if (held.isEmpty() && places.all { it.keys.isEmpty() }) return
        val want = places.flatMapTo(LinkedHashSet()) { it.keys }
        for (k in held.filter { it !in want }.reversed()) { held -= k; send(k, false) }
        for (k in want.filter { it !in held }.sortedBy { it !in FIRST }) { held += k; send(k, true) }
    }

    private fun send(k: Int, on: Boolean) { if (k != Act.TYPE) out.press(k, on) else if (on) main.post { out.press(k, true) } }

    // ---- the pointer

    private var pushing = false
    private var restX = 0f
    private var restY = 0f

    private val push = object : Runnable {
        override fun run() { synchronized(this@PadKeys) {
            var x = 0f; var y = 0f
            for (p in places) { x += p.x; y += p.y }
            if (x == 0f && y == 0f) { pushing = false; restX = 0f; restY = 0f; return }
            // Slowly near the middle, fast at the edge.
            val k = hypot(x, y).coerceAtMost(1f) * PACE * Handling.now.pointerSpeed / 100f
            // Whole steps only; what is left counts next time.
            restX += x.coerceIn(-1f, 1f) * k; restY += y.coerceIn(-1f, 1f) * k
            val dx = restX.toInt(); val dy = restY.toInt()
            restX -= dx; restY -= dy
            if (dx != 0 || dy != 0) out.move(dx, dy)
            main.postDelayed(this, EVERY)
        } }
    }
}
