package com.directgames.retro

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.directgames.core.GameEntry
import com.directgames.core.Library
import com.directgames.core.Paths
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** A game found in one of the user's folders. [discs]: all of its discs, when there are several. */
data class RetroGame(val id: String, val console: String, val name: String, val file: String, val discs: List<String> = emptyList(), val played: Long = 0) {
    val system get() = Consoles.of(console)!!
    /** The file's name without its ending: what its pictures and saves are called. */
    val plain get() = File(file).name.substringBeforeLast('.')
    val cover get() = File(File(Paths.covers, "retro"), "$id.jpg")
}

/** The user's folders with games for old consoles, what is in them, and the choices for each. */
object RetroGames {
    /** [console]: null = a folder with a folder for each console in it. */
    data class Folder(val path: String, val console: String? = null)

    private val home get() = File(Paths.files, "retro").apply { mkdirs() }
    private val foldersFile get() = File(home, "folders.json")
    private val gamesFile get() = File(home, "games.json")
    private val choicesFile get() = File(home, "choices.json")
    val engines get() = File(home, "engines").apply { mkdirs() }
    /** What engines read: console files, and what they bring along themselves. */
    val system get() = File(home, "system").apply { mkdirs() }
    val unpacked get() = File(home, "unpacked").apply { mkdirs() }
    /** Where the user can get at them. */
    private val shared get() = File(android.os.Environment.getExternalStorageDirectory(), "DirectGames/Retro")
    fun saves(console: String) = File(shared, "saves/$console").apply { mkdirs() }.takeIf { it.isDirectory } ?: File(home, "saves/$console").apply { mkdirs() }
    fun states(console: String) = File(shared, "states/$console").apply { mkdirs() }.takeIf { it.isDirectory } ?: File(home, "states/$console").apply { mkdirs() }

    var folders by mutableStateOf<List<Folder>>(emptyList()); private set
    var games by mutableStateOf<List<RetroGame>>(emptyList()); private set
    /** The folder being looked through at the moment. */
    var looking by mutableStateOf<String?>(null); internal set
    /** Folders whose console nobody can tell: the user is asked. */
    var unknown by mutableStateOf<List<File>>(emptyList())
    /** Files of the consoles that are here, by name ("scph5501.bin"). */
    var bios by mutableStateOf<Set<String>>(emptySet()); private set
    /** Goes up when a cover has come. */
    var art by mutableStateOf(0); internal set

    private fun write(f: File, text: String) { val part = File(f.path + ".new"); part.writeText(text); part.renameTo(f) }

    /** The lists that come with the app: arcade names, and what the engines can be set to. */
    fun open(c: android.content.Context) {
        val assets = c.applicationContext.assets
        Titles.names = { assets.open("arcade.txt").use { it.reader().readText() } }
        bundled = { id -> runCatching { assets.open("engines/$id.json").use { it.reader().readText() } }.getOrNull() }
        open()
    }
    private var bundled: (String) -> String? = { null }

    @Synchronized internal fun open() {
        folders = runCatching { JSONArray(foldersFile.readText()).let { a -> (0 until a.length()).map { a.getJSONObject(it) }.map { Folder(it.getString("path"), it.optString("console").ifEmpty { null }) } } }.getOrDefault(emptyList())
        games = runCatching { JSONArray(gamesFile.readText()).let { a -> (0 until a.length()).map { read(a.getJSONObject(it)) }.filter { Consoles.of(it.console) != null } } }.getOrDefault(emptyList())
        there()
    }
    private fun read(o: JSONObject) = RetroGame(o.getString("id"), o.getString("console"), o.getString("name"), o.getString("file"), o.optJSONArray("discs").let { a -> if (a == null) emptyList() else (0 until a.length()).map { a.getString(it) } }, o.optLong("played"))
    private fun keep() = write(gamesFile, JSONArray(games.map { g -> JSONObject().put("id", g.id).put("console", g.console).put("name", g.name).put("file", g.file).apply { if (g.discs.isNotEmpty()) put("discs", JSONArray(g.discs)); if (g.played > 0) put("played", g.played) } }).toString())
    private fun keepFolders() = write(foldersFile, JSONArray(folders.map { f -> JSONObject().put("path", f.path).apply { f.console?.let { put("console", it) } } }).toString())

