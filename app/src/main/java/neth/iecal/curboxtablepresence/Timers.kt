package neth.iecal.curboxtablepresence

import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.LocalDateTime

val timerTypes = listOf("Reach a study target", "Study in a time block, open until it ends", "Study X, get Y unlocked")

/** type indexes timerTypes; need and reward are seconds; from and to are hours. */
data class StudyTimer(val id: Long, val type: Int, val need: Int = 1500, val reward: Int = 3600, val from: Int = 18, val to: Int = 22) {
    fun describe() = when (type) {
        0 -> "Study ${span(need)} today"
        1 -> "Study ${span(need)} between $from:00 and $to:00"
        else -> "Study ${span(need)}, unlock ${span(reward)}"
    }
}
fun span(s: Int) = "${s / 3600}h ${s / 60 % 60}m ${s % 60}s"

var Store.timers: List<StudyTimer>
    get() = p.getString("timers", "")!!.split(";").filter { it.isNotEmpty() }.map {
        val v = it.split(",").map(String::toLong)
        StudyTimer(v[0], v[1].toInt(), v[2].toInt(), v[3].toInt(), v[4].toInt(), v[5].toInt())
    }
    set(list) = p.edit().putString("timers", list.joinToString(";") { "${it.id},${it.type},${it.need},${it.reward},${it.from},${it.to}" }).apply()
var Store.needAll: Boolean
    get() = p.getBoolean("need_all", true)
    set(v) = p.edit().putBoolean("need_all", v).apply()

/** Key for the block running now, or null outside it. Blocks may cross midnight. */
private fun StudyTimer.blockKey(): String? {
    val now = LocalDateTime.now()
    val h = now.hour
    val inside = if (from < to) h in from until to else h >= from || h < to
    val day = if (from >= to && h < to) now.toLocalDate().minusDays(1) else now.toLocalDate()
    return if (inside) "block_${id}_$day" else null
}

fun Store.creditTimers(ms: Long) {
    val edit = p.edit()
    for (t in timers) {
        if (t.type == 1) t.blockKey()?.let { edit.putLong(it, p.getLong(it, 0) + ms) }
        if (t.type == 2) {
            var earned = p.getLong("earned_${t.id}", 0) + ms
            if (earned >= t.need * 1000L) {
                earned -= t.need * 1000L
                edit.putLong("open_${t.id}", maxOf(System.currentTimeMillis(), p.getLong("open_${t.id}", 0)) + t.reward * 1000L)
            }
            edit.putLong("earned_${t.id}", earned)
        }
    }
    edit.apply()
}

private fun Store.met(t: StudyTimer) = when (t.type) {
    0 -> totalMs >= t.need * 1000L
    1 -> t.blockKey()?.let { p.getLong(it, 0) >= t.need * 1000L } ?: false
    else -> System.currentTimeMillis() < p.getLong("open_${t.id}", 0)
}

/** With no timers, the minutes in the Curbox requirement apply. */
fun Store.isUnlocked(minutes: Int): Boolean {
    val all = timers
    return if (all.isEmpty()) totalMs >= minutes * 60_000L
    else if (needAll) all.all { met(it) } else all.any { met(it) }
}

@Composable
private fun Wheel(unit: String, count: Int, value: Int, onChange: (Int) -> Unit) {
    val state = rememberLazyListState(value)
    LaunchedEffect(state) { snapshotFlow { state.firstVisibleItemIndex }.collect(onChange) }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(unit)
        // Three rows high; the middle one is the choice.
        LazyColumn(Modifier.width(64.dp).height(120.dp), state, flingBehavior = rememberSnapFlingBehavior(state)) {
            items(count + 2) { i ->
                Box(Modifier.height(40.dp).fillMaxWidth(), Alignment.Center) {
                    if (i in 1..count) Text("%02d".format(i - 1),
                        style = if (i - 1 == state.firstVisibleItemIndex) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

@Composable
private fun Dial(title: String, seconds: Int, onDone: (Int) -> Unit, onCancel: () -> Unit) {
    var h by remember { mutableIntStateOf(seconds / 3600) }
    var m by remember { mutableIntStateOf(seconds / 60 % 60) }
    var s by remember { mutableIntStateOf(seconds % 60) }
    AlertDialog(onDismissRequest = onCancel, title = { Text(title) },
        text = { Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
            Wheel("Hours", 24, h) { h = it }; Wheel("Min", 60, m) { m = it }; Wheel("Sec", 60, s) { s = it }
        } },
        confirmButton = { TextButton({ onDone((h * 3600 + m * 60 + s).coerceAtLeast(1)) }) { Text("OK") } },
        dismissButton = { TextButton(onCancel) { Text("Cancel") } })
}

/** A button showing a duration; tapping opens the dialer. */
@Composable
fun DurationButton(label: String, seconds: Int, onChange: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    TextButton({ open = true }) { Text("$label: ${span(seconds)}") }
    if (open) Dial(label, seconds, { onChange(it); open = false }) { open = false }
}

@Composable
private fun HourButton(label: String, hour: Int, onChange: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var picked by remember { mutableIntStateOf(hour) }
    TextButton({ picked = hour; open = true }) { Text("$label: $hour:00") }
    if (open) AlertDialog(onDismissRequest = { open = false }, title = { Text(label) },
        text = { Wheel("Hour", 24, hour) { picked = it } },
        confirmButton = { TextButton({ onChange(picked); open = false }) { Text("OK") } })
}

@Composable
fun TimerSetup(store: Store, onChange: () -> Unit) {
    var list by remember { mutableStateOf(store.timers) }
    var adding by remember { mutableStateOf(false) }
    fun save(new: List<StudyTimer>) { list = new; store.timers = new; onChange() }
    list.forEach { t ->
        key(t.id) {
            fun put(n: StudyTimer) = save(list.map { if (it.id == n.id) n else it })
            Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Column(Modifier.padding(8.dp)) {
                    Text(t.describe())
                    DurationButton("Study", t.need) { put(t.copy(need = it)) }
                    if (t.type == 2) DurationButton("Unlock for", t.reward) { put(t.copy(reward = it)) }
                    if (t.type == 1) Row {
                        HourButton("From", t.from) { put(t.copy(from = it)) }
                        HourButton("To", t.to) { put(t.copy(to = it)) }
                    }
                    TextButton({ save(list - t) }) { Text("Remove") }
                }
            }
        }
    }
    if (list.size > 1) {
        var all by remember { mutableStateOf(store.needAll) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(all, { all = it; store.needAll = it }); Text(if (all) " Every timer must be met" else " Any one timer is enough")
        }
    }
    FilledTonalButton({ adding = true }) { Text("+") }
    if (adding) AlertDialog(onDismissRequest = { adding = false }, title = { Text("Add a timer") }, confirmButton = {},
        text = { Column { timerTypes.forEachIndexed { i, name ->
            TextButton({ save(list + StudyTimer(System.currentTimeMillis(), i)); adding = false }) { Text(name) }
        } } })
}
