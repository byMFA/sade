package dev.sade.wear

import android.content.Context
import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.DimensionBuilders.sp
import androidx.wear.protolayout.DimensionBuilders.wrap
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.StateBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.protolayout.expression.AppDataKey
import androidx.wear.protolayout.expression.DynamicBuilders
import androidx.wear.protolayout.expression.DynamicDataBuilders.DynamicDataValue
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture
import dev.sade.core.CalendarEvent
import dev.sade.wear.reminders.WatchReminders
import java.util.UUID
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max

/** A real Wear OS tile. Platform tiles do not scroll; LoadAction pages stay inside this card. */
class SadeTileService : TileService() {
    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> =
        CallbackToFutureAdapter.getFuture { completer ->
            val device = requestParams.deviceConfiguration
            val width = device.screenWidthDp.takeIf { it > 0 } ?: 192
            val height = device.screenHeightDp.takeIf { it > 0 } ?: 192
            val fontScale = device.fontScale.takeIf { it > 0 } ?: 1f
            val zone = ZoneId.systemDefault()
            val today = LocalDate.now(zone)
            val repository = WatchRepository(this)
            val plans = repository.todayEvents(today, zone)
            val complete = repository.todayComplete(today, zone)
            val rowHeight = max(15f, 13.5f * fontScale)
            val count = if (fontScale <= 1.1f && height >= 190 && complete) 6 else
                ((height * .76f - 51f - if (complete) 0f else 12f) / rowHeight).toInt().coerceIn(1, 6)
            val pages = ((plans.size + count - 1) / count).coerceAtLeast(1)
            val state = requestParams.currentState.stateMap
            val ackKey = state[ACK_KEY]
            val ackToken = state[ACK_TOKEN]
            if (!ackKey.isNullOrBlank() && ackToken != null &&
                requestParams.currentState.lastClickableId == "ack-$ackToken" && consumeAckAction(ackToken)) {
                WatchReminders.acknowledge(this, ackKey)
            }
            val reminder = WatchReminders.status(this)
            val awarenessKey = reminder.occurrenceKey?.takeIf {
                WatchReminders.canAcknowledge(this)
            }
            val requestedPage = if (state[DAY_KEY] == today.toString()) state[PAGE_KEY] ?: 0 else 0
            val page = requestedPage.coerceIn(0, pages - 1)
            val contentWidth = (width * .68f).coerceIn(120f, 184f)
            val body = LayoutElementBuilders.Column.Builder()
                .setWidth(dp(contentWidth)).setHeight(wrap())
                .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            val visible = plans.drop(page * count).take(count)
            if (visible.isEmpty()) {
                body.addContent(label(if (repository.updatedAt() == 0L) "Telefonda sade’yi aç" else "Bugün için plan yok", 13f, CREAM, 2))
                body.addContent(spacer(6f))
            } else {
                visible.forEach { event ->
                    body.addContent(planRow(event, rowHeight, fontScale))
                }
                // Keep the pager and actions under the same fingers on a shorter final page.
                if (pages > 1 && visible.size < count) body.addContent(spacer((count - visible.size) * rowHeight))
            }
            if (pages > 1 || awarenessKey != null) {
                body.addContent(spacer(2f))
                val footer = LayoutElementBuilders.Row.Builder().setWidth(expand()).setHeight(dp(22f))
                    .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
                if (pages > 1) footer.addContent(pageButton("‹", page - 1, today, page > 0))
                val middle = LayoutElementBuilders.Box.Builder().setWidth(expand()).setHeight(expand())
                    .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
                    .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
                if (awarenessKey != null) {
                    middle.setModifiers(ModifiersBuilders.Modifiers.Builder()
                        .setClickable(ackAction(awarenessKey))
                        .setSemantics(ModifiersBuilders.Semantics.Builder().setContentDescription("Farkındayım").build()).build())
                    val caption = LayoutElementBuilders.Column.Builder()
                        .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
                        .addContent(label("Farkındayım", if (pages > 1) 9f else 10f, OLIVE, 1))
                    if (pages > 1) caption.addContent(label("${page + 1}/$pages", 7f, MUTED, 1))
                    middle.addContent(caption.build())
                } else middle.addContent(label("${page + 1}/$pages", 10f, MUTED, 1))
                footer.addContent(middle.build())
                if (pages > 1) footer.addContent(pageButton("›", page + 1, today, page < pages - 1))
                body.addContent(footer.build())
            }
            if (!complete && repository.updatedAt() > 0) {
                body.addContent(label("Diğer planlar telefonda", 9f, MUTED, 1))
            }
            body.addContent(spacer(3f))
            body.addContent(LayoutElementBuilders.Row.Builder().setWidth(expand()).setHeight(dp(30f))
                .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
                .addContent(control(contentWidth - 44f, filled = true, "Sesle ekle", voice = true))
                .addContent(LayoutElementBuilders.Spacer.Builder().setWidth(dp(8f)).build())
                .addContent(control(36f, filled = false, "Bugünün planlarını sesli oku", speaker = true)).build())
            val urgent = reminder.urgent
            val root = LayoutElementBuilders.Box.Builder().setWidth(expand()).setHeight(expand())
                .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
                .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
                .setModifiers(ModifiersBuilders.Modifiers.Builder()
                    .setBackground(ModifiersBuilders.Background.Builder().setColor(argb(if (urgent != null) WatchPriorityColors.alarmBackground(urgent.priority) else INK)).build()).build())
                .addContent(if (urgent != null && awarenessKey != null) urgentCard(urgent.title, awarenessKey, contentWidth, WatchPriorityColors.alarmForeground(urgent.priority)) else body.build()).build()
            val untilMidnight = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - System.currentTimeMillis()
            completer.set(TileBuilders.Tile.Builder().setResourcesVersion(RESOURCES)
                .setFreshnessIntervalMillis(minOf(15 * 60_000L, untilMidnight + 1_000L,
                    (reminder.nextBoundaryEpochMillis?.minus(System.currentTimeMillis()) ?: Long.MAX_VALUE) +
                        if (reminder.nextBoundaryEpochMillis == null) 0L else 1_000L).coerceAtLeast(1_000L))
                .setTileTimeline(TimelineBuilders.Timeline.Builder().addTimelineEntry(
                    TimelineBuilders.TimelineEntry.Builder().setLayout(LayoutElementBuilders.Layout.Builder().setRoot(root).build()).build()
                ).build()).build())
            "sade-today-tile"
        }