    @Synchronized fun played(id: String) { games = games.map { if (it.id == id) it.copy(played = System.currentTimeMillis()) else it }; keep() }

    fun there() { bios = Consoles.all.flatMap { c -> c.bios.filter { at(it) != null }.map { it.name } }.toSet() }
    /** Where [b] lies, if it does. */
    fun at(b: Bios): File? = if (b.name.endsWith("/*")) File(system, b.name.dropLast(2)).listFiles().orEmpty().firstOrNull { it.length() == b.size } else File(system, b.name).takeIf { it.isFile }
    /** What the console cannot do without and what is not here. */
    fun missing(c: Console) = c.bios.filter { it.needed && it.name !in bios }

    // ---- looking through folders

    fun add(path: File, console: Console? = null) = synchronized(this) {
        val own = console ?: Consoles.named(path.name)
        folders = folders.filter { it.path != path.path } + Folder(path.path, own?.id)
        keepFolders()
    }
    @Synchronized fun remove(f: Folder) { folders = folders - f; keepFolders(); games = games.filter { g -> folders.any { inside(g.file, it.path) } }; keep() }
    private fun inside(file: String, folder: String) = file.startsWith(folder.trimEnd('/') + "/")

    /** Looks through all folders again. Takes a moment, a card is slow. */
    fun look() {
        if (looking != null) return
        looking = ""
        try {
            val found = LinkedHashMap<String, RetroGame>()
            val strangers = ArrayList<File>()
            for (f in folders) {
                val root = File(f.path)
                // A card that is not in the phone at the moment: its games stay.
                if (!root.isDirectory) { games.filter { inside(it.file, f.path) }.forEach { found[it.id] = it }; continue }
                val c = Consoles.of(f.console)
                if (c != null) { looking = root.name; for (g in inOne(root, c)) found.putIfAbsent(g.id, g); collect(root, listOf(c)); continue }
                for (d in root.listFiles().orEmpty().filter { it.isDirectory && !it.name.startsWith(".") }.sortedBy { it.name.lowercase() }) {
                    looking = d.name
                    val own = Consoles.named(d.name) ?: folders.firstOrNull { it.path == d.path }?.let { Consoles.of(it.console) } ?: guess(d)
                    if (own != null) { for (g in inOne(d, own)) found.putIfAbsent(g.id, g); collect(d, listOf(own)) }
                    else if (d.name.lowercase() in SHARED) collect(d, Consoles.all)
                    else if (d.name.lowercase() !in NOT_GAMES && holds(d)) strangers += d
                }
                collect(root, Consoles.all, deep = false)
            }
            val was = games.associateBy { it.id }
            synchronized(this) { games = found.values.map { g -> was[g.id]?.let { g.copy(played = it.played) } ?: g }.sortedBy { it.name.lowercase() }; keep() }
            unknown = strangers.filter { d -> folders.none { it.path == d.path } }
            there()
        } finally { looking = null }
    }

    private val SHARED = setOf("bios", "system", "firmware")
    private val NOT_GAMES = SHARED + setOf("saves", "states", "savestates", "savefiles", "images", "videos", "media", "manuals", "covers", "boxart", "cheats", "screenshots", "downloaded_images", "downloaded_media", "switch", "ps3", "ps4", "psvita", "vita", "wiiu", "xbox", "xbox360", "3ds", "n3ds", "windows", "pc", "ports", "scummvm", "dos", "sega")

    /** Endings only one console has. */
    private val telling: Map<String, Console> = Consoles.all.flatMap { c -> c.files.map { it to c } }.groupBy({ it.first }, { it.second }).filterValues { it.size == 1 }.mapValues { it.value[0] }
    private fun guess(d: File): Console? = d.listFiles().orEmpty().filter { it.isFile }.mapNotNull { telling[it.extension.lowercase()] }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
    private fun holds(d: File) = d.listFiles().orEmpty().any { f -> f.isFile && f.extension.lowercase().let { e -> e == "zip" || e == "7z" || Consoles.all.any { e in it.files } } }

