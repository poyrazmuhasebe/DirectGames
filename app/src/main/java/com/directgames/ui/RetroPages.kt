package com.directgames.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.directgames.MainActivity
import com.directgames.R
import com.directgames.core.Words
import com.directgames.retro.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.concurrent.thread

/** What stays as it is while other pages are looked at. */
internal class RetroView {
    var console by mutableStateOf<String?>(null)
    var maker by mutableStateOf<Maker?>(null)
    var recent by mutableStateOf(false)
    val consoles = LazyGridState()
    val grids = HashMap<String, LazyGridState>()
}

/** The drawing of a console, from libretro's RetroArch pictures (CC BY 4.0). */
@Composable
private fun consolePicture(id: String): ImageBitmap? {
    val context = LocalContext.current
    return remember(id) { runCatching { context.assets.open("consoles/$id.webp").use { android.graphics.BitmapFactory.decodeStream(it) }.asImageBitmap() }.getOrNull() }
}

private val AMBER = Color(0xFFF7B955)

/** All consoles there are games for, and behind each its games. */
@Composable
internal fun RetroPage(activity: MainActivity, view: RetroView, search: String, onClear: () -> Unit, onSearch: () -> Unit, files: (() -> Unit) -> Unit) {
    val scope = rememberCoroutineScope()
    val visits by activity.visits
    fun look() { scope.launch(Dispatchers.IO) { RetroGames.look(); RetroArt.all(view.console) } }
    LaunchedEffect(visits) {
        withContext(Dispatchers.IO) { RetroGames.open(activity); RetroGames.look() }
        thread(name = "retro-art") { RetroArt.all(view.console) }
        // Left over: the last game did not come to its end.
        if (RetroScreen.running.isFile && !activity.runs(":retro")) { val n = RetroScreen.running.readText(); RetroScreen.running.delete(); if (activity.crashed(":retro")) Toast.makeText(activity, Words.of("{} has crashed", n), Toast.LENGTH_LONG).show() }
    }
    var adding by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf<Console?>(null) }
    var options by remember { mutableStateOf<RetroGame?>(null) }
    /** Its console's own files first, where one is missing. */
    var lacks by remember { mutableStateOf<Console?>(null) }
    fun play(g: RetroGame) { if (RetroGames.missing(g.system).isEmpty()) RetroScreen.open(activity, g) else lacks = g.system }
    val games = RetroGames.games
    val console = Consoles.of(view.console)
    if (console != null && games.none { it.console == console.id }) SideEffect { view.console = null }
    BackHandler(console != null) { view.console = null; onClear() }
    val first = remember { FocusRequester() }
    Column(Modifier.fillMaxSize()) {
        if (console == null && search.isEmpty()) {
            val here = remember(games) { Consoles.all.map { c -> c to games.count { it.console == c.id } }.filter { it.second > 0 } }
            val shown = here.filter { view.maker == null || it.first.maker == view.maker }
            Chips {
                chip("All", "${here.size}".takeIf { view.maker == null }, view.maker == null) { view.maker = null }
                for (m in Maker.entries) if (here.any { it.first.maker == m }) chip(m.title, "${shown.size}".takeIf { view.maker == m }, view.maker == m) { view.maker = m }
                if (games.isNotEmpty()) sign(R.drawable.search, "Search") { onSearch() }
                sign(R.drawable.folder, "Folders") { adding = true }
            }
            if (shown.isEmpty()) Column(Modifier.fillMaxWidth().padding(24.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
                if (RetroGames.looking != null) LinearProgressIndicator(Modifier.width(240.dp))
                else {
                    Text(if (RetroGames.folders.isEmpty()) "Games for old consoles, from your own files" else "No games found", color = Color.White, textAlign = TextAlign.Center)
                    FocusFirst(first, Unit)
                    PillButton("Add a folder", main = true, focus = first) { files { adding = true } }
                }
            } else {
                FocusFirst(first, view.maker)
                LazyVerticalGrid(GridCells.Adaptive(118.dp), Modifier.fillMaxSize(), view.consoles, PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(shown, key = { _, c -> c.first.id }) { i, (c, n) -> ConsoleTile(c, n, if (i == 0) first else null, { settings = c }) { view.console = c.id; view.recent = false } }
                }
            }
        } else {
            val mine = remember(games, console, search, view.recent) {
                games.filter { (console == null || it.console == console.id) && (search.isBlank() || it.name.contains(search.trim(), true)) }.let { l -> if (view.recent) l.filter { it.played > 0 }.sortedByDescending { it.played } else l }
            }
            val played = remember(games, console) { games.count { (console == null || it.console == console.id) && it.played > 0 } }
            Chips {
                if (console != null) chip("‹  ${console.title}", null, false) { view.console = null; onClear() }
                chip("All", "${mine.size}".takeIf { !view.recent }, !view.recent) { view.recent = false }
                if (played > 0) chip("Played", "${mine.size}".takeIf { view.recent }, view.recent) { view.recent = true }
                if (console != null) chip("Settings", null, false) { settings = console }
                if (search.isEmpty()) sign(R.drawable.search, "Search") { onSearch() } else chip("$search  ✕", null, true) { onClear() }
            }
            if (mine.isEmpty()) Text("No games found", Modifier.fillMaxWidth().padding(24.dp), color = Color.White, textAlign = TextAlign.Center)
            else {
                FocusFirst(first, view.console to view.recent)
                LazyVerticalGrid(GridCells.Adaptive(118.dp), Modifier.fillMaxSize(), view.grids.getOrPut(console?.id ?: "") { LazyGridState() }, PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(mine, key = { _, g -> g.id }) { i, g -> RetroTile(g, console == null, if (i == 0) first else null, { options = g }) { files { play(g) } } }
                }
            }
        }
    }
    if (adding) FoldersSheet({ adding = false }) { look() }
    RetroGames.unknown.firstOrNull()?.let { d ->
        Sheet(Words.of("Which console is \"{}\"?", d.name), { RetroGames.unknown = RetroGames.unknown.drop(1) }) { for (c in Consoles.all) Line(c.title) { RetroGames.add(d, c); RetroGames.unknown = RetroGames.unknown.drop(1); look() } }
    }
    settings?.let { c -> ConsoleSheet(c, { settings = null }) { look() } }
    lacks?.let { c -> ConsoleSheet(c, { lacks = null }, 3) { look() } }
    options?.let { g -> RetroOptions(g, { options = null }, { play(g) }) { settings = g.system } }
}