    override fun onTileResourcesRequest(requestParams: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> =
        CallbackToFutureAdapter.getFuture { completer ->
            completer.set(ResourceBuilders.Resources.Builder().setVersion(RESOURCES)
                .addIdToImageMapping(SPEAKER_ICON, ResourceBuilders.ImageResource.Builder()
                    .setAndroidResourceByResId(ResourceBuilders.AndroidImageResourceByResId.Builder()
                        .setResourceId(R.drawable.tile_speaker).build()).build()).build())
            "sade-tile-resources"
        }

    private fun consumeAckAction(token: String): Boolean = synchronized(ACK_ACTION_LOCK) {
        if (runCatching { UUID.fromString(token) }.isFailure) return@synchronized false
        val prefs = getSharedPreferences("sade_tile_actions", Context.MODE_PRIVATE)
        val consumed = prefs.getStringSet("ack_tokens", emptySet()).orEmpty()
        if (token in consumed) return@synchronized false
        val next = consumed.toList().takeLast(31).toMutableSet().apply { add(token) }
        prefs.edit().putStringSet("ack_tokens", next).commit()
    }

    private fun ackAction(key: String): ModifiersBuilders.Clickable {
        val token = UUID.randomUUID().toString()
        return ModifiersBuilders.Clickable.Builder().setId("ack-$token")
            .setMinimumClickableHeight(dp(20f)).setMinimumClickableWidth(dp(48f))
            .setOnClick(ActionBuilders.LoadAction.Builder().setRequestState(StateBuilders.State.Builder()
                .addKeyToValueMapping(ACK_KEY, DynamicDataValue.fromString(key))
                .addKeyToValueMapping(ACK_TOKEN, DynamicDataValue.fromString(token)).build()).build()).build()
    }

    private fun urgentCard(title: String, key: String, width: Float, foreground: Int): LayoutElementBuilders.Column =
        LayoutElementBuilders.Column.Builder().setWidth(dp(width)).setHeight(wrap())
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .addContent(label(title, 17f, foreground, 4))
            .addContent(spacer(12f))
            .addContent(LayoutElementBuilders.Box.Builder().setWidth(dp(118f)).setHeight(dp(32f))
                .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
                .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
                .setModifiers(ModifiersBuilders.Modifiers.Builder()
                    .setBackground(ModifiersBuilders.Background.Builder().setColor(argb(CREAM))
                        .setCorner(ModifiersBuilders.Corner.Builder().setRadius(dp(16f)).build()).build())
                    .setClickable(ackAction(key))
                    .setSemantics(ModifiersBuilders.Semantics.Builder().setContentDescription("Farkındayım").build()).build())
                .addContent(label("Farkındayım", 13f, INK, 1)).build()).build()

    private fun planRow(event: CalendarEvent, rowHeight: Float, fontScale: Float): LayoutElementBuilders.Row {
        val time = if (event.allDay) "Tüm gün" else Instant.ofEpochMilli(event.startEpochMillis)
            .atZone(ZoneId.systemDefault()).format(TIME)
        return LayoutElementBuilders.Row.Builder().setWidth(expand()).setHeight(dp(rowHeight))
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            .setModifiers(ModifiersBuilders.Modifiers.Builder()
                .setClickable(openApp("today-${event.id}", today = true))
                .setSemantics(ModifiersBuilders.Semantics.Builder().setContentDescription("$time, ${event.title}").build()).build())
            .addContent(LayoutElementBuilders.Box.Builder().setWidth(dp(if (fontScale > 1.2f) 43f else 36f)).setHeight(expand())
                .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
                .addContent(label(time, if (event.allDay) 8f else 9.5f, MUTED, 1, start = true)).build())
            .addContent(LayoutElementBuilders.Spacer.Builder().setWidth(dp(4f)).build())
            .addContent(LayoutElementBuilders.Box.Builder().setWidth(expand()).setHeight(expand())
                .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
                .addContent(label(event.title, 10.5f, WatchPriorityColors.eventAccent(event, INK), 1, start = true)).build()).build()
    }

    private fun pageButton(symbol: String, target: Int, day: LocalDate, enabled: Boolean): LayoutElementBuilders.Box {
        val modifiers = ModifiersBuilders.Modifiers.Builder()
            .setSemantics(ModifiersBuilders.Semantics.Builder().setContentDescription(if (symbol == "‹") "Önceki planlar" else "Sonraki planlar").build())
        if (enabled) {
            modifiers.setClickable(ModifiersBuilders.Clickable.Builder().setId("page-$target")
                .setMinimumClickableWidth(dp(28f)).setMinimumClickableHeight(dp(22f))
                .setOnClick(ActionBuilders.LoadAction.Builder().setRequestState(StateBuilders.State.Builder()
                    .addKeyToValueMapping(PAGE_KEY, DynamicDataValue.fromInt(target))
                    .addKeyToValueMapping(DAY_KEY, DynamicDataValue.fromString(day.toString())).build()).build()).build())
        }
        return LayoutElementBuilders.Box.Builder().setWidth(dp(28f)).setHeight(expand())
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            .setModifiers(modifiers.build()).addContent(label(symbol, 20f, if (enabled) CREAM else DISABLED, 1)).build()
    }

    private fun control(width: Float, filled: Boolean, description: String, voice: Boolean = false, speaker: Boolean = false): LayoutElementBuilders.Box {
        val background = ModifiersBuilders.Background.Builder().setColor(argb(if (filled) OLIVE else BUTTON))
            .setCorner(ModifiersBuilders.Corner.Builder().setRadius(dp(18f)).build()).build()
        val box = LayoutElementBuilders.Box.Builder().setWidth(dp(width)).setHeight(expand())
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            .setModifiers(ModifiersBuilders.Modifiers.Builder().setBackground(background)
                .setClickable(openApp(if (speaker) "speaker" else "voice", voice = voice, speaker = speaker))
                .setSemantics(ModifiersBuilders.Semantics.Builder().setContentDescription(description).build()).build())
        if (speaker) box.addContent(LayoutElementBuilders.Image.Builder().setResourceId(SPEAKER_ICON)
            .setWidth(dp(20f)).setHeight(dp(20f)).build())
        else box.addContent(label("Sesle ekle", 12f, INK, 1))
        return box.build()
    }

    private fun openApp(id: String, voice: Boolean = false, speaker: Boolean = false, today: Boolean = false): ModifiersBuilders.Clickable =
        ModifiersBuilders.Clickable.Builder().setId(id).setMinimumClickableHeight(dp(32f))
            .setOnClick(ActionBuilders.LaunchAction.Builder().setAndroidActivity(
                ActionBuilders.AndroidActivity.Builder().setPackageName(packageName)
                    .setClassName(if (speaker) WatchReadoutActivity::class.java.name else WatchActivity::class.java.name)
                    .addKeyToExtraMapping(WatchActivity.EXTRA_START_VOICE, ActionBuilders.booleanExtra(voice))
                    .addKeyToExtraMapping(WatchActivity.EXTRA_SHOW_TODAY, ActionBuilders.booleanExtra(today)).build()
            ).build()).build()

    private fun label(value: String, size: Float, color: Int, lines: Int, start: Boolean = false) =
        LayoutElementBuilders.Text.Builder().setText(value).setMaxLines(lines)
            .setMultilineAlignment(if (start) LayoutElementBuilders.TEXT_ALIGN_START else LayoutElementBuilders.TEXT_ALIGN_CENTER)
            .setOverflow(LayoutElementBuilders.TEXT_OVERFLOW_ELLIPSIZE_END)
            .setFontStyle(LayoutElementBuilders.FontStyle.Builder().setSize(sp(size)).setColor(argb(color)).build()).build()

    private fun spacer(height: Float) = LayoutElementBuilders.Spacer.Builder().setHeight(dp(height)).build()

    companion object {
        private const val RESOURCES = "sade-tile-3"
        private const val ALERT = 0xFFB3261E.toInt()
        private const val SPEAKER_ICON = "today-speaker"
        private const val INK = 0xFF191D18.toInt()
        private const val CREAM = 0xFFF5F2EA.toInt()
        private const val MUTED = 0xFFA4AD99.toInt()
        private const val DISABLED = 0xFF4B5544.toInt()
        private const val OLIVE = 0xFFC7D2A8.toInt()
        private const val BUTTON = 0xFF30382B.toInt()
        private val TIME = DateTimeFormatter.ofPattern("HH.mm", Locale.forLanguageTag("tr-TR"))
        private val ACK_ACTION_LOCK = Any()
        private val ACK_KEY = AppDataKey<DynamicBuilders.DynamicString>("reminder_ack_key")
        private val ACK_TOKEN = AppDataKey<DynamicBuilders.DynamicString>("reminder_ack_token")
        private val PAGE_KEY = AppDataKey<DynamicBuilders.DynamicInt32>("today_page")
        private val DAY_KEY = AppDataKey<DynamicBuilders.DynamicString>("today_day")

        fun requestUpdate(context: Context) {
            runCatching { getUpdater(context).requestUpdate(SadeTileService::class.java) }
        }
    }
}