    /** The games of one console: also those that lie in a folder of their own. */
    internal fun inOne(root: File, c: Console): List<RetroGame> {
        val files = ArrayList<File>()
        fun walk(d: File, left: Int) {
            for (f in d.listFiles().orEmpty()) when {
                f.name.startsWith(".") -> {}
                f.isDirectory -> if (left > 0 && f.name.lowercase() !in NOT_GAMES) walk(f, left - 1)
                f.extension.lowercase().let { it in c.files || c.zipped && (it == "zip" || it == "7z") } && !f.name.endsWith(".part") -> files += f
            }
        }
        walk(root, 2)
        // Parts of a game that has a list of its own are not games.
        val parts = HashSet<String>()
        for (f in files) when (f.extension.lowercase()) {
            "cue", "gdi", "toc" -> parts += runCatching { mentioned(f) }.getOrDefault(emptyList())
            "m3u" -> parts += runCatching { f.readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.map { File(f.parentFile, it).path } }.getOrDefault(emptyList())
            "ccd" -> parts += File(f.parentFile, f.nameWithoutExtension + ".img").path
        }
        val own = c.bios.map { it.name.substringAfterLast('/').lowercase() }.toSet()
        val single = files.filter { it.path !in parts && it.name.lowercase() !in own && !(it.extension.lowercase() in setOf("zip", "7z") && it.nameWithoutExtension.lowercase() in ARCADE_PARTS) }
        return single.groupBy { it.parent + "/" + DISC.replace(it.name.substringBeforeLast('.'), "").trim() }.values.map { all ->
            val set = all.sortedBy { it.name.lowercase() }
            val f = set.first()
            val plain = f.name.substringBeforeLast('.')
            RetroGame(id(f.path), c.id, if (c.id == "arcade" || c.id == "neogeo") Titles.arcade(plain) else Titles.tidy(plain), f.path, if (set.size > 1 && DISC.containsMatchIn(plain)) set.map { it.path } else emptyList())
        }.let { games ->
            // Two files that differ in more than the disc are two games.
            games + single.groupBy { it.parent + "/" + DISC.replace(it.name.substringBeforeLast('.'), "").trim() }.values.filter { it.size > 1 && !DISC.containsMatchIn(it[0].name) }.flatMap { it.sortedBy { f -> f.name.lowercase() }.drop(1) }.map { f -> RetroGame(id(f.path), c.id, Titles.tidy(f.nameWithoutExtension), f.path) }
        }
    }
    private val DISC = Regex("\\s*[(\\[](?:Disc|Disk|CD|Side)\\s*([0-9A-D]+)(?:\\s*of\\s*\\d+)?[)\\]]", RegexOption.IGNORE_CASE)
    /** Files other arcade games need, no games themselves. */
    private val ARCADE_PARTS = setOf("neogeo", "qsound", "pgm", "cpzn1", "cpzn2", "cvs", "decocass", "isgsm", "midssio", "nmk004", "skns", "stvbios", "ym2608", "konamigx", "coh1000c", "coh3002c", "awbios", "naomi", "hod2bios", "bubsys", "cchip", "namcoc69", "namcoc70", "namcoc75", "fdsbios", "channelf", "msx", "spectrum", "spec128")

    internal fun mentioned(f: File): List<String> = f.readLines().mapNotNull { l ->
        if (f.extension.equals("gdi", true)) Regex("^\\s*\\d+\\s+\\d+\\s+\\d+\\s+\\d+\\s+(?:\"([^\"]+)\"|(\\S+))").find(l)?.let { m -> m.groupValues[1].ifEmpty { m.groupValues[2] } }
        else Regex("^\\s*(?:FILE|DATAFILE)\\s+(?:\"([^\"]+)\"|(\\S+))", RegexOption.IGNORE_CASE).find(l)?.let { m -> m.groupValues[1].ifEmpty { m.groupValues[2] } }
    }.map { File(f.parentFile, it).path }

    internal fun id(path: String) = "r" + MessageDigest.getInstance("SHA-1").digest(path.toByteArray()).take(8).joinToString("") { "%02x".format(it) }

    // ---- the consoles' own files

