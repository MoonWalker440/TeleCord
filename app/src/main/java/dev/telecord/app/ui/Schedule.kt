package dev.telecord.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.telecord.app.Scheduler
import java.text.SimpleDateFormat
import java.util.*

private fun fmtWhen(t: Long): String = SimpleDateFormat("EEE d MMM, h:mm a", Locale.getDefault()).format(Date(t))

/** shown when the send button is held. Cancel (or tapping outside) simply closes it, nothing is sent or scheduled. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleDialog(onPick: (Long) -> Unit, onDismiss: () -> Unit) {
    val tc = LocalTC.current
    var custom by remember { mutableStateOf(false) }
    var dateStep by remember { mutableStateOf(true) }
    val now = remember { System.currentTimeMillis() }
    if (!custom) {
        fun at(h: Int, plusDays: Int): Long = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, plusDays); set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0) }.timeInMillis
        AlertDialog(onDismissRequest = onDismiss, containerColor = tc.surface,
            title = { Text("Schedule message") },
            text = {
                Column {
                    Text("Pick when it should be sent. Press Cancel if you opened this by accident.", color = tc.sub, fontSize = 14.sp)
                    Spacer(Modifier.height(8.dp))
                    val opts = listOf("In 1 hour" to now + 3600_000L, "In 3 hours" to now + 3 * 3600_000L,
                        "Tomorrow, 9:00 AM" to at(9, 1), "Tomorrow, 8:00 PM" to at(20, 1))
                    opts.forEach { (l, t) ->
                        Row(Modifier.fillMaxWidth().clickable { onPick(t) }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Schedule, null, tint = tc.accent); Spacer(Modifier.width(12.dp))
                            Column { Text(l, color = tc.text, fontSize = 16.sp); Text(fmtWhen(t), color = tc.sub, fontSize = 12.sp) }
                        }
                    }
                    Row(Modifier.fillMaxWidth().clickable { custom = true; dateStep = true }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.EditCalendar, null, tint = tc.accent); Spacer(Modifier.width(12.dp)); Text("Pick date and time…", color = tc.text, fontSize = 16.sp)
                    }
                }
            },
            confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
    } else if (dateStep) {
        val ds = rememberDatePickerState(initialSelectedDateMillis = now)
        DatePickerDialog(onDismissRequest = onDismiss,
            confirmButton = { TextButton(onClick = { if (ds.selectedDateMillis != null) dateStep = false }) { Text("Next") } },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }) { DatePicker(ds) }
        // remember the chosen day for the time step
        LaunchedEffect(ds.selectedDateMillis) { pickedDay = ds.selectedDateMillis }
    } else {
        val ts = rememberTimePickerState(initialHour = 9, initialMinute = 0, is24Hour = false)
        AlertDialog(onDismissRequest = onDismiss, containerColor = tc.surface, title = { Text("Time") },
            text = { TimePicker(ts) },
            confirmButton = {
                TextButton(onClick = {
                    val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = pickedDay ?: now }
                    val c = Calendar.getInstance().apply {
                        set(utc.get(Calendar.YEAR), utc.get(Calendar.MONTH), utc.get(Calendar.DAY_OF_MONTH), ts.hour, ts.minute, 0)
                    }
                    if (c.timeInMillis <= System.currentTimeMillis()) toast("Pick a time in the future") else onPick(c.timeInMillis)
                }) { Text("Schedule") }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
    }
}

private var pickedDay: Long? = null

@Composable
fun ScheduledScreen(cid: String, title: String) {
    val tc = LocalTC.current
    val list = Scheduler.items.filter { it.cid == cid }
    Column(Modifier.fillMaxSize().appBg()) {
        TopBar("Scheduled messages", title, onBack = { Nav.pop() })
        Divider0()
        if (list.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Nothing scheduled", color = tc.sub) }
        else LazyColumn(Modifier.fillMaxSize(), contentPadding = navPad()) {
            items(list, key = { it.id }) { s ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Schedule, null, tint = tc.accent)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.text, color = tc.text, fontSize = 15.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        Text(fmtWhen(s.at), color = tc.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    IconButton(onClick = { Scheduler.remove(s.id); toast("Cancelled") }) { Icon(Icons.Filled.Delete, null, tint = tc.sub) }
                }
            }
            item { Text("Telecord sends these from your phone at the chosen time, so the phone needs to be on and online.", color = tc.sub, fontSize = 12.sp, modifier = Modifier.padding(16.dp)) }
        }
    }
}
