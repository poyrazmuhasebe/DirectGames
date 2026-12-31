package com.directgames.core

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.K1rAQu.Machlator.DmgInstaller
import com.directgames.ports.Ports
import com.directgames.stores.Downloads
import com.directgames.stores.LoadService
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

/**
 * Takes a game out of a Mac's disk image (.dmg). The image stays as it is. The work stands in the list of downloads
 * and goes on without a page; where it was broken off, by the user or by Android, it goes on later.
 */
class MacImage(val file: File) {
    enum class State { WAITING, LOADING, PAUSED, FAILED }

    /** What is unpacked, and where it is noted how far. */
    private val notes = File(folder, Integer.toHexString(file.path.hashCode()))
    private val installer = DmgInstaller(notes)
    var title by mutableStateOf(file.nameWithoutExtension); private set
    var state by mutableStateOf(State.WAITING); private set
    /** Of the image's own bytes. */
    var done by mutableLongStateOf(0L); private set
    var total by mutableLongStateOf(0L); private set
    /** Bytes a second over the last seconds. */
    var speed by mutableLongStateOf(0L); private set
    var problem by mutableStateOf<String?>(null); private set
    val part get() = if (total > 0) (done.toDouble() / total).toFloat().coerceIn(0f, 1f) else 0f
    @Volatile private var stop = false
    @Volatile private var away = false
    private var plan: DmgInstaller.Plan? = null
    /** It is in the library now. */
    var added by mutableStateOf<GameEntry?>(null); private set

    /** The game in it. Throws when it holds none that runs here. */
    fun look(): DmgInstaller.Found {
        val all = installer.bundlesIn(file)
        return all.filter { it.foreignCpu == null }.maxByOrNull { it.bytes } ?: throw IOException(if (all.isEmpty()) "No game is in this file" else Mac.TOO_OLD)
    }

    fun install(f: DmgInstaller.Found, storage: File) {
        title = f.name.removeSuffix(".app")
        begin { val to = Downloads.folder(storage, title)
            if (File(to, f.name).exists()) throw IOException("The game is there already")
            to.mkdirs()
            installer.plan(file, f.volumePath, to, keepImage = true) }
    }

    fun pause() { stop = true; if (state == State.WAITING) state = State.PAUSED }
    fun resume() { if (plan != null) begin { plan!! } }

    /** Takes it off the list, with what has been unpacked. */
    fun remove() {
        away = true; stop = true
        jobs.remove(this)
        lane.execute { clear() }
    }
    private fun clear() { val to = plan?.dest?.parentFile; runCatching { installer.abandon() }; notes.delete(); to?.delete() }

    private fun begin(make: () -> DmgInstaller.Plan) {
        stop = false; problem = null; speed = 0; state = State.WAITING
        if (this !in jobs) jobs += this
        app.startForegroundService(Intent(app, LoadService::class.java))
        lane.execute { if (!stop) work(make); main.postDelayed({ if (!busy && !Downloads.busy && !Ports.busy && !Updates.loading && Move.current == null) app.stopService(Intent(app, LoadService::class.java)) }, 1500) }
    }

    private fun work(make: () -> DmgInstaller.Plan) {
        state = State.LOADING
        val seen = ArrayDeque<Pair<Long, Long>>()
        try {
            notes.mkdirs()
            val p = make().also { plan = it }
            val end = installer.run(p, { d, all ->
                val now = SystemClock.elapsedRealtime()
                if (seen.isEmpty() || now - seen.last().first >= 250) { seen.addLast(now to d); while (seen.size > 2 && now - seen.first().first > 6000) seen.removeFirst() }
                val (t, b) = seen.first()
                if (now - t > 900) speed = (d - b).coerceAtLeast(0) * 1000 / (now - t)
                done = d; total = all
            }) { stop }
            if (away) return
            if (end != DmgInstaller.Outcome.DONE) { state = State.PAUSED; return }
            notes.delete()
            val b = Mac.main(p.dest.parentFile!!) ?: throw IOException("No game is in this file")
            Mac.problem(b)?.let { throw IOException(it) }
            val g = Library.add(b.executable!!, b.name, mac = true)
            main.post { added = g; jobs.remove(this); Downloads.finished?.invoke(g) }
        } catch (e: Exception) {
            if (away) return
            android.util.Log.w("DirectGames", "image", e)
            // Begun anew it may work; what is half there is of no use to anybody.
            if (installer.pending() == null) plan = null
            problem = e.message ?: "That did not work"
            state = State.FAILED
        } finally { speed = 0 }
    }

    companion object {
        private val folder get() = File(Paths.files, "images")
        private lateinit var app: Context
        private val main = Handler(Looper.getMainLooper())
        /** One at a time: two would only slow each other down. */
        private val lane = Executors.newSingleThreadExecutor { r -> Thread(r, "image").apply { isDaemon = true } }

        val jobs = mutableStateListOf<MacImage>()
        val current get() = jobs.firstOrNull { it.state == State.LOADING }
        val busy get() = jobs.any { it.state == State.LOADING || it.state == State.WAITING }

        /** At the app's start: what was broken off when it ended waits in the list. */
        fun open(context: Context) {
            app = context.applicationContext
            kotlin.concurrent.thread(name = "images") {
                for (d in folder.listFiles().orEmpty()) runCatching {
                    val p = DmgInstaller(d).pending() ?: run { d.listFiles().orEmpty().forEach { it.delete() }; d.delete(); return@runCatching }
                    val i = MacImage(p.image)
                    i.plan = p; i.title = p.dest.name.removeSuffix(".app"); i.state = State.PAUSED
                    DmgInstaller(d).imageProgress(p).let { (a, b) -> i.done = a; i.total = b }
                    main.post { if (jobs.none { it.file == i.file }) jobs += i }
                }.onFailure { android.util.Log.w("DirectGames", "images", it) }
            }
        }
    }
}
