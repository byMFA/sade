package dev.sade.app.ui

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import dev.sade.core.ReminderProfiles
import java.util.Locale

private val eventColorPresets = listOf(
    0xFF317250.toInt(), 0xFF1F6C75.toInt(), 0xFF3165AD.toInt(), 0xFF6846A2.toInt(),
    0xFFAB3978.toInt(), 0xFFB6433D.toInt(), 0xFFC55D22.toInt(), 0xFFC08B24.toInt(),
    0xFF785C46.toInt(), 0xFF43474B.toInt(),
)
private val hexColor = Regex("[0-9A-F]{6}")
private fun Int.toHex() = (this and 0xFFFFFF).toString(16).uppercase(Locale.ROOT).padStart(6, '0')

@Composable
internal fun EventColorPicker(colorArgb: Int?, savedColors: List<Int>, initiallyOpen: Boolean = false, onColorChanged: (Int?) -> Unit) {
    var open by rememberSaveable { mutableStateOf(initiallyOpen) }
    val colors = MaterialTheme.colorScheme
    OutlinedButton(
        onClick = { open = true },
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        shape = RoundedCornerShape(16.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (colorArgb == null) {
                Icon(Icons.Outlined.Palette, contentDescription = null, modifier = Modifier.size(19.dp))
            } else {
                Box(Modifier.size(19.dp).background(Color(colorArgb), CircleShape)
                    .border(BorderStroke(1.dp, colors.outlineVariant), CircleShape))
            }
            Text("Etkinlik rengi", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text(colorArgb?.let { "#${it.toHex()}" } ?: "Varsayılan", style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant)
        }
    }
    if (open) EventColorDialog(colorArgb, savedColors, onDismiss = { open = false }, onApply = { chosen ->
        onColorChanged(chosen)
        open = false
    })
}

@Composable
private fun EventColorDialog(colorArgb: Int?, savedColors: List<Int>, onDismiss: () -> Unit, onApply: (Int?) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val canAdd = savedColors.size < ReminderProfiles.MAX_COLORS
    val initial = colorArgb ?: savedColors.firstOrNull() ?: eventColorPresets.first()
    val initialHsv = remember(initial) { FloatArray(3).also { AndroidColor.colorToHSV(initial, it) } }
    var hue by rememberSaveable(initial) { mutableFloatStateOf(initialHsv[0]) }
    var saturation by rememberSaveable(initial) { mutableFloatStateOf(initialHsv[1]) }
    var value by rememberSaveable(initial) { mutableFloatStateOf(initialHsv[2]) }
    var hex by rememberSaveable(initial) { mutableStateOf(initial.toHex()) }
    val parsed = hex.takeIf(hexColor::matches)?.toInt(16)?.or(0xFF000000.toInt())
    val swatches = remember(savedColors, colorArgb) {
        (savedColors + listOfNotNull(colorArgb) + if (canAdd) eventColorPresets else emptyList()).distinct()
    }

    fun changeHsv(newHue: Float, newSaturation: Float, newValue: Float) {
        hue = newHue
        saturation = newSaturation
        value = newValue
        hex = AndroidColor.HSVToColor(floatArrayOf(hue, saturation, value)).toHex()
    }

    fun updateFromColor(argb: Int) {
        val hsv = FloatArray(3)
        AndroidColor.colorToHSV(argb, hsv)
        hue = hsv[0]
        saturation = hsv[1]
        value = hsv[2]
        hex = argb.toHex()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Etkinlik rengi", style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Kayıtlı renkler ${savedColors.size}/${ReminderProfiles.MAX_COLORS}", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                    items(swatches, key = { it }) { argb ->
                        val swatch = Color(argb)
                        Box(
                            Modifier.size(46.dp).clip(CircleShape).selectable(
                                selected = parsed == argb, role = Role.RadioButton, onClick = { updateFromColor(argb) },
                            ).semantics { contentDescription = "#${argb.toHex()} rengi" },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.size(32.dp).background(swatch, CircleShape)
                                .border(1.dp, colors.outlineVariant, CircleShape), contentAlignment = Alignment.Center) {
                                if (parsed == argb) Icon(Icons.Outlined.Check, null, Modifier.size(18.dp),
                                    tint = if (swatch.luminance() > 0.179f) Color.Black else Color.White)
                            }
                        }
                    }
                }
                if (canAdd) {
                    SaturationValueField(hue, saturation, value) { x, y -> changeHsv(hue, x, 1f - y) }
                    HueField(hue) { changeHsv(it, saturation, value) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).background(Color(parsed ?: AndroidColor.HSVToColor(floatArrayOf(hue, saturation, value))),
                        RoundedCornerShape(10.dp)).border(1.dp, colors.outlineVariant, RoundedCornerShape(10.dp)))
                    OutlinedTextField(
                        value = hex,
                        onValueChange = { input ->
                            val cleaned = input.trim().removePrefix("#").uppercase(Locale.ROOT)
                            if (cleaned.length <= 6) {
                                hex = cleaned
                                if (hexColor.matches(cleaned)) updateFromColor(cleaned.toInt(16) or 0xFF000000.toInt())
                            }
                        },
                        modifier = Modifier.weight(1f),
                        label = { Text("Renk kodu") },
                        prefix = { Text("#") },
                        readOnly = !canAdd,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
                        isError = hex.any { it !in '0'..'9' && it !in 'A'..'F' },
                        singleLine = true,
                    )
                }
                TextButton(onClick = { onApply(null) }) { Text("Varsayılanı kullan") }
            }
        },
        confirmButton = {
            TextButton(onClick = { parsed?.let(onApply) }, enabled = parsed != null && (canAdd || parsed == colorArgb || parsed in savedColors)) {
                Text("Seç")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}

@Composable
private fun SaturationValueField(hue: Float, saturation: Float, value: Float, onPick: (Float, Float) -> Unit) {
    Canvas(Modifier.fillMaxWidth().height(116.dp).clip(RoundedCornerShape(12.dp))
        .trackColorPosition(onPick).semantics { contentDescription = "Renk doygunluğu ve parlaklığı" }) {
        drawRect(Brush.horizontalGradient(listOf(Color.White, Color.hsv(hue, 1f, 1f))))
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
        val marker = 8.dp.toPx().coerceAtMost(size.minDimension / 2f)
        val center = Offset((size.width * saturation).coerceIn(marker, size.width - marker),
            (size.height * (1f - value)).coerceIn(marker, size.height - marker))
        drawCircle(Color.Black, marker - 1.dp.toPx(), center, style = Stroke(3.dp.toPx()))
        drawCircle(Color.White, marker - 1.dp.toPx(), center, style = Stroke(1.dp.toPx()))
    }
}

private val hueGradient = listOf(0f, 60f, 120f, 180f, 240f, 300f, 0f).map { Color.hsv(it, 1f, 1f) }

@Composable
private fun HueField(hue: Float, onPick: (Float) -> Unit) {
    Canvas(Modifier.fillMaxWidth().height(42.dp).trackColorPosition { x, _ -> onPick(x * 359.9f) }
        .semantics {
            contentDescription = "Renk tonu"
            progressBarRangeInfo = ProgressBarRangeInfo(hue, 0f..359.9f)
            setProgress { onPick(it.coerceIn(0f, 359.9f)); true }
        }) {
        val height = 13.dp.toPx()
        drawRoundRect(brush = Brush.horizontalGradient(hueGradient), topLeft = Offset(0f, (size.height - height) / 2f),
            size = Size(size.width, height), cornerRadius = CornerRadius(height / 2f))
        val radius = 10.dp.toPx().coerceAtMost(size.width / 2f)
        val center = Offset((size.width * hue / 359.9f).coerceIn(radius, size.width - radius), size.height / 2f)
        drawCircle(Color.Black, radius, center)
        drawCircle(Color.White, (radius - 1.dp.toPx()).coerceAtLeast(0f), center)
        drawCircle(Color.hsv(hue, 1f, 1f), (radius - 3.dp.toPx()).coerceAtLeast(0f), center)
    }
}

@Composable
private fun Modifier.trackColorPosition(onPick: (Float, Float) -> Unit): Modifier {
    val latest by rememberUpdatedState(onPick)
    return pointerInput(Unit) {
        awaitEachGesture {
            fun pick(position: Offset) {
                val x = (position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                val y = (position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                latest(x, y)
            }
            val down = awaitFirstDown(requireUnconsumed = false)
            pick(down.position)
            down.consume()
            drag(down.id) { move ->
                pick(move.position)
                move.consume()
            }
        }
    }
}
