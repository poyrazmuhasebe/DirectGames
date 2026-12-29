package com.directgames.stores

import android.content.Context
import com.directgames.core.GameEntry
import com.directgames.core.Part
import com.directgames.core.Registry
import com.directgames.core.WindowsFolder
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * EA's games look for EA's own program, 2.5 GB large, before they start. Here the store engine
 * (native/stores/src/shop/ea) answers them with the user's EA account, whichever store the game is from.
 */
object Ea {
    private val known = ConcurrentHashMap<String, Boolean>()

    /** For games from Steam. One added by hand starts as it is, unless its user wants the sign-in ([GameEntry.account]). */
    fun on(game: GameEntry): Boolean = (game.origin?.store == StoreId.STEAM || game.origin == null && game.account) && there(game)

    /** Told by the installer data that EA puts into every game. */
    fun there(game: GameEntry): Boolean = game.app == null && !game.mac && game.exe.isNotEmpty() && known.getOrPut(game.exe) {
        fun File.child(name: String) = File(this, name).takeIf { it.exists() } ?: list()?.firstOrNull { it.equals(name, true) }?.let { File(this, it) }
        generateSequence(File(game.exe).parentFile) { it.parentFile }.take(5).mapNotNull { it.child("__Installer") }.any { it.child("installerdata.xml") != null && it.child("LOC") != null }
    }

    /** The game with EA's part done by us needs no Steam. */
    fun plain(o: Origin) = if (o.store == StoreId.STEAM) o.copy(options = o.options + ("start" to "exe")) else o

    private val store get() = Shelf.store(StoreId.EA)

    /** Windows describes itself differently under another Wine or translator, and a licence is for one description. */
    internal fun machine(wine: Part, translator: Part, env: Map<String, String>) = "3/${wine.name}/${translator.name}/" +
        env.filterKeys { k -> (k.startsWith("FEX_") || k.startsWith("BOX64_") || k == "HODLL") && "DISKCACHE" !in k }.toSortedMap().toString().hashCode().toUInt().toString(16)

    /** Gets licence and passes, puts what the game looks for into its Windows, and answers from now on. Gives what the game's environment needs. Before Wine runs. */
    fun start(context: Context, game: GameEntry, exe: File, prefix: File, machine: String, log: File?, ask: (File) -> Unit): Map<String, String> {
        if (store.account == null) throw IOException("Sign in to EA first")
        if (!Launch.online(context)) throw IOException("No connection to the store")
        val folder = store.ask("game", JSONObject().put("exe", exe.path)) as? String ?: return emptyMap()
        val args = JSONObject().put("folder", folder).put("exe", exe.path).put("prefix", prefix.path).put("machine", machine).put("log", log?.path ?: "")
            .put("language", game.origin?.options?.get("language") ?: com.directgames.core.Words.locale.toLanguageTag())
        (store.ask("ask", args) as? String)?.let { ask(File(it)) }
        val r = try { store.ask("begin", args) as JSONObject } catch (e: SignedOut) { Shelf.problems[StoreId.EA] = e.message ?: ""; throw e }
        fun JSONArray.lists() = (0 until length()).map { getJSONArray(it) }
        for ((file, list) in r.getJSONArray("registry").lists().groupBy { it.getString(0) }) Registry(File(prefix, "$file.reg")).apply { for (v in list) raw(v.getString(1), v.getString(2), v.getString(3)) }.save()
        return r.getJSONArray("env").lists().associate { it.getString(0) to it.getString(1) }
    }

    fun ended() { runCatching { store.ask("ended") } }

    /** What was earned and Steam does not know yet; without a connection it waits here for the next start. */
    private fun waiting(game: GameEntry) = File(game.folder, "earned.txt")

    /** Copies from Steam: EA's program hands their achievements on to Steam, so we do. Takes a moment, beside the start. */
    fun achievements(game: GameEntry, exe: File, log: File?) {
        if (game.origin?.store != StoreId.STEAM) return
        kotlin.concurrent.thread(name = "achievements") {
            deliver(game)
            val steam = Shelf.store(StoreId.STEAM)
            for (i in 1..3) {
                val list = runCatching { steam.ask("achievements", JSONObject().put("app", game.origin.app).put("language", com.directgames.core.Words.locale.toLanguageTag())) as? JSONArray }.onFailure { android.util.Log.w("DirectGames", "achievements", it) }.getOrNull()
                if (list != null) { runCatching { store.ask("achievements", JSONObject().put("list", list).put("exe", exe.path).put("log", log?.path ?: "")) }; return@thread }
                Thread.sleep(10_000)
            }
        }
    }

    @Synchronized fun earned(game: GameEntry, id: String) { waiting(game).appendText("$id\n"); deliver(game) }

    @Synchronized private fun deliver(game: GameEntry) {
        val ids = runCatching { waiting(game).readLines() }.getOrNull()?.filter { it.isNotBlank() }?.distinct().orEmpty()
        if (ids.isEmpty()) return
        runCatching { Shelf.store(StoreId.STEAM).ask("unlock", JSONObject().put("app", game.origin!!.app).put("ids", JSONArray(ids))) }.onSuccess { waiting(game).delete() }.onFailure { android.util.Log.w("DirectGames", "achievements", it) }
    }

    /** Older games only talk to us while Origin is among the running programs. This one sleeps. */
    val sleeper = "C:\\Program Files (x86)\\Origin\\Origin.exe"

    /** What Windows is asked by [start]'s `ask`: a list of questions for cmd.exe. */
    fun questions(file: File) = listOf("cmd.exe", "/d", "/c", WindowsFolder.path(file))
}
