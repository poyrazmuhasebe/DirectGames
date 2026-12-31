package com.directgames.ui

import android.content.Context
import android.os.StatFs
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.directgames.MainActivity
import com.directgames.core.*
import com.directgames.stores.Downloads
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

// Told apart also by those who see colours differently.
private val GAMES = Color(0xFF338CED)
private val APP = Color(0xFFE76624)
private val OTHER = Color(0xFF7A8398)

private const val CODE = "Saved code and shaders"
private const val BACKUPS = "Save backups"
private const val WINDOWS = "Windows folders of the games"
private const val PARTS = "Wine, drivers and other parts"

private fun shown(bytes: Long?) = if (bytes == null) "…" else if (bytes <= 0) "None" else size(bytes)
private fun short(name: String) = when (name) { "Internal storage" -> "Internal"; "SD card" -> "SD"; else -> name }

/** Where a game lies and how large it is, as far as that is known. */
private fun says(place: String?, bytes: Long?) = listOfNotNull(place?.let(::short), bytes?.let(::size)).joinToString(" · ")

/** The same, counted while it is looked at. */
@Composable
internal fun storageSays(game: GameEntry): String {
    val context = androidx.compose.ui.platform.LocalContext.current
    val place = remember(game.exe) { Space.on(game.exe, storages(context)) { it.dir }?.name }
    val bytes by produceState(Details.size(game), game.exe) { value = withContext(Dispatchers.IO) { runCatching { Details.measure(game, null) { isActive } }.getOrNull() } ?: value }
    return says(place, bytes)
}

/** What takes how much. It is counted in the background and shown as it comes in. */
private class Count(val games: List<GameEntry>, val places: List<Storage>) {
    val sizes = mutableStateMapOf<String, Long>().apply { for (g in games) Details.size(g)?.let { put(g.id, it) } }
    val code = mutableStateMapOf<String, Long>()
    val windows = mutableStateMapOf<String, Long>()
    var parts by mutableStateOf<Map<String, Long>?>(null)
    var backups by mutableStateOf<Map<String, Long>?>(null)
    var art by mutableStateOf<Long?>(null)
    /** All games have been counted. */
    var done by mutableStateOf(false)
    /** The same for what belongs to the app. */
    var counted by mutableStateOf(false)
    val on = games.associate { g -> g.id to Space.on(g.exe, places) { it.dir } }
    val room = places.associateWith { p -> runCatching { StatFs(p.dir.path).let { it.totalBytes to it.availableBytes } }.getOrDefault(0L to 0L) }

    fun app(context: Context, go: () -> Boolean) {
        for (g in games) { if (!go()) return; val c = runCatching { Space.code(g, go) }.getOrDefault(0L); val w = runCatching { Space.windows(g, go) }.getOrDefault(0L); if (go()) { code[g.id] = c; windows[g.id] = w } }
        // What cannot be counted is left out; it must not take the page away.
        backups = runCatching { Space.backups() }.getOrDefault(emptyMap()); art = runCatching { Space.art() }.getOrDefault(0L); parts = runCatching { Space.parts(context) }.onFailure { android.util.Log.w("DirectGames", "storage: parts", it) }.getOrDefault(emptyMap())
        counted = true
    }
    fun games(go: () -> Boolean) {
        for (g in games) { if (!go()) return; runCatching { Details.measure(g, null, go) }.getOrNull()?.let { if (go()) sizes[g.id] = it } }
        done = true
    }

    /** Two entries of one folder are counted once. */
    fun of(p: Storage) = games.filter { on[it.id] === p }.distinctBy { Details.place(it)?.path ?: it.id }.sumOf { sizes[it.id] ?: 0 }
    val app get() = code.values.sum() + windows.values.sum() + (parts?.values?.sum() ?: 0) + (backups?.values?.sum() ?: 0) + (art ?: 0)
}