    private fun md5(f: File) = MessageDigest.getInstance("MD5").let { m -> f.inputStream().use { i -> val b = ByteArray(1 shl 16); while (true) { val n = i.read(b); if (n < 0) break; m.update(b, 0, n) } }; m.digest().joinToString("") { "%02x".format(it) } }

    /** Takes over what [consoles] need from a folder: known by its name, or whatever it is called by what is in it. */
    private fun collect(root: File, consoles: List<Console>, deep: Boolean = true) {
        val want = consoles.flatMap { it.bios }.filter { at(it) == null }
        if (want.isEmpty()) return
        val files = ArrayList<File>()
        fun walk(d: File, left: Int) { for (f in d.listFiles().orEmpty()) if (f.isDirectory) { if (left > 0 && !f.name.startsWith(".")) walk(f, left - 1) } else if (f.length() in 256..8_388_608L && f.extension.lowercase() in SMALL) files += f; }
        walk(root, if (deep) 3 else 0)
        for (f in files) take(f, want)
    }
    private val SMALL = setOf("bin", "rom", "img", "pce", "bios", "fw", "")

    /** Whether [f] is one of [want]; then it is here from now on. */
    fun take(f: File, want: List<Bios>): Bios? {
        var sum: String? = null
        for (b in want) {
            val any = b.name.endsWith("/*")
            val named = !any && f.name.equals(b.name.substringAfterLast('/'), true) && (b.size == 0L || f.length() == b.size)
            val fits = if (any) f.length() == b.size && ps2(f) else named || b.sums.isNotEmpty() && f.length() <= 4_194_304 && (sum ?: md5(f).also { sum = it }) in b.sums
            if (!fits) continue
            val to = if (any) File(system, b.name.dropLast(2) + "/" + f.name) else File(system, b.name)
            to.parentFile?.mkdirs(); f.copyTo(to, overwrite = true); there()
            return b
        }
        return null
    }
    /** A PlayStation 2's own program names its parts near its beginning. */
    private fun ps2(f: File) = f.inputStream().use { i -> val b = ByteArray(1 shl 20); var n = 0; while (n < b.size) { val k = i.read(b, n, b.size - n); if (k < 0) break; n += k }; String(b, 0, n, Charsets.ISO_8859_1).let { "ROMDIR" in it && "RESET" in it } }

    // ---- choices: of a game, else of its console

    private val choices: JSONObject get() = runCatching { JSONObject(choicesFile.readText()) }.getOrDefault(JSONObject())
    @Synchronized private fun choose(key: String, how: (JSONObject) -> Unit) { val all = choices; val o = all.optJSONObject(key) ?: JSONObject(); how(o); if (o.length() == 0) all.remove(key) else all.put(key, o); write(choicesFile, all.toString()) }

    /** Picture, frames, HUD and controls: the game's, else its console's. */
    fun entry(g: RetroGame): GameEntry {
        val all = choices
        val o = all.optJSONObject(g.id)?.optJSONObject("entry") ?: all.optJSONObject(g.console)?.optJSONObject("entry")
        return (o?.let { runCatching { Library.read(it) }.getOrNull() } ?: GameEntry(g.id, g.name, g.file, limit = 0)).copy(id = g.id, name = g.name, exe = g.file)
    }
    fun keep(g: RetroGame, e: GameEntry, whole: Boolean) { if (whole) { choose(g.console) { it.put("entry", Library.toJson(e)) }; choose(g.id) { it.remove("entry") } } else choose(g.id) { it.put("entry", Library.toJson(e)) } }

    /** Which engine plays it. */
    fun core(g: RetroGame): Core = choices.let { a -> Consoles.cores[a.optJSONObject(g.id)?.optString("core")?.ifEmpty { null } ?: a.optJSONObject(g.console)?.optString("core")] ?: Consoles.cores.getValue(g.system.core) }
    fun core(c: Console): Core = Consoles.cores[choices.optJSONObject(c.id)?.optString("core")] ?: Consoles.cores.getValue(c.core)
    fun core(key: String, core: String?) = choose(key) { if (core == null) it.remove("core") else it.put("core", core) }

