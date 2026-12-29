package com.directgames.retro

import android.os.Environment
import com.directgames.core.Archive
import com.directgames.core.Saves
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipFile

/** What old consoles' games have saved, by console and game, and backups of it beside those of the other games. */
object RetroSaves {
    /** A place a game was saved in from our menu; "auto" is where it was left. */
    class Slot(val name: String, val file: File, val picture: File)

    /** One game's saves, or with an empty [name] what a console keeps for all its games, such as memory cards. */
    class Lot(val console: Console, val name: String, val files: Map<String, File>, val slots: List<Slot>) {
        val shared get() = name.isEmpty()
        val title get() = if (shared) SHARED else if (console.id == "arcade" || console.id == "neogeo") Titles.arcade(name) else Titles.tidy(name)
        val date get() = (files.values + slots.map { it.file }).maxOfOrNull { it.lastModified() } ?: 0L
        internal val states get() = slots.flatMap { s -> listOf(s.file, s.picture) }.filter { it.isFile }.associateBy { "states/${it.name}" }
    }

    const val SHARED = "Memory cards and shared saves"
    private const val KEEP = 5
    private const val AUTO = " auto"
    internal var root: File? = null
    private val home get() = root ?: File(Environment.getExternalStorageDirectory(), "DirectGames")
    private fun saves(c: Console) = File(home, "Retro/saves/${c.id}")
    private fun states(c: Console) = File(home, "Retro/states/${c.id}")
    private fun clean(s: String) = s.replace(Regex("[^\\p{L}\\p{N} ._()-]"), "").trim(' ', '.')

    /** What engines write beside saves: their caches, logs and own files. */
    private val skip = Regex("""(^|/)(Cache|Logs|Shaders|ScreenShots|Load|Config|Dump|flash0|textures|cfg)(/|$)|(^|/)(\.nomedia|fst\.bin|uid\.sys|SRAM\.raw)$|\.(ini|log|new|tmp)$""", RegexOption.IGNORE_CASE)
    /** Files named after a game. All others belong to the console. */
    private val own = Regex("""^(.+?)(\.\d)?\.(srm|rtc|sav|eep|sra|fla|mpk|smpc|bcr|bkr|nv|fs|hi)$""", RegexOption.IGNORE_CASE)
    private val slot = Regex("""^(.+)\.(\d|auto)$""")

    fun all(c: Console): List<Lot> {
        val files = sortedMapOf<String, MutableMap<String, File>>(); val slots = HashMap<String, MutableList<Slot>>()
        val from = saves(c)
        fun walk(d: File) {
            for (f in d.listFiles().orEmpty()) {
                val name = f.relativeTo(from).path
                if (Files.isSymbolicLink(f.toPath()) || skip.containsMatchIn(name)) continue
                if (f.isDirectory) walk(f) else if (f.length() > 0) files.getOrPut(own.find(f.name)?.groupValues?.get(1) ?: "") { sortedMapOf() }["saves/$name"] = f
            }
        }
        walk(from)
        for (f in states(c).listFiles().orEmpty()) slot.find(f.name)?.let { m -> if (f.isFile) slots.getOrPut(m.groupValues[1]) { ArrayList() } += Slot(m.groupValues[2], f, File(f.path + ".jpg")) }
        return (files.keys + slots.keys).distinct().map { n -> Lot(c, n, files[n].orEmpty(), slots[n].orEmpty().sortedBy { it.name }) }.sortedWith(compareBy({ !it.shared }, { it.title.lowercase() }))
    }

    /** Consoles with something saved, also as a backup only, and for how many games. */
    fun consoles(): List<Pair<Console, Int>> = Consoles.all.mapNotNull { c ->
        val now = all(c); val kept = backed(c)
        if (now.isEmpty() && kept.isEmpty()) null else c to (now.filter { !it.shared }.map { clean(it.name) } + kept.filter { it != clean(SHARED) }).distinct().size
    }

    // ---- backups