/** The phone's storage: a bar for each, and below them the games and what the app itself keeps. */
@Composable
internal fun StorageSheet(activity: MainActivity, onClose: () -> Unit) {
    var version by remember { mutableIntStateOf(0) }
    val count by produceState<Count?>(null, version, Move.current == null) { value = withContext(Dispatchers.IO) { Count(Library.load().filter(Space::has), storages(activity)) } }
    LaunchedEffect(count) { val c = count ?: return@LaunchedEffect; launch(Dispatchers.IO) { c.games { isActive } }; launch(Dispatchers.IO) { c.app(activity) { isActive } } }
    var tab by remember { mutableIntStateOf(0) }
    var game by remember { mutableStateOf<GameEntry?>(null) }
    var open by remember { mutableStateOf("") }
    val c = count
    game?.let { g -> GameStorageSheet(activity, g, { game = null; version++ }, { game = it }) { Downloads.finished?.invoke(g); game = null; version++ }; return }
    if (c != null) when (open) {
        CODE -> { CodeSheet(activity, c, { open = "" }) { version++ }; return }
        BACKUPS -> { BackupsSheet(activity, c, { open = "" }) { version++ }; return }
        WINDOWS -> { Sheet(WINDOWS, { open = "" }) { for (g in c.games.filter { (c.windows[it.id] ?: 0) > 0 }.sortedByDescending { c.windows[it.id] }) Line(g.name, shown(c.windows[g.id]), id = g.id) {} }; return }
        PARTS -> { Sheet(PARTS, { open = "" }) { for ((n, b) in c.parts.orEmpty().entries.sortedByDescending { it.value }) Line(n, shown(b)) {} }; return }
    }
    Sheet("Storage", onClose, tabs = listOf("Games", "App"), tab = tab, onTab = { tab = it }, part = c != null, width = 620.dp, top = { if (c != null) Bars(c) }) {
        if (c == null) { LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp)); return@Sheet }
        if (tab == 0) {
            if (c.games.isEmpty()) Text("No games yet", Modifier.padding(12.dp), color = Color.White)
            // In order once all are known; until then the lines would jump about.
            for (g in remember(c, c.done) { Space.largest(c.games, c.sizes) }) key(g.id) {
                Line(g.name, says(c.on[g.id]?.name, c.sizes[g.id]) + if (c.sizes[g.id] == null && !c.done) " · …" else "", id = g.id, icon = { Thumb(g) }) { game = g }
            }
        } else {
            Line(CODE, shown(c.code.values.sum().takeIf { c.counted })) { open = CODE }
            Line(PARTS, shown(c.parts?.values?.sum())) { open = PARTS }
            Line(BACKUPS, shown(c.backups?.values?.sum())) { open = BACKUPS }
            Line(WINDOWS, shown(c.windows.values.sum().takeIf { c.counted })) { open = WINDOWS }
            Line("Game art", shown(c.art)) {}
        }
    }
}

@Composable
private fun Thumb(g: GameEntry) {
    val shape = RoundedCornerShape(5.dp)
    Box(Modifier.size(27.dp, 38.dp).clip(shape).background(Color.White.copy(alpha = 0.08f))) { rememberPicture(g.picture(), 96)?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
}

@Composable
private fun Bars(c: Count) {
    val wide = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        for (row in c.places.chunked(if (wide) 2 else 1)) Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            for (p in row) {
                val (total, free) = c.room.getValue(p)
                val games = c.of(p)
                // The app and its backups lie in the phone itself.
                val app = if (p.name == "Internal storage") c.app else 0
                Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.05f)).padding(horizontal = 14.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(p.name, Modifier.weight(1f), color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Name(Words.of("{} free of {}", Words.of(size(free)), Words.of(size(total))), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, style = MaterialTheme.typography.bodySmall)
                    }
                    Row(Modifier.fillMaxWidth().height(11.dp).clip(RoundedCornerShape(6.dp)).background(Color.White.copy(alpha = 0.07f)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        val parts = listOf(GAMES to games, APP to app, OTHER to total - free - games - app)
                        // The rest of the row stands for what is free.
                        for ((colour, b) in parts) { val part = if (total > 0) b.toFloat() / total else 0f; if (part > 0.002f) Box(Modifier.weight(part).fillMaxHeight().background(colour)) }
                        val rest = if (total > 0) free.toFloat() / total else 1f
                        if (rest > 0.002f) Spacer(Modifier.weight(rest))
                    }
                }
            }
        }
        Row(Modifier.padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            for ((colour, n) in listOf(GAMES to "Games", APP to "DirectGames", OTHER to "Other")) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(9.dp).background(colour, RoundedCornerShape(3.dp)))
                Text(n, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** Asks before something is cleared. [work] runs in the background. */
@Composable
private fun ClearSheet(activity: MainActivity, title: String, onClose: () -> Unit, enabled: Boolean = true, onDone: () -> Unit, work: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    Sheet(title, { if (!busy) onClose() }, bottom = if (busy) null else ({
        PillButton("Keep") { onClose() }
        PillButton("Clear", main = true, enabled = enabled) {
            busy = true
            scope.launch {
                withContext(Dispatchers.IO) { runCatching(work) }.onFailure { Toast.makeText(activity, it.message ?: "That did not work", Toast.LENGTH_LONG).show() }
                onDone()
            }
        }
    })) { if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp)) else content() }
}

