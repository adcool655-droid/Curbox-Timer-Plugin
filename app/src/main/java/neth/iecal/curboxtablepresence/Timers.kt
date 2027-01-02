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
data class StudyTimer(val id: Long, val type: Int, val need: Int = 1500, val reward: Int = 3600, val from: Int = 18 * 60, val to: Int = 22 * 60) {
    fun describe() = when (type) {
        0 -> "Study ${span(need)} today"
        1 -> "Study ${span(need)} between ${clock(from)} and ${clock(to)}"
        else -> "Study ${span(need)}, unlock ${span(reward)}"
    }
}
/** Minutes after midnight as 12-hour time. */
fun clock(m: Int) = "%02d:%02d %s".format((m / 60 + 11) % 12 + 1, m % 60, if (m < 720) "AM" else "PM")
fun span(s: Int) = "${s / 3600}h ${s / 60 % 60}m ${s % 60}s"

/** Group 0 is "Group 1" and keeps the keys used before groups existed. Ids are never reused. */
var Store.extraGroups: List<Int>
    get() = p.getString("groups", "")!!.split(",").filter { it.isNotEmpty() }.map { it.toInt() }
    set(v) = p.edit().putString("groups", v.joinToString(",")).apply()
fun Store.addGroup() {
    val id = p.getInt("last_group", 0) + 1
    p.edit().putInt("last_group", id).apply()
    extraGroups = extraGroups + id
}
fun groupName(group: Int) = "Group ${group + 1}"

fun Store.timers(group: Int): List<StudyTimer> {
    // The first version saved block times as whole hours.
    val saved = p.getString(if (group == 0) "timers_v2" else "timers_g$group", null)
    val legacy = saved == null && group == 0
    val scale = if (legacy) 60 else 1
    val text = saved ?: if (legacy) p.getString("timers", "")!! else ""
    return text.split(";").filter { it.isNotEmpty() }.map {
        val v = it.split(",").map(String::toLong)
        StudyTimer(v[0], v[1].toInt(), v[2].toInt(), v[3].toInt(), v[4].toInt() * scale, v[5].toInt() * scale)
    }
}
fun Store.saveTimers(group: Int, list: List<StudyTimer>) = p.edit().putString(if (group == 0) "timers_v2" else "timers_g$group",
    list.joinToString(";") { "${it.id},${it.type},${it.need},${it.reward},${it.from},${it.to}" }).apply()
private fun needAllKey(group: Int) = if (group == 0) "need_all" else "need_all_g$group"
fun Store.needAll(group: Int) = p.getBoolean(needAllKey(group), true)
fun Store.setNeedAll(group: Int, all: Boolean) = p.edit().putBoolean(needAllKey(group), all).apply()

/** Key for the block running now, or null outside it. Blocks may cross midnight. */
private fun StudyTimer.blockKey(): String? {
    val now = LocalDateTime.now()
    val t = now.hour * 60 + now.minute
    val inside = if (from < to) t in from until to else t >= from || t < to
    val day = if (from >= to && t < to) now.toLocalDate().minusDays(1) else now.toLocalDate()
    return if (inside) "block_${id}_$day" else null
}

fun Store.creditTimers(ms: Long) {
    val edit = p.edit()
    for (t in (listOf(0) + extraGroups).flatMap { timers(it) }) {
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

/** With no timers in the group, the minutes in the Curbox requirement apply. */
fun Store.isUnlocked(minutes: Int, group: Int): Boolean {
    val all = timers(group)
    return if (all.isEmpty()) totalMs >= minutes * 60_000L
    else if (needAll(group)) all.all { met(it) } else all.any { met(it) }
}

@Composable
private fun Wheel(unit: String, labels: List<String>, onChange: (Int) -> Unit) {
    val state = rememberLazyListState()
    LaunchedEffect(state) { snapshotFlow { state.firstVisibleItemIndex }.collect { onChange(it.coerceAtMost(labels.size - 1)) } }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(unit)
        // Three rows high; the middle one is the choice.
        LazyColumn(Modifier.width(64.dp).height(120.dp), state, flingBehavior = rememberSnapFlingBehavior(state)) {
            items(labels.size + 2) { i ->
                Box(Modifier.height(40.dp).fillMaxWidth(), Alignment.Center) {
                    labels.getOrNull(i - 1)?.let { Text(it,
                        style = if (i - 1 == state.firstVisibleItemIndex) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.bodyLarge) }
                }
            }
        }
    }
}

private fun numbers(count: Int) = List(count) { "%02d".format(it) }

@Composable
private fun Dial(title: String, onDone: (Int) -> Unit, onCancel: () -> Unit) {
    // Always opens at 00:00:00.
    var h by remember { mutableIntStateOf(0) }
    var m by remember { mutableIntStateOf(0) }
    var s by remember { mutableIntStateOf(0) }
    AlertDialog(onDismissRequest = onCancel, title = { Text(title) },
        text = { Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
            Wheel("Hours", numbers(24)) { h = it }; Wheel("Min", numbers(60)) { m = it }; Wheel("Sec", numbers(60)) { s = it }
        } },
        confirmButton = { TextButton({ onDone((h * 3600 + m * 60 + s).coerceAtLeast(1)) }) { Text("OK") } },
        dismissButton = { TextButton(onCancel) { Text("Cancel") } })
}

