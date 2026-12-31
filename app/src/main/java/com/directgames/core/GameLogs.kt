package com.directgames.core

import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.EnumSet

/**
 * What a game itself has written down about a start: Unreal, Unity and the start of Easy Anti-Cheat all
 * leave a log somewhere in the user's folders or beside the game. The newest are put to ours, as
 * "game-<name>", so that nobody has to look for them. Links are not followed: they may lead to the
 * whole phone.
 */
object GameLogs {
    private const val MANY = 8
    private const val MOST = 3L shl 20
    private const val HEAD = 1L shl 20
    /** Folders that write logs of their own which are not about the game, or that are too large to look through. */
    private val others = setOf("steam", "cache", "caches", "gpucache", "code cache", "shadercache", "dxvk", "webcache", "crashpad", "temp", "microsoft")
    private val beside = setOf("logs", "log", "saved", "bepinex", "melonloader", "ue4ss")

    fun home(game: GameEntry): File? = (game.origin?.options?.get("place")?.let(::File) ?: GameNames.own(File(game.exe)) ?: File(game.exe).parentFile)?.takeIf { it.isDirectory }

    fun isLog(name: String): Boolean = name.lowercase().let { n -> n.endsWith(".log") || n.endsWith(".txt") && Regex("(^|[^a-z])(out)?log(s|file)?([^a-z]|$)").containsMatchIn(n) }

