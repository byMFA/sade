@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package dev.sade.app.ui

import android.Manifest
import android.app.Activity
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.google.android.gms.wearable.Wearable
import dev.sade.app.data.EventStore
import dev.sade.app.google.GoogleCalendarRepository
import dev.sade.app.reminders.ReminderScheduler
import dev.sade.app.reminders.ReminderPreferences
import dev.sade.app.wear.WearSync
import dev.sade.app.widget.SadeWidgetProvider
import dev.sade.app.widget.MonthCalendarWidgetProvider
import dev.sade.app.widget.WeekCalendarWidgetProvider
import dev.sade.core.CalendarEvent
import dev.sade.core.EventPriority
import dev.sade.core.EventOccurrence
import dev.sade.core.ParseResult
import dev.sade.app.prayer.EventCommandResolver
import dev.sade.app.prayer.PrayerRepository
import dev.sade.core.WeeklyRecurrence
import dev.sade.core.ReminderPolicy
import dev.sade.core.ReminderStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

private val tr = Locale.forLanguageTag("tr-TR")
private fun LocalDate.label() = format(DateTimeFormatter.ofPattern("d MMMM", tr))
private fun CalendarEvent.start() = Instant.ofEpochMilli(startEpochMillis).atZone(ZoneId.systemDefault())
private fun String.firstUpper() = replaceFirstChar { it.titlecase(tr) }
private val round = RoundedCornerShape(22.dp)
private fun EventPriority.planLabel() = when (this) {
    EventPriority.DEFAULT -> "Varsayılan"
    EventPriority.RED -> "Kırmızı"
    EventPriority.ORANGE -> "Turuncu"
    EventPriority.YELLOW -> "Sarı"
}
private fun EventPriority.planColor(fallback: Color) = when (this) {
    EventPriority.DEFAULT -> fallback
    EventPriority.RED -> Color(0xFFBD433D)
    EventPriority.ORANGE -> Color(0xFFB65E1B)
    EventPriority.YELLOW -> Color(0xFFAA7D18)
}

