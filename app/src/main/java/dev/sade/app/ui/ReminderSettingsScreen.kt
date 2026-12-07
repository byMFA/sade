package dev.sade.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sade.app.reminders.ReminderPreferences
import dev.sade.app.reminders.ReminderScheduler
import dev.sade.core.EventPriority
import dev.sade.core.ReminderKind
import dev.sade.core.ReminderProfile
import dev.sade.core.ReminderProfiles
import dev.sade.core.ReminderRule
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

private fun priorityLabel(priority: EventPriority) = when (priority) {
    EventPriority.DEFAULT -> "Varsayılan"
    EventPriority.RED -> "Kırmızı"
    EventPriority.ORANGE -> "Turuncu"
    EventPriority.YELLOW -> "Sarı"
}

private fun priorityDescription(priority: EventPriority) = when (priority) {
    EventPriority.DEFAULT -> "Renk seçmediğin maddelerde bu düzen kullanılır."
    EventPriority.RED -> "Yüksek öncelikli kırmızı maddelerin hatırlatmaları."
    EventPriority.ORANGE -> "Orta öncelikli turuncu maddelerin hatırlatmaları."
    EventPriority.YELLOW -> "Düşük öncelikli sarı maddelerin hatırlatmaları."
}

private fun priorityColor(priority: EventPriority, fallback: Color) = when (priority) {
    EventPriority.DEFAULT -> fallback
    EventPriority.RED -> Color(0xFFBD433D)
    EventPriority.ORANGE -> Color(0xFFB65E1B)
    EventPriority.YELLOW -> Color(0xFFF0CF62)
}

private fun durationLabel(minutes: Int): String {
    val days = minutes / 1440
    val hours = minutes % 1440 / 60
    val rest = minutes % 60
    return buildList {
        if (days > 0) add("$days gün")
        if (hours > 0) add("$hours saat")
        if (rest > 0 || isEmpty()) add("$rest dakika")
    }.joinToString(" ")
}

private fun beforeLabel(minutes: Int) = if (minutes == 0) "Başlangıçta" else "${durationLabel(minutes)} önce"
private fun kindLabel(kind: ReminderKind) = if (kind == ReminderKind.ALARM) "Alarm" else "Bildirim"

