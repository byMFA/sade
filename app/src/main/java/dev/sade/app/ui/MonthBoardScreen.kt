@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
package dev.sade.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Constraints
import dev.sade.core.CalendarEvent
import dev.sade.core.EventOccurrence
import dev.sade.core.EventColors
import dev.sade.core.EventPriority
import dev.sade.core.MonthBoard
import dev.sade.core.MonthBoardDay
import dev.sade.core.MonthBoardFocus
import dev.sade.core.MonthBoardRect
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val boardLocale = Locale.forLanguageTag("tr-TR")
private val oneTimeColor = Color(0xFF4F7965)
private val weeklyColor = Color(0xFF795B96)
private val boardDayFormatter = DateTimeFormatter.ofPattern("d MMMM yyyy EEEE", boardLocale)
private val boardMonthFormatter = DateTimeFormatter.ofPattern("MMMM yyyy", boardLocale)
private val boardTimeFormatter = DateTimeFormatter.ofPattern("HH.mm", boardLocale)
private val highPriorityColor = Color(0xFFBD433D)
private val middlePriorityColor = Color(0xFFB65E1B)
private val lowPriorityColor = Color(0xFFF0CF62)
private fun eventColor(event: CalendarEvent) = event.colorArgb?.let { Color(it) } ?: when (event.priority) {
    EventPriority.RED -> highPriorityColor
    EventPriority.ORANGE -> middlePriorityColor
    EventPriority.YELLOW -> lowPriorityColor
    EventPriority.DEFAULT -> if (event.showsWeeklyRepeat) weeklyColor else oneTimeColor
}
private fun LocalDate.boardLabel() = format(boardDayFormatter)

/** One clock for the whole board. Its changing values are read only during layout. */
private class BoardMotion(initial: List<MonthBoardRect>) {
    val fraction = Animatable(1f)
    var from by mutableStateOf(initial)
        private set
    var to by mutableStateOf(initial)
        private set

    suspend fun animateTo(target: List<MonthBoardRect>) {
        if (target == to && fraction.value == 1f) return
        // Retarget from the visible intermediate rectangles, including rapid tap reversals.
        val progress = fraction.value
        val visible = from.mapIndexed { index, start ->
            val end = to[index]
            MonthBoardRect(
                mix(start.left, end.left, progress), mix(start.top, end.top, progress),
                mix(start.width, end.width, progress), mix(start.height, end.height, progress)
            )
        }
        fraction.snapTo(0f)
        from = visible
        to = target
        fraction.animateTo(1f, tween(260))
    }
}

private fun mix(from: Float, to: Float, fraction: Float) = from + (to - from) * fraction

