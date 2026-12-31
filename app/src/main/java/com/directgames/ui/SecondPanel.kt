package com.directgames.ui

import android.content.Context
import android.media.AudioManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.directgames.R
import com.directgames.core.Look
import com.directgames.core.Lossless
import com.directgames.core.Settings
import com.directgames.play.Big
import com.directgames.play.PadState
import com.directgames.play.SecondScreen
import com.directgames.play.Touch
import com.directgames.stores.StoreId
import com.winlator.star.widget.HudMetrics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

/** The pages of the other screen, as Settings.secondPage keeps them. */
object SecondPage { const val NUMBERS = 0; const val MENU = 1; /** The console's own second screen. */ const val GAME = 2; /** Steam or GOG, for their games. */ const val STORE = 3
    /** The user's big buttons; a touchpad with a keyboard; a controller. */
    const val KEYS = 4; const val BOARD = 5; const val PAD = 6
}

private val CARD = RoundedCornerShape(14.dp)
private val GAP = 8.dp

/** What the other screen asks of a running game (play/PlayScreen.kt). */
interface Beside {
    val second: SecondScreen
    /** The menu has the controller. */
    val menu: Boolean
    fun closeMenu()
    val picks: Picks
    val lines: List<LineMemory>
    val places: List<ListPlace>
    /** Something in the menu is selected; [lost] goes up when a button finds nothing selected. */
    var selected: Boolean
    val lost: Int
    fun menuInFront(open: Boolean)
    /** The first screen says what is going on: the start, the end, a question. */
    val busy: Boolean
    val halted: Boolean get() = false
    fun goOn() {}
    val art: File?
    /** Pictures a second, and how long the slowest of a hundred took. */
    fun reading(): Pair<Float, Float>
    fun numbers(): Numbers
    @Composable fun MenuHere(modifier: Modifier)
    /** What lies on the other screen, one of [SecondPage]. */
    var page: Int
        get() = Settings.secondPage.takeIf { it in pages } ?: SecondPage.NUMBERS
        set(v) { Settings.secondPage = v }
    /** All that can lie there, in the order of the buttons for them. */
    val pages: List<Int> get() = listOfNotNull(SecondPage.GAME.takeIf { twin }, SecondPage.NUMBERS, SecondPage.MENU, SecondPage.KEYS.takeIf { deck != null }, SecondPage.BOARD.takeIf { deck != null }, SecondPage.PAD.takeIf { padHere }, SecondPage.STORE.takeIf { shop != null })
    /** The big buttons, for what knows keys and a mouse. */
    val deck: List<Big>? get() = null
    fun deck(all: List<Big>) {}
    /** Everything that is held there now. */
    fun hold(acts: Set<Int>) {}
    /** Letters that no key of a keyboard has. */
    fun write(text: String) {}
    /** The phone's own keyboard is wanted. */
    fun typeHere() {}
    /** No controller is connected. */
    val noPad: Boolean get() = false
    /** There can be one on the screen. */
    val padHere: Boolean get() = false
    fun pad(s: PadState?) {}
    val pointer: Touch? get() = null
    /** The store of the game, with a page of its own there. */
    val shop: StorePage? get() = null
    /** The console has two screens itself: the lower one can lie there. */
    val twin: Boolean get() = false
    /** What this game does with the other screen; null = as in the app. */
    var secondOwn: String?
        get() = null
        set(_) {}
    fun useSecond(v: String?) {}
    /** The tab of the menu that opens next. */
    fun leaf(tab: String) { Settings.menuTab = when (tab) { "Frames" -> 1; "Picture" -> 2; else -> 0 } }
    /** What can be changed with one touch, beside the volume; [more] opens a tab of the menu. */
    @Composable fun Switches(row: RowScope, more: (String) -> Unit)
}

/** What the HUD says, too; shares from 0 to 1, memory in MB. */
class Numbers(val busy: Float?, val heat: Int?, val chip: Float?, val chipHeat: Int?, val used: Long, val total: Long, val battery: Int?, val watts: Float, val charging: Boolean) {
    companion object {
        fun of(s: HudMetrics.Snapshot, busy: Float? = null) = Numbers(
            busy ?: s.cpuPercent?.let { it / 100f }, s.cpuTempC, s.gpuPercent?.let { it / 100f }, s.gpuTempC, s.ramUsedBytes shr 20, s.ramTotalBytes shr 20,
            s.battery.percent, kotlin.math.abs(s.battery.watts), s.battery.charging,
        )
    }
}

