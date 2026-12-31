package com.directgames.core

import android.content.Context
import java.io.File
import java.io.IOException

/** What takes how much of the storage. Counting takes a while: never on the main thread. */
object Space {
    /** An installed game with files here. */
    fun has(g: GameEntry) = g.exe.isNotEmpty() && g.app == null

    /** Translated code and shaders that were kept for [g]. */
    fun code(g: GameEntry, go: () -> Boolean = { true }) = bytes(Runner.caches(g), go)
    /** Its Windows, and the one of its other Wine; what games share is not in it. */
    fun windows(g: GameEntry, go: () -> Boolean = { true }) = (bytes(g.folder, go) - code(g, go)).coerceAtLeast(0)
    fun backups(g: GameEntry) = Saves.list(g).sumOf { it.file.length() }
    /** Backups by the name of their folder, also of games that were taken out. */
    fun backups(): Map<String, Long> = Saves.root.listFiles().orEmpty().filter { it.isDirectory }.associate { it.name to bytes(it) }.filterValues { it > 0 }
    fun art() = bytes(Paths.covers)

    /** What the app is made of: itself, and everything in its folder that belongs to no game. */
    fun parts(context: Context): Map<String, Long> = buildMap {
        for (t in PartType.entries) put(t.title, Components.list(t).sumOf { bytes(it.dir) })
        val rest = context.dataDir.listFiles().orEmpty().sumOf { bytes(it) } - bytes(Paths.games) - art() - values.sum()
        val app = File(context.applicationInfo.sourceDir ?: "").parentFile?.takeIf { it.path.startsWith("/data/app/") }?.let { bytes(it) } ?: 0
        put("The app itself", app); put("Other", rest.coerceAtLeast(0))
    }.filterValues { it > 0 }

    /** The largest first; those whose size is not known last. (0L: a plain 0 is another kind of number here, and sorting the two together ends the app.) */
    fun largest(games: List<GameEntry>, sizes: Map<String, Long>) = games.sortedWith(compareByDescending<GameEntry> { sizes[it.id] ?: 0L }.thenBy { it.name.lowercase() })

    private fun bytes(d: File, go: () -> Boolean = { true }) = if (d.isDirectory && !java.nio.file.Files.isSymbolicLink(d.toPath())) runCatching { Details.bytes(d, go) }.getOrDefault(0) else 0L

    /** Takes away the code and shaders kept for [g]; they are made again while it is played. */
    fun clear(g: GameEntry) {
        if (Move.plays(g)) throw IOException("Close the game first")
        clear(Runner.caches(g), Paths.files)
    }
    internal fun clear(caches: File, inside: File) = Wipe.folder(caches, inside)

    /** The one of [storages] that [f] lies on. */
    fun <T> on(f: String, storages: List<T>, dir: (T) -> File): T? = storages.filter { f.startsWith(dir(it).path.trimEnd('/') + "/") }.maxByOrNull { dir(it).path.length }
}
