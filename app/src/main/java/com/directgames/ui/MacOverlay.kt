package com.directgames.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.K1rAQu.Machlator.TextPrompts
import com.directgames.core.GameEntry
import com.directgames.core.Handling
import com.directgames.core.Look
import com.directgames.core.Settings
import com.directgames.play.MacActivity
import com.directgames.play.MacScreen
import com.directgames.stores.CloudSaves

@Composable
private fun BoxScope.Middle(game: GameEntry?, content: @Composable ColumnScope.() -> Unit) {
    Backdrop(game?.art?.takeIf { it.isFile } ?: game?.picture())
    Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(game?.name ?: "", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, color = Color.White)
        content()
    }
}

/** Before a Mac game and after it. */
@Composable
fun MacDoor(a: MacActivity) = AppTheme {
    Box(Modifier.fillMaxSize()) {
        Middle(a.game) {
            val problem = a.problem
            val question = a.question
            val first = remember { FocusRequester() }
            FocusFirst(first, Triple(a.lost, problem, question))
            when {
                question != null -> {
                    Text("Which saves?", color = Color.White)
                    Column(Modifier.widthIn(max = 420.dp).onFocusChanged { a.selected = it.hasFocus }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val newer = question.here > question.there
                        Line("This device", day(question.here), chosen = newer, focus = if (newer) first else null) { a.answer(CloudSaves.Side.HERE) }
                        Line("Cloud", day(question.there), chosen = !newer, focus = if (newer) null else first) { a.answer(CloudSaves.Side.CLOUD) }
                        Line("Decide later") { a.answer(CloudSaves.Side.NEITHER) }
                    }
                }
                problem != null -> {
                    Text(problem, textAlign = TextAlign.Center, color = Color.White)
                    Row(Modifier.onFocusChanged { a.selected = it.hasFocus }, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        PillButton("Back", main = true, focus = first) { a.finish() }
                        if (a.logged) PillButton("Share log") { a.shareLogs() }
                    }
                }
                else -> {
                    if (a.progress > 0) LinearProgressIndicator({ a.progress }, Modifier.width(240.dp)) else LinearProgressIndicator(Modifier.width(240.dp))
                    if (a.step.isNotEmpty()) Text(a.step, color = Color.White)
                }
            }
        }
    }
}

/** What lies over a Mac game: its start and end, and our menu. */
@Composable
fun MacOverlay(a: MacScreen) = AppTheme {
    Box(Modifier.fillMaxSize()) {
        val game = a.game
        if (a.second.open && a.second.swapped && !a.asks) SecondPanel(a)
        if (a.loading || a.leaving) {
            DisposableEffect(Unit) { a.menuInFront(true); onDispose { a.menuInFront(false) } }
            Middle(game) {
                if (!a.leaving && a.progress > 0) LinearProgressIndicator({ a.progress }, Modifier.width(240.dp)) else LinearProgressIndicator(Modifier.width(240.dp))
                if (a.leaving) Text("Closing the game", color = Color.White)
                else {
                    val first = remember { FocusRequester() }
                    FocusFirst(first, a.lost)
                    PillButton("Cancel", Modifier.onFocusChanged { a.selected = it.hasFocus }, focus = first) { a.quit() }
                }
            }
        }
        a.editor?.let { e -> DisposableEffect(Unit) { a.menuInFront(true); onDispose { a.menuInFront(false) } }; EditorPanel(e) }
        a.asked?.let { q ->
            DisposableEffect(Unit) { a.menuInFront(true); onDispose { a.menuInFront(false) } }
            TextSheet(q.title.ifEmpty { game?.name ?: "" }, q.text, { TextPrompts.answer(q, if (q.buttons.size > 1) 1 else 0, q.text) }) { t -> TextPrompts.answer(q, 0, t) }
        }
        if (a.menu && !a.second.open) MacMenu(a, overGame(), beside = false)
    }
}

/** The menu of a Mac game. */
@Composable
fun MacMenu(a: MacScreen, modifier: Modifier, beside: Boolean) {
    val game = a.game ?: return
    val names = listOf("Game", "Frames", "Picture", "HUD", "Controls")
    var tab by remember { mutableIntStateOf(Settings.menuTab.coerceIn(names.indices)) }
    // As in GameOverlay.
    var version by remember { mutableIntStateOf(0) }
    val look = game.look
    var picking by remember { mutableStateOf(false) }
    if (picking) FilePicker("Lossless.dll", { picking = false }, folder = false, accept = { it.extension.equals("dll", true) }) { f -> picking = false; a.lossless(f) { it?.let { w -> Toast.makeText(a, w, Toast.LENGTH_LONG).show() } } }
    MenuFrame(a, game.name, names, tab, { tab = it; Settings.menuTab = it; a.picks.open = null }, modifier, beside) {
        version.let {
            when (tab) {
                0 -> {
                    if (a.menu) Line("Resume") { a.close() }
                    Line("Keyboard") { a.keyboard() }
                    SecondLines(a)
                    Line("Quit game", warn = true) { a.quit() }
                }
                1 -> {
                    LimitPick(a.limit, null, look, game.hz, a.rates) { a.choose(it ?: 0) }
                    MadeLines(look, a.adding, { picking = true }) { a.look(it) }
                    RefreshPick(game.hz, a.rates) { a.hz(it) }
                }
                2 -> {
                    SizeLine(game) { a.size(it) }
                    PictureLines(game.shape, look, { a.shape(it) }) { a.look(it) }
                }
                3 -> HudLines(a.hudSize, { a.chooseHud(it) }) { a.redrawHud(); version++ }
                else -> {
                    MacPadPick(Handling.now) { version++ }
                    ControlLines(Handling.now, a.layout, true, version, { version++ }, { a.redrawButtons() }, { a.editLayout() }) { a.layout(it) }
                }
            }
        }
    }
}

/** For games that know no controllers. */
@Composable
fun MacPadPick(how: Handling, changed: () -> Unit) =
    Pick("Controller as mouse and keys", listOf(Option("Automatic", "auto"), Option("On", "on"), Option("Off", "off")), how.padAsKeys) { how.padAsKeys = it; changed() }
