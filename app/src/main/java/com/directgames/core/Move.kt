package com.directgames.core

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.directgames.ports.Ports
import com.directgames.stores.Downloads
import com.directgames.stores.LoadService
import com.directgames.stores.Stopped
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/**
 * Takes an installed game to another storage. The old copy is whole and in use until the new one has been compared with
 * it and stands in the library; only then it is deleted. Until then the new one has another name.
 */
object Move {
    class Job(val game: GameEntry, val from: File, val to: File) {
        var done by mutableLongStateOf(0); internal set
        /** 0 until the files have been counted. */
        var total by mutableLongStateOf(0); internal set
        var says by mutableStateOf<String?>(null); internal set
        val part get() = if (total > 0) (done.toDouble() / total).toFloat().coerceIn(0f, 1f) else 0f
        @Volatile internal var stopped = false
        fun stop() { stopped = true }
    }

    /** One at a time. */
    var current by mutableStateOf<Job?>(null); internal set
    /** Told at the end: the game as it is now, and what went wrong. */
    var ended: ((GameEntry, String?) -> Unit)? = null

    /** The message is for the user. */
    internal class Bad(message: String) : IOException(message)

    private const val HALF = ".moving"
    /** Lies in the new copy until the library names it. */
    internal const val MARK = ".directgames-moving"
    private val note get() = File(Paths.files, "stores/moving.json")
    private val main by lazy { Handler(Looper.getMainLooper()) }

    // ---- what stands against it

    /** The screens games are played on, and which game that is. */
    val screens = ConcurrentHashMap<Any, String>()
    fun plays(game: GameEntry) = game.id in screens.values || Runner.lives(game)
    fun moves(id: String) = current?.game?.id == id

    /** Begins to take [game] to the storage [volume]. Answers what stands against it. */
    @Synchronized fun start(context: Context, game: GameEntry, volume: File): String? {
        if (current != null) return "Another game is being moved"
        val from = Downloads.ours(game) ?: return "That did not work"
        val to = File(volume, "DirectGames/Games/" + from.name)
        if (from == to) return "That did not work"
        if (plays(game)) return "Close the game first"
        if (Downloads.items.any { it.folder == from && it.state in setOf(Downloads.State.LOADING, Downloads.State.WAITING) }) return "The game is being loaded"
        if (to.exists()) return "A folder of this name is there already"
        val j = Job(game, from, to).also { current = it }
        val app = context.applicationContext
        app.startForegroundService(Intent(app, LoadService::class.java))
        thread(name = "move") {
            val r = runCatching { run(j) }.onFailure { if (it !is Stopped) android.util.Log.w("DirectGames", "move", it) }
            main.post {
                current = null
                val now = Library.load().firstOrNull { it.id == game.id }
                if (now != null) ended?.invoke(now, r.exceptionOrNull()?.let { e -> if (e is Stopped) null else if (e is Bad) e.message else if ("ENOSPC" in e.message.orEmpty()) "Not enough space" else "That did not work" })
                main.postDelayed({ if (current == null && !Downloads.busy && !Ports.busy && !Updates.loading && !MacImage.busy) app.stopService(Intent(app, LoadService::class.java)) }, 1500)
            }
        }
        return null
    }

    private fun run(j: Job) {
        note.parentFile!!.mkdirs()
        note.writeText(JSONObject().put("from", j.from.path).put("to", j.to.path).toString())
        val parent = j.to.parentFile!!
        if (!parent.isDirectory && !parent.mkdirs()) throw Bad("That did not work")
        carry(j.from, j.to, j.game.exe.removePrefix(j.from.path + "/"), { Downloads.free(parent) }, runCatching { StatFs(parent.path).blockSizeLong }.getOrDefault(4096), { !j.stopped }, { d, all -> j.done = d; j.total = all }, { j.says = it }) {
            runCatching { Library.change(j.game.id) { moved(it, j.from, j.to) } }
            Library.load().firstOrNull { it.id == j.game.id }?.exe?.startsWith(j.to.path + "/") == true
        }
        Downloads.moved(j.from, j.to)
        j.says = "Deleting old files"
        // Noted there, so that an interrupted deletion goes on at the next start.
        runCatching { Downloads.wipe(j.from) }.onFailure { android.util.Log.w("DirectGames", "old copy", it) }
        note.delete()
    }

    /** At the app's start: a move that was interrupted leaves one whole game, in the place the library names. */
    fun tidy() {
        if (current != null) return
        val (from, to) = runCatching { JSONObject(note.readText()).let { File(it.getString("from")) to File(it.getString("to")) } }.getOrNull() ?: return
        // The card may be out just now.
        if (to.parentFile?.isDirectory != true) return
        val games = Library.load()
        fun named(d: File) = games.any { it.exe.startsWith(d.path + "/") }
        if (tidy(from, to, named(from), named(to)) { if (Downloads.made(it)) Downloads.wipe(it) }) note.delete()
    }

    internal fun tidy(from: File, to: File, old: Boolean, new: Boolean, wipe: (File) -> Unit): Boolean {
        val parent = to.parentFile!!
        Wipe.folder(File(parent, to.name + HALF), parent)
        // The library could not be read: nothing more is known.
        if (!old && !new) return false
        val mark = File(to, MARK)
        if (new) { mark.delete(); if (!old && from.isDirectory) wipe(from) } else if (mark.isFile) Wipe.folder(to, parent)
        return true
    }

    // ---- the work

    /** A folder's files with their sizes, its folders and its links, by their paths in it. Nothing is followed. */
    internal data class Tree(val files: Map<String, Long>, val folders: Set<String>, val links: Map<String, String>) { val bytes get() = files.values.sum() }

