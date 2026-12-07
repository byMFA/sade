@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package dev.sade.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.activity.compose.LocalActivity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import kotlinx.coroutines.launch

private val updateInk = Color(0xFF161A13)
private val updatePaper = Color(0xFFF8F4E9)
private val updateLime = Color(0xFFD2F064)

private data class UpdatePage(
    val category: String,
    val title: String,
    val body: String,
    val examples: List<Pair<String, String>>,
    val accent: Color,
    val note: String = ""
)

private val updatePages = listOf(
    UpdatePage("HER GÜN GÜNCEL", "Vaktin\nhazır.",
        "Namaz vakitleri her gün kendiliğinden yenilenir. Uygulamayı açıp yenile düğmesine basmana gerek kalmaz.",
        listOf("Gün değişince" to "Güneş doğuşu dahil günün vakitleri", "Gün boyunca" to "Mevcut ve sıradaki vakit"), updateLime,
        "İnternet yoksa o yer ve tarih için önceden alınmış vakitler kullanılır."),
    UpdatePage("İL & İLÇE", "Tam senin\nyerin.",
        "Önce ilini, sonra ilçeni seç. Namaz vaktine göre eklediğin planlar da seçtiğin yere göre hazırlanır.",
        listOf("Kastamonu" to "Taşköprü · Tosya · Araç", "Her ilde" to "Merkez ve ilçeler"), Color(0xFFC2AFE9)),
    UpdatePage("KİLİT EKRANI", "Bir bakış\nyeter.",
        "Mevcut ve sıradaki namaz vaktini telefonunun kilit ekranındaki sessiz bildirimden gör. Namaz vakitleri sayfasından açıp kapatabilirsin.",
        listOf("Şifreyi açmadan" to "Mevcut vakit · Sonraki vakit", "Sessiz bildirim" to "Günün vakitleri yanında"), Color(0xFFF1BC87),
        "Telefonunda sade için bildirimlere ve kilit ekranında gösterilmelerine izin verilmiş olmalı."),
    UpdatePage("GÜNEŞ DOĞUŞU", "Güneşi\nkaçırma.",
        "Güneş vaktinde hatırlat dediğinde, seçtiğin yerin güneş doğuşu saatiyle plan eklenir.",
        listOf("Söyle" to "Güneş vaktinde hatırlat", "Tam vaktinde" to "Ek dakika olmadan"), Color(0xFFAED6D1))
)

