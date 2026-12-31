package com.directgames.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.directgames.R
import com.directgames.core.Settings
import com.directgames.play.Act
import com.directgames.play.Big
import com.directgames.play.Board
import com.directgames.play.Deck
import com.directgames.play.Drawing
import com.directgames.play.Layout
import com.directgames.play.LayoutEditor
import com.directgames.play.Names
import com.directgames.play.OnScreen
import com.directgames.play.PadState
import com.directgames.play.Pictures
import com.directgames.play.Touch
import com.directgames.play.controls
import com.directgames.retro.Upright
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.ceil

private val TILE = RoundedCornerShape(16.dp)
private val KEY = RoundedCornerShape(9.dp)
private val lit get() = Brush.linearGradient(listOf(Cyan.copy(alpha = 0.55f), Indigo.copy(alpha = 0.65f)))
private val rest = Brush.linearGradient(listOf(Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.05f)))

/** Held as long as the finger is on it, like a real key. */
@Composable
private fun Modifier.held(key: Any?, onHold: (Boolean) -> Unit): Modifier {
    val now by rememberUpdatedState(onHold)
    val feel = LocalHapticFeedback.current
    return pointerInput(key) { awaitEachGesture { awaitFirstDown().consume(); feel.performHapticFeedback(HapticFeedbackType.KeyboardTap); now(true); try { waitForUpOrCancellation()?.consume() } finally { now(false) } } }
}

/** How many tiles beside each other come nearest to a good shape. */
internal fun across(n: Int, w: Float, h: Float): Int = (1..n.coerceAtLeast(1)).minBy { c -> val rows = ceil(n / c.toFloat()); abs((w / c) / (h / rows) - 1.35f) + (c * rows - n) * 0.2f }

