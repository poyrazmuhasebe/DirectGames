package com.directgames.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.directgames.MainActivity
import com.directgames.core.Saves
import com.directgames.core.Words
import com.directgames.retro.Console
import com.directgames.retro.RetroSaves
import com.directgames.retro.RetroScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/** The consoles there are saves of, each with the number of its games that have some. */
@Composable
internal fun RetroSavesGrid(activity: MainActivity, tabs: @Composable () -> Unit, files: (() -> Unit) -> Unit) {
    var version by remember { mutableIntStateOf(0) }
    var open by remember { mutableStateOf<Console?>(null) }
    val list by produceState<List<Pair<Console, Int>>?>(null, version, activity.visits.intValue) { value = withContext(Dispatchers.IO) { RetroSaves.consoles() } }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.widthIn(max = 640.dp).padding(horizontal = 16.dp, vertical = 4.dp)) { tabs() }
        val l = list ?: return@Column
        if (l.isEmpty()) Text("No saves yet", Modifier.fillMaxWidth().padding(24.dp), color = Color.White, textAlign = TextAlign.Center)
        else LazyVerticalGrid(GridCells.Adaptive(118.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(l, key = { it.first.id }) { (c, n) -> ConsoleTile(c, n, Modifier.fillMaxWidth(), null, {}) { files { open = c } } }
        }
    }
    open?.let { c -> ConsoleSaves(activity, c) { open = null; version++ } }
}

/** One console: what its games share, then game by game. */
@Composable
private fun ConsoleSaves(activity: MainActivity, c: Console, onClose: () -> Unit) {
    var version by remember { mutableIntStateOf(0) }
    var open by remember { mutableStateOf<RetroSaves.Lot?>(null) }
    val list by produceState<List<Pair<RetroSaves.Lot, Long>>?>(null, version) { value = withContext(Dispatchers.IO) { RetroSaves.listed(c).map { it to (it.date.takeIf { d -> d > 0 } ?: RetroSaves.list(it).firstOrNull()?.date ?: 0L) } } }
    open?.let { l -> LotSheet(activity, l) { open = null; version++ }; return }
    Sheet(c.title, onClose) {
        val l = list
        if (l == null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp))
        else if (l.isEmpty()) Text("No saves yet", Modifier.padding(12.dp), color = Color.White)
        else for ((lot, date) in l) Line(lot.title, if (date > 0) day(date) else null, id = lot.name) { open = lot }
    }
}

/** One game's saves: the places saved from the menu with their pictures, and backups to make, put back and delete. */
@Composable
private fun LotSheet(activity: MainActivity, start: RetroSaves.Lot, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var lot by remember { mutableStateOf(start) }
    var list by remember { mutableStateOf(RetroSaves.list(start)) }
    var version by remember { mutableIntStateOf(0) }
    var backup by remember { mutableStateOf<Saves.Backup?>(null) }
    var slot by remember { mutableStateOf<RetroSaves.Slot?>(null) }
    var delete by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    fun run(done: String?, changes: Boolean = true, work: () -> Any?) {
        busy = true
        scope.launch {
            val r = runCatching { withContext(Dispatchers.IO) {
                // A game that stands still behind the app would write its own over what is put there.
                if (changes && RetroScreen.running.isFile && activity.runs(":retro")) throw IOException("Close the game first")
                work().also { lot = RetroSaves.again(lot) }
            } }
            busy = false; backup = null; slot = null; delete = false; version++; list = RetroSaves.list(lot)
            r.fold({ if (it == null) "Nothing to back up yet" else done }, { it.message ?: "That did not work" })?.let { Toast.makeText(activity, it, Toast.LENGTH_LONG).show() }
        }
    }
    val b = backup; val s = slot
    when {
        busy -> Sheet(lot.title, {}) { LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp)) }
        b != null -> Sheet(day(b.date), { backup = null }) {
            Line("Restore") { run("Restored") { RetroSaves.restore(lot, b.file) } }
            Line("Delete", warn = true) { b.file.delete(); list = RetroSaves.list(lot); backup = null }
        }
        s != null -> Sheet(day(s.file.lastModified()), { slot = null }) {
            rememberPicture(s.picture.takeIf { it.isFile }, 640, version)?.let { Image(it, null, Modifier.fillMaxWidth().heightIn(max = 220.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Fit) }
            Line("Delete", warn = true) { run(null) { RetroSaves.delete(s) } }
        }
        delete -> Sheet(Words.of("Delete the saves"), { delete = false }, bottom = {
            PillButton("Keep") { delete = false }
            PillButton("Delete", main = true) { run(null) { RetroSaves.delete(lot) } }
        }) { Text(lot.title, Modifier.padding(horizontal = 8.dp), color = Color.White) }
        else -> Sheet(lot.title, onClose, bottom = { PillButton("Back up now", main = true) { run("Backed up", changes = false) { RetroSaves.backUp(lot, automatic = false) } } }) {
            if (lot.files.isNotEmpty()) Text(Words.of("Saves") + "  ·  " + day(lot.files.values.maxOf { it.lastModified() }), Modifier.padding(horizontal = 8.dp), color = Color.White)
            if (lot.slots.isNotEmpty()) SlotRow(lot, version) { slot = it }
            for (x in list) Line(day(x.date), if (x.automatic) "Automatic" else null, id = x.file.name) { backup = x }
            if (list.isEmpty()) Text("No backups yet", Modifier.padding(horizontal = 8.dp), color = Color.White)
            if (lot.files.isNotEmpty() || lot.slots.isNotEmpty()) Line("Delete the saves", warn = true) { delete = true }
        }
    }
}

@Composable
private fun SlotRow(lot: RetroSaves.Lot, version: Int, onPick: (RetroSaves.Slot) -> Unit) {
    val lines = LocalLines.current
    for (row in lot.slots.chunked(3)) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
        for (s in row) Box(Modifier.weight(1f).aspectRatio(1.33f).choice(RoundedCornerShape(10.dp), 1.03f, onFocus = { lines?.used("slot${s.name}") }) { onPick(s) }.clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.06f)), contentAlignment = Alignment.Center) {
            rememberPicture(s.picture.takeIf { it.isFile }, 240, version)?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            Name(if (s.name == "auto") "▶" else s.name, Modifier.align(Alignment.BottomEnd).padding(4.dp).background(Color(0xB00B0F1A), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp), color = Color.White, style = MaterialTheme.typography.labelSmall)
        }
        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
    }
}
