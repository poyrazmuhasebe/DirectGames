package com.directgames.core

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream

/**
 * What a game's shaders become on this phone, kept from one start to the next.
 *
 * Finished shaders fit only the driver that made them, so each driver has its own store. While a game
 * plays, Valve's Fossilize writes down which shaders it builds (native/dgvk/src/record.rs). With that list
 * they are built for another driver before the game starts, instead of while it is being played.
 */
object Shaders {
    /** The recorder and the builder, from .github/workflows/fossilize.yml. */
    private val recorder get() = File(Paths.libraries, "libdgrecord.so")
    private val builder get() = File(Paths.libraries, "libdgprepare.so")

    /** A list that has grown beyond this is not continued. */
    private const val LARGEST = 384L shl 20

    /**
     * Drivers that make the same shaders share them. Banners-Turnip says in its meta.json which those are (from
     * 12-29 on, .github/scripts/shader_id.py there): many a new driver is the same in this. Any other stands for itself.
     */
    internal fun kind(dir: File): String = runCatching { org.json.JSONObject(File(dir, "meta.json").readText()).optString("shaderId") }.getOrNull()?.takeIf { Regex("[0-9a-f]{40}").matches(it) }?.let { "same-" + it.take(16) } ?: dir.name

    fun store(caches: File, driver: Part) = File(caches, "driver-" + kind(driver.dir))
    fun twelve(caches: File, driver: Part?) = File(caches, "dx12-" + (driver?.dir?.let(::kind) ?: "phone"))
    private fun lists(caches: File) = File(caches, "recorded")

    fun on(game: GameEntry) = DirectX.PREPARE.of(game) == "on"

    /** For Turnip, which keeps finished shaders by itself, but on Android only when told to. */
    fun environment(caches: File, driver: Part): Map<String, String> {
        val store = store(caches, driver).apply { mkdirs() }
        // Up to 0.8.3 all drivers shared a folder with a file for each shader. Whoever has played with this driver goes on with it.
        val old = File(caches, "mesa_shader_cache")
        if (old.isDirectory && File(caches, "dx12-" + driver.dir.name).isDirectory && store.list().isNullOrEmpty()) old.renameTo(File(store, old.name))
        return buildMap {
            put("MESA_SHADER_CACHE_DIR", store.path)
            put("MESA_SHADER_CACHE_DISABLE", "false")
            put("MESA_SHADER_CACHE_MAX_SIZE", "1G")
            // One store instead of a file for each: two fifths less room.
            if (!File(store, old.name).isDirectory) put("MESA_DISK_CACHE_DATABASE", "true")
        }
    }

    /** Has the game's shaders written down. */
    fun recording(game: GameEntry, caches: File): Map<String, String> {
        if (!on(game) || !recorder.isFile) return emptyMap()
        val lists = lists(caches).apply { mkdirs() }
        if (lists.listFiles().orEmpty().sumOf { it.length() } > LARGEST) return emptyMap()
        return mapOf("DG_RECORDER" to recorder.path, "FOSSILIZE_DUMP_PATH" to File(lists, "game").path)
    }

    // ---- the lists

    private const val MAGIC = 16
    private const val NAME = 40
    private const val HEAD = NAME + 16
    private val piece = Regex("game\\.([0-9a-f]{16})\\.\\d+\\.foz")

    /** The entries of a list, each with its name; the last one of a program that was killed may be cut off. */
    private inline fun entries(f: File, body: Boolean, each: (String, ByteArray, ByteArray?) -> Unit) {
        DataInputStream(BufferedInputStream(f.inputStream(), 1 shl 18)).use { s ->
            try {
                s.readFully(ByteArray(MAGIC))
                while (true) {
                    val head = ByteArray(HEAD).also(s::readFully)
                    val size = (0..3).fold(0) { n, i -> n or ((head[NAME + i].toInt() and 0xff) shl (8 * i)) }
                    if (size < 0 || size > 256 shl 20) return
                    val data = if (body) ByteArray(size).also(s::readFully) else { var left = size; while (left > 0) { val n = s.skipBytes(left); if (n <= 0) return; left -= n }; null }
                    each(String(head, 0, NAME, Charsets.ISO_8859_1), head, data)
                }
            } catch (_: EOFException) {}
        }
    }

    /** Each start writes a new file with what was not in the first; here they become one again. */
    internal fun join(lists: File) {
        for ((hash, parts) in lists.listFiles().orEmpty().filter { piece.matches(it.name) }.sortedBy { it.name }.groupBy { piece.matchEntire(it.name)!!.groupValues[1] }) {
            val whole = File(lists, "game.$hash.foz")
            val seen = HashSet<String>()
            val next = File(lists, "$hash.new")
            FileOutputStream(next).buffered(1 shl 18).use { out ->
                val sources = listOfNotNull(whole.takeIf { it.length() > MAGIC }) + parts.filter { it.length() > MAGIC }
                sources.firstOrNull()?.inputStream()?.use { s -> out.write(ByteArray(MAGIC).also { DataInputStream(s).readFully(it) }) }
                for (f in sources) entries(f, body = true) { name, head, data -> if (seen.add(name)) { out.write(head); out.write(data!!) } }
            }
            if (seen.isEmpty() || next.renameTo(whole)) parts.forEach { it.delete() }
            next.delete()
        }
    }

