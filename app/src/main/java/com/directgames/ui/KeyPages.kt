package com.directgames.ui

import androidx.compose.runtime.*
import com.directgames.core.Handling
import com.directgames.play.Act
import com.directgames.play.Names
import com.directgames.play.PadMap

private val ready = listOf(Option("Off", PadMap.NONE), Option("Keyboard and mouse", PadMap.KEYS), Option("Arrow keys", PadMap.ARROWS))

/** Keys and the mouse for a real controller's buttons, for games that know no controllers. */
@Composable
fun PadKeysLine(how: Handling, changed: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val map = PadMap.of(how.padKeys)
    Line("Buttons as keys", if (map.empty) "Off" else "${map.acts.size} changed") { open = true }
    if (open) PadKeysSheet(map, how.pointerSpeed, { how.pointerSpeed = it; changed() }, { open = false }) { how.padKeys = it.toString(); changed() }
}

@Composable
private fun PadKeysSheet(map: PadMap, speed: Int, onSpeed: (Int) -> Unit, onClose: () -> Unit, onChange: (PadMap) -> Unit) {
    /** The button whose work is being chosen. */
    var from by remember { mutableStateOf<Int?>(null) }
    val b = from
    if (b != null) ActSheet(map.acts[b].orEmpty(), several = true, { from = null }, { onChange(map.with(b, emptyList())); from = null }) { onChange(map.with(b, it)) }
    else Sheet("Buttons as keys", onClose) {
        Pick("Preset", ready + if (ready.none { it.value == map }) listOf(Option("Own", map)) else emptyList(), map) { onChange(it) }
        // The same as for touch; here too, as this is where a pointer too fast is noticed.
        if (map.acts.values.any { to -> to.any { it in Act.MOVE..Act.MOVE + 3 } }) Pick("Pointer speed", percents(60, 90, 120, 160, 200), speed, onPick = onSpeed)
        for (s in PadMap.sources) Line(Names.long(s), map.acts[s]?.joinToString(" + ") { Names.long(it) } ?: "Unchanged") { from = s }
    }
}
