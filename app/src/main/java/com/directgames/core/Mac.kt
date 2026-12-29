package com.directgames.core

import android.content.Context
import com.K1rAQu.Machlator.Icns
import com.K1rAQu.Machlator.MacBundle
import com.K1rAQu.Machlator.MacBundles
import com.K1rAQu.Machlator.MachO
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * Games made for a Mac. They run without Windows, on Machlator (K1rAQu, MIT), whose libraries lie in a folder
 * of their own and are fetched when the first such game is started.
 */
object Mac {
    /** Its libraries ask for as much. */
    val supported get() = android.os.Build.VERSION.SDK_INT >= 31

    // ---- the engine

    val dir get() = File(Paths.files, "mac")
    private val mark get() = File(dir, "ready")
    /** What the app was built for; an engine of another version is replaced. */
    const val VERSION = "3e2fbc7f0c948cfbb88e3e2534def44c8a6b7335"
    private const val BESIDE = "parts/mac-engine.tar.zst"
    private const val ADDRESS = "https://github.com/The412Banner/Nightlies/releases/download/directgames-parts/mac-engine-3e2fbc7.tar.zst"

    val ready get() = runCatching { mark.readText() == VERSION }.getOrDefault(false)

    /** From the app itself where it carries it, else from the net. */
    @Synchronized fun install(context: Context, progress: (Float) -> Unit) {
        if (ready) return
        val file = File(Paths.files, "mac.part")
        try {
            val own = runCatching { context.assets.open(BESIDE) }.getOrNull()
            Wipe.folder(dir)
            if (own != null) { val all = own.available().coerceAtLeast(1); own.use { Archive.unpack(it, dir) { n -> progress((n.toFloat() / all).coerceAtMost(1f)) } } }
            else {
                Components.open(ADDRESS).use { from -> file.outputStream().use { from.copyTo(it, 1 shl 16) } }
                progress(0.9f)
                file.inputStream().use { Archive.unpack(it, dir) }
            }
            if (File(dir, "version").readText().trim() != VERSION || !File(dir, "libmachlator.so").isFile) throw IOException("The download is damaged")
            mark.writeText(VERSION)
        } finally { file.delete() }
    }

    // ---- games

    private val app = Regex("\\.app$", RegexOption.IGNORE_CASE)
    fun isApp(f: File) = app.containsMatchIn(f.name) && f.isDirectory

    /** The outermost .app that [exe] lies in. */
    fun bundle(exe: File): File? = generateSequence(exe.parentFile) { it.parentFile }.filter { app.containsMatchIn(it.name) }.lastOrNull()

    /** The best of the games in [root], at most a few folders deep. When [root] is a game itself, or lies in one, it is that one alone. */
    fun find(root: File): List<MacBundle> = generateSequence(root) { it.parentFile }.lastOrNull(::isApp)?.let { picked -> MacBundles.scan(picked).filter { it.executable != null } }
        ?: MacBundles.scan(root).filter { it.executable != null && !helper(it.name) }

    private val helpers = Regex("crash|report|updat|helper|uninstall|install|launcher|setup", RegexOption.IGNORE_CASE)
    private fun helper(name: String) = helpers.containsMatchIn(name)

    /** The one game of a store's folder: what runs here comes first, then what is no helper, then the largest. */
    fun main(folder: File): MacBundle? = MacBundles.scan(folder).filter { it.executable != null }
        .maxWithOrNull(compareBy({ it.problem == null }, { !helper(it.name) }, { it.executable!!.length() }))

    /** Why it cannot run here, in words for the user; null when it can. */
    fun problem(b: MacBundle): String? = when {
        b.executable == null -> "The game's program is missing"
        b.arch.isMachO && !b.arch.hasArm64 -> "Made for Intel Macs only"
        b.wrapper != null && b.problem != null -> "A Windows game in a Mac wrapper"
        b.problem != null -> "This Mac program cannot run here"
        else -> null
    }

    /** A Mac's program with an arm64 part: told by its first bytes. */
    fun runs(head: ByteArray, length: Int = head.size) = MachO.probe(head, length).hasArm64

    fun icon(exe: File): ByteArray? = bundle(exe)?.let { MacBundles.inspect(it) }?.iconFile?.takeIf { it.length() < 32_000_000 }?.let { Icns.bestPng(it.readBytes())?.png }

    // ---- what belongs to one game

    /** Its saves, settings and shaders. */
    fun data(game: GameEntry) = File(game.folder, "mac")
    fun home(game: GameEntry) = File(data(game), "home")

    /** What of a Mac's home folder is worth keeping. */
    private val left = Regex("(^|/)(Caches|Logs|Cache|GPUCache|Code Cache|ShaderCache|CrashReports|Crashes|\\.Trash)(/|$)", RegexOption.IGNORE_CASE)
    fun saved(name: String) = !left.containsMatchIn(name)

    /** One Mac for all games, on every Wi-Fi: see [Identity]. */
    val network: String get() = "02:" + Identity.network.take(10).chunked(2).joinToString(":")

    // ---- from one process to the other

    /** How it went, told by the game's own process before it ends. */
    class End(val frames: Long, val why: String?, val problem: String?)
    private val told get() = File(Paths.run, "mac-end.json")
    fun ended(frames: Long, why: String, problem: String?) { Paths.run.mkdirs(); told.writeText(JSONObject().put("frames", frames).put("why", why).put("problem", problem ?: JSONObject.NULL).toString()) }
    fun begin() { told.delete() }
    fun end(): End? = runCatching { JSONObject(told.readText()) }.getOrNull()?.let { End(it.optLong("frames"), it.optString("why"), if (it.isNull("problem")) null else it.optString("problem")) }
}