/** Per-priority rules. Repository writes also reschedule local and companion reminders. */
@Composable
fun ReminderSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val repository = remember { ReminderPreferences(context) }
    val scope = rememberCoroutineScope()
    var selectedName by rememberSaveable { mutableStateOf(EventPriority.DEFAULT.name) }
    val selected = runCatching { EventPriority.valueOf(selectedName) }.getOrDefault(EventPriority.DEFAULT)
    var profiles by remember { mutableStateOf(emptyList<ReminderProfile>()) }
    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var ruleEditor by remember { mutableStateOf(false) }
    var editingRule by remember { mutableStateOf<ReminderRule?>(null) }
    var urgentEditor by remember { mutableStateOf(false) }
    var resetConfirmation by remember { mutableStateOf(false) }
    val busy = loading || saving
    val profile = profiles.firstOrNull { it.priority == selected }
    val accent = priorityColor(selected, colors.primary)

    LaunchedEffect(repository, reload) {
        loading = true; error = null
        try { profiles = withContext(Dispatchers.IO) { repository.profiles() } }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { error = "Hatırlatma ayarları okunamadı. Yeniden dene." }
        finally { loading = false }
    }

    fun save(next: ReminderProfile, reset: Boolean = false) {
        if (busy) return
        saving = true; error = null
        scope.launch {
            try {
                profiles = withContext(Dispatchers.IO) {
                    if (reset) repository.reset(next.priority) else repository.save(next)
                    repository.profiles()
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = failure.message ?: "Ayar kaydedilemedi. Yeniden dene." }
            finally { saving = false }
        }
    }

    BackHandler { if (!saving) onBack() }
    Column(Modifier.fillMaxSize().background(colors.background).windowInsetsPadding(WindowInsets.safeDrawing)
        .padding(horizontal = 22.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 65.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, enabled = !saving, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Outlined.ArrowBack, "Ayarlara dön")
            }
            Text("Hatırlatma ayarları", Modifier.weight(1f).padding(start = 7.dp),
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            EventPriority.entries.forEach { priority ->
                val active = selected == priority
                Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                    .background(if (active) colors.surfaceVariant else Color.Transparent)
                    .selectable(selected = active, enabled = !busy, role = Role.Tab, onClick = { selectedName = priority.name })
                    .padding(horizontal = 2.dp, vertical = 11.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(9.dp).background(priorityColor(priority, colors.primary), CircleShape))
                    Text(priorityLabel(priority), Modifier.padding(top = 6.dp), fontSize = 12.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (active) colors.onSurface else colors.onSurfaceVariant)
                }
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(bottom = 10.dp), color = accent)
        error?.let { message ->
            Column(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                Text(message, color = colors.error, style = MaterialTheme.typography.bodySmall)
                if (profile == null) TextButton(onClick = { reload++ }, enabled = !busy) { Text("Yeniden dene") }
            }
        }
        if (profile != null) {
            LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(bottom = 15.dp)) {
                item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(12.dp).background(accent, CircleShape))
                        Text(priorityLabel(selected), Modifier.padding(start = 10.dp),
                            style = MaterialTheme.typography.headlineSmall)
                    }
                    Text(priorityDescription(selected), Modifier.padding(top = 8.dp, bottom = 15.dp),
                        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    if (!ReminderScheduler.isEnabled(context)) Text("Farkındalık alarmları şu an kapalı. Bu düzeni açtığında kullanırsın.",
                        Modifier.padding(bottom = 15.dp), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(colors.surfaceVariant.copy(alpha = .55f))
                        .clickable(enabled = !busy) { urgentEditor = true }.padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Dikkat kartı", style = MaterialTheme.typography.titleSmall)
                            Text(beforeLabel(profile.urgentBeforeMinutes), Modifier.padding(top = 4.dp),
                                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                        Icon(Icons.Outlined.Edit, "Dikkat kartının zamanını değiştir", Modifier.size(19.dp), tint = colors.onSurfaceVariant)
                    }
                    Text("Bildirimler ve alarmlar", Modifier.padding(top = 22.dp, bottom = 8.dp),
                        style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                }
                if (profile.rules.isEmpty()) item {
                    Text("Henüz hatırlatma yok. İstediğin zaman yeni bir tane ekleyebilirsin.",
                        Modifier.padding(vertical = 25.dp), color = colors.onSurfaceVariant)
                }
                items(profile.rules, key = { it.id }) { rule ->
                    ReminderRuleRow(rule, enabled = !busy,
                        onEdit = { editingRule = rule; ruleEditor = true },
                        onDelete = { save(profile.copy(rules = profile.rules.filterNot { it.id == rule.id })) })
                }
                item {
                    TextButton(onClick = { resetConfirmation = true }, enabled = !busy,
                        modifier = Modifier.padding(top = 15.dp)) { Text("Bu düzeni varsayılana döndür") }
                }
            }
            Button(onClick = { editingRule = null; ruleEditor = true },
                enabled = !busy && profile.rules.size < ReminderProfiles.MAX_RULES,
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 18.dp).heightIn(min = 53.dp), shape = CircleShape) {
                Icon(Icons.Outlined.Add, null, Modifier.size(19.dp)); Spacer(Modifier.width(8.dp)); Text("Hatırlatma ekle")
            }
        } else Spacer(Modifier.weight(1f))
    }

    if (ruleEditor && profile != null) RuleEditorDialog(editingRule, onDismiss = { ruleEditor = false }, onSave = { rule ->
        ruleEditor = false
        val existing = profile.rules.indexOfFirst { it.id == rule.id }
        val changed = if (existing < 0) profile.rules + rule else profile.rules.map { if (it.id == rule.id) rule else it }
        save(profile.copy(rules = changed))
    })
    if (urgentEditor && profile != null) UrgentEditorDialog(profile.urgentBeforeMinutes,
        onDismiss = { urgentEditor = false }, onSave = { minutes ->
            urgentEditor = false; save(profile.copy(urgentBeforeMinutes = minutes))
        })
    if (resetConfirmation && profile != null) AlertDialog(onDismissRequest = { resetConfirmation = false },
        title = { Text("Varsayılana dönülsün mü?") },
        text = { Text("${priorityLabel(selected)} düzenindeki özel hatırlatmalar kaldırılır. Diğer renkler değişmez.") },
        confirmButton = { TextButton(onClick = { resetConfirmation = false; save(profile, reset = true) }) { Text("Varsayılana dön") } },
        dismissButton = { TextButton(onClick = { resetConfirmation = false }) { Text("Vazgeç") } })
}

@Composable
private fun ReminderRuleRow(rule: ReminderRule, enabled: Boolean, onEdit: () -> Unit, onDelete: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val label = "${beforeLabel(rule.minutesBefore)} · ${kindLabel(rule.kind)}"
    val explanation = when {
        rule.repeatMinutes > 0 && rule.kind == ReminderKind.ALARM ->
            "${durationLabel(rule.repeatMinutes)} arayla, her seferinde 30 saniye"
        rule.repeatMinutes > 0 -> "${durationLabel(rule.repeatMinutes)} arayla yinelenir"
        rule.kind == ReminderKind.ALARM -> "Farkındayım denene kadar çalar"
        else -> "Bir kez bildirim gönderir"
    }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(enabled = enabled, onClick = onEdit)
        .padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (rule.kind == ReminderKind.ALARM) Icons.Outlined.Alarm else Icons.Outlined.NotificationsNone,
            null, Modifier.size(22.dp), tint = colors.primary)
        Column(Modifier.weight(1f).padding(start = 13.dp, end = 5.dp)) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            Text(explanation, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant)
        }
        IconButton(onClick = onDelete, enabled = enabled, modifier = Modifier.size(44.dp)) {
            Icon(Icons.Outlined.DeleteOutline, "$label hatırlatmasını sil", Modifier.size(21.dp), tint = colors.onSurfaceVariant)
        }
    }
    HorizontalDivider(color = colors.outlineVariant.copy(alpha = .65f), modifier = Modifier.padding(start = 35.dp))
}

