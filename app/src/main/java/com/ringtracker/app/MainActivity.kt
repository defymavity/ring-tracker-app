package com.ringtracker.app

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

enum class Screen { HOME, LOG, SETTINGS, SETUP, CALENDAR }

data class LogItem(
    val id: String,
    val kind: String,
    val date: LocalDate,
    val createdAt: Long,
    val text: String
)

class MainActivity : ComponentActivity() {

    private var data by mutableStateOf(Data())
    private var screen by mutableStateOf(Screen.HOME)
    private var tick by mutableIntStateOf(0)
    private var pendingImport by mutableStateOf<Data?>(null)
    private var exportChoices by mutableStateOf<List<CalendarExport.Target>?>(null)

    private val calendarPermission =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
            if (results.isNotEmpty() && results.values.all { it }) {
                openCalendarPicker()
            } else {
                Toast.makeText(this, "Calendar permission is needed to add events.", Toast.LENGTH_LONG).show()
            }
        }

    private val notifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }

    private val exportLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            if (uri != null) writeExport(uri)
        }

    private val importLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) readImport(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Alarms.ensureChannels(this)
        data = Store.load(this)

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            RingTheme { Root() }
        }
    }

    override fun onResume() {
        super.onResume()
        data = Store.load(this)
        tick++
    }

    // ---------------------------------------------------------------- helpers

    private fun update(reschedule: Boolean, change: (Data) -> Data) {
        val next = change(Store.load(this))
        Store.save(this, next)
        data = next
        if (reschedule) Alarms.rescheduleAll(this)
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun stopRingingAlarm() {
        stopService(Intent(this, AlarmService::class.java))
    }

    private fun advance(date: LocalDate, startBreak: Boolean) {
        Actions.advance(this, date, startBreak)
        data = Store.load(this)
    }

    private fun logBleed(kind: BleedKind, date: LocalDate) {
        Actions.logBleed(this, kind, date)
        data = Store.load(this)
        getSystemService(NotificationManager::class.java).cancel(PromptReceiver.NOTIF_ID)
    }

    private fun addNote(text: String) {
        update(false) { d ->
            d.copy(notes = d.notes + Note(Cycle.newId(), System.currentTimeMillis(), text))
        }
    }

    private fun pickDate(initial: LocalDate, onPicked: (LocalDate) -> Unit) {
        val dialog = android.app.DatePickerDialog(
            this,
            { _, year, month, day -> onPicked(LocalDate.of(year, month + 1, day)) },
            initial.year,
            initial.monthValue - 1,
            initial.dayOfMonth
        )
        dialog.datePicker.maxDate = System.currentTimeMillis()
        dialog.show()
    }

    private fun pickTime(initialMinutes: Int, onPicked: (Int) -> Unit) {
        android.app.TimePickerDialog(
            this,
            { _, hour, minute -> onPicked(hour * 60 + minute) },
            initialMinutes / 60,
            initialMinutes % 60,
            false
        ).show()
    }

    private fun formatMinutes(minutes: Int): String =
        LocalTime.of(minutes / 60, minutes % 60).format(DateTimeFormatter.ofPattern("h:mm a"))

    private fun writeExport(uri: Uri) {
        try {
            val text = Store.toJson(Store.load(this)).toString(2)
            contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            toast("Backup saved")
        } catch (e: Exception) {
            toast("Couldn't save the backup")
        }
    }

    private fun readImport(uri: Uri) {
        try {
            val text = contentResolver.openInputStream(uri)?.use {
                it.readBytes().toString(Charsets.UTF_8)
            } ?: return
            val root = JSONObject(text)
            if (root.optString("app") != "ringtracker") {
                toast("That file isn't a Ring Tracker backup")
                return
            }
            pendingImport = Store.fromJson(root)
        } catch (e: Exception) {
            toast("That file isn't a Ring Tracker backup")
        }
    }

    private fun startCalendarExport() {
        val granted =
            checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED &&
                checkSelfPermission(Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            openCalendarPicker()
        } else {
            calendarPermission.launch(
                arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
            )
        }
    }

    private fun openCalendarPicker() {
        val list = try {
            CalendarExport.writableCalendars(this)
        } catch (e: Exception) {
            emptyList()
        }
        if (list.isEmpty()) {
            toast("No editable calendars found on this phone. Open Google Calendar once so it syncs, then try again.")
            return
        }
        val last = getSharedPreferences("ringtracker_prefs", MODE_PRIVATE).getLong("export_cal", -1L)
        exportChoices = list.sortedByDescending { it.id == last }
    }

    private fun runExport(target: CalendarExport.Target) {
        getSharedPreferences("ringtracker_prefs", MODE_PRIVATE)
            .edit().putLong("export_cal", target.id).apply()
        val events = CalendarModel.exportEvents(Store.load(this), LocalDate.now(), 183)
        Thread {
            val added = try {
                CalendarExport.export(this, target.id, events)
            } catch (e: Exception) {
                -1
            }
            runOnUiThread {
                toast(if (added < 0) "Couldn't add the events." else "Added $added events to ${target.name}.")
            }
        }.start()
    }

    private fun runRemoveExported() {
        Thread {
            val removed = try {
                CalendarExport.removeAll(this)
            } catch (e: Exception) {
                -1
            }
            runOnUiThread {
                toast(if (removed < 0) "Couldn't remove the events." else "Removed $removed events.")
            }
        }.start()
    }

    private fun openSettingsIntent(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: Exception) {
            toast("Couldn't open that settings page. Open it from Android Settings > Apps > Ring Tracker.")
        }
    }

    private fun dueText(prefix: String, left: Long, due: LocalDate): String {
        val fmt = DateTimeFormatter.ofPattern("EEEE, MMM d")
        return when {
            left > 1L -> "$prefix ${fmt.format(due)} (in $left days)"
            left == 1L -> "$prefix tomorrow, ${fmt.format(due)}"
            left == 0L -> "$prefix TODAY"
            left == -1L -> "OVERDUE by 1 day"
            else -> "OVERDUE by ${-left} days"
        }
    }

    // ------------------------------------------------------------------- root

    @Composable
    private fun Root() {
        BackHandler(enabled = screen != Screen.HOME) { screen = Screen.HOME }
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            when (screen) {
                Screen.HOME -> HomeScreen()
                Screen.LOG -> LogScreen()
                Screen.SETTINGS -> SettingsScreen()
                Screen.SETUP -> SetupScreen()
                Screen.CALENDAR -> CalendarScreen(
                    data = data,
                    onBack = { screen = Screen.HOME },
                    onExport = { startCalendarExport() }
                )
            }
        }

        val choices = exportChoices
        if (choices != null) {
            AlertDialog(
                onDismissRequest = { exportChoices = null },
                title = { Text("Add to which calendar?") },
                text = {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "Everyone who can see the calendar you pick will see these ring and break-week " +
                                "events, so choose a private one. Adding again replaces the earlier ones."
                        )
                        choices.forEach { target ->
                            OutlinedButton(
                                onClick = {
                                    exportChoices = null
                                    runExport(target)
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("${target.name} (${target.account})") }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        exportChoices = null
                        runRemoveExported()
                    }) { Text("Remove my added events") }
                },
                dismissButton = { TextButton(onClick = { exportChoices = null }) { Text("Cancel") } }
            )
        }
    }

    @Composable
    private fun BackRow(title: String) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { screen = Screen.HOME }) { Text("< Back") }
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
    }

    // ------------------------------------------------------------------- home

    @Composable
    private fun HomeScreen() {
        val phase = Cycle.phase(data.ring)
        val today = LocalDate.now()
        var chosen by remember { mutableStateOf<Cycle.Choice?>(null) }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                "Ring Tracker",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
            StatusCard(phase, today) { choice -> chosen = choice }
            BleedCard(phase, today)
            NotesCard()
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    onClick = { screen = Screen.CALENDAR },
                    modifier = Modifier.weight(1f)
                ) { Text("Calendar") }
                OutlinedButton(
                    onClick = { screen = Screen.LOG },
                    modifier = Modifier.weight(1f)
                ) { Text("Log") }
                OutlinedButton(
                    onClick = { screen = Screen.SETTINGS },
                    modifier = Modifier.weight(1f)
                ) { Text("Settings") }
            }
            TextButton(onClick = { screen = Screen.SETUP }) {
                Text("Something's off? Set what's happening now")
            }
        }

        val pending = chosen
        if (pending != null) {
            AdvanceDialog(
                phase = phase,
                choice = pending,
                today = today,
                onDismiss = { chosen = null },
                onConfirm = { date ->
                    advance(date, pending.isBreak)
                    chosen = null
                }
            )
        }
    }

    @Composable
    private fun StatusCard(phase: Phase, today: LocalDate, onChoose: (Cycle.Choice) -> Unit) {
        val fmt = DateTimeFormatter.ofPattern("EEEE, MMM d")
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when (phase) {
                    is Phase.Unset -> {
                        Text(
                            "Not set up yet",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text("Tell the app where you are in the cycle right now.")
                        Button(
                            onClick = { screen = Screen.SETUP },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Set up") }
                    }

                    is Phase.RingIn -> {
                        val due = Cycle.dueDate(phase) ?: today
                        val left = ChronoUnit.DAYS.between(today, due)
                        Text(
                            "Ring ${Cycle.ringInSet(phase.ringNum)} of ${Cycle.RINGS}",
                            style = MaterialTheme.typography.headlineLarge,
                            fontWeight = FontWeight.Bold
                        )
                        if (Cycle.setNum(phase.ringNum) > 1) {
                            Text(
                                "Set ${Cycle.setNum(phase.ringNum)} (period skipped)",
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Text("Went in ${fmt.format(phase.insertedOn)}")
                        Text(
                            dueText("Next step:", left, due),
                            fontWeight = FontWeight.SemiBold,
                            color = if (left < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                        )
                        if (left <= 0L) {
                            Text(
                                Cycle.actionTitle(phase),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.error
                            )
                            Text(Cycle.actionDetail(phase))
                        }
                        ChoiceButtons(phase, left <= 0L, onChoose)
                    }

                    is Phase.Break -> {
                        val due = Cycle.dueDate(phase) ?: today
                        val left = ChronoUnit.DAYS.between(today, due)
                        val day = Cycle.breakDay(phase, today) ?: 1
                        Text(
                            if (day <= Cycle.BREAK_DAYS) "Break week, day $day of 7" else "Break week is over",
                            style = MaterialTheme.typography.headlineLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text("Ring came out ${fmt.format(phase.removedOn)}")
                        Text(
                            dueText("Ring 1 goes in", left, due),
                            fontWeight = FontWeight.SemiBold,
                            color = if (left < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                        )
                        if (left <= 0L) {
                            Text(
                                Cycle.actionTitle(phase),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        ChoiceButtons(phase, left <= 0L, onChoose)
                    }
                }
            }
        }
    }

    /** One button per choice: "insert new ring" and "start break week" side by side in priority order. */
    @Composable
    private fun ChoiceButtons(phase: Phase, due: Boolean, onChoose: (Cycle.Choice) -> Unit) {
        Cycle.choices(phase).forEachIndexed { index, choice ->
            if (index == 0 && due) {
                Button(
                    onClick = { onChoose(choice) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                ) { Text(choice.label) }
            } else {
                OutlinedButton(
                    onClick = { onChoose(choice) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                ) { Text(choice.label) }
            }
        }
    }

    @Composable
    private fun AdvanceDialog(
        phase: Phase,
        choice: Cycle.Choice,
        today: LocalDate,
        onDismiss: () -> Unit,
        onConfirm: (LocalDate) -> Unit
    ) {
        val due = Cycle.dueDate(phase)
        val fmt = DateTimeFormatter.ofPattern("EEE, MMM d")
        val early = due != null && today.isBefore(due)

        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(choice.label) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val warning = choice.warning
                    if (warning != null) {
                        Text(warning, fontWeight = FontWeight.Bold)
                    }
                    if (early && due != null) {
                        Text("This isn't due until ${fmt.format(due)}. Record it anyway? When did it happen?")
                    } else {
                        Text("When did it happen?")
                    }
                    Button(
                        onClick = { onConfirm(today) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Today") }
                    OutlinedButton(
                        onClick = { onConfirm(today.minusDays(1)) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Yesterday") }
                    OutlinedButton(
                        onClick = { pickDate(today) { picked -> onConfirm(picked) } },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Another day...") }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
        )
    }

    @Composable
    private fun BleedCard(phase: Phase, today: LocalDate) {
        val fmt = DateTimeFormatter.ofPattern("EEE, MMM d")
        val bleeding = Cycle.isBleeding(data.bleed)
        val since = Cycle.bleedingSince(data.bleed)
        val kind = if (bleeding) BleedKind.STOP else BleedKind.START

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Bleeding",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                if (bleeding && since != null) {
                    val day = ChronoUnit.DAYS.between(since, today) + 1
                    Text("Started ${fmt.format(since)} (day $day)")
                } else if (phase is Phase.Break) {
                    Text("Not started yet this break week")
                } else {
                    Text("Not bleeding")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = { logBleed(kind, today) },
                        modifier = Modifier.weight(1f)
                    ) { Text(if (bleeding) "It stopped today" else "It started today") }
                    OutlinedButton(
                        onClick = { pickDate(today) { picked -> logBleed(kind, picked) } },
                        modifier = Modifier.weight(1f)
                    ) { Text("Other date...") }
                }
            }
        }
    }

    @Composable
    private fun NotesCard() {
        var text by remember { mutableStateOf("") }
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Quick note",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("e.g. spotting, ring felt off") },
                    minLines = 2
                )
                Button(
                    onClick = {
                        addNote(text.trim())
                        text = ""
                    },
                    enabled = text.isNotBlank()
                ) { Text("Save note") }
            }
        }
    }

    // -------------------------------------------------------------------- log

    @Composable
    private fun LogScreen() {
        val fmt = DateTimeFormatter.ofPattern("EEE, MMM d, yyyy")
        val zone = ZoneId.systemDefault()

        val logItems = buildList<LogItem> {
            data.ring.forEach {
                val text = when (it.kind) {
                    RingKind.RING_IN ->
                        if (Cycle.setNum(it.ringNum) > 1) "Ring ${Cycle.ringInSet(it.ringNum)} in (set ${Cycle.setNum(it.ringNum)}, period skipped)"
                        else "Ring ${it.ringNum} in"
                    RingKind.BREAK -> "Ring out, break week started"
                }
                add(LogItem(it.id, "ring", it.date, it.createdAt, text))
            }
            data.bleed.forEach {
                val text = if (it.kind == BleedKind.START) "Bleeding started" else "Bleeding stopped"
                add(LogItem(it.id, "bleed", it.date, it.createdAt, text))
            }
            data.notes.forEach {
                val date = Instant.ofEpochMilli(it.createdAt).atZone(zone).toLocalDate()
                add(LogItem(it.id, "note", date, it.createdAt, "Note: ${it.text}"))
            }
        }.sortedWith(compareByDescending<LogItem> { it.date }.thenByDescending { it.createdAt })

        var toDelete by remember { mutableStateOf<LogItem?>(null) }

        Column(modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)) {
            BackRow("Log")
            Text(
                "Tap Delete to undo a mistake. Deleting the newest ring entry takes you back one step.",
                style = MaterialTheme.typography.bodySmall
            )
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(logItems, key = { it.id }) { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.text)
                            Text(
                                fmt.format(item.date),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        TextButton(onClick = { toDelete = item }) { Text("Delete") }
                    }
                    HorizontalDivider()
                }
            }
        }

        val pending = toDelete
        if (pending != null) {
            AlertDialog(
                onDismissRequest = { toDelete = null },
                title = { Text("Delete this entry?") },
                text = { Text(pending.text) },
                confirmButton = {
                    TextButton(onClick = {
                        deleteLogItem(pending)
                        toDelete = null
                    }) { Text("Delete") }
                },
                dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Cancel") } }
            )
        }
    }

    private fun deleteLogItem(item: LogItem) {
        when (item.kind) {
            "ring" -> update(true) { d ->
                d.copy(
                    ring = d.ring.filter { it.id != item.id },
                    settings = d.settings.copy(snoozeUntil = 0L)
                )
            }
            "bleed" -> update(false) { d -> d.copy(bleed = d.bleed.filter { it.id != item.id }) }
            else -> update(false) { d -> d.copy(notes = d.notes.filter { it.id != item.id }) }
        }
    }

    // --------------------------------------------------------------- settings

    @Composable
    private fun SettingsScreen() {
        // Reading tick makes these checks refresh when you come back from Android settings.
        tick
        val nm = getSystemService(NotificationManager::class.java)
        val pm = getSystemService(PowerManager::class.java)
        val notifOk = NotificationManagerCompat.from(this).areNotificationsEnabled()
        val fullScreenOk = Build.VERSION.SDK_INT < 34 || nm.canUseFullScreenIntent()
        val batteryOk = pm.isIgnoringBatteryOptimizations(packageName)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            BackRow("Settings")

            SectionTitle("Times")
            TimeRow("Ring alarm", data.settings.alarmMinutes) {
                pickTime(data.settings.alarmMinutes) { minutes ->
                    update(true) { d -> d.copy(settings = d.settings.copy(alarmMinutes = minutes)) }
                }
            }
            TimeRow("Daily bleeding check-in (break week)", data.settings.promptMinutes) {
                pickTime(data.settings.promptMinutes) { minutes ->
                    update(true) { d -> d.copy(settings = d.settings.copy(promptMinutes = minutes)) }
                }
            }

            SectionTitle("Make the alarm reliable")
            CheckRow(
                "Notifications allowed",
                "Needed for the alarm and the daily check-in.",
                notifOk
            ) {
                val intent = Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName)
                openSettingsIntent(intent)
            }
            CheckRow(
                "Full-screen alerts allowed",
                "Lets the alarm take over the whole screen, even when locked.",
                fullScreenOk
            ) {
                if (Build.VERSION.SDK_INT >= 34) {
                    val intent = Intent(
                        android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                        Uri.parse("package:$packageName")
                    )
                    openSettingsIntent(intent)
                }
            }
            CheckRow(
                "Battery set to unrestricted",
                "Stops the phone from putting the app to sleep.",
                batteryOk
            ) {
                val intent = Intent(
                    android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName")
                )
                openSettingsIntent(intent)
            }
            Text(
                "Samsung phones also have their own sleeping-apps list. In Android Settings > Battery > " +
                    "Background usage limits, turn off \"Put unused apps to sleep\", make sure Ring Tracker is " +
                    "not under Sleeping apps or Deep sleeping apps, and add it to Never sleeping apps. " +
                    "Then in Settings > Apps > Ring Tracker > Battery choose Unrestricted. " +
                    "This can't be checked from inside the app, so use the test below.",
                style = MaterialTheme.typography.bodySmall
            )
            Button(
                onClick = {
                    Alarms.scheduleTest(this@MainActivity)
                    toast("Test alarm in 10 seconds. Lock your phone now to test the lock screen.")
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Test the alarm (rings in 10 seconds)") }

            SectionTitle("Your data")
            Text(
                "Everything stays on this phone. Export a backup file to move to a new phone, then import it there.",
                style = MaterialTheme.typography.bodySmall
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    onClick = {
                        exportLauncher.launch("ring-tracker-backup-${LocalDate.now()}.json")
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("Export backup") }
                OutlinedButton(
                    onClick = { importLauncher.launch(arrayOf("*/*")) },
                    modifier = Modifier.weight(1f)
                ) { Text("Import backup") }
            }
        }

        val imp = pendingImport
        if (imp != null) {
            AlertDialog(
                onDismissRequest = { pendingImport = null },
                title = { Text("Replace everything?") },
                text = { Text("This replaces all ring, bleeding and note data on this phone with the backup file.") },
                confirmButton = {
                    TextButton(onClick = {
                        update(true) { _ -> imp.copy(settings = imp.settings.copy(snoozeUntil = 0L)) }
                        stopRingingAlarm()
                        pendingImport = null
                        toast("Backup imported")
                    }) { Text("Replace") }
                },
                dismissButton = { TextButton(onClick = { pendingImport = null }) { Text("Cancel") } }
            )
        }
    }

    @Composable
    private fun SectionTitle(text: String) {
        Text(text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    }

    @Composable
    private fun TimeRow(label: String, minutes: Int, onChange: () -> Unit) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(label, fontWeight = FontWeight.SemiBold)
                Text(formatMinutes(minutes))
            }
            OutlinedButton(onClick = onChange) { Text("Change") }
        }
    }

    @Composable
    private fun CheckRow(label: String, detail: String, ok: Boolean, onFix: () -> Unit) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(label, fontWeight = FontWeight.SemiBold)
                Text(detail, style = MaterialTheme.typography.bodySmall)
            }
            if (ok) {
                Text("OK", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            } else {
                Button(onClick = onFix) { Text("Fix") }
            }
        }
    }

    // ------------------------------------------------------------------ setup

    @Composable
    private fun SetupScreen() {
        val today = LocalDate.now()
        val fmt = DateTimeFormatter.ofPattern("EEEE, MMM d")
        var option by remember { mutableIntStateOf(0) }
        var date by remember { mutableStateOf(today) }
        val options = listOf("Ring 1 is in", "Ring 2 is in", "Ring 3 is in", "Break week (no ring in)")

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            BackRow("What's happening right now?")

            options.forEachIndexed { index, label ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { option = index },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = option == index, onClick = { option = index })
                    Text(label)
                }
            }

            Text(
                if (option < 3) "Which day did this ring go in?" else "Which day did ring 3 come out?",
                fontWeight = FontWeight.SemiBold
            )
            OutlinedButton(
                onClick = { pickDate(date) { picked -> date = picked } },
                modifier = Modifier.fillMaxWidth()
            ) { Text(fmt.format(date)) }

            Text(
                "Saving replaces your ring history with this one starting point. Your bleeding log and notes stay.",
                style = MaterialTheme.typography.bodySmall
            )
            Button(
                onClick = {
                    val now = System.currentTimeMillis()
                    val entry = if (option < 3) {
                        RingEntry(Cycle.newId(), date, RingKind.RING_IN, option + 1, now)
                    } else {
                        RingEntry(Cycle.newId(), date, RingKind.BREAK, 0, now)
                    }
                    update(true) { d ->
                        d.copy(ring = listOf(entry), settings = d.settings.copy(snoozeUntil = 0L))
                    }
                    stopRingingAlarm()
                    screen = Screen.HOME
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
            ) { Text("Save") }
        }
    }
}
