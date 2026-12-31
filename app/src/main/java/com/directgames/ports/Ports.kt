package com.directgames.ports

import android.content.Context
import android.content.Intent
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.directgames.core.AndroidGames
import com.directgames.core.GameEntry
import com.directgames.core.Library
import com.directgames.core.Paths
import com.directgames.core.Updates
import com.directgames.core.Wipe
import com.directgames.core.Words
import com.directgames.stores.Downloads
import com.directgames.stores.Engine
import com.directgames.stores.LoadService
import com.directgames.stores.Offer
import com.directgames.stores.Owned
import com.directgames.stores.Shelf
import com.directgames.stores.Stopped
import com.directgames.stores.StoreId
import com.directgames.stores.objects
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/**
 * Android ports of PC games ("recomps"): apps by others that run with the files of a game the user owns. Here they
 * are found, installed, given those files and opened. The lists are Recompa's and Decomp Buddy's; how it all goes
 * together is DroidDeck's (GPL-3.0, docs/development/recomps.md there).
 */
object Ports {
    var list by mutableStateOf<List<PortCatalog.Port>>(emptyList()); internal set
    var loading by mutableStateOf(false); private set
    /** The user's copies of the game each port needs. */
    var found by mutableStateOf<Map<String, List<PortMatch.Found>>>(emptyMap()); internal set
    var installed by mutableStateOf<Map<String, List<PortApk.Installed>>>(emptyMap()); internal set
    var unfit by mutableStateOf<Set<String>>(emptySet()); private set
    /** Where the game files of each port were put, by [key]. */
    var placed by mutableStateOf<Map<String, String>>(emptyMap()); private set
    /** What went wrong last, by port and kind of work. */
    val problems = androidx.compose.runtime.mutableStateMapOf<String, String>()

    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "ports").apply { isDaemon = true } }
    /** Tests put their own in place. */
    internal var load: (refresh: Boolean, offline: Boolean) -> List<PortCatalog.Port> = { r, o -> PortCatalog.load(r, o) }

    fun open(context: Context) { if (!::app.isInitialized) { app = context.applicationContext; placed = readPlaced() } }

    fun key(port: PortCatalog.Port, need: PortCatalog.DataNeed?) = "${port.id}|${need?.id ?: ""}"

    /** Reads the lists and compares them with the library and the phone. [offline]: only what was read before. */
    fun refresh(force: Boolean = false, offline: Boolean = false) {
        if (loading || !::app.isInitialized) return
        loading = true
        val owned = StoreId.entries.mapNotNull { Shelf.owned[it] }.flatten()
        worker.execute {
            val all = runCatching { load(force, offline) }.onFailure { Log.w("DirectGames", "ports", it) }.getOrDefault(emptyList())
            val index = PortMatch.Index(PortMatch.copies(Library.load(), owned))
            val f = all.associate { it.id to PortMatch.find(it, index) }.filterValues { it.isNotEmpty() }
            val i = scan(all)
            val bad = PortApk.incompatible()
            main.post { if (all.isNotEmpty() || list.isEmpty()) { list = all; found = f; installed = i }; unfit = bad; loading = false }
        }
    }

    private fun scan(all: List<PortCatalog.Port>) = all.associate { it.id to runCatching { PortApk.installed(app, it) }.getOrDefault(emptyList()) }.filterValues { it.isNotEmpty() }

    /** The user is back in the app: one may have been installed or taken off meanwhile. */
    fun look() { val all = list; if (all.isNotEmpty() && ::app.isInitialized) worker.execute { val i = scan(all); val bad = PortApk.incompatible(); main.post { if (list === all) { installed = i; unfit = bad } } } }

    /** The ports of one game. */
    fun of(game: GameEntry): List<PortCatalog.Port> {
        if (game.app != null) return emptyList()
        val copy = PortMatch.Copy(if (game.origin == null && game.steam != null) StoreId.STEAM else game.origin?.store, if (game.origin?.store == StoreId.STEAM) game.origin.app else game.steam?.toString() ?: game.origin?.app, game.title ?: game.name, null, null, game.id)
        val index = PortMatch.Index(listOf(copy))
        return list.filter { PortMatch.find(it, index).isNotEmpty() }
    }

    /** The build to take: the one that is here, else the most used one that runs on this phone. */
    fun build(port: PortCatalog.Port): PortCatalog.Apk? {
        installed[port.id]?.firstOrNull()?.let { i -> (port.apks.firstOrNull { (it.pkg ?: i.pkg) == i.pkg && (i.repo == null || it.repo == i.repo) } ?: port.apks.firstOrNull { it.pkg == i.pkg })?.let { return it } }
        return port.apks.filterNot { it.pkg != null && it.pkg in unfit }.sortedWith(compareBy({ it.beta }, { -it.downloads })).firstOrNull() ?: port.apks.firstOrNull()
    }

    /** A newer release of what is installed, by the same maker. */
    fun update(port: PortCatalog.Port, inst: PortApk.Installed? = installed[port.id]?.firstOrNull()): PortCatalog.Apk? {
        if (inst == null || inst.trust != PortApk.Trust.OK || inst.tag == null) return null
        val apk = port.apks.firstOrNull { (it.pkg ?: inst.pkg) == inst.pkg && (inst.repo == null || it.repo == inst.repo) } ?: return null
        return apk.takeIf { it.tag.isNotEmpty() && PortApk.normalize(it.tag) != PortApk.normalize(inst.tag) }
    }

    // ---- where the files are

    private val placedFile get() = File(Paths.files, "ports/placed.json")
    /** Folders that are being filled; one whose filling broke off does not count as done. */
    private val openFile get() = File(Paths.files, "ports/open.txt")

    private fun readPlaced(): Map<String, String> = runCatching { JSONObject(placedFile.readText()).let { o -> o.keys().asSequence().associateWith { o.getString(it) } } }.getOrDefault(emptyMap())
    private fun write(f: File, text: String) { f.parentFile!!.mkdirs(); val next = File(f.path + ".new"); next.writeText(text); if (!next.renameTo(f)) throw IOException("Not enough space") }
    @Synchronized private fun unfinished(how: (Set<String>) -> Set<String> = { it }): Set<String> { val now = openFile.takeIf { it.isFile }?.readLines().orEmpty().filter { it.isNotEmpty() }.toSet(); return how(now).also { if (it != now) write(openFile, it.joinToString("\n")) } }

    private fun within(a: String, b: String) = a == b || a.startsWith("$b/")

    /** The folder or file that has what [port] needs, null when it is not there or not whole. Reads the disk. */
    fun place(port: PortCatalog.Port, need: PortCatalog.DataNeed?): String? {
        val open = unfinished()
        val partial = { p: String -> open.any { within(p, it) } }
        // What was put there from here is what the user chose; the names in the instructions need not all be in it.
        val known = placed[key(port, need)]?.let(::File)?.takeIf { if (it.isDirectory) PortMatch.holdsGame(it, null, partial) else it.isFile && !partial(it.path) }
        if (known != null) return known.path
        val own = need?.path?.let { PortData.defaultTarget(port, need) }
        val ours = PortData.staging(port, PortData.storageRoot())
        return listOfNotNull(own, ours).firstOrNull { PortMatch.holdsGame(it, need, partial) }?.path ?: File(ours.path + ".zip").takeIf { it.isFile && !partial(it.path) }?.path
    }

    private fun done(key: String, at: String) {
        unfinished { all -> all.filterNot { it == at }.toSet() }
        val now = readPlaced() + (key to at)
        write(placedFile, JSONObject(now).toString())
        main.post { placed = now }
    }

    // ---- work

    /** What a job says while Android asks the user. */
    const val ANDROID = "Waiting for Android"

    enum class Kind { APP, FILES }
    enum class State { WAITING, LOADING, FAILED }

    class Job(val port: PortCatalog.Port, val kind: Kind, val title: String, internal val work: (Job) -> Unit) {
        val id = "port-${kind.name}-${port.id}"
        var state by mutableStateOf(State.WAITING); internal set
        var done by mutableLongStateOf(0); internal set
        var total by mutableLongStateOf(0); internal set
        var speed by mutableLongStateOf(0); internal set
        var says by mutableStateOf<String?>(null); internal set
        @Volatile internal var stop = false
        val part get() = if (total > 0) (done.toDouble() / total).toFloat().coerceIn(0f, 1f) else 0f
        private val seen = ArrayDeque<Pair<Long, Long>>()
        /** The speed is what the last seconds brought. */
        internal fun at(d: Long, t: Long) {
            val now = SystemClock.elapsedRealtime()
            synchronized(seen) {
                if (seen.isEmpty() || now - seen.last().first >= 250) { seen.addLast(now to d); while (seen.size > 2 && now - seen.first().first > 6000) seen.removeFirst() }
                val (from, b) = seen.first()
                if (now - from > 900) speed = (d - b).coerceAtLeast(0) * 1000 / (now - from)
            }
            done = d; total = t
        }
        internal fun check() { if (stop) throw Stopped() }
    }

    val jobs = mutableStateListOf<Job>()
    val current get() = jobs.firstOrNull { it.state == State.LOADING }
    val busy get() = jobs.any { it.state != State.FAILED }
    fun job(port: PortCatalog.Port, kind: Kind) = jobs.firstOrNull { it.port.id == port.id && it.kind == kind && it.state != State.FAILED }

    /** One lane for apps and one for files, so that Android's question about an app holds up no copy. */
    private val lanes = Kind.entries.associateWith { k -> Executors.newSingleThreadExecutor { r -> Thread(r, "ports-${k.name}").apply { isDaemon = true } } }

    private fun add(port: PortCatalog.Port, kind: Kind, title: String, work: (Job) -> Unit) {
        if (job(port, kind) != null) return
        jobs.removeAll { it.port.id == port.id && it.kind == kind }
        problems.remove("${port.id}:$kind")
        val j = Job(port, kind, title, work)
        jobs += j
        app.startForegroundService(Intent(app, LoadService::class.java))
        lanes.getValue(kind).execute {
            var wrong: String? = null
            try {
                j.check(); j.state = State.LOADING
                j.work(j)
            } catch (e: Stopped) { }
            catch (e: InterruptedException) { }
            catch (e: Exception) { if (!j.stop) { Log.w("DirectGames", j.id, e); wrong = e.message ?: "That did not work" } }
            main.post { jobs.remove(j); if (wrong != null) problems["${port.id}:$kind"] = wrong; look(); rest() }
        }
    }

    /** Android wants a service to be up before it is stopped, also when there was next to nothing to do. */
    private fun rest() = main.postDelayed({ if (!busy && !Downloads.busy && !Updates.loading && !com.directgames.core.MacImage.busy && com.directgames.core.Move.current == null) app.stopService(Intent(app, LoadService::class.java)) }, 1500)

    fun stop(j: Job) { j.stop = true; j.says = "Stopping"; thread { Engine.halt(j.id) } }

    /** Gets the app and hands it to Android. */
    fun install(port: PortCatalog.Port, build: PortCatalog.Apk) = add(port, Kind.APP, port.name) { j ->
        // What was loaded before a stop is gone on with, if its sum can tell that it is the same file.
        val dir = File(app.cacheDir, "ports/" + port.id.replace(Regex("[^A-Za-z0-9._-]"), "_")).apply { mkdirs() }
        val sum = build.sha256?.takeIf { Regex("[0-9a-f]{64}").matches(it) }
        val to = File(dir, (sum ?: "app") + if (build.fileName.endsWith(".zip", true)) ".zip" else ".apk")
        for (f in dir.listFiles().orEmpty()) if (f != to || sum == null) f.delete()
        fetch(j, build.url, to, build.size)
        j.says = "Checking files"
        if (sum != null && Updates.sum(to) != sum) { to.delete(); throw PortApk.Refused("The download is damaged") }
        val apk = if (to.name.endsWith(".zip")) PortApk.unzip(to, build.zipEntry, File(dir, "inside.apk"), build.entryPath, build.entrySha256) else to
        j.check()
        j.says = ANDROID
        val pkg = PortApk.install(app, port, build, apk) { j.stop } ?: return@add
        // It stands in the library from now on, with the picture from the list.
        AndroidGames.all(app).firstOrNull { it.id == pkg }?.let { a ->
            AndroidGames.add(app, a)
            Library.load().firstOrNull { it.app == pkg }?.let { g -> if (!g.cover.isFile) runCatching { port.cover?.let { com.directgames.core.Artwork.save(it, g.cover) } } }
        }
        Wipe.folder(dir, app.cacheDir)
        main.post { Downloads.finished?.invoke(Library.load().firstOrNull { it.app == pkg } ?: return@post) }
    }

    private fun fetch(j: Job, url: String, to: File, size: Long) {
        if (size > 0 && Downloads.free(to) < size * 2 - to.length()) throw IOException("Not enough space")
        var tries = 0
        while (size <= 0 || to.length() < size) try {
            j.check()
            val had = if (size > 0) to.length() else 0
            val c = Updates.connect(url, had)
            val whole = if (size > 0) size else c.contentLengthLong
            RandomAccessFile(to, "rw").use { f ->
                if (c.responseCode == 206) f.seek(had) else f.setLength(0)
                val b = ByteArray(1 shl 16)
                c.inputStream.use { i -> while (true) { j.check(); val r = i.read(b); if (r < 0) break; f.write(b, 0, r); tries = 0; j.at(f.filePointer, whole.coerceAtLeast(0)); if (size > 0 && f.filePointer > size) { f.setLength(0); throw PortApk.Refused("The download is damaged") } } }
            }
            if (size <= 0) { if (whole > 0 && to.length() < whole) throw IOException("Download stopped"); return }
            if (to.length() == had && ++tries > 3) throw IOException("Download stopped")
        } catch (e: Stopped) { throw e } catch (e: PortApk.Refused) { throw e }
        catch (e: IOException) { if (++tries > 4) throw IOException("Download stopped", e); Thread.sleep(1000L * tries) }
    }

    fun updateAll() { for (p in list) update(p)?.let { install(p, it) } }

    // ---- game files

    /** Whether a store can load [owned] straight into a port's folder. What Xbox gives cannot be read outside its own places. */
    fun loads(owned: Owned?) = owned != null && owned.store != StoreId.XBOX && owned.store.sells

    /** [owned] in the build a port wants. */
    private fun wanted(owned: Owned, os: String, branch: String) = if (owned.store != StoreId.STEAM) owned else Owned(StoreId.STEAM, JSONObject(owned.json.toString()).put("data", JSONObject().put("os", os).put("branch", branch).put("port", true)))

    fun offer(owned: Owned, os: String, branch: String): Offer = Shelf.store(owned.store).let { s -> val w = wanted(owned, os, branch); val o = s.offer(w); o.own()?.takeIf { l -> o.languages.none { it.on && it.id == l } }?.let { s.offer(w, it) } ?: o }

    class Branch(val name: String, val description: String)
    fun branches(owned: Owned, os: String): List<Branch> = if (owned.store != StoreId.STEAM) emptyList() else (Shelf.store(StoreId.STEAM).ask("branches", JSONObject().put("app", owned.app).put("os", os)) as? JSONArray).objects().map { Branch(it.optString("name"), it.optString("description")) }

    /** The branch a port was made for, if its text names a version one of them is called by: "1.5.12620" is 1_5_12620 and never 1_5_12459. */
    internal fun branchFor(text: String, all: List<Branch>): String? {
        val versions = Regex("(?<![\\d.])\\d+(?:\\.\\d+)+(?!\\d|\\.\\d)").findAll(text).map { it.value.split('.') }.toList()
        for (v in versions.sortedByDescending { it.size }) {
            val find = Regex("(?<![0-9])(?<![0-9][._])${v.joinToString("[._]")}(?![._]?[0-9])")
            all.firstOrNull { it.name != "public" && (find.containsMatchIn(it.name) || find.containsMatchIn(it.description)) }?.let { return it.name }
        }
        return null
    }

    /** [target]: a folder, or an archive in one. */
    private fun begin(target: File, folder: File = target) {
        if (!Environment.isExternalStorageManager()) throw IOException("DirectGames may not write there")
        if (!PortData.canWrite(folder)) throw IOException("The folder cannot be written")
        if (Downloads.items.any { within(it.folder.path, target.path) || within(target.path, it.folder.path) }) throw IOException("Something is loading into this folder")
        unfinished { it.filterNot { o -> within(o, target.path) }.toSet() + target.path }
    }

    /** From the store straight into [target]. */
    fun download(port: PortCatalog.Port, need: PortCatalog.DataNeed?, owned: Owned, offer: Offer, os: String, branch: String, target: File) = add(port, Kind.FILES, files(port)) { j ->
        begin(target)
        target.mkdirs()
        Engine.watch(j.id, object : Engine.Watcher { override fun at(done: Long, total: Long) = j.at(done, total); override fun says(what: String?) { if (!j.stop) j.says = what } })
        try { Shelf.store(owned.store).install(wanted(owned, os, branch), target, offer.languages.firstOrNull { it.on }?.id, offer.extras.filter { it.on }.map { it.id }, j.id) }
        finally { Engine.watch(j.id, null) }
        // What the engine has noted there is no part of the game.
        for (f in target.listFiles().orEmpty()) if (f.name.startsWith(PortData.OURS)) if (f.isDirectory && !java.nio.file.Files.isSymbolicLink(f.toPath())) Wipe.folder(f, target) else f.delete()
        done(key(port, need), target.path)
    }

    /** How [copy] goes about it. What it has brought to [target] is noted, for when it goes on after a stop. */
    fun plan(port: PortCatalog.Port, need: PortCatalog.DataNeed?, source: File, target: File, shape: PortData.Shape, named: List<String>, move: Boolean) =
        PortData.plan(port, need, source, target, shape, named, File(Paths.files, "ports/copies/%08x.json".format(target.path.hashCode())), move)

    /** Copies [source], or only [named] of it. [move]: out of there instead; a game of the library is then taken out, its saves stay as a backup. */
    fun copy(port: PortCatalog.Port, need: PortCatalog.DataNeed?, source: File, target: File, shape: PortData.Shape, named: List<String>, move: Boolean) = add(port, Kind.FILES, files(port)) { j ->
        val plan = plan(port, need, source, target, shape, named, move)
        val game = if (move && plan.only.isEmpty()) Library.load().firstOrNull { it.exe.startsWith(source.path + "/") } else null
        if (Downloads.items.any { it.folder == source }) throw IOException("The game is being loaded")
        j.says = "Checking files"
        val room = PortData.needs(plan, PortData.files(plan) { !j.stop }, go = { !j.stop })
        if (room > 0 && Downloads.free(target) <= room) throw IOException("Not enough space")
        j.check(); j.says = null
        if (shape == PortData.Shape.ZIP) begin(plan.zipFile, plan.zipFile.parentFile!!) else begin(target)
        val at = PortData.copy(plan, { j.stop }) { p -> j.at(p.done, p.total) }
        if (shape == PortData.Shape.ZIP) done(key(port, need), at.path)
        else { unfinished { all -> all.filterNot { it == target.path }.toSet() }; done(key(port, need), at.path) }
        if (game != null) { val files = Downloads.ours(game); Library.remove(game, deleteSaves = false); if (files != null) Downloads.wipe(files); main.post { Downloads.finished?.invoke(game) } }
    }

    private fun files(port: PortCatalog.Port) = Words.of("{}: game files", port.game.ifBlank { port.name })
}