    private fun folder(c: Console) = File(home, "Saves/Retro/${clean(c.title)}")
    private fun folder(l: Lot) = File(folder(l.console), clean(l.name.ifEmpty { SHARED }))
    private fun backed(c: Console) = folder(c).listFiles().orEmpty().filter { d -> d.isDirectory && d.listFiles().orEmpty().any { it.extension == "zip" } }.map { it.name }
    /** [all] and what is there only as a backup. */
    fun listed(c: Console): List<Lot> { val now = all(c); val have = now.map { folder(it).name }.toSet(); return now + backed(c).filter { it !in have }.map { Lot(c, if (it == clean(SHARED)) "" else it, emptyMap(), emptyList()) } }
    /** By its folder, as a name that comes from there lacks some signs. */
    fun again(l: Lot): Lot = all(l.console).firstOrNull { folder(it) == folder(l) } ?: Lot(l.console, l.name, emptyMap(), emptyList())

    fun list(l: Lot): List<Saves.Backup> = folder(l).listFiles().orEmpty().filter { it.extension == "zip" }.map { Saves.Backup(it, it.nameWithoutExtension.endsWith(AUTO)) }.sortedByDescending { it.date }

    /** Null when there is nothing, or for an [automatic] one nothing new. Those leave out saved states, which are large. */
    @Synchronized fun backUp(l: Lot, automatic: Boolean): Saves.Backup? {
        val files = if (automatic) l.files else l.files + l.states
        if (files.isEmpty()) return null
        val mark = files.entries.joinToString("\n") { (n, f) -> "$n ${f.length()} ${f.lastModified()}" }.hashCode().toString(16) + "-" + files.size
        if (automatic && list(l).any { b -> runCatching { ZipFile(b.file).use { it.comment } }.getOrNull() == mark }) return null
        val dir = folder(l).apply { mkdirs() }; val stamp = SimpleDateFormat("yyyy-MM-dd HH-mm-ss", Locale.US).format(Date())
        val to = File(dir, stamp + (if (automatic) AUTO else "") + ".zip"); val temp = File(dir, "$stamp.tmp")
        try { Saves.write(files, mark, temp); if (!temp.renameTo(to)) throw IOException("The backup could not be written") } finally { temp.delete() }
        if (automatic) list(l).filter { it.automatic }.drop(KEEP).forEach { it.file.delete() }
        return Saves.Backup(to, automatic)
    }

    /** After [g] was played: its own saves and its console's. */
    fun played(g: RetroGame) { for (l in all(g.system)) if (l.shared || l.name == g.plain) backUp(l, automatic = true) }

    /** What is there now is backed up first, so this can be undone. */
    @Synchronized fun restore(l: Lot, backup: File) {
        val now = again(l)
        ZipFile(backup).use { z ->
            // Everything is checked before anything is touched.
            val plan = z.entries().asSequence().filter { !it.isDirectory }.map { e ->
                val base = when { e.name.startsWith("saves/") -> saves(l.console); e.name.startsWith("states/") -> states(l.console); else -> throw Archive.Bad("Not a DirectGames backup") }
                e to (Archive.place(base, e.name.substringAfter("/")) ?: throw Archive.Bad("Not a DirectGames backup"))
            }.toList()
            if (plan.isEmpty()) throw Archive.Bad("The backup is empty")
            backUp(now, automatic = false)
            if (plan.any { it.first.name.startsWith("saves/") }) now.files.values.forEach { it.delete() }
            if (plan.any { it.first.name.startsWith("states/") }) now.states.values.forEach { it.delete() }
            for ((e, f) in plan) { f.parentFile?.mkdirs(); z.getInputStream(e).use { i -> f.outputStream().use { i.copyTo(it, 1 shl 16) } }; f.setLastModified(e.time) }
        }
    }

    /** A last backup stays. */
    @Synchronized fun delete(l: Lot) { val now = again(l); backUp(now, automatic = false); (now.files + now.states).values.forEach { it.delete() } }
    fun delete(s: Slot) { s.file.delete(); s.picture.delete() }
}
