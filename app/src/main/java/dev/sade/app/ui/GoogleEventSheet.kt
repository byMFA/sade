@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package dev.sade.app.ui

import android.content.ContentUris
import android.content.Intent
import android.provider.CalendarContract
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.sade.app.google.GoogleCalendarRepository
import dev.sade.core.CalendarEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Google owns this occurrence; changes are made in the calendar app rather than locally. */
@Composable
fun GoogleEventSheet(event: CalendarEvent, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var opening by remember(event.id) { mutableStateOf(false) }
    val zone = ZoneId.systemDefault()
    val tr = remember { Locale.forLanguageTag("tr-TR") }
    val start = remember(event.startEpochMillis, zone) { Instant.ofEpochMilli(event.startEpochMillis).atZone(zone) }
    val date = remember(start) { start.format(DateTimeFormatter.ofPattern("d MMMM yyyy · EEEE", tr)) }
    val time = remember(start, event.allDay) {
        if (event.allDay) "Tüm gün" else start.format(DateTimeFormatter.ofPattern("HH.mm", tr))
    }
    var error by remember(event.id) { mutableStateOf<String?>(null) }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = colors.surface,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)
            .padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Google Takvim", style = MaterialTheme.typography.labelMedium, color = colors.primary)
                if (event.sourceWeekly) Text("Her hafta", style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant)
            }
            Text(event.title, style = MaterialTheme.typography.headlineMedium)
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(date, style = MaterialTheme.typography.titleSmall)
                Text(time, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            if (event.note.isNotBlank()) {
                HorizontalDivider(color = colors.outlineVariant)
                Text(event.note, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp).verticalScroll(rememberScrollState()))
            }
            error?.let { Text(it, color = colors.error, style = MaterialTheme.typography.bodySmall) }
            Button(enabled = !opening, modifier = Modifier.fillMaxWidth().height(52.dp), shape = CircleShape, onClick = {
                if (opening) return@Button
                error = null
                opening = true
                scope.launch {
                    try {
                        val source = withContext(Dispatchers.IO) {
                            GoogleCalendarRepository.sourceIntent(context, event.id)
                        }
                        val calendarTime = ContentUris.appendId(CalendarContract.CONTENT_URI.buildUpon().appendPath("time"),
                            event.startEpochMillis).build()
                        context.startActivity(source ?: Intent(Intent.ACTION_VIEW, calendarTime))
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        error = "Takvim uygulaması açılamadı. Google Takvim’den bu güne ulaşabilirsin."
                    } finally {
                        opening = false
                    }
                }
            }) { Text(if (opening) "Açılıyor…" else "Takvimde aç") }
        }
    }
}
