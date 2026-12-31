package com.directgames.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.directgames.R
import com.directgames.core.*
import com.directgames.stores.Downloads
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun AddGame(onClose: () -> Unit, onAdded: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var mode by remember { mutableIntStateOf(0) }
    var found by remember { mutableStateOf<List<GameFinder.Found>?>(null) }
    var chosen by remember { mutableStateOf(setOf<String>()) }
    var busy by remember { mutableStateOf(false) }
    var image by remember { mutableStateOf<MacImage?>(null) }

    fun add(list: List<GameFinder.Found>) {
        busy = true
        scope.launch {
            withContext(Dispatchers.IO) {
                for (f in list) Library.add(f.exe, f.name, f.mac)
                withContext(Dispatchers.Main) { onAdded() }
                withContext(Dispatchers.Main) { onClose() }
            }
        }
    }

    val results = found
    when {
        busy -> Sheet("Adding", {}) { LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp)) }
        results != null -> Sheet(if (results.isEmpty()) "No games found" else "${results.size} found", { found = null }, bottom = {
            if (chosen.isNotEmpty()) PillButton("Add ${chosen.size}", main = true) { add(results.filter { it.exe.path in chosen }) }
        }) {
            for (f in results) Line(f.name, if (f.mac) "Mac" else f.exe.name, chosen = f.exe.path in chosen, icon = { ProgramIcon(f.exe) }) { chosen = if (f.exe.path in chosen) chosen - f.exe.path else chosen + f.exe.path }
        }
        mode == 1 -> FilePicker("Games folder", { mode = 0 }, folder = true, accept = { false }, hidden = true) { dir ->
            scope.launch {
                val have = withContext(Dispatchers.IO) { Library.load().map { it.exe }.toSet() }
                val r = withContext(Dispatchers.IO) { GameFinder.find(dir) }.filter { it.exe.path !in have }
                chosen = r.map { it.exe.path }.toSet()
                found = r
            }
        }
        mode == 2 -> FilePicker("Game .exe", { mode = 0 }, folder = false, accept = { it.extension.equals("exe", true) }, hidden = true) { exe ->
            busy = true
            scope.launch {
                val name = withContext(Dispatchers.IO) { runCatching { GameNames.known(exe, ExeInfo.read(exe)?.product).names.firstOrNull() }.getOrNull() }
                add(listOf(GameFinder.Found(name ?: exe.nameWithoutExtension, exe)))
            }
        }
        mode == 3 -> AndroidPicker({ mode = 0 }) { list ->
            busy = true
            scope.launch {
                withContext(Dispatchers.IO) { for (a in list) AndroidGames.add(context, a) }
                onAdded(); onClose()
            }
        }
        mode == 4 -> FilePicker("Mac game (.dmg)", { mode = 0 }, folder = false, accept = { it.extension.equals("dmg", true) }, hidden = true) { f -> if (MacImage.jobs.any { it.file == f }) onClose() else { image = MacImage(f); mode = 5 } }
        mode == 5 -> image?.let { i -> ImageSheet(i, { mode = 0 }, onClose) }
        else -> Sheet("Add game", onClose) {
            Line("Games folder", icon = { Drawn(R.drawable.folder) }) { mode = 1 }
            Line("Game .exe", icon = { Drawn(R.drawable.program) }) { mode = 2 }
            if (Mac.supported) Line("Mac game (folder)", icon = { Drawn(R.drawable.folder) }) { mode = 1 }
            if (Mac.supported) Line("Mac game (.dmg)", icon = { Drawn(R.drawable.program) }) { mode = 4 }
            Line("Android game", icon = { Drawn(R.drawable.android_game) }) { mode = 3 }
        }
    }
}