@Composable
fun SadeApp(voiceRequest: Int, eventRequest: String? = null, eventSequence: Int = 0, reminderRequest: Int = 0,
    calendarDay: String? = null, calendarSequence: Int = 0, calendarAdd: Boolean = false, prayerRequest: Int = 0) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("sade_settings", Context.MODE_PRIVATE) }
    var dark by remember { mutableStateOf(prefs.getBoolean("dark", false)) }
    val store = remember { EventStore(context) }
    val revision by EventStore.revision.collectAsState()
    val reminderRevision by ReminderScheduler.revision.collectAsState()
    var reminderStatus by remember { mutableStateOf<ReminderStatus?>(null) }
    var awarenessWindow by remember { mutableLongStateOf(ReminderPolicy.THREE_HOURS) }
    var acknowledging by remember { mutableStateOf(false) }
    var exactAlarmsEnabled by remember { mutableStateOf(ReminderScheduler.canScheduleExactAlarms(context)) }
    var events by remember { mutableStateOf(emptyList<CalendarEvent>()) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var now by remember { mutableStateOf(ZonedDateTime.now()) }
    var selectedDay by remember { mutableStateOf(now.toLocalDate()) }
    var month by remember { mutableStateOf(YearMonth.from(now)) }
    var upcoming by rememberSaveable { mutableStateOf(false) }
    var monthBoardTab by rememberSaveable { mutableStateOf(false) }
    var prayerTab by rememberSaveable { mutableStateOf(false) }
    var prayerPickerSequence by remember { mutableIntStateOf(0) }
    var prayerCity by remember { mutableStateOf(PrayerRepository(context).selectedCity()) }
    var showChanges by remember { mutableStateOf(prefs.getString("whats_new_version", "") != "0.9.4") }
    var showGift by remember {
        mutableStateOf(!prefs.getBoolean("gift_v094_seen", false) && runCatching {
            @Suppress("DEPRECATION")
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            @Suppress("DEPRECATION")
            val version = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
            version == 20L && info.lastUpdateTime > info.firstInstallTime
        }.getOrDefault(false))
    }
    var awarenessEnabled by remember { mutableStateOf(ReminderScheduler.isEnabled(context)) }
    var awarenessSaving by remember { mutableStateOf(false) }
    var requestedBoardDay by remember { mutableStateOf<LocalDate?>(null) }
    var boardRequestSequence by remember { mutableIntStateOf(0) }
    var settings by remember { mutableStateOf(false) }
    var reminderSettings by rememberSaveable { mutableStateOf(false) }
    var voiceSettings by remember { mutableStateOf(false) }
    var googleSettings by remember { mutableStateOf(false) }
    var googleLinked by remember { mutableStateOf(false) }
    var watchInstall by remember { mutableStateOf(false) }
    var watchInstallAutoStart by remember { mutableStateOf(false) }
    var editor by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<CalendarEvent?>(null) }
    var editorFromBoard by remember { mutableStateOf(false) }
    var voiceOpen by remember { mutableStateOf(false) }
    var command by rememberSaveable { mutableStateOf("") }
    var voiceError by remember { mutableStateOf<String?>(null) }
    var parsing by remember { mutableStateOf(false) }
    var parseSequence by remember { mutableIntStateOf(0) }
    var notificationResult by remember { mutableStateOf<String?>(null) }
    val speech = remember { SpeechInput(context) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    fun announce(message: String) { scope.launch { snackbar.showSnackbar(message) } }
    fun acknowledgeReminder(key: String) {
        if (acknowledging) return
        acknowledging = true
        scope.launch {
            try {
                val acknowledged = withContext(Dispatchers.IO) { ReminderScheduler.acknowledge(context, key) }
                announce(if (acknowledged) "Farkındasın. Kırmızı uyarı ve alarm kapatıldı." else "En yakın plan değişti. Yeniden kontrol et.")
            } catch (_: Exception) {
                announce("Onay kaydedilemedi. Yeniden dene.")
            } finally { acknowledging = false }
        }
    }
    fun toggleWeekly(event: CalendarEvent) {
        if (GoogleCalendarRepository.isExternal(event.id)) { announce("Google etkinliğini Google Takvim’den düzenle."); return }
        runCatching {
            val current = store.find(event.id) ?: error("Etkinlik bulunamadı.")
            val enabled = !current.repeatWeekly
            store.upsert(current.copy(
                repeatWeekly = enabled,
                repeatZoneId = if (enabled) ZoneId.systemDefault().id else current.repeatZoneId
            ))
            announce(if (enabled) "Her hafta aynı gün ve saatte tekrar edecek." else "Haftalık tekrar kapatıldı.")
        }.onFailure { announce("Tekrar ayarı kaydedilemedi. Yeniden dene.") }
    }
    fun save(event: CalendarEvent) {
        try {
            val previous = store.find(event.id)
            store.upsert(event)
            val keepOccurrenceDay = previous?.repeatWeekly == true && event.repeatWeekly &&
                previous.startEpochMillis == event.startEpochMillis
            if (!keepOccurrenceDay) {
                val displayStart = if (event.repeatWeekly) WeeklyRecurrence.nextOccurrence(event)?.startEpochMillis
                    ?: event.startEpochMillis else event.startEpochMillis
                selectedDay = Instant.ofEpochMilli(displayStart).atZone(ZoneId.systemDefault()).toLocalDate()
            }
            month = YearMonth.from(selectedDay)
            voiceOpen = false; speech.cancel(); editor = false
            scope.launch {
                val response = snackbar.showSnackbar("${event.title.firstUpper()} ${if (previous == null) "eklendi" else "güncellendi"}", "Geri al", duration = SnackbarDuration.Long)
                if (response == SnackbarResult.ActionPerformed) runCatching {
                    if (!store.undoIfUnchanged(event.id, event, previous)) announce("Plan daha sonra değiştiği için geri alınmadı.")
                }.onFailure { announce("Geri alınamadı. Tekrar dene.") }
            }
        } catch (error: Exception) { voiceError = error.message ?: "Kaydedilemedi. Tekrar dene."; announce("Etkinlik kaydedilemedi.") }
    }
    fun parseCommand(text: String) {
        command = text
        val request = ++parseSequence
        val spokenAt = ZonedDateTime.now()
        parsing = true; voiceError = null
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { EventCommandResolver(context).parse(text, spokenAt) }
                if (request == parseSequence && voiceOpen) when (result) {
                    is ParseResult.Success -> save(result.event)
                    is ParseResult.NeedsInput -> voiceError = result.message
                }
            } catch (_: Exception) {
                if (request == parseSequence) voiceError = "Komut işlenemedi. Yeniden dene."
            } finally { if (request == parseSequence) parsing = false }
        }
    }
    fun capture() {
        voiceError = null
        speech.start(onResult = ::parseCommand, onError = { voiceError = it })
    }
    val microphonePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && voiceOpen) capture() else if (!granted) voiceError = "Mikrofon izni verilmedi. Komutunu yazarak da ekleyebilirsin."
    }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notificationResult = if (granted) "Seçtiğin hatırlatma bildirimleri açık." else "Bildirim izni kapalı. Telefon ayarlarından sade bildirimlerini açabilirsin."
        if (granted) scope.launch(Dispatchers.IO) { ReminderScheduler.rescheduleAll(context) }
    }
    fun openVoice() {
        editor = false; settings = false; monthBoardTab = false; prayerTab = false; watchInstall = false
        parseSequence++; parsing = false
        voiceOpen = true; command = ""; voiceError = null
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) capture()
        else microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(store.exportJson()) }
                        ?: error("Dosya açılamadı")
                }
            }.onSuccess { announce("Takvimin yedeklendi.") }.onFailure { announce("Yedek kaydedilemedi.") }
        }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { withContext(Dispatchers.IO) { runCatching {
            val text = context.contentResolver.openInputStream(uri)?.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(8192)
                while (output.size() <= 2_000_000) {
                    val count = input.read(chunk, 0, minOf(chunk.size, 2_000_001 - output.size()))
                    if (count < 0) break
                    output.write(chunk, 0, count)
                }
                val bytes = output.toByteArray()
                require(bytes.size <= 2_000_000) { "Dosya çok büyük." }
                bytes.toString(Charsets.UTF_8)
            } ?: error("Dosya açılamadı")
            store.importJson(text)
        } }.onSuccess { announce("$it etkinlik yedekten alındı.") }.onFailure { announce("Yedek okunamadı. Geçerli bir sade yedeği seç.") } }
    }

    LaunchedEffect(voiceRequest) { if (voiceRequest > 0) openVoice() }
    LaunchedEffect(prayerRequest) {
        if (prayerRequest > 0) {
            editor = false; settings = false; reminderSettings = false; voiceOpen = false; speech.cancel()
            watchInstall = false; googleSettings = false; voiceSettings = false
            monthBoardTab = false; upcoming = false; prayerPickerSequence = 0; prayerTab = true
        }
    }
    LaunchedEffect(calendarSequence) {
        if (calendarSequence > 0) {
            val day = calendarDay?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            if (day != null && day.year in 1900..3000) {
                voiceOpen = false; speech.cancel(); settings = false; watchInstall = false
                upcoming = false; prayerTab = false; monthBoardTab = true
                selectedDay = day; month = YearMonth.from(day)
                requestedBoardDay = day; boardRequestSequence = calendarSequence
                editing = null; editorFromBoard = true; editor = calendarAdd
            }
        }
    }
    LaunchedEffect(reminderRequest) {
        if (reminderRequest > 0) {
            editor = false; settings = false; voiceOpen = false; speech.cancel(); watchInstall = false
            monthBoardTab = false; prayerTab = false; upcoming = true
            now = ZonedDateTime.now()
        }
    }
    LaunchedEffect(revision, reminderRevision, now) {
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val status = ReminderScheduler.status(context)
                val profile = status.nearest?.event?.priority?.let { ReminderPreferences(context).profile(it) }
                val minutes = profile?.let { maxOf(it.urgentBeforeMinutes, it.rules.maxOfOrNull { rule -> rule.minutesBefore } ?: 0) } ?: 180
                status to minutes.toLong() * 60_000L
            }.getOrNull()
        }
        reminderStatus = loaded?.first
        awarenessWindow = loaded?.second ?: ReminderPolicy.THREE_HOURS
    }
    LaunchedEffect(showChanges, showGift) {
        if (!showChanges && !showGift && !prefs.getBoolean("escalation_notification_prompted", false)) {
            prefs.edit().putBoolean("escalation_notification_prompted", true).apply()
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        withContext(Dispatchers.IO) { runCatching { ReminderScheduler.rescheduleAll(context) } }
    }
    LaunchedEffect(eventSequence) {
        if (eventSequence > 0 && eventRequest != null) {
            runCatching { store.find(eventRequest) }.getOrNull()?.let {
                voiceOpen = false; settings = false; monthBoardTab = false; prayerTab = false; watchInstall = false; speech.cancel()
                selectedDay = it.start().toLocalDate(); month = YearMonth.from(selectedDay)
                editing = it; editorFromBoard = false; editor = true
            }
        }
    }
    LaunchedEffect(revision) {
        googleLinked = withContext(Dispatchers.IO) { GoogleCalendarRepository.status(context).accountName != null }
        runCatching { withContext(Dispatchers.IO) { store.all() } }.onSuccess { events = it; loadError = null }
            .onFailure { loadError = "Takvim verisi okunamadı. Verilerin korunuyor; lütfen uygulamayı yeniden aç." }
    }
    LaunchedEffect(Unit) { while (true) { now = ZonedDateTime.now(); delay(30_000) } }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) speech.cancel()
            if (event == Lifecycle.Event.ON_RESUME) {
                now = ZonedDateTime.now()
                exactAlarmsEnabled = ReminderScheduler.canScheduleExactAlarms(context)
                awarenessEnabled = ReminderScheduler.isEnabled(context)
                scope.launch(Dispatchers.IO) { runCatching { ReminderScheduler.rescheduleAll(context) } }
                scope.launch {
                    val refreshed = withContext(Dispatchers.IO) { runCatching { store.all() }.getOrNull() }
                    if (refreshed != null) {
                        events = refreshed
                        withContext(Dispatchers.IO) { runCatching { WearSync.publish(context, refreshed) } }
                    }
                }
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); speech.cancel() }
    }
    SadeTheme(dark) {
        if (showGift && !voiceOpen && !editor && reminderStatus != null && reminderStatus?.urgent == null) {
            GiftWelcomeScreen(onOpened = {
                prefs.edit().putBoolean("gift_v094_seen", true).commit()
            }, onDone = {
                prefs.edit().putBoolean("gift_v094_seen", true).commit()
                showGift = false
            })
            return@SadeTheme
        }
        if (showChanges && !voiceOpen && !editor && reminderStatus != null && reminderStatus?.urgent == null) {
            WhatsNewScreen(onDone = {
                prefs.edit().putString("whats_new_version", "0.9.4").apply()
                showChanges = false
            })
            return@SadeTheme
        }
        if (reminderSettings) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background,
                contentColor = MaterialTheme.colorScheme.onBackground) {
                ReminderSettingsScreen(onBack = { reminderSettings = false })
            }
            return@SadeTheme
        }
        val colors = MaterialTheme.colorScheme
        SideEffect {
            (context as? Activity)?.window?.let { window ->
                window.statusBarColor = android.graphics.Color.TRANSPARENT
                window.navigationBarColor = android.graphics.Color.TRANSPARENT
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark
                }
            }
        }
        Scaffold(
            containerColor = colors.background,
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                if (!monthBoardTab) {
                Column(Modifier.navigationBarsPadding().padding(horizontal = 26.dp).padding(top = 10.dp, bottom = 12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedIconButton(onClick = { editing = null; editorFromBoard = false; editor = true }, modifier = Modifier.size(58.dp), shape = CircleShape, border = BorderStroke(1.dp, colors.outline)) {
                            Icon(Icons.Outlined.Add, "Elle etkinlik ekle", modifier = Modifier.size(23.dp))
                        }
                        Button(onClick = ::openVoice, modifier = Modifier.weight(1f).height(58.dp), shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(containerColor = colors.primary)) {
                            Icon(Icons.Outlined.MicNone, null, Modifier.size(22.dp)); Spacer(Modifier.width(10.dp)); Text("Söyle, ekleyelim", fontSize = 16.sp)
                        }
                    }
                }
                }
            }
        ) { padding ->
            Column(Modifier.padding(padding).fillMaxSize().padding(horizontal = if (monthBoardTab) 8.dp else 26.dp)) {
                Column(Modifier.fillMaxWidth().padding(horizontal = if (monthBoardTab) 18.dp else 0.dp).padding(top = 8.dp, bottom = 10.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("sade.", fontFamily = Editorial, fontSize = 39.sp, letterSpacing = (-1.5).sp)
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { settings = true }) { Icon(Icons.Outlined.Tune, "Ayarlar", Modifier.size(21.dp)) }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { voiceOpen = false; speech.cancel(); watchInstallAutoStart = true; watchInstall = true },
                            modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)) {
                            Icon(Icons.Outlined.Watch, null, Modifier.size(17.dp)); Spacer(Modifier.width(5.dp))
                            Text("Saate de kur", fontSize = 12.sp, maxLines = 1)
                        }
                        TextButton(onClick = { voiceOpen = false; speech.cancel(); googleSettings = true },
                            modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)) {
                            Icon(Icons.Outlined.AccountCircle, null, Modifier.size(17.dp)); Spacer(Modifier.width(5.dp))
                            Text(if (googleLinked) "Google hesabı bağlı" else "Google hesabını bağla", fontSize = 12.sp, maxLines = 2)
                        }
                        TextButton(onClick = {
                            voiceOpen = false; speech.cancel(); upcoming = false; monthBoardTab = false
                            prayerPickerSequence++; prayerTab = true
                        }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 2.dp, vertical = 6.dp)) {
                            Icon(Icons.Outlined.LocationOn, null, Modifier.size(17.dp)); Spacer(Modifier.width(3.dp))
                            Text("Ezan şehri", fontSize = 12.sp, maxLines = 2)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                    NavigationTab("Takvim", !upcoming && !monthBoardTab && !prayerTab, prominent = true) {
                        upcoming = false; monthBoardTab = false; prayerTab = false
                    }
                    Spacer(Modifier.width(5.dp))
                    NavigationTab("Aylık plan", monthBoardTab, prominent = true) {
                        requestedBoardDay = null; boardRequestSequence = 0; monthBoardTab = true; prayerTab = false; voiceOpen = false; speech.cancel()
                    }
                    NavigationTab("Yaklaşan", upcoming && !monthBoardTab && !prayerTab) {
                        upcoming = true; monthBoardTab = false; prayerTab = false
                    }
                    NavigationTab("Namaz vakitleri", prayerTab) {
                        upcoming = false; monthBoardTab = false; prayerPickerSequence = 0; prayerTab = true; voiceOpen = false; speech.cancel()
                    }

                }
                val nearestReminder = reminderStatus
                val nearestOccurrence = nearestReminder?.nearest
                val nearestKey = nearestReminder?.occurrenceKey
                if (!prayerTab && nearestReminder != null && nearestOccurrence != null && nearestKey != null &&
                    !nearestReminder.acknowledged && (nearestReminder.urgent != null || nearestReminder.alarm != null ||
                        nearestOccurrence.startEpochMillis - System.currentTimeMillis() <= awarenessWindow)) {
                    NearestReminderCard(nearestReminder, acknowledging, onAcknowledge = { acknowledgeReminder(nearestKey) })
                }
                if (prayerTab) {
                    key(prayerPickerSequence) {
                        PrayerTimesScreen(Modifier.weight(1f), initiallyOpenCityPicker = prayerPickerSequence > 0,
                            onCityChanged = { prayerCity = it })
                    }
                } else if (monthBoardTab) {
                    loadError?.let { Text(it, color = colors.error, modifier = Modifier.padding(8.dp)) }
                    MonthBoardScreen(events, Modifier.weight(1f),
                        onAdd = { day -> selectedDay = day; editing = null; editorFromBoard = true; editor = true },
                        onEdit = { event, day -> selectedDay = day; editing = event; editorFromBoard = true; editor = true },
                        requestedDay = requestedBoardDay, requestSequence = boardRequestSequence)
                } else {
                if (!upcoming) {
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(month.atDay(1).format(DateTimeFormatter.ofPattern("MMMM", tr)).firstUpper(), style = MaterialTheme.typography.headlineLarge)
                        Text(month.year.toString(), Modifier.padding(start = 12.dp, top = 14.dp), color = colors.onSurfaceVariant, fontSize = 14.sp)
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { month = month.minusMonths(1) }, modifier = Modifier.size(42.dp)) { Icon(Icons.Outlined.ChevronLeft, "Önceki ay", Modifier.size(21.dp)) }
                        IconButton(onClick = { month = month.plusMonths(1) }, modifier = Modifier.size(42.dp)) { Icon(Icons.Outlined.ChevronRight, "Sonraki ay", Modifier.size(21.dp)) }
                    }
                    MonthGrid(month, selectedDay, now.toLocalDate(), events) { selectedDay = it }
                    Spacer(Modifier.height(21.dp))
                }
                HorizontalDivider(color = colors.outlineVariant)
                loadError?.let { Text(it, color = colors.error, modifier = Modifier.padding(vertical = 16.dp)) }
                val visibleEvents = if (upcoming) {
                    events.mapNotNull { WeeklyRecurrence.nextOccurrence(it, now.toInstant().toEpochMilli()) }
                } else {
                    val from = selectedDay.atStartOfDay(now.zone).toInstant().toEpochMilli()
                    val until = selectedDay.plusDays(1).atStartOfDay(now.zone).toInstant().toEpochMilli()
                    events.flatMap { WeeklyRecurrence.occurrencesBetween(it, from, until) }
                }.sortedWith(compareBy<EventOccurrence> { it.startEpochMillis }.thenByDescending { it.event.priority.rank })
                if (!upcoming) Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(when (selectedDay) {
                        now.toLocalDate() -> "BUGÜN · ${selectedDay.label().uppercase(tr)}"
                        now.toLocalDate().plusDays(1) -> "YARIN · ${selectedDay.label().uppercase(tr)}"
                        else -> selectedDay.format(DateTimeFormatter.ofPattern("d MMMM · EEEE", tr)).uppercase(tr)
                    }, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                    Text("${visibleEvents.size} etkinlik", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                if (visibleEvents.isEmpty()) {
                    Column(Modifier.fillMaxWidth().weight(1f).padding(vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Icon(Icons.Outlined.WbSunny, null, Modifier.size(27.dp), tint = colors.primary.copy(alpha = .7f))
                        Spacer(Modifier.height(12.dp))
                        Text(if (upcoming) "Yaklaşan etkinlik yok." else "Gün sana ait.", style = MaterialTheme.typography.bodyMedium)
                    }
                } else {
                    LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 10.dp)) {
                        items(visibleEvents, key = { it.event.id }) { occurrence ->
                            EventRow(occurrence, showDate = upcoming, now,
                                onClick = { editing = occurrence.event; editorFromBoard = false; editor = true },
                                onToggleWeekly = { toggleWeekly(occurrence.event) })
                        }
                    }
                }
                }
            }
        }

        if (voiceOpen) {
            ModalBottomSheet(onDismissRequest = { voiceOpen = false; parseSequence++; parsing = false; speech.cancel() }, containerColor = colors.surface, dragHandle = { SheetHandle() }) {
                Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 28.dp).padding(bottom = 28.dp)) {
                    Text(if (speech.listening) "Seni dinliyorum." else if (speech.processing) "Bir saniye…" else "Aklındaki plan ne?", style = MaterialTheme.typography.headlineMedium)
                    Text("Örneğin: “Yarın 13.00’te basket antrenmanı ekle.”", style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant, modifier = Modifier.padding(top = 9.dp, bottom = 24.dp))
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        val transition = rememberInfiniteTransition(label = "listening")
                        val glow by transition.animateFloat(.25f, .75f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "glow")
                        Box(Modifier.size(94.dp).background(colors.primaryContainer.copy(alpha = if (speech.listening) glow else .4f), CircleShape))
                        FilledIconButton(onClick = { if (speech.listening || speech.processing) speech.cancel() else capture() }, modifier = Modifier.size(66.dp)) {
                            Icon(if (speech.listening || speech.processing) Icons.Outlined.Stop else Icons.Outlined.MicNone,
                                if (speech.listening || speech.processing) "Dinlemeyi durdur" else "Tekrar dinle", Modifier.size(28.dp))
                        }
                    }
                    if (speech.partial.isNotEmpty() && (speech.listening || speech.processing)) {
                        Text(speech.partial, modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
                    }
                    voiceError?.let { Text(it, color = colors.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 20.dp)) }
                    OutlinedTextField(value = command, onValueChange = { command = it; voiceError = null; parseSequence++; parsing = false }, label = { Text("İstersen yaz") },
                        modifier = Modifier.fillMaxWidth().padding(top = 22.dp).onFocusChanged { if (it.isFocused) speech.cancel() }, shape = RoundedCornerShape(16.dp), minLines = 2)
                    Button(onClick = { speech.cancel(); parseCommand(command) }, enabled = command.isNotBlank() && !parsing, modifier = Modifier.fillMaxWidth().padding(top = 14.dp).height(52.dp), shape = CircleShape) { Text(if (parsing) "Kontrol ediliyor…" else "Takvime ekle") }
                    Text("Tarih, saat ve etkinlik adını söylemen yeterli.", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(top = 14.dp), textAlign = TextAlign.Center)
                }
            }
        }
        if (editor && editing?.let { GoogleCalendarRepository.isExternal(it.id) } == true) {
            GoogleEventSheet(editing!!, onDismiss = { editor = false })
        } else if (editor) {
            EventEditor(editing, selectedDay, exactDefaultDate = editorFromBoard, onDismiss = { editor = false }, onSave = ::save, onDelete = { event ->
                runCatching { store.delete(event.id) }.onSuccess {
                    editor = false
                    scope.launch {
                        if (snackbar.showSnackbar("Etkinlik silindi", "Geri al", duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) {
                            runCatching {
                                if (!store.undoIfUnchanged(event.id, null, event)) announce("Plan daha sonra değiştiği için geri alınmadı.")
                            }.onFailure { announce("Etkinlik geri alınamadı.") }
                        }
                    }
                }.onFailure { announce("Etkinlik silinemedi.") }
            })
        }
        if (settings) {
            SettingsSheet(dark, onDark = { dark = it; prefs.edit().putBoolean("dark", it).apply() },
                awarenessEnabled = awarenessEnabled, awarenessSaving = awarenessSaving,
                onAwareness = { enabled ->
                    if (!awarenessSaving) {
                        awarenessSaving = true
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) { ReminderScheduler.setEnabled(context, enabled) }
                                awarenessEnabled = enabled
                                if (enabled && Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                if (enabled && !ReminderScheduler.canScheduleExactAlarms(context))
                                    runCatching { context.startActivity(ReminderScheduler.exactAlarmSettingsIntent(context)) }
                            } catch (_: Exception) { announce("Ayar kaydedilemedi. Yeniden dene.") }
                            finally { awarenessSaving = false }
                        }
                    }
                }, onDismiss = { settings = false },
                onReminderSettings = { settings = false; reminderSettings = true },
                onVoiceSettings = { settings = false; voiceSettings = true },
                onExport = { export.launch("sade-${LocalDate.now()}.json") },
                onRestore = { restore.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) })
        }
        if (googleSettings) { GoogleConnectSheet(onDismiss = {
            googleSettings = false
            scope.launch { googleLinked = withContext(Dispatchers.IO) { GoogleCalendarRepository.status(context).accountName != null } }
        }) }
        if (voiceSettings) { VoiceSettingsSheet(onDismiss = { voiceSettings = false }) }
        if (watchInstall) {
            WatchInstallSheet(autoStart = watchInstallAutoStart, onDismiss = { watchInstall = false })
        }
    }
}