@Composable
private fun RuleEditorDialog(existing: ReminderRule?, onDismiss: () -> Unit, onSave: (ReminderRule) -> Unit) {
    var kind by remember { mutableStateOf(existing?.kind ?: ReminderKind.NOTIFICATION) }
    var hours by remember { mutableStateOf(((existing?.minutesBefore ?: 60) / 60).toString()) }
    var minutes by remember { mutableStateOf(((existing?.minutesBefore ?: 60) % 60).toString()) }
    var repeating by remember { mutableStateOf((existing?.repeatMinutes ?: 0) > 0) }
    var repeat by remember { mutableStateOf((existing?.repeatMinutes?.takeIf { it > 0 } ?: 10).toString()) }
    var error by remember { mutableStateOf<String?>(null) }
    val hoursValue = hours.toIntOrNull() ?: 0
    val minutesValue = minutes.toIntOrNull() ?: 0
    val lead = hoursValue.toLong() * 60 + minutesValue
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (existing == null) "Hatırlatma ekle" else "Hatırlatmayı düzenle") },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReminderKind.entries.forEach { item ->
                        FilterChip(selected = item == kind, onClick = { kind = item; error = null }, label = { Text(kindLabel(item)) })
                    }
                }
                Text("Etkinlikten ne kadar önce?", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(hours, { hours = it.filter(Char::isDigit).take(5); error = null },
                        label = { Text("Saat") }, singleLine = true, modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    OutlinedTextField(minutes, { minutes = it.filter(Char::isDigit).take(2); error = null },
                        label = { Text("Dakika") }, singleLine = true, modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }
                if (minutesValue in 0..59 && lead in 0..ReminderProfiles.MAX_MINUTES.toLong())
                    Text(beforeLabel(lead.toInt()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.fillMaxWidth().clickable { repeating = !repeating; error = null }, verticalAlignment = Alignment.CenterVertically) {
                    Text("Düzenli aralıklarla yinele", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Switch(checked = repeating, onCheckedChange = { repeating = it; error = null })
                }
                if (repeating) {
                    OutlinedTextField(repeat, { repeat = it.filter(Char::isDigit).take(6); error = null },
                        label = { Text("Yineleme aralığı · dakika") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    Text(if (kind == ReminderKind.ALARM)
                        "Tekrarlı alarm 30 saniye çalar; etkinlik başlayana veya Farkındayım denene kadar yinelenir."
                        else "Etkinlik başlayana veya Farkındayım denene kadar yeniden bildirir.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else Text(if (kind == ReminderKind.ALARM) "Onay verene kadar kesintisiz çalar." else "Bir kez bildirim gönderir.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(onClick = {
            val interval = if (repeating) repeat.toIntOrNull() else 0
            when {
                minutesValue !in 0..59 -> error = "Dakika alanına 0–59 arasında bir sayı yaz."
                lead !in 0..ReminderProfiles.MAX_MINUTES.toLong() -> error = "Hatırlatma zamanı en fazla 365 gün önce olabilir."
                interval == null || (repeating && interval !in 1..ReminderProfiles.MAX_MINUTES) ->
                    error = "Yineleme aralığı 1 dakika ile 365 gün arasında olmalı."
                else -> onSave(ReminderRule(existing?.id ?: UUID.randomUUID().toString(), kind, lead.toInt(), interval))
            }
        }) { Text("Kaydet") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } })
}

@Composable
private fun UrgentEditorDialog(initial: Int, onDismiss: () -> Unit, onSave: (Int) -> Unit) {
    var value by remember { mutableStateOf(initial.toString()) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Dikkat kartı") },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Onaylanmamış en yakın plan, bu süreye girince dikkat kartında öne çıkar.",
                    style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(value, { value = it.filter(Char::isDigit).take(6); error = null }, label = { Text("Kaç dakika önce?") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                Text("0 yazarsan etkinlik başladığında görünür.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = { TextButton(onClick = {
            val minutes = value.toIntOrNull()
            if (minutes == null || minutes !in 0..ReminderProfiles.MAX_MINUTES) error = "0 dakika ile 365 gün arasında bir süre yaz."
            else onSave(minutes)
        }) { Text("Kaydet") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } })
}
