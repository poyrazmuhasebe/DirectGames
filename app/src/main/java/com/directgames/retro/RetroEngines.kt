package com.directgames.retro

import com.directgames.core.Archive
import com.directgames.core.Components
import com.directgames.core.Seven
import com.directgames.core.Wipe
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

/** Gets the engines from where RetroArch gets them, and lays a game's file out as an engine wants it. */
object RetroEngines {
    private const val HOME = "https://buildbot.libretro.com/"
    private const val CORES = HOME + "nightly/android/latest/arm64-v8a/"
    private const val PARTS = HOME + "assets/system/"

    fun file(c: Core) = File(RetroGames.engines, "${c.id}.so")
    fun here(c: Core) = file(c).isFile && (c.parts == null || File(RetroGames.system, ".${c.parts}").isFile)
    /** When it was fetched. */
    fun date(c: Core): Long = file(c).takeIf { it.isFile }?.lastModified() ?: 0
    fun size(c: Core): Long = file(c).length()

    private fun open(url: String, progress: (Float) -> Unit): InputStream {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000; c.readTimeout = 30_000; c.setRequestProperty("User-Agent", "DirectGames")
        if (c.responseCode !in 200..299) throw IOException("The engine could not be downloaded (${c.responseCode})")
        val all = c.contentLengthLong
        return object : java.io.FilterInputStream(c.inputStream) {
            var n = 0L
            fun more(k: Int): Int { if (k > 0) { n += k; if (all > 0) progress((n.toFloat() / all).coerceIn(0f, 1f)) }; return k }
            override fun read(): Int = super.read().also { if (it >= 0) more(1) }
            override fun read(b: ByteArray, o: Int, l: Int): Int = more(super.read(b, o, l))
        }
    }

    /** Gets [c] and what belongs to it. [again]: also when it is here, for a newer one. */
    fun get(c: Core, again: Boolean = false, progress: (Float) -> Unit = {}) {
        if (again || !file(c).isFile) {
            val part = File(file(c).path + ".part")
            open(CORES + "${c.id}_libretro_android.so.zip", progress).use { i ->
                val z = ZipInputStream(i); var e = z.nextEntry
                while (e != null && !e.name.endsWith(".so")) e = z.nextEntry
                if (e == null) throw IOException("The engine could not be downloaded")
                // The archive's own check sum is looked at when it has been read to its end.
                part.outputStream().use { z.copyTo(it, 1 shl 16) }; z.closeEntry()
            }
            if (!part.renameTo(file(c))) throw IOException("No room for the engine")
        }
        val p = c.parts ?: return
        val mark = File(RetroGames.system, ".$p")
        if (again || !mark.isFile) { open("$PARTS$p.zip", progress).use { Archive.unpack(it, RetroGames.system) }; mark.writeText("") }
    }

    fun remove(c: Core) { file(c).delete() }

    /**
     * The file an engine is given for [g]. A cartridge is taken out of its archive first; several discs get a list
     * that names them all.
     */
    fun prepare(g: RetroGame): File {
        val c = g.system
        if (c.id == "ps2") outside(File(RetroGames.system, "pcsx2/memcards"), File(RetroGames.saves("ps2"), "memcards"))
        if (g.discs.size > 1) return File(RetroGames.unpacked, "${g.id}.m3u").apply { writeText(g.discs.joinToString("\n", postfix = "\n")) }
        val f = File(g.file)
        if (!f.isFile) throw IOException("The game's file is missing")
        val kind = f.extension.lowercase()
        if (!c.zipped || kind != "zip" && kind != "7z") return f
        val dir = File(RetroGames.unpacked, g.id)
        fun best() = dir.walkTopDown().filter { it.isFile }.toList().let { all -> all.filter { it.extension.lowercase() in c.files }.maxByOrNull { it.length() } ?: all.maxByOrNull { it.length() } }
        val mark = File(dir, ".of"); val stamp = "${f.length()} ${f.lastModified()}"
        if (runCatching { mark.readText() }.getOrNull() == stamp) best()?.let { return it }
        if (dir.exists()) Wipe.folder(dir)
        dir.mkdirs()
        if (kind == "7z") Seven.unpack(f.path, "", "\n", dir.path)
        else ZipFile(f).use { z -> for (e in z.entries()) if (!e.isDirectory) { val to = File(dir, File(e.name).name); z.getInputStream(e).use { i -> to.outputStream().use { i.copyTo(it) } } } }
        mark.writeText(stamp)
        tidy(dir)
        return best() ?: throw IOException("The archive is empty")
    }

    /** Engines keep a PlayStation 2's memory cards among their own files, which go with the app. [inside] becomes a link to [to], with what was in it. */
    internal fun outside(inside: File, to: File) {
        if (java.nio.file.Files.isSymbolicLink(inside.toPath())) return
        to.mkdirs(); if (!to.isDirectory) return
        for (f in inside.listFiles().orEmpty()) { val o = File(to, f.name); if (!f.isFile || o.exists()) continue; val next = File(to, f.name + ".new"); f.copyTo(next, true); if (next.length() != f.length() || !next.renameTo(o)) return }
        if (inside.exists()) { val old = File(inside.path + ".old"); if (!inside.renameTo(old)) return }
        inside.parentFile?.mkdirs(); java.nio.file.Files.createSymbolicLink(inside.toPath(), to.toPath())
    }

    /** What was taken out of archives is kept for the last games only. */
    private fun tidy(keep: File) = RetroGames.unpacked.listFiles().orEmpty().filter { it.isDirectory && it != keep }.sortedByDescending { it.lastModified() }.drop(8).forEach { runCatching { Wipe.folder(it) } }
}
