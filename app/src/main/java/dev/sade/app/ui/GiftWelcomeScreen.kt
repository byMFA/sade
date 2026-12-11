package dev.sade.app.ui

import android.graphics.Color as AndroidColor
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import kotlin.random.Random

/** A small, release-specific surprise. The caller persists the one-time flag. */
@Composable
fun GiftWelcomeScreen(onOpened: () -> Boolean, onDone: () -> Unit) {
    var opened by rememberSaveable { mutableStateOf(false) }
    val burst = remember { Animatable(0f) }
    val lid by animateFloatAsState(if (opened) -26f else 0f, tween(450), label = "chest lid")
    val ink = Color(0xFF132017)
    val paper = Color(0xFFFFF6DE)
    val gold = Color(0xFFF2CA66)
    val activity = LocalActivity.current
    SideEffect {
        activity?.window?.let { window ->
            window.statusBarColor = AndroidColor.rgb(19, 32, 23)
            window.navigationBarColor = AndroidColor.rgb(19, 32, 23)
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
        }
    }
    BackHandler(onBack = onDone)
    LaunchedEffect(opened) {
        if (opened) { burst.snapTo(0f); burst.animateTo(1f, tween(3_000, easing = LinearEasing)) }
    }
    fun openChest() {
        if (!opened && onOpened()) opened = true
    }
    val pieces = remember {
        val random = Random(940)
        val colors = listOf(gold, Color(0xFFBBA2ED), Color(0xFFEE8D9B), Color(0xFF86CEB2), Color(0xFFFFF6DE))
        List(75) { GiftConfetti(random.nextFloat() * 1.5f - .75f,
            -random.nextFloat() * .8f - .15f, random.nextFloat() * 360f,
            random.nextFloat() * 720f - 360f, colors[it % colors.size]) }
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(ink).windowInsetsPadding(WindowInsets.safeDrawing)) {
        val chestSize = if (maxHeight < 560.dp) 210.dp else 280.dp
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 25.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(if (opened) "SÜRPRİZ!" else "SANA BİR ŞEY VAR", color = gold,
                fontFamily = Humanist, fontSize = 12.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
            Text(if (opened) "Hoş geldin Hüseyin Duman 😄" else "Bu sandık\nsenin için.",
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp), color = paper,
                fontFamily = Editorial, fontSize = if (opened) 36.sp else 43.sp,
                lineHeight = if (opened) 41.sp else 46.sp, textAlign = TextAlign.Center)
            Canvas(Modifier.padding(top = 12.dp).size(chestSize)
                .semantics { contentDescription = if (opened) "Açılmış sürpriz sandığı" else "Sandığı aç" }
                .clickable(enabled = !opened, role = Role.Button, onClick = ::openChest)) {
                val w = size.width; val h = size.height
                drawOval(Color.Black.copy(alpha = .22f), Offset(w * .08f, h * .84f), Size(w * .84f, h * .1f))
                drawRoundRect(Color(0xFF935B31), Offset(w * .1f, h * .43f), Size(w * .8f, h * .44f), CornerRadius(w * .04f))
                drawRoundRect(Color(0xFF57351F), Offset(w * .1f, h * .43f), Size(w * .8f, h * .44f), CornerRadius(w * .04f), style = Stroke(w * .018f))
                listOf(.23f, .68f).forEach { x ->
                    drawRect(gold, Offset(w * x, h * .44f), Size(w * .09f, h * .42f))
                }
                rotate(lid, Offset(w * .13f, h * .44f)) {
                    drawRoundRect(Color(0xFFBD8349), Offset(w * .08f, h * .18f), Size(w * .84f, h * .32f), CornerRadius(w * .08f))
                    drawRoundRect(Color(0xFF57351F), Offset(w * .08f, h * .18f), Size(w * .84f, h * .32f), CornerRadius(w * .08f), style = Stroke(w * .018f))
                    listOf(.23f, .68f).forEach { x -> drawRect(gold, Offset(w * x, h * .2f), Size(w * .09f, h * .28f)) }
                    drawLine(gold, Offset(w * .1f, h * .48f), Offset(w * .9f, h * .48f), w * .025f)
                }
                drawRoundRect(gold, Offset(w * .43f, h * .45f), Size(w * .15f, h * .2f), CornerRadius(w * .025f))
                drawCircle(Color(0xFF57351F), w * .025f, Offset(w * .505f, h * .53f))
                drawRect(Color(0xFF57351F), Offset(w * .494f, h * .53f), Size(w * .022f, h * .06f))
            }
            Text(if (opened) "İyi ki geldin. Planlar seni bekliyor!" else "Aç bakalım, içinde ne var?",
                color = paper.copy(alpha = .75f), fontFamily = Humanist, fontSize = 15.sp,
                textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp, bottom = 22.dp))
            Button(onClick = if (opened) onDone else ::openChest, shape = CircleShape,
                modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
                colors = ButtonDefaults.buttonColors(containerColor = gold, contentColor = ink)) {
                Text(if (opened) "Hadi başlayalım 😄" else "Sandığı aç", fontFamily = Humanist,
                    fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (opened && burst.value < 1f) Canvas(Modifier.fillMaxSize()) {
            val t = burst.value
            pieces.forEach { piece ->
                val center = Offset(size.width * (.5f + piece.vx * t), size.height * (.43f + piece.vy * t + 1.15f * t * t))
                rotate(piece.rotation + piece.spin * t, center) {
                    drawRect(piece.color.copy(alpha = (1f - t).coerceIn(0f, 1f)),
                        center, Size(6.dp.toPx(), 12.dp.toPx()))
                }
            }
        }
    }
}

private data class GiftConfetti(val vx: Float, val vy: Float, val rotation: Float, val spin: Float, val color: Color)
