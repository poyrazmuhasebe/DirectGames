package com.directgames.retro

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.directgames.core.Components
import com.directgames.core.Paths
import com.directgames.core.Settings
import com.directgames.core.Slot
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder

/** Covers from the libretro pictures (thumbnails.libretro.com), which are named after the games' files. */
object RetroArt {
    private const val HOME = "https://thumbnails.libretro.com/"
    /** The same collection where it is made; it has some pictures the server lacks. */
    private const val SOURCE = "https://raw.githubusercontent.com/libretro-thumbnails/"
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    /** Signs a file name there cannot have. */
    internal fun safe(s: String) = s.replace(Regex("[&*/:`<>?\\\\|\"]"), "_")

    private fun get(url: String): ByteArray? {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 12_000; c.readTimeout = 30_000; c.setRequestProperty("User-Agent", "DirectGames")
        return when (c.responseCode) { in 200..299 -> c.inputStream.use { it.readBytes() }; 403, 404 -> null; else -> throw IOException("${c.responseCode}") }
    }

    /** One picture. Many are only a line with another one's name. */
    private fun picture(art: String, kind: String, name: String, left: Int = 2): ByteArray? {
        val b = get("$HOME${enc(art)}/$kind/${enc(name)}") ?: get("$SOURCE${enc(art.replace(' ', '_'))}/master/$kind/${enc(name)}") ?: return null
        if (b.size > 400) return b
        val other = String(b).trim()
        return if (left > 0 && other.endsWith(".png") && '/' !in other) picture(art, kind, other, left - 1) else null
    }

    private val lists = HashMap<String, List<String>>()
    private fun list(art: String, kind: String): List<String> {
        val key = "$art/$kind"
        synchronized(lists) { lists[key]?.let { return it } }
        val page = get("$HOME${enc(art)}/$kind/")?.let { String(it) } ?: return emptyList()
        val all = Regex("href=\"([^\"]+\\.png)\"").findAll(page).map { URLDecoder.decode(it.groupValues[1].replace("+", "%2B"), "UTF-8") }.toList()
        synchronized(lists) { lists[key] = all }
        return all
    }

    private fun words(s: String) = s.replace(Regex("\\s*[(\\[][^)\\]]*[)\\]]"), "").lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), "")

    /** The best of [all] for a game's file name: the same title, then the same region, then the plainest. */
    internal fun best(file: String, all: List<String>): String? = ranked(file, all).firstOrNull()
    private fun ranked(file: String, all: List<String>): List<String> {
        val want = words(file); if (want.isEmpty()) return emptyList()
        val region = Regex("\\(([^)]*)\\)").find(file)?.groupValues?.get(1)?.split(", ").orEmpty()
        return all.filter { words(it.removeSuffix(".png")) == want }.sortedBy { n ->
            val r = Regex("\\(([^)]*)\\)").find(n)?.groupValues?.get(1)?.split(", ").orEmpty()
            (if (region.any { it in r }) 0 else if ("World" in r || "USA" in r) 100 else 200) + (if (Regex("Beta|Demo|Proto|Kiosk|Pirate|Hack|Unl", RegexOption.IGNORE_CASE).containsMatchIn(n)) 50 else 0) + n.count { it == '(' } * 3
        }
    }

    /** Finds the cover of [g]. True when it has one now; throws when nobody could be asked. */
    fun find(g: RetroGame): Boolean {
        if (g.cover.isFile) return true
        val arcade = g.console == "arcade" || g.console == "neogeo"
        val name = safe(if (arcade) Titles.full(g.plain) ?: g.plain else g.plain)
        val places = if (g.console == "ngpc") listOf(g.system.art, "SNK - Neo Geo Pocket") else if (g.console == "wonderswan") listOf(g.system.art, "Bandai - WonderSwan") else if (g.console == "pcengine") listOf(g.system.art, "NEC - PC Engine SuperGrafx") else if (g.console == "gb") listOf(g.system.art, "Nintendo - Game Boy Color") else listOf(g.system.art)
        for (kind in listOf("Named_Boxarts") + if (arcade) listOf("Named_Titles") else emptyList()) for (art in places) {
            // The list also names pictures that are not there.
            val b = picture(art, kind, "$name.png") ?: ranked(name, list(art, kind)).take(4).firstNotNullOfOrNull { picture(art, kind, it) } ?: continue
            if (keep(b, g.cover)) return true
        }
        return false
    }

    /** The user's own pictures of a console: on its card, and behind the page. */
    fun own(console: String, slot: Slot) = File(Paths.files, "retro/consoles/$console-${slot.name.lowercase()}.jpg")
    /** [from]: null takes it away again. */
    fun own(console: String, slot: Slot, from: File?): Boolean {
        val to = own(console, slot)
        val ok = if (from == null) !to.exists() || to.delete() else runCatching { keep(from.readBytes(), to, if (slot == Slot.COVER) 420 else 1920) }.getOrDefault(false)
        if (ok) RetroGames.art++
        return ok
    }

    /** Small enough for a list of hundreds. */
    fun keep(b: ByteArray, to: File, width: Int = 420): Boolean {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(b, 0, b.size, o)
        if (o.outWidth <= 0) return false
        o.inJustDecodeBounds = false; o.inSampleSize = maxOf(1, Integer.highestOneBit(maxOf(1, o.outWidth / width)))
        val p = BitmapFactory.decodeByteArray(b, 0, b.size, o) ?: return false
        to.parentFile?.mkdirs(); val next = File(to.path + ".new")
        next.outputStream().use { p.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        return next.renameTo(to)
    }

    private val none = java.util.Collections.synchronizedSet(HashSet<String>())
    private val taken = java.util.Collections.synchronizedSet(HashSet<String>())
    @Volatile private var first: String? = null
    private val busy = java.util.concurrent.atomic.AtomicBoolean()
    /** Fetches the covers that are missing, [console]'s first. Runs until there is nothing more to get. */
    fun all(console: String?) {
        first = console
        if (Settings.art == "off" || !busy.compareAndSet(false, true)) return
        try {
            val failed = java.util.concurrent.atomic.AtomicInteger()
            List(4) { kotlin.concurrent.thread(name = "retro-art") {
                while (failed.get() < 4) {
                    val g = synchronized(taken) { RetroGames.games.filter { it.id !in none && it.id !in taken && !it.cover.isFile }.minByOrNull { if (it.console == first) 0 else 1 }?.also { taken += it.id } } ?: break
                    try { if (find(g)) synchronized(taken) { RetroGames.art++ } else none += g.id; failed.set(0) } catch (e: Exception) { android.util.Log.w("DirectGames", "retro art ${g.plain}", e); none += g.id; failed.incrementAndGet() } finally { taken -= g.id }
                }
            } }.forEach { it.join() }
        } finally { busy.set(false) }
    }
}