private class ChipScope(private val add: (@Composable () -> Unit) -> Unit) {
    fun chip(name: String, more: String?, on: Boolean, onClick: () -> Unit) = add { PortChip(name, null, on, more, onClick = onClick) }
    fun sign(picture: Int, said: String, onClick: () -> Unit) = add { PortChip(null, picture, false, said = said, onClick = onClick) }
}

@Composable
private fun Chips(content: ChipScope.() -> Unit) {
    val all = ArrayList<@Composable () -> Unit>()
    ChipScope { all += it }.content()
    LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) { items(all) { it() } }
}

@Composable
internal fun ConsoleTile(c: Console, games: Int, focus: FocusRequester?, onLong: () -> Unit, onClick: () -> Unit) {
    val colour = Color(c.colour)
    val lacks = RetroGames.missing(c).isNotEmpty()
    Column(Modifier.fillMaxWidth().choice(RoundedCornerShape(14.dp), 1.04f, focus, onLong = onLong, onClick = onClick).background(Color.White.copy(alpha = 0.05f))) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.92f).background(Brush.radialGradient(listOf(colour, colour.copy(alpha = 0.35f)))), contentAlignment = Alignment.Center) {
            consolePicture(c.id)?.let { Image(it, null, Modifier.fillMaxSize(0.74f), contentScale = ContentScale.Fit) } ?: Text(c.short, color = Color.White, fontWeight = FontWeight.Black)
            if (lacks) Text("BIOS missing", Modifier.align(Alignment.TopStart).padding(6.dp).background(Color(0xD90B0F1A), RoundedCornerShape(7.dp)).padding(horizontal = 6.dp, vertical = 2.dp), color = AMBER, fontWeight = FontWeight.Bold, maxLines = 1, style = MaterialTheme.typography.labelSmall)
        }
        Row(Modifier.padding(horizontal = 9.dp, vertical = 7.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            Name(c.title, Modifier.weight(1f), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            Name("$games", color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun RetroTile(g: RetroGame, says: Boolean, focus: FocusRequester?, onLong: () -> Unit, onClick: () -> Unit) {
    val colour = Color(g.system.colour)
    Column(Modifier.fillMaxWidth().choice(RoundedCornerShape(14.dp), 1.04f, focus, onLong = onLong, onClick = onClick).background(Color.White.copy(alpha = 0.05f))) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.74f).background(Brush.verticalGradient(listOf(colour.copy(alpha = 0.75f), colour.copy(alpha = 0.25f)))), contentAlignment = Alignment.Center) {
            val picture = rememberPicture(g.cover.takeIf { it.isFile }, 400, RetroGames.art)
            if (picture != null) Image(picture, null, Modifier.fillMaxSize(), contentScale = if (picture.width > picture.height * 0.9f) ContentScale.Fit else ContentScale.Crop)
            else Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                consolePicture(g.console)?.let { Image(it, null, Modifier.size(44.dp), alpha = 0.6f) }
                Name(g.name, Modifier.padding(horizontal = 8.dp), color = Color.White.copy(alpha = 0.85f), fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            }
            if (says) Text(g.system.short, Modifier.align(Alignment.TopStart).padding(6.dp).background(Color(0xD90B0F1A), RoundedCornerShape(7.dp)).padding(horizontal = 6.dp, vertical = 2.dp), color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, style = MaterialTheme.typography.labelSmall)
        }
        Name(g.name, Modifier.padding(horizontal = 9.dp, vertical = 7.dp), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
    }
}

/** The user's folders: one for all consoles, or one console's. */
@Composable
private fun FoldersSheet(onClose: () -> Unit, look: () -> Unit) {
    var picking by remember { mutableStateOf(false) }
    var one by remember { mutableStateOf<File?>(null) }
    if (picking) {
        FilePicker("Folder with games", { picking = false }, folder = true, accept = { false }) { d ->
            picking = false
            // A folder that is itself a console's, or one with a folder for each.
            val inside = d.listFiles().orEmpty().filter { it.isDirectory }
            if (Consoles.named(d.name) != null || inside.any { Consoles.named(it.name) != null }) { RetroGames.add(d); look() } else one = d
        }
        return
    }
    one?.let { d ->
        Sheet(Words.of("What is in \"{}\"?", d.name), { one = null }) {
            Line("A folder for each console", chosen = false) { RetroGames.add(d); one = null; look() }
            for (c in Consoles.all) Line(c.title) { RetroGames.add(d, c); one = null; look() }
        }
        return
    }
    var gone by remember { mutableStateOf<RetroGames.Folder?>(null) }
    gone?.let { f -> Sheet(f.path, { gone = null }, bottom = { PillButton("Take out", main = true) { thread { RetroGames.remove(f) }; gone = null } }) { Text("Its games are no longer shown. The files stay where they are.", color = Color.White) }; return }
    Sheet("Folders", onClose, bottom = { if (RetroGames.folders.isNotEmpty()) PillButton("Look again") { look(); onClose() }; PillButton("Add a folder", main = true) { picking = true } }) {
        if (RetroGames.folders.isEmpty()) Text("Choose your folder with games, or the folder of one console. BIOS files in it are found, too.", Modifier.padding(horizontal = 8.dp), color = Color.White)
        for (f in RetroGames.folders) Line(File(f.path).name, Consoles.of(f.console)?.short ?: "All consoles", note = f.path, id = f.path, icon = { Drawn(R.drawable.folder) }) { gone = f }
        RetroGames.looking?.let { Text(if (it.isEmpty()) "Looking for games" else Words.of("Looking for games") + ": $it", Modifier.padding(horizontal = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** Everything about one console: its engine's settings, its buttons, its BIOS. */
@Composable
private fun ConsoleSheet(c: Console, onClose: () -> Unit, first: Int = 0, look: () -> Unit) {
    val context = LocalContext.current
    var tab by remember { mutableIntStateOf(first) }
    var version by remember { mutableIntStateOf(0) }
    var keys by remember { mutableStateOf(false) }
    var file by remember { mutableStateOf(false) }
    val core = remember(version) { RetroGames.core(c) }
    val about = remember(core) { RetroGames.about(core) }
    if (keys) { KeysSheet(c, about, { keys = false; version++ }) { o, t -> RetroGames.keys(c.id, o, t) }; return }
    if (file) { FilePicker("BIOS file", { file = false }, folder = false, accept = { it.length() in 256..16_777_216L }) { f -> file = false; val b = runCatching { RetroGames.take(f, c.bios) }.getOrNull(); if (b == null) Toast.makeText(context, Words.of("This is no BIOS file {} can use", c.title), Toast.LENGTH_LONG).show(); version++ }; return }
    Sheet(c.title, onClose, tabs = listOf("Settings", "Controls", "Engine") + if (c.bios.isNotEmpty()) listOf("BIOS") else emptyList(), tab = tab, onTab = { tab = it }, width = 620.dp) {
        version.let {
            when (tab) {
                0 -> {
                    Line("Go on where you stopped", onOff(RetroGames.value(c.id, "resume") == "on")) { RetroGames.value(c.id, "resume", if (RetroGames.value(c.id, "resume") == "on") null else "on"); version++ }
                    Pick("Shape", named(RetroScreen.SHAPES), RetroGames.value(c.id, "shape")?.toIntOrNull() ?: 0) { RetroGames.value(c.id, "shape", "$it"); version++ }
                    Pick("Screen", named(RetroScreen.LOOKS), RetroGames.value(c.id, "look")?.toIntOrNull() ?: 0) { RetroGames.value(c.id, "look", "$it"); version++ }
                    val now = remember(version, core) { core.start + RetroGames.settings(c.id, core) }
                    EngineLines(core, about, { now[it.key] ?: it.standard }) { s, v -> RetroGames.set(c.id, core, s.key, v); version++ }
                }
                1 -> RetroPadLines(c, about, { RetroGames.device(c, core.id, null, it) }, { keys = true }, { n, v -> RetroGames.value(c.id, n, v); version++ }) { port, id -> RetroGames.value(c.id, "device$port", "$id"); version++ }
                2 -> EngineTab(c, core) { version++ }
                else -> {
                    for (b in c.bios) { val there = RetroGames.at(b) != null; Line(b.name.substringAfterLast('/').let { if (it == "*") "PlayStation 2 BIOS" else it }, if (there) "✓" else if (b.needed) "Missing" else "Not needed", tint = if (there) Color(0xFF34D399) else if (b.needed) AMBER else null) { file = true } }
                    Line("Choose a file") { file = true }
                    Text("BIOS files are looked for in your folders, whatever they are called. They come only from your own console.", Modifier.padding(horizontal = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EngineTab(c: Console, core: Core, changed: () -> Unit) {
    val scope = rememberCoroutineScope()
    var part by remember { mutableStateOf<Float?>(null) }
    var wrong by remember { mutableStateOf<String?>(null) }
    if (c.cores.size > 1) Pick("Engine", c.cores.map { id -> Consoles.cores.getValue(id) }.mapIndexed { i, k -> Option(k.title, k.id, if (i == 0) Words.of("Recommended") else null) }, core.id) { RetroGames.core(c.id, if (it == c.core) null else it); changed() }
    else Line("Engine", core.title) {}
    val here = RetroEngines.file(core).isFile
    Line("Licence", core.licence) {}
    if (here) Line("On this device", "${size(RetroEngines.size(core))} · ${day(RetroEngines.date(core))}") {}
    part?.let { LinearProgressIndicator({ it }, Modifier.fillMaxWidth().padding(8.dp)) }
    wrong?.let { Text(it, Modifier.padding(horizontal = 8.dp), color = MaterialTheme.colorScheme.error) }
    fun get(again: Boolean) { if (part != null) return; part = 0f; wrong = null; scope.launch { withContext(Dispatchers.IO) { runCatching { RetroEngines.get(core, again) { part = it } } }.onFailure { wrong = it.message ?: "No connection" }; part = null; changed() } }
    Line(if (here) "Get the newest version" else "Download") { get(true) }
    if (here) Line("Delete the engine", warn = true) { RetroEngines.remove(core); changed() }
    Text("The engines are made by others and come from libretro, as in RetroArch.", Modifier.padding(horizontal = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
}

/** One game: its engine, its cover, its file. */
@Composable
private fun RetroOptions(g: RetroGame, onClose: () -> Unit, onPlay: () -> Unit, onConsole: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var version by remember { mutableIntStateOf(0) }
    var picture by remember { mutableStateOf(false) }
    if (picture) { FilePicker("Cover", { picture = false }, folder = false, accept = { it.extension.lowercase() in setOf("jpg", "jpeg", "png", "webp") }) { f -> picture = false; scope.launch(Dispatchers.IO) { if (runCatching { RetroArt.keep(f.readBytes(), g.cover) }.getOrDefault(false)) RetroGames.art++ } }; return }
    val main = remember { FocusRequester() }
    Sheet(g.name, onClose, bottom = { PillButton("Play", main = true, focus = main) { onClose(); onPlay() } }) {
        version.let {
            val c = g.system
            val core = RetroGames.core(g)
            if (c.cores.size > 1) Pick("Engine", listOf(Option(Words.of("As for {}", c.short) + " (${RetroGames.core(c).title})", "")) + c.cores.map { Option(Consoles.cores.getValue(it).title, it) }, RetroGames.value(g.id, "core").orEmpty(), core.title) { RetroGames.core(g.id, it.ifEmpty { null }); version++ }
            Line("Settings for {}".let { Words.of(it, c.title) }) { onClose(); onConsole() }
            if (RetroGames.settings(g.id, core).isNotEmpty()) Line("Own settings of this game", "Remove", warn = true) { RetroGames.reset(g.id, core); version++ }
            Line("Choose a cover") { picture = true }
            Line("Find the cover again") { g.cover.delete(); RetroGames.art++; scope.launch(Dispatchers.IO) { val ok = runCatching { RetroArt.find(g) }.getOrDefault(false); if (ok) RetroGames.art++; withContext(Dispatchers.Main) { if (!ok) Toast.makeText(context, Words.of("No cover found"), Toast.LENGTH_SHORT).show() } } }
            Line("File", note = g.file) {}
            if (g.discs.size > 1) Line("Discs", "${g.discs.size}") {}
        }
    }
}

/** Whether one of the app's other processes is there. */
/** Whether it ended by a fault of its own, not by the user's or Android's hand. */
private fun MainActivity.crashed(name: String) = getSystemService(android.app.ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 16).firstOrNull { it.processName.endsWith(name) }?.reason in setOf(android.app.ApplicationExitInfo.REASON_CRASH, android.app.ApplicationExitInfo.REASON_CRASH_NATIVE, android.app.ApplicationExitInfo.REASON_ANR, android.app.ApplicationExitInfo.REASON_INITIALIZATION_FAILURE)
internal fun MainActivity.runs(name: String) = getSystemService(android.app.ActivityManager::class.java).runningAppProcesses.orEmpty().any { it.processName.endsWith(name) }