    private fun wholes(lists: File) = lists.listFiles().orEmpty().filter { it.name.startsWith("game.") && it.name.endsWith(".foz") && !piece.matches(it.name) && it.length() > MAGIC }.sortedBy { it.name }

    /**
     * How many shaders are in [files], each once: programs for pictures, for computing and for rays. A driver with other
     * abilities gets a list of its own, in which most are the same.
     */
    internal fun count(files: List<File>): Int = kinds(files).sum()
    /** The same for each of [KINDS]. */
    internal fun kinds(files: List<File>): List<Int> {
        val seen = KINDS.keys.associateWith { HashSet<String>() }
        for (f in files) entries(f, body = false) { name, _, _ -> seen[name.substring(8, 24).toLongOrNull(16)]?.add(name) }
        return seen.values.map { it.size }
    }
    /** The number Fossilize gives a kind, and what its builder calls it. */
    private val KINDS = linkedMapOf(6L to "graphics", 7L to "compute", 9L to "raytracing")

    /** The work in [n] parts: for each the first and the last+1 of every kind. */
    internal fun parts(kinds: List<Int>, n: Int): List<List<Pair<Int, Int>>> = (0 until n).map { i -> kinds.map { (it.toLong() * i / n).toInt() to (it.toLong() * (i + 1) / n).toInt() } }

    // ---- building before a start

    /** Another driver under the same name is another one, too. */
    private fun mark(driver: Part) = kind(driver.dir).let { if (it != driver.dir.name) it else it + " " + (Components.driverFile(driver.dir)?.length() ?: 0) }
    private fun done(lists: File) = File(lists, "done.txt")
    private fun known(lists: File): Map<String, Int> = runCatching { done(lists).readLines() }.getOrDefault(emptyList()).mapNotNull { l -> l.substringBeforeLast(' ').takeIf { it.isNotEmpty() }?.let { it to (l.substringAfterLast(' ').toIntOrNull() ?: 0) } }.toMap()
    private fun note(lists: File, driver: Part, n: Int) = done(lists).writeText((known(lists) + (mark(driver) to n)).entries.joinToString("\n") { "${it.key} ${it.value}" })

    /** Whether [listed] shaders are worth a wait when [built] of them have been built for this driver. */
    internal fun due(listed: Int, built: Int?) = listed > 0 && (built == null || listed - built > maxOf(200, listed / 10))