/** What the screen without the game shows (play/SecondScreen.kt). */
@Composable
fun SecondPanel(a: Beside) {
    val asleep = a.second.dark && !a.menu
    val game = a.twin && a.page == SecondPage.GAME && !a.menu && !asleep && !a.busy && !a.halted
    Box(if (game) Modifier.fillMaxSize() else Modifier.fillMaxSize().background(Night)) { Panel(a, asleep, game) }
}

@Composable
private fun BoxScope.Panel(a: Beside, asleep: Boolean, game: Boolean) {
    SideEffect { a.second.light(!asleep) }
    when {
        asleep -> Box(Modifier.fillMaxSize().background(Color.Black).clickable(remember { MutableInteractionSource() }, null) { a.second.sleep(false) })
        // The first screen says what is going on.
        a.busy || a.halted -> {
            Backdrop(a.art)
            if (a.halted && !a.second.swapped) Box(Modifier.align(Alignment.Center)) { PillButton("Resume", main = true) { a.goOn() } }
        }
        // The console's own screen lies below; only the way to the menu is ours.
        game -> Box(Modifier.align(Alignment.BottomEnd).safeDrawingPadding().padding(4.dp).size(44.dp).alpha(0.45f).choice(RoundedCornerShape(50)) { a.page = SecondPage.MENU }.semantics { contentDescription = "Settings" }, contentAlignment = Alignment.Center) { Image(painterResource(R.drawable.sliders), null, Modifier.size(22.dp)) }
        else -> {
            Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Indigo.copy(alpha = 0.22f), Color.Transparent, Indigo.copy(alpha = 0.12f)))))
            // The controller opened the menu: it is shown, and afterwards what was there before.
            val page = if (a.menu) SecondPage.MENU else a.page
            fun go(to: Int) { if (to != SecondPage.MENU && a.menu) a.closeMenu(); a.picks.open = null; a.page = to }
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // At the top: below it would be hit while typing and with the thumbs.
                PanelBar(page, { go(it) }, { a.second.swap() }, a.shop?.place?.store, a.pages) { if (a.menu) a.closeMenu(); a.second.sleep(true) }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    val shop = a.shop
                    if (page == SecondPage.MENU) a.MenuHere(Modifier.fillMaxSize())
                    else if (page == SecondPage.STORE && shop != null) StoreBeside(shop, Modifier.fillMaxSize())
                    else if (page == SecondPage.KEYS && a.deck != null) DeckPage(a.deck.orEmpty(), a::hold) { a.deck(it) }
                    else if (page == SecondPage.BOARD) a.pointer?.let { BoardPage(it, a::hold, a::write, a::typeHere) }
                    else if (page == SecondPage.PAD) PadPage(a::pad) { go(SecondPage.MENU) }
                    else NumbersPage(a) { tab -> a.leaf(tab); go(SecondPage.MENU) }
                }
            }
        }
    }
}

/** In every menu, once there is another screen. */
@Composable
fun SecondLines(a: Beside) {
    if (a.second.there) GameSecondPick(a.secondOwn) { a.useSecond(it) }
    if (a.second.open) Line("Swap screens") { a.second.swap() }
}

internal val SECONDS = listOf(Option("Automatic", SecondScreen.AUTO), Option("On", SecondScreen.ON), Option("Off", SecondScreen.OFF))

/** For one game. */
@Composable
internal fun GameSecondPick(now: String?, set: (String?) -> Unit) = Pick("Second screen", listOf(Option<String?>("As in the app", null, SECONDS.first { it.value == Settings.second }.name)) + SECONDS.map { Option<String?>(it.name, it.value) }, now) { set(it) }

@Composable
internal fun PanelBar(page: Int, onPage: (Int) -> Unit, onSwap: () -> Unit, store: StoreId? = null, pages: List<Int> = listOfNotNull(SecondPage.NUMBERS, SecondPage.MENU, SecondPage.STORE.takeIf { store != null }), onSleep: () -> Unit) {
    val shape = RoundedCornerShape(28.dp)
    @Composable fun RowScope.button(picture: Int, name: String, on: Boolean, act: () -> Unit) = Box(
        Modifier.weight(1f).fillMaxHeight().choice(RoundedCornerShape(24.dp)) { act() }.semantics { contentDescription = name }
            .then(if (on) Modifier.background(Brush.horizontalGradient(listOf(Cyan.copy(alpha = 0.35f), Indigo.copy(alpha = 0.35f)))) else Modifier),
        contentAlignment = Alignment.Center,
    ) { Image(painterResource(picture), null, Modifier.size(24.dp).alpha(if (on) 1f else 0.7f)) }
    Row(Modifier.fillMaxWidth().height(56.dp).glass(shape).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (p in pages) {
            val (picture, name) = when (p) {
                SecondPage.GAME -> R.drawable.twin to "Nintendo DS"
                SecondPage.MENU -> R.drawable.sliders to "Settings"
                SecondPage.KEYS -> R.drawable.tiles to "Buttons"
                SecondPage.BOARD -> R.drawable.keyboard to "Keyboard and mouse"
                SecondPage.PAD -> R.drawable.gamepad to "Controller"
                SecondPage.STORE -> (store?.picture ?: continue) to store.title
                else -> R.drawable.numbers to "Performance"
            }
            button(picture, name, page == p) { onPage(p) }
        }
        button(R.drawable.swap, "Swap screens", false, onSwap)
        button(R.drawable.moon, "Off", false, onSleep)
    }
}