    private fun walk(top: File, depth: Int, since: Long, enter: (Path, Int) -> Boolean): List<File> {
        val found = ArrayList<File>(); val base = top.toPath()
        if (!Files.isDirectory(base, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return found
        runCatching {
            Files.walkFileTree(base, EnumSet.noneOf(java.nio.file.FileVisitOption::class.java), depth, object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(d: Path, a: BasicFileAttributes) = if (d == base || enter(d, base.relativize(d).nameCount)) FileVisitResult.CONTINUE else FileVisitResult.SKIP_SUBTREE
                override fun visitFile(f: Path, a: BasicFileAttributes): FileVisitResult {
                    if (a.isRegularFile && a.size() > 0 && a.lastModifiedTime().toMillis() >= since && isLog(f.fileName.toString())) found.add(f.toFile())
                    return FileVisitResult.CONTINUE
                }
                override fun visitFileFailed(f: Path, e: IOException) = FileVisitResult.CONTINUE
                override fun postVisitDirectory(d: Path, e: IOException?) = FileVisitResult.CONTINUE
            })
        }
        return found
    }

    /** "Logs" and "Game/Saved/Logs", but not all of "Game". */
    private fun near(d: Path, n: Int) = n > 2 || d.fileName.toString().lowercase() in beside || n == 1 && !d.fileName.toString().startsWith(".") || n == 2 && d.parent.fileName.toString().lowercase() in beside

    /**
     * What else the game has written during the start, and the Steam parts it brings: only names and sizes.
     * Says where to look when there is no log, or one that is no text.
     */
    fun traces(windows: File, home: File?, since: Long): String {
        val changed = ArrayList<String>(); val steam = ArrayList<String>(); var seen = 0
        fun look(top: File, name: String, depth: Int, all: Boolean, enter: (Path, Int) -> Boolean) {
            val base = top.toPath()
            if (!Files.isDirectory(base, java.nio.file.LinkOption.NOFOLLOW_LINKS)) { if (all) changed.add("$name: not there"); return }
            runCatching {
                Files.walkFileTree(base, EnumSet.noneOf(java.nio.file.FileVisitOption::class.java), depth, object : SimpleFileVisitor<Path>() {
                    override fun preVisitDirectory(d: Path, a: BasicFileAttributes) = if (d == base || enter(d, base.relativize(d).nameCount)) FileVisitResult.CONTINUE else FileVisitResult.SKIP_SUBTREE
                    override fun visitFile(f: Path, a: BasicFileAttributes): FileVisitResult {
                        if (++seen > 40_000) return FileVisitResult.TERMINATE
                        val n = f.fileName.toString().lowercase()
                        if (all && a.lastModifiedTime().toMillis() >= since && changed.size < 200) changed.add("$name/${base.relativize(f)} (${a.size()})${if (a.isSymbolicLink) " a link" else ""}")
                        if (!all && steam.size < 20 && (n.startsWith("steam_api") || n.startsWith("steamclient") || n == "steam_appid.txt")) steam.add("$name/${base.relativize(f)} (${a.size()})")
                        return FileVisitResult.CONTINUE
                    }
                    override fun visitFileFailed(f: Path, e: IOException) = FileVisitResult.CONTINUE
                    override fun postVisitDirectory(d: Path, e: IOException?) = FileVisitResult.CONTINUE
                })
            }
        }
        for (u in File(windows, "users").listFiles().orEmpty().filter { it.isDirectory }) for (n in listOf("AppData", "Documents", "Saved Games")) look(File(u, n), "users/${u.name}/$n", 9, true) { d, _ -> d.fileName.toString().lowercase() !in others }
        home?.let { h -> look(h, "game", 6, true) { d, n -> near(d, n) }; look(h, "game", 8, false) { _, _ -> true } }
        return "== Written during this start\n${changed.joinToString("\n").ifEmpty { "nothing" }}\n\n== Steam's parts beside the game\n${steam.joinToString("\n").ifEmpty { "none" }}\n"
    }

    /** Logs written since [since], the newest first. [windows]: the game's drive_c; [home]: where the game lies. */
    fun find(windows: File, home: File?, since: Long): List<File> {
        val user = File(windows, "users/steamuser")
        val all = listOf("AppData", "Documents", "Saved Games").flatMap { walk(File(user, it), 9, since) { d, _ -> d.fileName.toString().lowercase() !in others } } +
            // Beside the program only where logs are usual; a game can have a hundred thousand files.
            (home?.let { walk(it, 6, since) { d, n -> near(d, n) } } ?: emptyList())
        return all.distinctBy { it.path }.sortedByDescending { it.lastModified() }.take(MANY)
    }

    /** Copies them into [dir]. What is no plain text stays where it is: it could not be cleaned. */
    fun bring(windows: File, home: File?, since: Long, dir: File) {
        dir.listFiles().orEmpty().filter { it.name.startsWith(NAME) }.forEach { it.delete() }
        for (f in find(windows, home, since)) runCatching {
            val text = read(f) ?: return@runCatching
            val base = NAME + f.name.replace(Regex("[^\\p{L}\\p{N} ._-]"), "_").take(80)
            val to = generateSequence(1) { it + 1 }.map { File(dir, if (it == 1) base else base.replaceAfterLast('.', "$it." + base.substringAfterLast('.')).replace(".$it.", "-$it.")) }.first { !it.exists() }
            to.writeText("${f.path.removePrefix(windows.path)}\n\n$text"); to.setLastModified(f.lastModified())
        }
        runCatching { File(dir, FILES).writeText(traces(windows, home, since)) }
    }

    /** Null when it is not text. Of a very large one the beginning and the end. */
    fun read(f: File): String? {
        val size = f.length()
        val b = java.io.RandomAccessFile(f, "r").use { r ->
            if (size <= MOST) ByteArray(size.toInt()).also { r.readFully(it) }
            else {
                // Even places, or two-byte text would come apart.
                val head = ByteArray(HEAD.toInt()).also { r.readFully(it) }; val rest = ByteArray((MOST - HEAD).toInt()); r.seek((size - rest.size) and 1L.inv()); val n = r.read(rest)
                val wide = head[0] == 0xFF.toByte() && head[1] == 0xFE.toByte()
                head + "\n\n[... ${(size - MOST) / 1024} KB left out here ...]\n\n".toByteArray(if (wide) Charsets.UTF_16LE else Charsets.UTF_8) + rest.copyOf(maxOf(n, 0))
            }
        }
        val text = if (b.size > 1 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte()) String(b, 2, b.size - 2, Charsets.UTF_16LE) else if (b.any { it == 0.toByte() }) return null else String(b, Charsets.UTF_8)
        return text.takeIf { t -> t.isNotBlank() && t.count { it == '\uFFFD' } <= t.length / 50 }
    }

    const val NAME = "game-"
    private const val FILES = "game-files.txt"
}