/** The user's own big buttons. [onPress]: everything that is held now. [onChange]: they are different from now on. */
@Composable
fun DeckPage(all: List<Big>, onPress: (Set<Int>) -> Unit, onChange: (List<Big>) -> Unit) {
    var editing by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf<Int?>(null) }
    val down = remember { mutableStateListOf<Int>() }
    fun tell() = onPress(down.flatMap { all.getOrNull(it)?.acts.orEmpty() }.toSet())
    val gone by rememberUpdatedState(onPress)
    DisposableEffect(Unit) { onDispose { gone(emptySet()) } }
    Box(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(bottom = if (editing) 58.dp else 0.dp)) {
            val n = all.size + if (editing && all.size < Deck.MOST) 1 else 0
            val cols = across(n, maxWidth.value, maxHeight.value)
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                for (row in (0 until n).chunked(cols)) Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    for (i in row) {
                        val b = all.getOrNull(i)
                        val on = i in down
                        Box(
                            Modifier.weight(1f).fillMaxHeight().then(
                                if (editing) Modifier.choice(TILE) { if (b == null) { onChange(all + Big(listOf(Names.act("KEY_E")))); open = all.size } else open = i }
                                else Modifier.clip(TILE).held(i to b) { h -> if (h) down += i else down -= i; tell() }
                            ).background(if (on) lit else rest),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (b == null) Name("＋", color = Cyan, style = MaterialTheme.typography.headlineMedium)
                            else Column(Modifier.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (b.picture != 0) Image(painterResource(Pictures.built[b.picture - 1]), null, Modifier.size(34.dp), colorFilter = ColorFilter.tint(if (on) Color.White else Cyan))
                                Name(b.name, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, style = if (b.picture != 0) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.titleLarge)
                            }
                            if (b != null && b.label.isNotEmpty()) Name(b.keys, Modifier.align(Alignment.TopEnd).padding(horizontal = 10.dp, vertical = 7.dp), color = Color.White.copy(alpha = 0.5f), maxLines = 1, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        // Out of the way, and hard to hit by accident.
        if (editing) Box(Modifier.align(Alignment.BottomCenter)) { PillButton("Done", main = true) { editing = false } }
        else Box(Modifier.align(Alignment.TopStart).size(34.dp).alpha(0.45f).choice(RoundedCornerShape(50)) { down.clear(); tell(); editing = true }.semantics { contentDescription = "Edit" }, contentAlignment = Alignment.Center) { Image(painterResource(R.drawable.pencil), null, Modifier.size(17.dp)) }
    }
    val n = open
    val b = n?.let { all.getOrNull(it) }
    if (n != null && b != null) BigSheet(b, { open = null }, { to -> onChange(all.mapIndexed { i, old -> if (i == n) to else old }) }, { by ->
        val to = n + by
        if (to in all.indices) { onChange(all.toMutableList().apply { add(to, removeAt(n)) }); open = to }
    }) { onChange(all.filterIndexed { i, _ -> i != n }); open = null }
}

@Composable
private fun BigSheet(b: Big, onClose: () -> Unit, set: (Big) -> Unit, move: (Int) -> Unit, remove: () -> Unit) {
    var at by remember { mutableStateOf("") }
    when (at) {
        "acts" -> ActSheet(b.acts, several = true, { at = "" }) { set(b.copy(acts = it)) }
        "label" -> TextSheet("Label", b.label, { at = "" }) { set(b.copy(label = it.trim())); at = "" }
        "picture" -> Sheet("Picture", { at = "" }, scroll = false) {
            LazyVerticalGrid(GridCells.Adaptive(64.dp), Modifier.heightIn(max = 300.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(Drawing.BUILT + 1) { i -> Tile(b.picture == i, { set(b.copy(picture = i)); at = "" }) { if (i > 0) Image(painterResource(Pictures.built[i - 1]), "Picture $i", Modifier.fillMaxSize(), colorFilter = ColorFilter.tint(Color.White)) } }
            }
        }
        else -> Sheet("Button", onClose, bottom = { PillButton("‹") { move(-1) }; PillButton("›") { move(1) }; PillButton("Delete") { remove() } }) {
            Line("Action", b.acts.joinToString(" + ") { Names.long(it) }.ifEmpty { "Nothing" }) { at = "acts" }
            Line("Label", b.label.ifEmpty { "Automatic" }) { at = "label" }
            Line("Picture", if (b.picture == 0) "None" else "Built in") { at = "picture" }
        }
    }
}

private val signs = listOf("1234567890", "-[]\\;'`", ",./")
private fun scan(c: Char) = Names.keyboard.firstOrNull { it.short.length == 1 && it.short[0] == c }?.act ?: 0

/**
 * A touchpad, and a keyboard with keys as large as the screen allows. Fingers on the pad do all a mouse's buttons do
 * (play/Touch.kt); with the keyboard put away there is room for those, too. [onText] gets what no key of a keyboard has.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun BoardPage(touch: Touch, onPress: (Set<Int>) -> Unit, onText: (String) -> Unit = {}, onPhone: () -> Unit = {}) {
    val down = remember { mutableStateListOf<Int>() }
    /** Shift, Ctrl and Alt stay until the next key. */
    val stays = remember { mutableStateListOf<Int>() }
    var more by remember { mutableStateOf(false) }
    var side by remember { mutableFloatStateOf(600f) }
    var keys by remember { mutableStateOf(Settings.boardKeys) }
    var other by remember { mutableStateOf(Board.other) }
    var inOther by remember { mutableStateOf(Settings.boardOther) }
    var choosing by remember { mutableStateOf(false) }
    var writing by remember { mutableStateOf<String?>(null) }
    val write by rememberUpdatedState(onText)
    val language = other?.takeIf { inOther } ?: "en"
    val gone by rememberUpdatedState(onPress)
    fun tell() = onPress((down + stays).toSet())
    DisposableEffect(Unit) { onDispose { touch.cancel(); gone(emptySet()) } }
    // A key that is held goes on typing, as on a real keyboard.
    val last = down.lastOrNull()
    LaunchedEffect(last) { if (last == null || last and Act.MOUSE != 0) return@LaunchedEffect; delay(420); while (true) { onPress((down - last + stays).toSet()); delay(18); tell(); delay(42) } }
    LaunchedEffect(writing) { val t = writing ?: return@LaunchedEffect; delay(420); while (true) { write(t); delay(60) } }
    @Composable fun RowScope.letter(c: Char) = Box(
        Modifier.weight(1f).fillMaxHeight().clip(KEY).held(c to language) { h ->
            // Written at once: a short tap is over before anything is drawn anew.
            if (h) { writing = Board.text(c, language, 0x2a in stays)?.also(write) } else { writing = null; if (stays.isNotEmpty()) { stays.clear(); tell() } }
        }
            .background(if (writing != null && writing.equals(Board.text(c, language, false), true)) lit else SolidKey),
        contentAlignment = Alignment.Center,
    ) { Name("$c", color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, style = MaterialTheme.typography.titleMedium) }
    @Composable fun RowScope.key(label: String, act: Int, weight: Float = 1f, stay: Boolean = false, picture: Int = 0) {
        val on = act in down || act in stays
        Box(
            Modifier.weight(weight).fillMaxHeight().clip(KEY).held(act) { h ->
                if (stay) { if (h) { if (act in stays) stays -= act else stays += act; tell() } }
                else if (h) { down += act; tell() } else { down -= act; tell(); if (stays.isNotEmpty() && act and Act.MOUSE == 0) { stays.clear(); tell() } }
            }.background(if (on) lit else SolidKey),
            contentAlignment = Alignment.Center,
        ) { if (picture != 0) Image(painterResource(picture), label, Modifier.size(24.dp), colorFilter = ColorFilter.tint(Color.White)) else Name(label, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, style = if (label.length > 1) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium) }
    }
    val gap = Arrangement.spacedBy(5.dp)
    // A keyboard has its Esc on the left in every language.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { Column(Modifier.fillMaxSize(), verticalArrangement = gap) {
        Box(Modifier.weight(3.5f).fillMaxWidth()) {
            Box(
                Modifier.fillMaxSize().clip(TILE).background(Color(0xFF10151F)).semantics { contentDescription = "Touchpad" }
                    .onSizeChanged { side = minOf(it.width, it.height).toFloat() }.pointerInteropFilter { e -> touch.touch(e, true, side); true },
            )
            Box(Modifier.align(Alignment.TopEnd).padding(4.dp).size(38.dp).alpha(if (keys) 0.45f else 0.8f).choice(RoundedCornerShape(50)) { stays.clear(); tell(); keys = !keys; Settings.boardKeys = keys }.semantics { contentDescription = "Keyboard" }, contentAlignment = Alignment.Center) { Image(painterResource(R.drawable.keyboard), null, Modifier.size(20.dp)) }
        }
        if (!keys) { Row(Modifier.weight(0.9f), horizontalArrangement = gap) { key("left", Act.LEFT, picture = Pictures.built[11]); key("right", Act.RIGHT, picture = Pictures.built[12]) } }
        else {
        val rows = if (more) signs else Board.others[language] ?: Board.english
        // A longer row in the middle needs no room at its sides.
        val edge = if (more) 0.25f else ((rows[0].length - rows[1].length) / 2f).coerceAtLeast(0f)
        for ((i, r) in rows.withIndex()) Row(Modifier.weight(1f), horizontalArrangement = gap) {
            if (i == 1 && edge > 0) Spacer(Modifier.weight(edge))
            if (i == 2) key("⇧", 0x2a, 1.45f, stay = true)
            for (c in r) if (more || Board.text(c, language, false) == null) key("$c", scan(c)) else letter(c)
            if (i == 2 && more) { key("Ins", Names.act("KEY_INSERT")); key("Del", Names.act("KEY_DEL")); key("Home", Names.act("KEY_HOME")); key("End", Names.act("KEY_END")) }
            if (i == 2) key("⌫", 0x0e, 1.45f)
            if (i == 1 && edge > 0) Spacer(Modifier.weight(edge))
        }
        Row(Modifier.weight(1f), horizontalArrangement = gap) {
            key("Esc", 0x01, 1.2f)
            Box(Modifier.weight(1.2f).fillMaxHeight().choice(KEY) { more = !more }.background(SolidKey), contentAlignment = Alignment.Center) { Name(if (more) "ABC" else "123", color = Cyan, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge) }
            Box(Modifier.weight(1.2f).fillMaxHeight().choice(KEY, onLong = { choosing = true }) { if (other == null) choosing = true else { inOther = !inOther; Settings.boardOther = inOther } }.background(SolidKey).semantics { contentDescription = "Language" }, contentAlignment = Alignment.Center) { Name(language.take(2).uppercase(java.util.Locale.ROOT), color = Cyan, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge) }
            if (more) { key("←", 0x14b); key("↑", 0x148); key("↓", 0x150); key("→", 0x14d); key("Tab", 0x0f, 1.2f) } else { key("Ctrl", 0x1d, 1.2f, stay = true); key("Tab", 0x0f, 1.2f); key("", 0x39, 3.4f) }
            key("Enter", 0x1c, 1.4f)
        }
        }
    } }
    if (choosing) Sheet("Language", { choosing = false }, scroll = false) {
        SheetList {
            item { Line(Board.name("en"), chosen = language == "en") { inOther = false; Settings.boardOther = false; choosing = false } }
            items(Board.others.keys.toList()) { id -> Line(Board.name(id), chosen = language == id) { other = id; inOther = true; Settings.boardLanguage = id; Settings.boardOther = true; choosing = false } }
            // For what needs more than one key for a sign.
            item { Line("Phone's keyboard") { choosing = false; onPhone() } }
        }
    }
}

