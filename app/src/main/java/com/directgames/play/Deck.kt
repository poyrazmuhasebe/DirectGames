package com.directgames.play

import org.json.JSONArray
import org.json.JSONObject

/** One of the big buttons on the other screen. [acts]: what it presses, all at once; [picture]: one of the built-in ones (Pictures.built), 0 = none. */
data class Big(val acts: List<Int>, val label: String = "", val picture: Int = 0) {
    /** What stands on it, and beside that what it presses. */
    val name get() = label.ifEmpty { keys }
    val keys get() = acts.joinToString(" + ") { Names.short(listOf(it)).ifEmpty { Names.long(it) } }
}

/** The big buttons of a game, as they are kept with it. */
object Deck {
    const val MOST = 20
    private fun big(key: String, picture: Int = 0) = Big(listOf(Names.act(key)), "", picture)

    /** Before the user has made own ones: what many games use. */
    val START = listOf(big("KEY_ESC", 15), big("KEY_TAB", 31), big("KEY_M", 34), big("KEY_I", 35), big("KEY_R", 26), big("KEY_F", 33), big("KEY_G", 22), big("KEY_F5", 32), big("KEY_F9", 20))

    fun of(text: String?): List<Big> = if (text == null) START else runCatching {
        JSONArray(text).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.map { o ->
            Big(o.optString("keys").split('+').map { Names.act(it) }.filter { it != 0 }, o.optString("label"), o.optInt("picture").takeIf { it in 0..Drawing.BUILT } ?: 0)
        }.take(MOST)
    }.getOrDefault(START)

    fun text(all: List<Big>): String = JSONArray(all.map { b -> JSONObject().put("keys", b.acts.joinToString("+") { Names.file(it) }).apply { if (b.label.isNotEmpty()) put("label", b.label); if (b.picture != 0) put("picture", b.picture) } }).toString()
}

/** Presses and lets go of whatever is held on the other screen: keys and the mouse as [Inputs] do, a controller's buttons through [pad]. */
class Presser(private val pad: (PadState?) -> Unit, private val type: () -> Unit) {
    private var held = emptySet<Int>()
    private var padded = false

    fun set(now: Set<Int>) {
        for (a in held - now) if (!Act.isPad(a) && a != Act.TYPE) Inputs.press(a, false)
        for (a in now - held) if (a == Act.TYPE) type() else if (!Act.isPad(a)) Inputs.press(a, true)
        val was = held.filter(Act::isPad); val pads = now.filter(Act::isPad)
        held = now
        if (was != pads) { padded = pads.isNotEmpty(); pad(if (padded) PadState().apply { press(pads) } else PadState()) }
    }
    fun release() { set(emptySet()); if (padded) { padded = false; pad(null) } }
}