/** A button showing a duration; tapping opens the dialer. */
@Composable
fun DurationButton(label: String, seconds: Int, onChange: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    TextButton({ open = true }) { Text("$label: ${span(seconds)}") }
    if (open) Dial(label, { onChange(it); open = false }) { open = false }
}

@Composable
private fun TimeButton(label: String, minutes: Int, onChange: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var h by remember { mutableIntStateOf(0) }
    var m by remember { mutableIntStateOf(0) }
    var pm by remember { mutableIntStateOf(0) }
    TextButton({ open = true }) { Text("$label: ${clock(minutes)}") }
    if (open) AlertDialog(onDismissRequest = { open = false }, title = { Text(label) },
        text = { Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
            Wheel("Hour", List(12) { "%02d".format(if (it == 0) 12 else it) }) { h = it }
            Wheel("Min", numbers(60)) { m = it }
            Wheel("", listOf("AM", "PM")) { pm = it }
        } },
        confirmButton = { TextButton({ onChange((pm * 12 + h) * 60 + m); open = false }) { Text("OK") } })
}

/** Every group, each with its own timers; [curbox] adds that group's requirement button. */
@Composable
fun TimerSetup(store: Store, curbox: @Composable (group: Int, minutes: Int) -> Unit) {
    var groups by remember { mutableStateOf(store.extraGroups) }
    (listOf(0) + groups).forEach { group ->
        key(group) {
            OutlinedCard(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Column(Modifier.padding(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(groupName(group), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        if (group != 0) TextButton({ store.saveTimers(group, emptyList()); groups = groups - group; store.extraGroups = groups }) {
                            Text("Remove group")
                        }
                    }
                    TimerGroup(store, group, curbox)
                }
            }
        }
    }
    Button({ store.addGroup(); groups = store.extraGroups }) { Text("Add group") }
}

@Composable
private fun TimerGroup(store: Store, group: Int, curbox: @Composable (group: Int, minutes: Int) -> Unit) {
    var list by remember { mutableStateOf(store.timers(group)) }
    var adding by remember { mutableStateOf(false) }
    fun save(new: List<StudyTimer>) { list = new; store.saveTimers(group, new) }
    list.forEach { t ->
        key(t.id) {
            fun put(n: StudyTimer) = save(list.map { if (it.id == n.id) n else it })
            Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Column(Modifier.padding(8.dp)) {
                    Text(t.describe())
                    DurationButton("Study", t.need) { put(t.copy(need = it)) }
                    if (t.type == 2) DurationButton("Unlock for", t.reward) { put(t.copy(reward = it)) }
                    if (t.type == 1) Row {
                        TimeButton("From", t.from) { put(t.copy(from = it)) }
                        TimeButton("To", t.to) { put(t.copy(to = it)) }
                    }
                    TextButton({ save(list - t) }) { Text("Remove") }
                }
            }
        }
    }
    if (list.isNotEmpty()) {
        var all by remember { mutableStateOf(store.needAll(group)) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilterChip(all, { all = true; store.setNeedAll(group, true) }, { Text("AND") })
            Spacer(Modifier.width(8.dp))
            FilterChip(!all, { all = false; store.setNeedAll(group, false) }, { Text("OR") })
            Text(if (all) "  every timer" else "  any one timer")
        }
    }
    FilledTonalButton({ adding = true }) { Text("+") }
    if (adding) AlertDialog(onDismissRequest = { adding = false }, title = { Text("Add a timer") }, confirmButton = {},
        text = { Column { timerTypes.forEachIndexed { i, name ->
            TextButton({ save(list + StudyTimer(System.currentTimeMillis(), i)); adding = false }) { Text(name) }
        } } })
    // Curbox needs a minute count: the first timer's, within its limits.
    curbox(group, list.firstOrNull()?.let { (it.need / 60).coerceIn(5, 480) } ?: store.targetMinutes)
}