/** A game out of a disk image: what is in it, where it goes, and how far it has come. */
@Composable
private fun ImageSheet(image: MacImage, onBack: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val places = remember { storages(context) }
    var place by remember { mutableStateOf(places.maxByOrNull { Downloads.free(it.dir) } ?: places.first()) }
    var working by remember { mutableStateOf(false) }
    var wrong by remember { mutableStateOf<String?>(null) }
    val found by produceState<com.K1rAQu.Machlator.DmgInstaller.Found?>(null, image) { value = withContext(Dispatchers.IO) { runCatching { image.look() }.onFailure { android.util.Log.w("DirectGames", "image", it); wrong = (it as? java.io.IOException)?.message ?: "The file could not be read" }.getOrNull() } }
    val f = found
    val problem = image.problem ?: wrong
    val free = looked(place) { Downloads.free(place.dir) }
    val fits = f != null && free != null && f.bytes < free
    LaunchedEffect(image.added) { if (image.added != null) onClose() }
    // Closed while it works, it goes on in the list of downloads.
    Sheet(f?.name?.removeSuffix(".app") ?: image.file.name, { if (working) onClose() else onBack() }, bottom = {
        if (f != null && problem == null && !working) {
            Text(Words.of(size(f.bytes)) + if (fits || free == null) "" else Words.of(", not enough space"), Modifier.weight(1f).padding(start = 8.dp).align(Alignment.CenterVertically), color = androidx.compose.ui.graphics.Color.White)
            PillButton("Install", main = true, enabled = fits) { working = true; image.install(f, place.dir) }
        } else if (working && problem == null) { PillButton("Cancel") { image.remove(); onBack() }; PillButton("Minimize", main = true) { onClose() } }
    }) {
        when {
            problem != null -> Text(problem, Modifier.padding(12.dp), color = androidx.compose.ui.graphics.Color.White)
            f == null -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp))
            working -> Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(imageSays(image), Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${(image.part * 100).toInt()} %", color = androidx.compose.ui.graphics.Color.White)
                }
                LinearProgressIndicator({ image.part }, Modifier.fillMaxWidth().height(6.dp), gapSize = 0.dp, drawStopIndicator = {})
            }
            else -> {
                Pick("Where", places.map { Option(it.name, it, Words.of("{} free", Words.of(size(Downloads.free(it.dir))))) }, place) { place = it }
                Room(null, f.bytes, free)
            }
        }
    }
}

/** The apps on this phone: what calls itself a game first, everything else in the second tab. */
@Composable
private fun AndroidPicker(onClose: () -> Unit, onAdd: (List<AndroidGames.App>) -> Unit) {
    val context = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    var chosen by remember { mutableStateOf(setOf<AndroidGames.App>()) }
    val apps by produceState<List<AndroidGames.App>?>(null) {
        value = withContext(Dispatchers.IO) {
            val have = Library.load().mapNotNull { it.app }.toSet()
            AndroidGames.all(context).filter { it.id !in have }
        }
    }
    Sheet("Android game", onClose, scroll = false, tabs = listOf("Games", "All apps"), tab = tab, onTab = { tab = it }, bottom = {
        if (chosen.isNotEmpty()) PillButton("Add ${chosen.size}", main = true) { onAdd(chosen.toList()) }
    }) {
        val list = apps?.filter { tab == 1 || it.game }
        when {
            list == null -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp))
            list.isEmpty() -> Text(if (tab == 0) "No games found" else "No apps found", Modifier.padding(12.dp), color = androidx.compose.ui.graphics.Color.White)
            else -> SheetList {
                items(list, key = { it.id }) { a -> Line(a.name, chosen = a in chosen, icon = { AppIcon(a.id) }) { chosen = if (a in chosen) chosen - a else chosen + a } }
            }
        }
    }
}

@Composable
private fun AppIcon(id: String) {
    val context = LocalContext.current
    val picture by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, id) { value = withContext(Dispatchers.IO) { AndroidGames.icon(context, id, 96)?.asImageBitmap() } }
    Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) { picture?.let { Image(it, null, Modifier.fillMaxSize()) } }
}