/** A second, title-filled view of existing calendar events. It does not read or change routines. */
@Composable
fun MonthBoardScreen(
    events: List<CalendarEvent>,
    modifier: Modifier = Modifier,
    onAdd: (LocalDate) -> Unit,
    onEdit: (CalendarEvent, LocalDate) -> Unit,
    requestedDay: LocalDate? = null,
    requestSequence: Int = 0
) {
    val colors = MaterialTheme.colorScheme
    val today = LocalDate.now()
    val zone = ZoneId.systemDefault()
    var monthValue by rememberSaveable { mutableStateOf(YearMonth.from(today).toString()) }
    var selectedValue by rememberSaveable { mutableStateOf(today.toString()) }
    var sheetValue by rememberSaveable { mutableStateOf<String?>(null) }
    var focusedValue by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(requestedDay, requestSequence) {
        if (requestedDay != null && requestSequence > 0) {
            monthValue = YearMonth.from(requestedDay).toString()
            selectedValue = requestedDay.toString()
            focusedValue = requestedDay.toString()
        }
    }
    val month = YearMonth.parse(monthValue)
    val selected = LocalDate.parse(selectedValue)
    val days = remember(month, events, zone) { MonthBoard.days(month, events, zone) }
    val rowCount = days.size / 7
    val focusedIndex = focusedValue?.let { value -> days.indexOfFirst { it.date.toString() == value }.takeIf { it >= 0 } }
    val rectangles = remember(rowCount, focusedIndex) { MonthBoardFocus.rectangles(rowCount, focusedIndex) }
    val motion = remember(rowCount) { BoardMotion(rectangles) }
    LaunchedEffect(motion, rectangles) { motion.animateTo(rectangles) }
    val sheetDay = sheetValue?.let(LocalDate::parse)
    fun moveMonth(amount: Long) {
        val target = month.plusMonths(amount)
        monthValue = target.toString()
        selectedValue = target.atDay(selected.dayOfMonth.coerceAtMost(target.lengthOfMonth())).toString()
        focusedValue = null
    }

    Column(modifier.fillMaxWidth().pointerInput(focusedIndex) {
        if (focusedIndex != null) awaitEachGesture {
            // Consume only a completed tap, so a long day's list can still scroll.
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val up = waitForUpOrCancellation(pass = PointerEventPass.Initial)
            if (up != null) { up.consume(); focusedValue = null }
        }
    }) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(month.atDay(1).format(boardMonthFormatter)
                .replaceFirstChar { it.titlecase(boardLocale) },
                modifier = Modifier.weight(1f).padding(start = 4.dp), fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            IconButton(onClick = { moveMonth(-1) }, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Outlined.ChevronLeft, "Aylık planda önceki ay", Modifier.size(22.dp))
            }
            IconButton(onClick = { moveMonth(1) }, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Outlined.ChevronRight, "Aylık planda sonraki ay", Modifier.size(22.dp))
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(15.dp)) {
            BoardLegend("Tek seferlik", oneTimeColor)
            BoardLegend("Her hafta", weeklyColor)
            Spacer(Modifier.weight(1f))
            Row(Modifier.padding(end = 4.dp).semantics { contentDescription = "Öncelik renkleri: kırmızı yüksek, turuncu orta, sarı düşük" },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                listOf(highPriorityColor, middlePriorityColor, lowPriorityColor).forEach { color ->
                    Box(Modifier.size(6.dp).background(color, CircleShape))
                }
                Text("Öncelik", Modifier.padding(start = 2.dp), fontSize = 10.sp, color = colors.onSurfaceVariant)
            }
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 7.dp)) {
            listOf("Paz", "Pzt", "Sal", "Çar", "Per", "Cum", "Cmt").forEachIndexed { index, label ->
                Text(label, Modifier.weight(1f), textAlign = TextAlign.Center, fontSize = 11.sp,
                    color = if (index == 0) colors.error else colors.onSurfaceVariant)
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).clipToBounds()) {
            val boardHeight = maxHeight
            Layout(modifier = Modifier.fillMaxSize(), content = {
                days.forEachIndexed { index, day -> key(day.date) {
                    // Content changes once per target. Extra lines reveal naturally through
                    // clipping as the cell grows, without rebuilding the tree on every frame.
                    val slots = ((boardHeight.value * rectangles[index].height - 33f) / 34f).toInt().coerceAtLeast(1)
                    BoardCell(day, month, today, selected, slots,
                        expanded = index == focusedIndex, focusActive = focusedIndex != null,
                        modifier = Modifier,
                        onDayClick = {
                            selectedValue = day.date.toString()
                            focusedValue = if (focusedValue == day.date.toString()) null else day.date.toString()
                        },
                        onLongClick = { selectedValue = day.date.toString(); sheetValue = day.date.toString() },
                        onEdit = { onEdit(it.event, day.date) })
                } }
            }) { measurables, constraints ->
                val width = constraints.maxWidth
                val height = constraints.maxHeight
                // Snapshot reads here invalidate measurement/placement, not composition.
                val progress = motion.fraction.value
                val from = motion.from
                val to = motion.to
                val positions = IntArray(measurables.size * 2)
                val placeables = Array(measurables.size) { index ->
                    val start = from[index]
                    val end = to[index]
                    positions[index * 2] = (width * mix(start.left, end.left, progress)).roundToInt()
                    positions[index * 2 + 1] = (height * mix(start.top, end.top, progress)).roundToInt()
                    measurables[index].measure(Constraints.fixed(
                        (width * mix(start.width, end.width, progress)).roundToInt().coerceAtLeast(1),
                        (height * mix(start.height, end.height, progress)).roundToInt().coerceAtLeast(1)
                    ))
                }
                layout(width, height) {
                    placeables.forEachIndexed { index, placeable ->
                        placeable.place(positions[index * 2], positions[index * 2 + 1])
                    }
                }
            }
            if (focusedIndex == null) FloatingActionButton(onClick = { onAdd(selected) },
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 9.dp, bottom = 14.dp).size(56.dp),
                shape = CircleShape, containerColor = colors.primary, contentColor = colors.onPrimary) {
                Icon(Icons.Outlined.Add, "Madde ekle: ${selected.boardLabel()}", Modifier.size(29.dp))
            }
        }
    }

    if (sheetDay != null) {
        val from = sheetDay.atStartOfDay(zone).toInstant().toEpochMilli()
        val until = sheetDay.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val occurrences = remember(events, sheetDay, zone) {
            events.flatMap { dev.sade.core.WeeklyRecurrence.occurrencesBetween(it, from, until) }.sortedBy { it.startEpochMillis }
        }
        ModalBottomSheet(onDismissRequest = { sheetValue = null }, containerColor = colors.surface) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 22.dp)) {
                Text(sheetDay.format(DateTimeFormatter.ofPattern("d MMMM · EEEE", boardLocale))
                    .replaceFirstChar { it.titlecase(boardLocale) }, style = MaterialTheme.typography.headlineMedium)
                if (occurrences.isEmpty()) {
                    Text("Bu gün için henüz madde yok.", Modifier.padding(vertical = 26.dp), color = colors.onSurfaceVariant)
                } else {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 330.dp).padding(top = 14.dp)) {
                        items(occurrences, key = { "${it.event.id}:${it.startEpochMillis}" }) { occurrence ->
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                .clickable { sheetValue = null; onEdit(occurrence.event, sheetDay) }
                                .padding(vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.width(4.dp).height(36.dp).background(eventColor(occurrence.event), RoundedCornerShape(2.dp)))
                                Column(Modifier.weight(1f).padding(horizontal = 13.dp)) {
                                    Text(occurrence.event.title, style = MaterialTheme.typography.titleMedium)
                                    Text(if (occurrence.event.showsWeeklyRepeat) "Her hafta" else "Tek seferlik",
                                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                }
                                Text(if (occurrence.event.allDay) "Tüm gün" else Instant.ofEpochMilli(occurrence.startEpochMillis).atZone(zone).format(DateTimeFormatter.ofPattern("HH.mm")), fontSize = 16.sp)
                            }
                            HorizontalDivider(color = colors.outlineVariant)
                        }
                    }
                }
                Button(onClick = { sheetValue = null; onAdd(sheetDay) },
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp).height(49.dp), shape = CircleShape) {
                    Icon(Icons.Outlined.Add, null, Modifier.size(20.dp)); Spacer(Modifier.width(7.dp)); Text("Seçili güne madde ekle")
                }
            }
        }
    }
}