@Composable
private fun NavigationTab(label: String, selected: Boolean, prominent: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    TextButton(onClick = onClick, shape = RoundedCornerShape(14.dp),
        modifier = Modifier.padding(vertical = 4.dp),
        contentPadding = PaddingValues(horizontal = if (prominent) 12.dp else 8.dp, vertical = 9.dp),
        colors = ButtonDefaults.textButtonColors(containerColor = when {
            selected -> colors.primaryContainer
            prominent -> colors.surfaceVariant.copy(alpha = .6f)
            else -> Color.Transparent
        })) {
        Text(label, fontSize = if (prominent) 17.sp else 13.sp,
            fontWeight = if (prominent || selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected || prominent) colors.onBackground else colors.onSurfaceVariant)
    }
}

@Composable
private fun NearestReminderCard(status: ReminderStatus, acknowledging: Boolean, onAcknowledge: () -> Unit) {
    val occurrence = status.nearest ?: return
    val colors = MaterialTheme.colorScheme
    val urgent = status.urgent != null
    val foreground = if (urgent) Color.White else colors.onSurface
    val time = remember(occurrence.startEpochMillis) {
        Instant.ofEpochMilli(occurrence.startEpochMillis).atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("d MMMM · HH.mm", tr))
    }
    Surface(Modifier.fillMaxWidth().padding(vertical = 8.dp), shape = RoundedCornerShape(14.dp),
        color = if (urgent) Color(0xFFB3261E) else colors.surfaceVariant) {
        Row(Modifier.padding(start = 13.dp, end = 5.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (status.alarm != null) "ALARM · EN YAKIN PLAN" else "EN YAKIN PLAN", fontSize = 10.sp,
                    color = foreground.copy(alpha = .75f), letterSpacing = .5.sp)
                Text(occurrence.event.title, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2,
                    overflow = TextOverflow.Ellipsis, color = foreground, modifier = Modifier.padding(top = 3.dp))
                Text(time, fontSize = 12.sp, color = foreground.copy(alpha = .8f))
            }
            TextButton(onClick = onAcknowledge, enabled = !acknowledging,
                colors = ButtonDefaults.textButtonColors(contentColor = if (urgent) Color.White else colors.primary)) {
                Text(if (acknowledging) "Kaydediliyor…" else "Farkındayım", fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun MonthGrid(month: YearMonth, selected: LocalDate, today: LocalDate, events: List<CalendarEvent>, onSelect: (LocalDate) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val zone = ZoneId.systemDefault()
    val eventDays = remember(events, month, zone) {
        val from = month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val until = month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        events.flatMap { WeeklyRecurrence.occurrencesBetween(it, from, until) }
            .map { Instant.ofEpochMilli(it.startEpochMillis).atZone(zone).toLocalDate() }.toSet()
    }
    Row(Modifier.fillMaxWidth().padding(bottom = 9.dp)) {
        listOf("P", "S", "Ç", "P", "C", "C", "P").forEach { day ->
            Text(day, modifier = Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
    val offset = month.atDay(1).dayOfWeek.value - 1
    val rows = (offset + month.lengthOfMonth() + 6) / 7
    repeat(rows) { row ->
        Row(Modifier.fillMaxWidth()) {
            repeat(7) { column ->
                val dayNumber = row * 7 + column - offset + 1
                val valid = dayNumber in 1..month.lengthOfMonth()
                val date = if (valid) month.atDay(dayNumber) else null
                Box(Modifier.weight(1f).height(43.dp), contentAlignment = Alignment.Center) {
                    if (date != null) {
                        val chosen = date == selected
                        Column(Modifier.size(39.dp).clip(CircleShape)
                            .background(if (chosen) colors.primary else Color.Transparent)
                            .clickable { onSelect(date) }
                            .semantics { contentDescription = date.format(DateTimeFormatter.ofPattern("d MMMM yyyy EEEE", tr)); this.selected = chosen },
                            verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(dayNumber.toString(), fontSize = 15.sp, color = when { chosen -> colors.onPrimary; date == today -> colors.primary; else -> colors.onBackground },
                                fontWeight = if (date == today || chosen) FontWeight.SemiBold else FontWeight.Normal)
                            Box(Modifier.padding(top = 2.dp).size(3.dp).background(if (eventDays.contains(date)) { if (chosen) colors.onPrimary else colors.primary } else Color.Transparent, CircleShape))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EventRow(occurrence: EventOccurrence, showDate: Boolean, now: ZonedDateTime, onClick: () -> Unit, onToggleWeekly: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val event = occurrence.event
    val start = Instant.ofEpochMilli(occurrence.startEpochMillis).atZone(ZoneId.systemDefault())
    val past = occurrence.endEpochMillis < now.toInstant().toEpochMilli()
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick)
        .padding(vertical = 8.dp).alpha(if (past) .5f else 1f), verticalAlignment = Alignment.CenterVertically) {
        Text(if (event.allDay) "Tüm gün" else start.format(DateTimeFormatter.ofPattern("HH.mm")),
            modifier = Modifier.width(57.dp), fontSize = if (event.allDay) 11.sp else 17.sp,
            color = event.priority.planColor(colors.primary), fontWeight = FontWeight.Medium)
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 3.dp)) {
            Text(event.title.firstUpper(), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = event.priority.planColor(colors.onSurface))
            if (showDate || GoogleCalendarRepository.isExternal(event.id)) Text(
                (if (showDate) start.toLocalDate().format(DateTimeFormatter.ofPattern("d MMM · EEE", tr)) else "") +
                    (if (GoogleCalendarRepository.isExternal(event.id)) (if (showDate) " · " else "") + "Google Takvim" else ""),
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
        }
        if (!GoogleCalendarRepository.isExternal(event.id)) IconToggleButton(checked = event.repeatWeekly,
            onCheckedChange = { onToggleWeekly() }, modifier = Modifier.size(44.dp).semantics {
                contentDescription = "${event.title}: Her hafta tekrarla"
                stateDescription = if (event.repeatWeekly) "Açık" else "Kapalı"
            }) {
            Icon(Icons.Outlined.Repeat, null, Modifier.size(19.dp),
                tint = if (event.repeatWeekly) colors.primary else colors.onSurfaceVariant.copy(alpha = .55f))
        } else Icon(Icons.Outlined.ChevronRight, null, Modifier.size(19.dp), tint = colors.onSurfaceVariant)
    }
    HorizontalDivider(color = colors.outlineVariant.copy(alpha = .6f), modifier = Modifier.padding(start = 69.dp))
}

@Composable
private fun WeeklyButton(enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, description: String = "Her hafta tekrarla") {
    val colors = MaterialTheme.colorScheme
    TextButton(onClick = onClick,
        modifier = modifier.height(32.dp).semantics {
            contentDescription = description
            stateDescription = if (enabled) "Açık" else "Kapalı"
        },
        shape = CircleShape,
        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 0.dp),
        colors = ButtonDefaults.textButtonColors(
            containerColor = if (enabled) colors.primaryContainer else Color.Transparent,
            contentColor = if (enabled) colors.onPrimaryContainer else colors.onSurfaceVariant
        )) {
        Icon(Icons.Outlined.Repeat, null, Modifier.size(14.dp))
        Spacer(Modifier.width(5.dp))
        Text("Haftalık tekrar", fontSize = 12.sp)
        if (enabled) {
            Spacer(Modifier.width(5.dp))
            Icon(Icons.Outlined.Check, null, Modifier.size(13.dp))
        }
    }
}

@Composable
private fun SheetHandle() {
    Box(Modifier.padding(vertical = 12.dp).width(32.dp).height(3.dp).background(MaterialTheme.colorScheme.outline, CircleShape))
}

@Composable
private fun EventEditor(event: CalendarEvent?, defaultDate: LocalDate, exactDefaultDate: Boolean = false, onDismiss: () -> Unit, onSave: (CalendarEvent) -> Unit, onDelete: (CalendarEvent) -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val initialStart = remember(event, defaultDate) {
        event?.start() ?: ZonedDateTime.now().plusHours(1).withMinute(0).withSecond(0).withNano(0).let { next ->
            (if (exactDefaultDate) defaultDate else maxOf(defaultDate, next.toLocalDate())).atTime(next.toLocalTime()).atZone(next.zone)
        }
    }
    var title by remember { mutableStateOf(event?.title ?: "") }
    var date by remember { mutableStateOf(initialStart.toLocalDate()) }
    var time by remember { mutableStateOf(initialStart.toLocalTime()) }
    var note by remember { mutableStateOf(event?.note ?: "") }
    var weekly by remember { mutableStateOf(event?.repeatWeekly ?: false) }
    var priority by remember { mutableStateOf(event?.priority ?: EventPriority.DEFAULT) }
    var error by remember { mutableStateOf<String?>(null) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = colors.surface, dragHandle = { SheetHandle() }) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (event == null) "Küçük bir plan." else "Planın detayları.", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                if (event != null) IconButton(onClick = { onDelete(event) }) { Icon(Icons.Outlined.DeleteOutline, "Etkinliği sil", tint = colors.error) }
            }
            OutlinedTextField(title, { title = it.take(300); error = null }, label = { Text("Ne yapacaksın?") }, modifier = Modifier.fillMaxWidth(), shape = round, singleLine = true)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                EventPriority.entries.forEach { option ->
                    FilterChip(selected = option == priority, onClick = { priority = option },
                        label = { Text(option.planLabel()) }, leadingIcon = {
                            Box(Modifier.size(8.dp).background(option.planColor(colors.primary), CircleShape))
                        })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { DatePickerDialog(context, { _, y, m, d -> date = LocalDate.of(y, m + 1, d) }, date.year, date.monthValue - 1, date.dayOfMonth).show() },
                    modifier = Modifier.weight(1f).height(54.dp), shape = round) { Icon(Icons.Outlined.CalendarToday, null, Modifier.size(17.dp)); Spacer(Modifier.width(7.dp)); Text(date.label(), maxLines = 1) }
                OutlinedButton(onClick = { TimePickerDialog(context, { _, h, m -> time = LocalTime.of(h, m) }, time.hour, time.minute, true).show() }, modifier = Modifier.weight(1f).height(54.dp), shape = round) {
                    Icon(Icons.Outlined.Schedule, null, Modifier.size(17.dp)); Spacer(Modifier.width(7.dp)); Text(time.format(DateTimeFormatter.ofPattern("HH.mm")))
                }
            }
            OutlinedTextField(note, { note = it.take(1000) }, label = { Text("Kendine bir not · isteğe bağlı") }, modifier = Modifier.fillMaxWidth(), shape = round, maxLines = 3)
            WeeklyButton(weekly, onClick = { weekly = !weekly })
            if (event?.repeatWeekly == true) {
                Text("Değişiklikler haftalık planın tamamına uygulanır.", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            error?.let { Text(it, color = colors.error, style = MaterialTheme.typography.bodyMedium) }
            Button(onClick = {
                val start = if (date == initialStart.toLocalDate() && time == initialStart.toLocalTime()) initialStart
                    else date.atTime(time).atZone(ZoneId.systemDefault())
                when {
                    title.isBlank() -> error = "Planına bir isim ver."
                    !exactDefaultDate && !weekly && start.isBefore(ZonedDateTime.now()) && (event == null || start.toInstant().toEpochMilli() != event.startEpochMillis) -> error = "Gelecekte bir tarih ve saat seç."
                    else -> onSave(CalendarEvent(id = event?.id ?: java.util.UUID.randomUUID().toString(), title = title.trim(), startEpochMillis = start.toInstant().toEpochMilli(), durationMinutes = event?.durationMinutes ?: 60, note = note.trim(),
                        repeatWeekly = weekly, repeatZoneId = if (event?.repeatWeekly == true && event.repeatZoneId.isNotBlank()) event.repeatZoneId else ZoneId.systemDefault().id,
                        priority = priority))
                }
            }, modifier = Modifier.fillMaxWidth().height(54.dp), shape = CircleShape) { Text(if (event == null) "Takvime ekle" else "Değişiklikleri kaydet") }
        }
    }
}

@Composable
private fun SettingsSheet(dark: Boolean, onDark: (Boolean) -> Unit, awarenessEnabled: Boolean,
    awarenessSaving: Boolean, onAwareness: (Boolean) -> Unit, onDismiss: () -> Unit,
    onVoiceSettings: () -> Unit, onExport: () -> Unit, onRestore: () -> Unit, onReminderSettings: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = colors.surface,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), dragHandle = { SheetHandle() }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 26.dp).padding(bottom = 30.dp)) {
            Text("Ayarlar", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(bottom = 18.dp))
            SettingToggle(Icons.Outlined.DarkMode, "Gece teması", if (dark) "Açık" else "Kapalı", dark, onDark)
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = colors.outlineVariant)
            SettingToggle(Icons.Outlined.NotificationsActive, "Farkındalık alarmları",
                if (awarenessEnabled) "Etkin · Telefon ve saat" else "Kapalı", awarenessEnabled, onAwareness, !awarenessSaving)
            Text("Seçtiğin bildirimler, dikkat kartı ve sesli alarmlar.",
                color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(start = 36.dp, bottom = 8.dp))
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = colors.outlineVariant)
            SettingsAction(Icons.Outlined.VolumeUp, "Ses değiştirme", "Sesleri dinle ve seç", onVoiceSettings)
            SettingsAction(Icons.Outlined.FileDownload, "Takvimi yedekle", "Takvimini bir dosyaya kaydet", onExport)
            SettingsAction(Icons.Outlined.FileUpload, "Takvimden al", "Yedek dosyasını planlarınla birleştir", onRestore)
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = colors.outlineVariant)
            SettingsAction(Icons.Outlined.Alarm, "Hatırlatma ayarları", "Varsayılan, kırmızı, turuncu ve sarı", onReminderSettings)
        }
    }
}

@Composable
private fun SettingToggle(icon: ImageVector, title: String, subtitle: String, checked: Boolean,
    onCheckedChange: (Boolean) -> Unit, enabled: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
        .toggleable(checked, enabled = enabled, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = onCheckedChange)
        .padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(21.dp))
        Column(Modifier.weight(1f).padding(horizontal = 15.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 3.dp))
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled,
            colors = SwitchDefaults.colors(checkedTrackColor = Color(0xFF6F8964), checkedThumbColor = Color.White,
                checkedBorderColor = Color.Transparent, uncheckedThumbColor = colors.surface,
                uncheckedTrackColor = colors.outlineVariant, uncheckedBorderColor = Color.Transparent))
    }
}

@Composable
private fun SettingsAction(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(21.dp))
        Column(Modifier.weight(1f).padding(start = 15.dp, end = 9.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
        }
        Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
    }
}