private val SolidKey = Brush.linearGradient(listOf(Color(0xFF2E3547), Color(0xFF282F40)))

/** A controller to touch, the whole one or what the user has made of it (Settings.padLayout), for all games. */
@Composable
fun PadPage(send: (PadState?) -> Unit, onMenu: () -> Unit) {
    val now by rememberUpdatedState(send)
    val menu by rememberUpdatedState(onMenu)
    val usual = remember { Layout(Layout.PAD, "Controller", emptyList(), built = { w, h, size -> if (h > w) Upright.pc.controls("", w, h, size, 0f) else controls(w, h, size) }) }
    // One that has been deleted in the meantime is the usual one again.
    fun of(id: String?) = if (id == null || id == Layout.PAD) usual else Layout.of(id).takeIf { it.id == id } ?: usual
    var id by remember { mutableStateOf(Settings.padLayout) }
    var view by remember { mutableStateOf<OnScreen?>(null) }
    var choosing by remember { mutableStateOf(false) }
    var editor by remember { mutableStateOf<LayoutEditor?>(null) }
    fun take(to: String?) { id = to?.takeIf { it != Layout.PAD }; Settings.padLayout = id; view?.let { it.release(); it.layout = of(id) } }
    Box(Modifier.fillMaxSize()) {
        AndroidView({ c ->
            OnScreen(c, { s -> now(s) }, Touch({ _, _, _, _ -> }, { _, _ -> }), { false }) { menu() }.apply {
                solid = true
                // A finger beside the buttons is none.
                direct = { _, _, _ -> }
                layout = of(id)
                view = this
            }
        }, Modifier.fillMaxSize(), onRelease = { it.release(); now(null) })
        val e = editor
        if (e != null) EditorPanel(e)
        else Box(Modifier.align(Alignment.TopCenter).size(34.dp).alpha(0.45f).choice(RoundedCornerShape(50)) { view?.release(); choosing = true }.semantics { contentDescription = "Edit" }, contentAlignment = Alignment.Center) { Image(painterResource(R.drawable.pencil), null, Modifier.size(17.dp)) }
    }
    if (choosing) Sheet("Controller", { choosing = false }) {
        LayoutLines(id ?: Layout.PAD, false, {
            choosing = false
            view?.let { v ->
                val (w, h) = v.sizeDp
                if (!v.layout.own && w > 0) take(Layout.copy(v.layout, w, h).id)
                if (v.layout.own) editor = LayoutEditor(v) { editor = null }
            }
        }) { take(it) }
        Line("One large stick") { take(Layout.stick().id); choosing = false }
    }
}