@Composable
private fun BoardLegend(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.size(8.dp).background(color, RoundedCornerShape(2.dp)))
        Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun BoardCell(
    day: MonthBoardDay,
    month: YearMonth,
    today: LocalDate,
    selected: LocalDate,
    slots: Int,
    expanded: Boolean,
    focusActive: Boolean,
    modifier: Modifier,
    onDayClick: () -> Unit,
    onLongClick: () -> Unit,
    onEdit: (EventOccurrence) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val dayLabel = remember(day.date) { day.date.boardLabel() }
    val insideMonth = YearMonth.from(day.date) == month
    val isToday = day.date == today
    val overflow = !expanded && day.occurrences.size > slots
    val shown = day.occurrences.take(slots)
    val shape = RoundedCornerShape(if (focusActive) 6.dp else 0.dp)
    val frame = if (focusActive) Modifier.border(.5.dp, colors.outlineVariant, shape) else Modifier
    Column(modifier.clip(shape).clipToBounds().background(if (day.date == selected) colors.surfaceVariant.copy(alpha = .7f) else Color.Transparent)
        .then(frame).combinedClickable(onClick = onDayClick, onLongClick = onLongClick,
            onClickLabel = if (expanded) "Ay görünümüne dön" else "Günü büyüt", onLongClickLabel = "Günün maddelerini aç")
        .semantics { contentDescription = "$dayLabel, ${day.occurrences.size} etkinlik${if (expanded) ", büyütüldü" else ""}" }) {
        HorizontalDivider(color = colors.outlineVariant.copy(alpha = .6f), thickness = .5.dp)
        if (expanded) {
            Text(day.date.format(DateTimeFormatter.ofPattern("d MMMM · EEEE", boardLocale)),
                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 14.dp),
                fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        } else Box(Modifier.fillMaxWidth().height(29.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(23.dp).background(if (isToday) colors.onBackground else Color.Transparent, CircleShape), contentAlignment = Alignment.Center) {
                Text(day.date.dayOfMonth.toString(), fontSize = 12.sp, fontWeight = if (isToday) FontWeight.SemiBold else FontWeight.Normal,
                    color = when {
                        isToday -> colors.background
                        !insideMonth -> colors.onSurfaceVariant.copy(alpha = .45f)
                        day.date.dayOfWeek.value == 7 -> colors.error
                        else -> colors.onBackground
                    })
            }
            if (overflow) Text("+${day.occurrences.size - shown.size}",
                Modifier.align(Alignment.CenterEnd).padding(end = 2.dp),
                fontSize = 8.sp, color = colors.onSurfaceVariant, maxLines = 1)
        }
        if (expanded) LazyColumn(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 7.dp)) {
            if (day.occurrences.isEmpty()) item {
                Text("Bu gün için henüz madde yok.", Modifier.padding(horizontal = 10.dp, vertical = 18.dp),
                    fontSize = 14.sp, color = colors.onSurfaceVariant)
            }
            items(day.occurrences, key = { "${it.event.id}:${it.startEpochMillis}" }) { occurrence ->
                BoardEventChip(occurrence, dayLabel, insideMonth, true, onDayClick) { onEdit(occurrence) }
            }
            item { Spacer(Modifier.height(7.dp)) }
        } else shown.forEach { occurrence ->
            BoardEventChip(occurrence, dayLabel, insideMonth, false, onDayClick) { onEdit(occurrence) }
        }
    }
}