@Composable
private fun CodeSheet(activity: MainActivity, c: Count, onClose: () -> Unit, onChange: () -> Unit) {
    var ask by remember { mutableStateOf<List<GameEntry>?>(null) }
    val games = c.games.filter { (c.code[it.id] ?: 0) > 0 }.sortedByDescending { c.code[it.id] }
    ask?.let { l ->
        ClearSheet(activity, "Clear saved code and shaders?", { ask = null }, onDone = { ask = null; onClose(); onChange() }, work = { var problem: Exception? = null; for (g in l) try { Space.clear(g) } catch (e: java.io.IOException) { problem = e }; problem?.let { throw it } }) {
            if (l.size == 1) Line(l[0].name, shown(c.code[l[0].id])) {} else Line("All", shown(l.sumOf { c.code[it.id] ?: 0 })) {}
        }
        return
    }
    Sheet(CODE, onClose, bottom = if (games.size > 1) ({ PillButton("Clear all") { ask = games } }) else null) {
        if (games.isEmpty()) Text("Nothing", Modifier.padding(12.dp), color = Color.White)
        for (g in games) Line(g.name, shown(c.code[g.id]), id = g.id) { ask = listOf(g) }
    }
}

@Composable
private fun BackupsSheet(activity: MainActivity, c: Count, onClose: () -> Unit, onChange: () -> Unit) {
    var ask by remember { mutableStateOf<String?>(null) }
    ask?.let { n -> BackupsClear(activity, File(Saves.root, n), n, { ask = null }) { ask = null; onClose(); onChange() }; return }
    val all = c.backups.orEmpty().entries.sortedByDescending { it.value }
    Sheet(BACKUPS, onClose) {
        if (all.isEmpty()) Text("No backups yet", Modifier.padding(12.dp), color = Color.White)
        // Those of a game that was taken out wait for it to come back.
        for ((n, b) in all) Line(n, shown(b)) { if (Saves.free(File(Saves.root, n)).isNotEmpty()) ask = n }
    }
}

/** The automatic backups go unless the user says otherwise; those made by hand only when he does. */
@Composable
private fun BackupsClear(activity: MainActivity, folder: File, name: String, onClose: () -> Unit, onDone: () -> Unit) {
    val (auto, own) = remember { Saves.free(folder).partition { it.automatic } }
    var a by remember { mutableStateOf(auto.isNotEmpty()) }
    var o by remember { mutableStateOf(false) }
    ClearSheet(activity, "Clear save backups?", onClose, enabled = a || o, onDone = onDone, work = { Saves.drop((if (a) auto else emptyList()) + if (o) own else emptyList()) }) {
        Line(name) {}
        if (auto.isNotEmpty()) Line("Automatic", counted(auto), chosen = a) { a = !a }
        if (own.isNotEmpty()) Line("Yours", counted(own), chosen = o) { o = !o }
    }
}

private fun counted(l: List<Saves.Backup>) = if (l.isEmpty()) "None" else "${l.size} · ${size(l.sumOf { it.file.length() })}"