    /** An engine's settings where they were changed, [key] = a game or a console. */
    fun settings(key: String, core: Core): Map<String, String> = choices.optJSONObject(key)?.optJSONObject("set:" + core.id)?.let { o -> o.keys().asSequence().associateWith { o.getString(it) } } ?: emptyMap()
    fun set(key: String, core: Core, name: String, value: String?) = choose(key) { o -> val s = o.optJSONObject("set:" + core.id) ?: JSONObject(); if (value == null) s.remove(name) else s.put(name, value); if (s.length() == 0) o.remove("set:" + core.id) else o.put("set:" + core.id, s) }
    fun reset(key: String, core: Core) = choose(key) { it.remove("set:" + core.id) }
    /** All that is handed to the engine at the start. */
    /** What is plugged into [port], by libretro's numbers: for one game, for its console, or what suits the console. */
    fun device(c: Console, core: String, game: String?, port: Int): Int = (game?.let { value(it, "device$port") } ?: value(c.id, "device$port"))?.toIntOrNull() ?: (if (port == 0) c.pad[core] else null) ?: 1
    fun settings(g: RetroGame, core: Core) = core.start + settings(g.console, core) + settings(g.id, core)

    /** Buttons that were put elsewhere: ours to the console's. */
    fun keys(console: String): Map<Int, Int> = choices.optJSONObject(console)?.optJSONObject("keys")?.let { o -> o.keys().asSequence().associate { it.toInt() to o.getInt(it) } } ?: emptyMap()
    fun keys(console: String, ours: Int, theirs: Int?) = choose(console) { o -> val k = o.optJSONObject("keys") ?: JSONObject(); if (theirs == null) k.remove("$ours") else k.put("$ours", theirs); if (k.length() == 0) o.remove("keys") else o.put("keys", k) }
    fun value(key: String, name: String): String? = choices.optJSONObject(key)?.optString(name)?.ifEmpty { null }
    fun value(key: String, name: String, v: String?) = choose(key) { if (v == null) it.remove(name) else it.put(name, v) }

    /** The graphics driver for a console: the user's choice, else ours where it runs; null = the phone's own, with which engines draw as they like. */
    fun driver(c: Console, core: Core): com.directgames.core.Part? = if (core.vulkan) com.directgames.core.Components.chosen(com.directgames.core.PartType.DRIVER, value(c.id, "driver")) else null

    /** What an engine said about its settings when it ran last, so that they can be changed without it. */
    fun about(core: Core): JSONObject? = runCatching { JSONObject(File(home, "about-${core.id}.json").readText()) }.getOrNull() ?: runCatching { bundled(core.id)?.let(::JSONObject) }.getOrNull()
    fun about(core: Core, json: String) = write(File(home, "about-${core.id}.json"), json)
}

/** Names of games as people write them. */
object Titles {
    /** "Legend of Zelda, The - Link's Awakening (USA, Europe) (Rev B)" is "The Legend of Zelda: Link's Awakening". */
    fun tidy(file: String): String {
        var s = file.replace('_', ' ').replace(Regex("\\s*[(\\[][^)\\]]*[)\\]]"), "").replace(Regex("\\s+"), " ").trim()
        s = Regex("^(.+?), (The|A|An|Die|Der|Das|Le|La|Les|El)(?= - |$)").replace(s) { "${it.groupValues[2]} ${it.groupValues[1]}" }
        return s.replaceFirst(" - ", ": ").ifEmpty { file }
    }

    /** Arcade games go by short names; [names] says what they mean: "sf2ce<tab>Street Fighter II' ...". */
    internal var names: () -> String = { "" }
        set(v) { field = v; known = null }
    private var known: Map<String, String>? = null
    private val table get() = known ?: read().also { known = it }
    private fun read(): Map<String, String> = runCatching { names().lineSequence().mapNotNull { l -> l.indexOf('\t').let { if (it > 0) l.substring(0, it) to l.substring(it + 1) else null } }.toMap() }.getOrDefault(emptyMap())
    fun full(short: String): String? = table[short.lowercase()]
    fun arcade(short: String): String = full(short)?.let { it.replace(Regex("\\s*[(\\[][^)\\]]*[)\\]]"), "").substringBefore(" / ").trim().replaceFirst(" - ", ": ") } ?: short
}