    internal fun look(dir: File): Tree {
        val files = LinkedHashMap<String, Long>(); val folders = LinkedHashSet<String>(); val links = LinkedHashMap<String, String>()
        val top = dir.toPath()
        // What cannot be read ends it (SimpleFileVisitor throws).
        Files.walkFileTree(top, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(d: Path, a: BasicFileAttributes): FileVisitResult { if (d != top) folders += top.relativize(d).toString(); return FileVisitResult.CONTINUE }
            override fun visitFile(f: Path, a: BasicFileAttributes): FileVisitResult {
                val name = top.relativize(f).toString()
                if (a.isSymbolicLink) links[name] = Files.readSymbolicLink(f).toString()
                else if (a.isRegularFile) { if (name != MARK) files[name] = a.size() }
                else throw Bad("That did not work")
                return FileVisitResult.CONTINUE
            }
        })
        return Tree(files, folders, links)
    }

    /**
     * Copies [from] to [to], compares, and has the library name it with [enter], which says whether it does. [exe]: the
     * program's path in it. Whatever goes wrong before that, the old copy is as it was and nothing of the new one is left.
     */
    internal fun carry(from: File, to: File, exe: String?, free: () -> Long, block: Long, go: () -> Boolean, at: (Long, Long) -> Unit, says: (String?) -> Unit, enter: () -> Boolean) {
        val parent = to.parentFile!!
        val half = File(parent, to.name + HALF)
        if (Files.exists(to.toPath(), LinkOption.NOFOLLOW_LINKS)) throw Bad("A folder of this name is there already")
        Wipe.folder(half, parent)
        try {
            val tree = look(from)
            at(0, tree.bytes)
            // On a card every file takes whole blocks.
            if (free() < tree.bytes + tree.files.size * block + SPARE) throw Bad("Not enough space")
            copy(from, half, tree, go) { at(it, tree.bytes) }
            says("Checking files")
            // The small files all together, before the old copy goes.
            runCatching { ProcessBuilder("sync").start().waitFor() }
            compare(from, half, tree, exe, go)
            if (!go()) throw Stopped()
            if (!half.renameTo(to)) throw Bad("That did not work")
        } catch (e: Throwable) { runCatching { Wipe.folder(half, parent) }; throw e }
        if (!enter()) { Wipe.folder(to, parent); throw Bad("That did not work") }
        File(to, MARK).delete()
    }

    private const val SPARE = 64L shl 20

    private fun copy(from: File, to: File, tree: Tree, go: () -> Boolean, at: (Long) -> Unit) {
        if (!to.mkdirs()) throw Bad("That did not work")
        File(to, MARK).writeText("")
        for (d in tree.folders) File(to, d).let { if (!it.isDirectory && !it.mkdirs()) throw Bad("That did not work") }
        // A link stays what it is; where a storage knows none, the game stays where it is. One to its own old place would lead nowhere.
        for ((name, target) in tree.links) { if (target.startsWith(from.path)) throw Bad("That did not work"); Files.createSymbolicLink(File(to, name).toPath(), java.nio.file.Paths.get(target)) }
        val b = ByteArray(1 shl 20)
        var done = 0L
        for (name in tree.files.keys) {
            val f = File(from, name); val t = File(to, name)
            if (Files.isSymbolicLink(f.toPath())) throw Bad("The copy is not the same")
            f.inputStream().use { i -> java.io.FileOutputStream(t).use { o ->
                var own = 0L
                while (true) {
                    if (!go()) throw Stopped()
                    val n = i.read(b)
                    if (n < 0) break
                    o.write(b, 0, n); own += n; done += n; at(done)
                }
                if (own > LARGE) o.fd.sync()
            } }
            t.setLastModified(f.lastModified())
        }
    }

    private const val LARGE = 8L shl 20
    private const val PIECE = 64 shl 10

    /**
     * Both have the same files, folders and links; the program is the same throughout, and every other file at its start,
     * in its middle and at its end.
     */
    internal fun compare(from: File, to: File, tree: Tree, exe: String?, go: () -> Boolean) {
        if (look(from) != tree || look(to) != tree) throw Bad("The copy is not the same")
        val a = ByteArray(PIECE); val b = ByteArray(PIECE)
        for ((name, size) in tree.files) {
            if (!go()) throw Stopped()
            RandomAccessFile(File(from, name), "r").use { x -> RandomAccessFile(File(to, name), "r").use { y ->
                fun same(at: Long): Boolean {
                    val n = minOf(PIECE.toLong(), size - at).toInt()
                    x.seek(at); y.seek(at); x.readFully(a, 0, n); y.readFully(b, 0, n)
                    return (0 until n).all { a[it] == b[it] }
                }
                val places = if (name == exe || size <= 3 * PIECE) (0L until size step PIECE.toLong()) else listOf(0L, size / 2, size - PIECE)
                if (!places.all(::same)) throw Bad("The copy is not the same")
            } }
        }
    }

    /** [g] with everything that names the folder [from] naming [to]. */
    internal fun moved(g: GameEntry, from: File, to: File): GameEntry {
        fun path(s: String) = if (s == from.path || s.startsWith(from.path + "/")) to.path + s.removePrefix(from.path) else s
        // In what the user has typed it may stand as Windows writes it, too.
        fun text(s: String) = listOf(from.path to to.path, WindowsFolder.path(from) to WindowsFolder.path(to)).fold(s) { t, (a, b) -> Regex(Regex.escape(a) + "(?=[/\\\\\"]|$)", RegexOption.MULTILINE).replace(t) { b } }
        return g.copy(exe = path(g.exe), saveFolder = g.saveFolder?.let(::path), clip = g.clip?.let(::path), origin = g.origin?.let { o -> o.copy(options = o.options.mapValues { path(it.value) }) }, arguments = text(g.arguments), variables = text(g.variables))
    }
}