/** How a game runs: read again and again, but only while it is looked at. */
@Composable
private fun NumbersPage(a: Beside, onMore: (String) -> Unit) {
    var now by remember { mutableStateOf<Numbers?>(null) }
    var fps by remember { mutableFloatStateOf(0f) }
    var low by remember { mutableIntStateOf(0) }
    val past = remember { mutableStateListOf<Float>() }
    LaunchedEffect(Unit) { while (isActive) { now = withContext(Dispatchers.IO) { runCatching { a.numbers() }.getOrNull() } ?: now; delay(1000) } }
    LaunchedEffect(Unit) {
        while (isActive) {
            val (f, slow) = a.reading()
            fps = f
            low = if (slow > 0) (1000 / slow).roundToInt() else 0
            past += fps
            while (past.size > PAST) past.removeAt(0)
            delay(500)
        }
    }
    NumbersView(fps, low, past, now) { a.Switches(this, onMore); Volume() }
}

@Composable
fun RowScope.LimitQuick(limits: List<Int>, now: Int, onMore: () -> Unit, set: (Int) -> Unit) =
    Quick("Frame limit", if (now == 0) "Off" else "$now", now != 0, onMore) { if (limits.isNotEmpty()) set(limits[(limits.indexOf(now) + 1) % limits.size]) }

/** Frame generation and the upscaler, on and off; what was on last comes back. */
@Composable
fun RowScope.LookQuicks(look: Look, onMore: (String) -> Unit, set: (Look) -> Unit) {
    var made by remember { mutableIntStateOf(0) }
    var scaling by remember { mutableIntStateOf(0) }
    if (look.made != 0) SideEffect { made = look.made }
    if (look.scaling != 0) SideEffect { scaling = look.scaling }
    Quick("Frame generation", if (look.made == 0) "Off" else "${Look.MADE[look.made]} ×${look.times}", look.made != 0, { onMore("Frames") }) {
        set(look.copy(made = if (look.made != 0) 0 else if (made != 0) made else if (Lossless.there) Look.LSFG else Look.WFG))
    }
    Quick("Upscaling", Look.SCALING[look.scaling] ?: "Off", look.scaling != 0, { onMore("Picture") }) { set(look.copy(scaling = if (look.scaling != 0) 0 else if (scaling != 0) scaling else 3)) }
}

private const val PAST = 80