@Composable
private fun BoardEventChip(
    occurrence: EventOccurrence,
    dayLabel: String,
    insideMonth: Boolean,
    expanded: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val fill = eventColor(occurrence.event).copy(alpha = if (insideMonth) 1f else .45f)
    val foreground = Color(EventColors.foreground(fill.compositeOver(MaterialTheme.colorScheme.background).toArgb()))
    val time = if (occurrence.event.allDay) "Tüm gün" else
        Instant.ofEpochMilli(occurrence.startEpochMillis).atZone(ZoneId.systemDefault()).format(boardTimeFormatter)
    val chip = Modifier.padding(horizontal = if (expanded) 0.dp else 1.dp, vertical = if (expanded) 4.dp else 1.dp)
        .fillMaxWidth().clip(RoundedCornerShape(if (expanded) 7.dp else 3.dp))
        .background(fill)
        .combinedClickable(onClick = onClick, onLongClick = onLongClick,
            onClickLabel = if (expanded) "Ay görünümüne dön" else "Günü büyüt", onLongClickLabel = "Maddeyi düzenle")
        .semantics { contentDescription = "$time, ${occurrence.event.title}, $dayLabel, ${if (occurrence.event.showsWeeklyRepeat) "Her hafta" else "Tek seferlik"}" }
    if (expanded) Row(chip.heightIn(min = 52.dp).padding(horizontal = 10.dp, vertical = 11.dp),
        verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(time, Modifier.width(48.dp), color = foreground.copy(alpha = .9f), fontSize = 13.sp,
            lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
        Text(occurrence.event.title, Modifier.weight(1f), color = foreground, fontSize = 16.sp,
            lineHeight = 21.sp, fontWeight = FontWeight.Medium)
    } else Column(chip.height(32.dp).padding(horizontal = 3.dp, vertical = 1.dp)) {
        Text(time, color = foreground.copy(alpha = .9f), fontSize = 9.sp, lineHeight = 11.sp,
            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(occurrence.event.title, color = foreground, fontSize = 10.sp, lineHeight = 15.sp,
            fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