/** One game: where it lies, what was kept for it, its backups. The same from the storage page and from its own menu. */
@Composable
internal fun GameStorageSheet(activity: MainActivity, start: GameEntry, onClose: () -> Unit, onChange: (GameEntry) -> Unit, onGone: () -> Unit) {
    var game by remember { mutableStateOf(start) }
    var version by remember { mutableIntStateOf(0) }
    var ask by remember { mutableStateOf("") }
    var target by remember { mutableStateOf<Storage?>(null) }
    val job = Move.current?.takeIf { it.game.id == game.id }
    // It may lie somewhere else afterwards.
    LaunchedEffect(job == null) { if (job == null) withContext(Dispatchers.IO) { Library.load().firstOrNull { it.id == game.id } }?.let { if (it.exe != game.exe) { game = it; onChange(it) }; version++ } }
    val places = remember(version) { storages(activity) }
    val here = remember(game.exe, places) { Space.on(game.exe, places) { it.dir } }
    val ours = remember(game.exe, version) { Downloads.ours(game) != null }
    val bytes by produceState(Details.size(game), game.exe) { value = withContext(Dispatchers.IO) { runCatching { Details.measure(game, null) { isActive } }.getOrNull() } ?: value }
    val code by produceState<Long?>(null, version) { value = withContext(Dispatchers.IO) { Space.code(game) { isActive } } }
    val backups = looked(version) { Saves.list(game) }
    val to = target
    when {
        job != null -> Sheet("Moving", onClose, bottom = { PillButton("Stop", enabled = !job.stopped && job.says != "Deleting old files") { job.stop() } }) {
            Line(game.name, job.says ?: if (job.total > 0) Words.of("{} of {}", Words.of(size(job.done)), Words.of(size(job.total))) else "…") {}
            if (job.total > 0) LinearProgressIndicator({ job.part }, Modifier.fillMaxWidth().padding(vertical = 6.dp)) else LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 6.dp))
        }
        to != null -> {
            val free = remember(to) { Downloads.free(to.dir) }
            val fits = bytes.let { it == null || it < free }
            Sheet(Words.of("Move to {}?", Words.of(to.name)), { target = null }, bottom = {
                PillButton("Keep") { target = null }
                PillButton("Move", main = true, enabled = fits) { Move.start(activity, game, to.dir)?.let { Toast.makeText(activity, it, Toast.LENGTH_LONG).show() }; target = null }
            }) {
                Line(Words.of(here?.name ?: "") + " → " + Words.of(to.name)) {}
                Line(game.name, shown(bytes)) {}
                if (!fits) Text("Not enough space", Modifier.padding(horizontal = 14.dp, vertical = 2.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
        ask == "remove" -> RemoveSheet(activity, game, { ask = "" }, onGone)
        ask == "code" -> ClearSheet(activity, "Clear saved code and shaders?", { ask = "" }, onDone = { ask = ""; version++ }, work = { Space.clear(game) }) { Line(game.name, shown(code)) {} }
        ask == "backups" -> BackupsClear(activity, Saves.folder(game), game.name, { ask = "" }) { ask = ""; version++ }
        else -> Sheet(game.name + "  ·  Storage", onClose) {
            // A folder of the user's stays where he has put it.
            if (ours && here != null && places.size > 1) Pick("Where", places.map { Option(it.name, it, Words.of("{} free", Words.of(size(Downloads.free(it.dir))))) }, here) { if (it !== here) target = it }
            else Line("Where", listOfNotNull(here?.name ?: "Not found", bytes?.takeIf { !ours }?.let(::size)).joinToString(" · ")) {}
            Line(CODE, shown(code)) { if ((code ?: 0) > 0) ask = "code" }
            Line(BACKUPS, backups?.let(::counted) ?: "…") { if (Saves.free(Saves.folder(game)).isNotEmpty()) ask = "backups" }
            Line(if (ours) "Uninstall" else "Remove", if (ours) shown(bytes) else null, warn = true) { ask = "remove" }
        }
    }
}