/** The page itself; everything takes its share of whatever size the screen has. */
@Composable
internal fun NumbersView(fps: Float, low: Int, past: List<Float>, n: Numbers?, quick: @Composable RowScope.() -> Unit) =
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(GAP)) {
        Row(Modifier.weight(1.25f).fillMaxWidth().card(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.widthIn(min = 104.dp)) {
                Name("${fps.roundToInt()}", color = Cyan, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.displayMedium, maxLines = 1)
                Name("FPS" + if (low > 0) "  ·  1 % low $low" else "", color = Color.White.copy(alpha = 0.65f), style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
            Graph(past, Modifier.weight(1f).fillMaxHeight().padding(vertical = 4.dp))
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(GAP)) {
            Tile("Processor", n?.busy?.let(::percent) ?: "–", n?.heat?.let { "$it °C" }, n?.busy)
            Tile("Graphics", n?.chip?.let(::percent) ?: "–", n?.chipHeat?.let { "$it °C" }, n?.chip, full = false)
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(GAP)) {
            val total = n?.total ?: 0
            Tile("Memory", if (n != null && total > 0) "${gb(n.used)} GB" else "–", if (total > 0) "/ ${gb(total)}" else null, if (n != null && total > 0) n.used.toFloat() / total else null)
            Tile("Battery", n?.battery?.let { "$it %" } ?: "–", n?.takeIf { it.watts > 0.05f }?.let { (if (it.charging) "+" else "") + String.format(Locale.getDefault(), "%.1f W", it.watts) }, n?.battery?.let { it / 100f }, full = false)
        }
        Row(Modifier.weight(0.95f), horizontalArrangement = Arrangement.spacedBy(GAP), content = quick)
    }

@Composable
private fun Modifier.card() = clip(CARD).background(Color.White.copy(alpha = 0.06f)).padding(horizontal = 14.dp, vertical = 8.dp)

/** [full]: much of it is a warning. */
@Composable
private fun RowScope.Tile(title: String, value: String, beside: String?, part: Float?, full: Boolean = true) = Column(Modifier.weight(1f).fillMaxHeight().card(), verticalArrangement = Arrangement.SpaceBetween) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, Modifier.weight(1f), color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (beside != null) Name(beside, color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
    Name(value, color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge, maxLines = 1)
    Share(part ?: 0f, 5.dp, full && (part ?: 0f) > 0.9f)
}

@Composable
private fun Share(part: Float, height: Dp, warn: Boolean) = Box(Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.12f))) {
    Box(Modifier.fillMaxWidth(part.coerceIn(0f, 1f)).fillMaxHeight().clip(RoundedCornerShape(50)).background(Brush.horizontalGradient(if (warn) listOf(Color(0xFFF59E0B), Color(0xFFEF4444)) else listOf(Cyan, Indigo))))
}

/** Changes with a touch; one that stays longer opens the menu there. */
@Composable
internal fun RowScope.Quick(title: String, value: String, on: Boolean, onMore: () -> Unit, onClick: () -> Unit) = Column(
    Modifier.weight(1f).fillMaxHeight().choice(CARD, onLong = onMore, onClick = onClick)
        .background(if (on) Brush.linearGradient(listOf(Cyan.copy(alpha = 0.42f), Indigo.copy(alpha = 0.5f))) else Brush.linearGradient(listOf(Color.White.copy(alpha = 0.06f), Color.White.copy(alpha = 0.06f))))
        .padding(horizontal = 11.dp, vertical = 8.dp),
    verticalArrangement = Arrangement.SpaceBetween,
) {
    Text(title, color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(value, color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** The phone's volume, moved with a finger. */
@Composable
private fun RowScope.Volume() {
    val audio = LocalContext.current.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val most = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var now by remember { mutableIntStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC)) }
    LaunchedEffect(Unit) { while (isActive) { delay(700); now = audio.getStreamVolume(AudioManager.STREAM_MUSIC) } }
    fun to(part: Float) { val v = (part.coerceIn(0f, 1f) * most).roundToInt(); if (v != now) { now = v; runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0) } } }
    Column(
        Modifier.weight(1f).fillMaxHeight().clip(CARD).background(Color.White.copy(alpha = 0.06f))
            .pointerInput(Unit) { detectTapGestures { to(it.x / size.width) } }
            .pointerInput(Unit) { detectHorizontalDragGestures { c, _ -> c.consume(); to(c.position.x / size.width) } }
            .padding(horizontal = 11.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Text("Volume", color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Name("${now * 100 / most} %", color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, maxLines = 1)
        Share(now.toFloat() / most, 5.dp, false)
    }
}

/** The last forty seconds; the top is the fastest of them. */
@Composable
private fun Graph(past: List<Float>, modifier: Modifier) = Canvas(modifier) {
    val top = (past.maxOrNull() ?: 0f).coerceAtLeast(30f) * 1.1f
    for (n in 1..2) drawLine(Color.White.copy(alpha = 0.08f), Offset(0f, size.height * n / 3), Offset(size.width, size.height * n / 3))
    if (past.size < 2) return@Canvas
    val step = size.width / (PAST - 1)
    val from = size.width - step * (past.size - 1)
    val line = Path()
    past.forEachIndexed { i, v -> val x = from + i * step; val y = size.height * (1 - v / top); if (i == 0) line.moveTo(x, y) else line.lineTo(x, y) }
    val below = Path().apply { addPath(line); lineTo(size.width, size.height); lineTo(from, size.height); close() }
    drawPath(below, Brush.verticalGradient(listOf(Cyan.copy(alpha = 0.28f), Color.Transparent)))
    drawPath(line, Cyan, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun percent(part: Float) = "${(part * 100).roundToInt()} %"
private fun gb(mb: Long) = String.format(Locale.getDefault(), "%.1f", mb / 1024f)