    /**
     * Builds what is in the lists for [driver], if that has not been done. [says] hears how far it is, from 0 to 1,
     * and answers whether to go on. What was built before a stop stays.
     */
    fun prepare(game: GameEntry, caches: File, driver: Part, says: (Float) -> Boolean) {
        val lists = lists(caches)
        if (!on(game) || !builder.isFile || !lists.isDirectory) return
        join(lists)
        val files = wholes(lists)
        val all = count(files)
        if (!due(all, known(lists)[mark(driver)])) return
        val file = Components.driverFile(driver.dir) ?: return
        if (!says(0f)) return
        // The builder looks for a Vulkan library by this name and gets ours, which opens the game's driver.
        val names = File(Paths.run, "prepare").apply { mkdirs() }
        File(names, "libvulkan.so").let { l -> l.delete(); android.system.Os.symlink(File(Paths.libraries, "libdgvk.so").path, l.path) }
        val told = buildMap {
            put("HOME", File(Paths.run, "home").path); put("TMPDIR", File(Paths.run, "tmp").path)
            put("ANDROID_ROOT", "/system"); put("ANDROID_DATA", "/data")
            put("LD_LIBRARY_PATH", names.path); put("DG_DRIVER", file.path); put("DG_TELL", "1")
            putAll(environment(caches, driver))
            // The driver has settings for single programs, and what it is told by hand changes its shaders, too.
            put("MESA_DRICONF_EXECUTABLE_OVERRIDE", File(game.exe).name)
            putAll(Runner.variables(Settings.variables, game.variables).filterKeys { k -> listOf("TU_", "IR3_", "FD_", "MESA_").any { k.startsWith(it) } })
        }
        // Threads of one builder wait for each other (three cores' worth at most); builders side by side do not. In small
        // parts, so that all end together and one that fails takes little with it.
        val workers = (Runtime.getRuntime().availableProcessors() - 1).coerceIn(1, 8)
        val left = java.util.concurrent.ConcurrentLinkedQueue(parts(kinds(files), (all / 100).coerceIn(1, workers * 5)))
        val began = System.currentTimeMillis()
        val built = java.util.concurrent.atomic.AtomicInteger()
        val failed = java.util.concurrent.atomic.AtomicInteger()
        val running = java.util.concurrent.ConcurrentHashMap.newKeySet<Process>()
        val news = java.util.concurrent.atomic.AtomicLong(began)
        val stopped = java.util.concurrent.atomic.AtomicBoolean()
        val crew = List(workers) { kotlin.concurrent.thread(name = "shaders") {
            while (!stopped.get()) {
                val part = left.poll() ?: break
                runCatching {
                    val b = ProcessBuilder(listOf(builder.path, "--num-threads", "1") + KINDS.values.zip(part).flatMap { (kind, r) -> listOf("--$kind-pipeline-range", "${r.first}", "${r.second}") } + files.map { it.path }).directory(lists).redirectErrorStream(true)
                    b.environment().apply { clear(); putAll(told) }
                    val p = b.start(); running += p
                    if (stopped.get()) p.destroyForcibly()
                    var here = 0
                    p.inputStream.bufferedReader().forEachLine { l -> l.removePrefix("dgvk: built ").takeIf { it != l }?.toIntOrNull()?.let { built.addAndGet(it - here); here = it; news.set(System.currentTimeMillis()) } }
                    // Its last words may be older than its last shader.
                    if (p.waitFor() == 0) { val size = part.sumOf { it.second - it.first }; if (here < size) built.addAndGet(size - here) } else if (!stopped.get()) failed.incrementAndGet()
                    running -= p
                }.onFailure { failed.incrementAndGet() }
            }
        } }
        while (crew.any { it.isAlive }) {
            Thread.sleep(200)
            // One shader can take long, but not this long.
            if (!stopped.get() && (!says((built.get().toFloat() / all).coerceAtMost(1f)) || System.currentTimeMillis() - news.get() > 60_000)) { stopped.set(true); running.forEach { it.destroyForcibly() } }
        }
        android.util.Log.w("DirectGames", "shaders: ${built.get()} of $all built for ${driver.name} in ${System.currentTimeMillis() - began} ms" + (if (stopped.get()) ", stopped" else "") + if (failed.get() > 0) ", ${failed.get()} parts failed" else "")
        if (stopped.get()) return
        // Even where the builder failed at one of them: it would fail there again at the next start.
        note(lists, driver, all)
        carry(caches, driver)
    }

    /** DirectX 12 has notes of its own that name finished shaders. Those of the last driver count again now; it looks itself whether they fit. */
    internal fun carry(caches: File, driver: Part) {
        val own = twelve(caches, driver)
        if (own.listFiles().orEmpty().any { it.length() > 0 }) return
        val last = caches.listFiles().orEmpty().filter { it.name.startsWith("dx12-") && it != own && it.name != "dx12-phone" }.maxByOrNull { d -> d.listFiles().orEmpty().maxOfOrNull { it.lastModified() } ?: 0L } ?: return
        own.mkdirs()
        for (f in last.listFiles().orEmpty().filter { it.isFile }) f.copyTo(File(own, f.name), overwrite = true)
    }

    /** The game has run with [driver]: what it has written down was built for it. */
    fun played(caches: File, driver: Part) {
        val lists = lists(caches)
        if (!lists.isDirectory) return
        join(lists)
        val n = count(wholes(lists))
        val before = known(lists)[mark(driver)]
        // Only a driver that has had all of them so far; one whose turn was stopped still lacks some.
        if (n > 0 && (known(lists).isEmpty() || before != null)) note(lists, driver, n)
    }

    /** Takes away the stores of drivers and translators that are gone, and of drivers not used for a while: [keep] and the last one before it stay. */
    fun tidy(caches: File, keep: Part?, translators: Set<String>, inside: File = Paths.files) {
        val all = caches.listFiles().orEmpty().filter { it.isDirectory }
        val drivers = all.filter { it.name.startsWith("driver-") || it.name.startsWith("dx12-") && it.name != "dx12-phone" }
        fun name(d: File) = d.name.substringAfter('-')
        val latest = drivers.groupBy(::name).mapValues { (_, l) -> l.maxOf { it.lastModified() } }.entries.sortedByDescending { it.value }.map { it.key }
        val own = keep?.let { kind(it.dir) }
        val stay = listOfNotNull(own) + latest.filter { it != own }.take(if (own == null) 2 else 1)
        for (d in drivers) if (name(d) !in stay) Wipe.folder(d, inside)
        for (d in all) if (d.name.startsWith("code-") && translators.none { d.name == "code-$it" || d.name.startsWith("code-$it-") }) Wipe.folder(d, inside)
        // The one folder of earlier versions, unless it has found its driver.
        if (keep != null && store(caches, keep).isDirectory) File(caches, "mesa_shader_cache").let { if (it.isDirectory) Wipe.folder(it, inside) }
    }
}
