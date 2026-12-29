package com.directgames.retro

import android.view.Surface

/** The native host of the engines (native/retro). One engine in a process, once. */
object Retro {
    @Volatile var loaded = false; private set
    fun load() { if (!loaded) { System.loadLibrary("dgretro"); loaded = true } }

    /** Returns when the game is over: null, or what went wrong. */
    @JvmStatic external fun run(core: String, game: String, system: String, saves: String, name: String, options: String, driver: String, draws: Int, language: Int, latency: Int, pad: Int): String?
    @JvmStatic external fun stop()
    @JvmStatic external fun surface(s: Surface?)
    /** Where the lower half of the picture goes while [SPLIT] is on. */
    @JvmStatic external fun other(s: Surface?)
    @JvmStatic external fun pad(port: Int, buttons: Int, lx: Float, ly: Float, rx: Float, ry: Float, l2: Float, r2: Float)
    @JvmStatic external fun pointer(x: Float, y: Float, down: Boolean)
    @JvmStatic external fun mouse(x: Float, y: Float, buttons: Int)
    @JvmStatic external fun key(code: Int, letter: Int, down: Boolean)
    @JvmStatic external fun set(key: String, value: String)
    @JvmStatic external fun order(what: Int, number: Float, text: String): Int
    @JvmStatic external fun outcome(ticket: Int): Int
    @JvmStatic external fun about(): String
    @JvmStatic external fun message(): String?
    @JvmStatic external fun stats(out: FloatArray)
    @JvmStatic external fun rumble(port: Int): Int
    /** Messages of the host and the engine go to this file. */
    @JvmStatic external fun log(file: String)

    const val PAUSE = 1; const val RESUME = 2; const val RESET = 3; const val SPEED = 4; const val SAVE = 5; const val LOAD = 6; const val DISC = 7; const val LOOK = 8
    const val VOLUME = 9; const val SHOT = 10; const val DEVICE = 11; const val CHEATS = 12; const val KEEP = 13; const val LATENCY = 14; const val ONCE = 15; const val SPLIT = 16

    /** Waits for an order; false when it failed or took too long. */
    fun done(what: Int, number: Float = 0f, text: String = "", patience: Long = 8000): Boolean {
        val t = order(what, number, text); if (t == 0) return false
        val end = System.currentTimeMillis() + patience
        while (System.currentTimeMillis() < end) { when (outcome(t)) { 1 -> return true; -1 -> return false }; Thread.sleep(10) }
        return false
    }

    /** The app's language by libretro's number. */
    fun language(tag: String): Int = when (tag) {
        "ja" -> 1; "fr" -> 2; "es", "es-419" -> 3; "de" -> 4; "it" -> 5; "nl" -> 6; "pt-BR" -> 7; "pt-PT" -> 8; "ru" -> 9; "ko" -> 10; "zh-TW", "zh-HK" -> 11; "zh-CN" -> 12; "pl" -> 14; "vi" -> 15; "ar" -> 16; "el" -> 17; "tr" -> 18
        "fi" -> 23; "id" -> 24; "sv" -> 25; "uk" -> 26; "cs" -> 27; "hu" -> 31; "nb" -> 34; "th" -> 36; else -> 0
    }
}

/** One setting of an engine, in its own words. */
class Setting(val key: String, val name: String, val info: String, val group: String, val standard: String, val values: List<Pair<String, String>>, val visible: Boolean) {
    fun label(v: String) = values.firstOrNull { it.first == v }?.second?.ifEmpty { null } ?: when (v) { "enabled", "true", "True", "on" -> "On"; "disabled", "false", "False", "off" -> "Off"; else -> v }

    companion object {
        /** From what Retro.about says: the settings, and the names of their groups. */
        fun all(o: org.json.JSONObject): Pair<List<Setting>, Map<String, String>> {
            fun pairs(a: org.json.JSONArray?) = if (a == null) emptyList() else (0 until a.length()).map { a.getJSONArray(it) }.map { it.getString(0) to it.optString(1) }
            val list = o.optJSONArray("options").let { a -> if (a == null) emptyList() else (0 until a.length()).map { a.getJSONObject(it) } }
            return list.map { Setting(it.getString("key"), it.getString("name").substringAfterLast(" > "), it.optString("info"), it.optString("group"), it.optString("standard"), pairs(it.optJSONArray("values")), it.optBoolean("visible", true)) }.filter { it.values.size > 1 } to pairs(o.optJSONArray("groups")).toMap()
        }
    }
}