/** The caller decides when this release guide is shown and persists completion. */
@Composable
fun WhatsNewScreen(onDone: () -> Unit) {
    val pager = rememberPagerState(pageCount = { updatePages.size })
    val scope = rememberCoroutineScope()
    val activity = LocalActivity.current
    BackHandler { /* The visible Atla and Başlayalım actions complete this guide. */ }
    DisposableEffect(activity) {
        val window = activity?.window
        val previousStatus = window?.statusBarColor
        val previousNavigation = window?.navigationBarColor
        onDispose {
            if (window != null && previousStatus != null && previousNavigation != null) {
                window.statusBarColor = previousStatus
                window.navigationBarColor = previousNavigation
            }
        }
    }
    SideEffect {
        activity?.window?.let { window ->
            window.statusBarColor = updateInk.toArgb()
            window.navigationBarColor = updateInk.toArgb()
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(updateInk).windowInsetsPadding(WindowInsets.safeDrawing)) {
            val compact = maxHeight < 440.dp
            val gutter = if (compact) 16.dp else 22.dp
            Column(Modifier.fillMaxSize().padding(horizontal = gutter)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 49.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("sade.", Modifier.weight(1f), fontFamily = Editorial, fontSize = 29.sp, color = updatePaper)
                    Text("YENİ", Modifier.background(updateLime, CircleShape).padding(horizontal = 10.dp, vertical = 5.dp),
                        fontFamily = Humanist, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = updateInk)
                    Spacer(Modifier.width(6.dp))
                    TextButton(onClick = onDone) { Text("Atla", color = updatePaper, fontFamily = Humanist) }
                }
                Text("DEĞİŞİKLİKLER", Modifier.fillMaxWidth().padding(top = 4.dp, bottom = if (compact) 10.dp else 20.dp),
                    fontFamily = Humanist, fontSize = if (compact) 24.sp else 36.sp,
                    lineHeight = if (compact) 28.sp else 40.sp, fontWeight = FontWeight.Black, color = updatePaper,
                    maxLines = if (compact) 1 else 3, overflow = TextOverflow.Ellipsis)
                HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth().weight(1f), pageSpacing = 14.dp) { page ->
                    UpdatePageCard(updatePages[page], page, Modifier.fillMaxSize())
                }
                Row(Modifier.fillMaxWidth().padding(top = 15.dp, bottom = 11.dp),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    updatePages.indices.forEach { page ->
                        Box(Modifier.padding(horizontal = 3.dp).width(if (page == pager.currentPage) 25.dp else 6.dp).height(6.dp)
                            .background(if (page == pager.currentPage) updatePages[page].accent else updatePaper.copy(alpha = .25f), CircleShape)
                            .semantics { contentDescription = "${page + 1}. sayfa${if (page == pager.currentPage) ", seçili" else ""}" })
                    }
                }
                Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                    OutlinedButton(onClick = { scope.launch { pager.animateScrollToPage((pager.currentPage - 1).coerceAtLeast(0)) } },
                        enabled = pager.currentPage > 0, modifier = Modifier.weight(1f).heightIn(min = 51.dp), shape = CircleShape,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = updatePaper, disabledContentColor = updatePaper.copy(alpha = .3f))) {
                        Text("Önceki", fontFamily = Humanist)
                    }
                    Button(onClick = {
                        if (pager.currentPage == updatePages.lastIndex) onDone()
                        else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
                    }, modifier = Modifier.weight(1.3f).heightIn(min = 51.dp), shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = updatePages[pager.currentPage].accent, contentColor = updateInk)) {
                        Text(if (pager.currentPage == updatePages.lastIndex) "Başlayalım" else "İleri →", fontFamily = Humanist, fontWeight = FontWeight.Bold)
                    }
                }
            }
    }
}

@Composable
private fun UpdatePageCard(page: UpdatePage, index: Int, modifier: Modifier = Modifier) {
    Column(modifier.clip(RoundedCornerShape(25.dp)).background(page.accent)
        .verticalScroll(rememberScrollState()).padding(23.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(page.category, Modifier.weight(1f), fontFamily = Humanist, fontSize = 10.sp,
                letterSpacing = 1.3.sp, fontWeight = FontWeight.Bold, color = updateInk)
            Text("${(index + 1).toString().padStart(2, '0')}/${updatePages.size.toString().padStart(2, '0')}", fontFamily = Humanist, fontSize = 23.sp, fontWeight = FontWeight.Black,
                color = updateInk.copy(alpha = .7f))
        }
        Text(page.title, Modifier.padding(top = 18.dp, bottom = 15.dp), fontFamily = Editorial,
            fontSize = 47.sp, lineHeight = 44.sp, fontWeight = FontWeight.Bold, color = updateInk)
        Text(page.body, fontFamily = Humanist, fontSize = 16.sp, lineHeight = 23.sp, color = updateInk.copy(alpha = .88f))
        Spacer(Modifier.height(21.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(updateInk).padding(17.dp),
            verticalArrangement = Arrangement.spacedBy(17.dp)) {
            page.examples.forEach { (label, value) ->
                Column {
                    Text(label, fontFamily = Humanist, fontSize = 11.sp, lineHeight = 16.sp,
                        color = page.accent.copy(alpha = .82f), fontWeight = FontWeight.Medium)
                    Text(value, Modifier.padding(top = 3.dp), fontFamily = Humanist, fontSize = 18.sp,
                        lineHeight = 24.sp, color = updatePaper, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        if (page.note.isNotBlank()) Text(page.note, Modifier.padding(top = 18.dp), fontFamily = Humanist,
            fontSize = 13.sp, lineHeight = 19.sp, color = updateInk.copy(alpha = .75f))
        Spacer(Modifier.height(3.dp))
    }
}
