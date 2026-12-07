@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package dev.sade.app.ui

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.sade.app.prayer.PrayerCities
import dev.sade.app.prayer.PrayerCity
import dev.sade.app.prayer.PrayerDay
import dev.sade.app.prayer.PrayerRepository
import dev.sade.app.prayer.PrayerZone
import dev.sade.app.prayer.PrayerUpdates
import dev.sade.app.widget.PrayerWidgetProvider
import dev.sade.core.Prayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val prayerLocale = Locale.forLanguageTag("tr-TR")
private val prayerClock = DateTimeFormatter.ofPattern("HH.mm", prayerLocale)
private val prayerDate = DateTimeFormatter.ofPattern("d MMMM yyyy · EEEE", prayerLocale)

/** Published local prayer times stay separate from calendar events. */
@Composable
fun PrayerTimesScreen(
    modifier: Modifier = Modifier,
    initiallyOpenCityPicker: Boolean = false,
    onCityChanged: (PrayerCity?) -> Unit = {},
    cityPickerRequest: Int = 0,
) {
    val context = LocalContext.current
    val isSamsung = remember { Build.MANUFACTURER.equals("samsung", ignoreCase = true) }
    val widgetManager = remember { AppWidgetManager.getInstance(context) }
    val canPinWidget = remember { runCatching { widgetManager.isRequestPinAppWidgetSupported }.getOrDefault(false) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val uriHandler = LocalUriHandler.current
    val repository = remember { PrayerRepository(context) }
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val updatesRevision by PrayerUpdates.revision.collectAsState()
    var selected by remember { mutableStateOf(repository.selectedCity()) }
    var picker by rememberSaveable { mutableStateOf(initiallyOpenCityPicker) }
    var reload by remember { mutableIntStateOf(0) }
    var consumedReload by remember { mutableIntStateOf(0) }
    var citySaving by remember { mutableStateOf(false) }
    var lockScreenEnabled by remember { mutableStateOf(PrayerUpdates.isLockScreenEnabled(context)) }
    var notificationAllowed by remember { mutableStateOf(PrayerUpdates.notificationsAllowed(context)) }
    var notificationSaving by remember { mutableStateOf(false) }
    var notificationError by remember { mutableStateOf<String?>(null) }
    var lockScreenHelp by rememberSaveable { mutableStateOf(false) }
    var widgetMessage by remember { mutableStateOf<String?>(null) }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        notificationAllowed = PrayerUpdates.notificationsAllowed(context)
        PrayerUpdates.ensureScheduled(context)
    }
    fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    fun setLockScreen(enabled: Boolean) {
        if (notificationSaving) return
        notificationSaving = true; notificationError = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) { PrayerUpdates.setLockScreenEnabled(context, enabled) }
                lockScreenEnabled = enabled
                notificationAllowed = PrayerUpdates.notificationsAllowed(context)
                if (enabled) requestNotificationPermission()
            } catch (failure: CancellationException) { throw failure }
            catch (_: Exception) { notificationError = "Kilit ekranı ayarı kaydedilemedi. Yeniden dene." }
            finally { notificationSaving = false }
        }
    }
    var day by remember { mutableStateOf<PrayerDay?>(null) }
    var surrounding by remember { mutableStateOf(emptyList<PrayerDay>()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var nowEpoch by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val now = Instant.ofEpochMilli(nowEpoch).atZone(PrayerZone)
    val date = now.toLocalDate()
    val city = selected
    val visibleDay = day?.takeIf { it.city == city && it.date == date }
    val adjacentDate = visibleDay?.let {
        when {
            now.toLocalTime().isBefore(it.time(Prayer.SABAH)) -> date.minusDays(1)
            !now.toLocalTime().isBefore(it.time(Prayer.YATSI)) -> date.plusDays(1)
            else -> null
        }
    }

    LaunchedEffect(updatesRevision) {
        lockScreenEnabled = PrayerUpdates.isLockScreenEnabled(context)
        notificationAllowed = PrayerUpdates.notificationsAllowed(context)
    }
    LaunchedEffect(initiallyOpenCityPicker, cityPickerRequest) {
        if (initiallyOpenCityPicker || cityPickerRequest > 0) picker = true
    }
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            selected = repository.selectedCity()
            lockScreenEnabled = PrayerUpdates.isLockScreenEnabled(context)
            notificationAllowed = PrayerUpdates.notificationsAllowed(context)
            PrayerUpdates.ensureScheduled(context)
            while (true) { nowEpoch = System.currentTimeMillis(); delay(30_000L) }
        }
    }
    LaunchedEffect(city?.id, date, reload, updatesRevision) {
        day = null; surrounding = emptyList(); error = null
        if (city == null) { loading = false; return@LaunchedEffect }
        loading = true
        try {
            val forceRefresh = reload != consumedReload
            consumedReload = reload
            val result = withContext(Dispatchers.IO) { repository.getDay(city, date, forceRefresh = forceRefresh) }
            day = result; error = result.refreshError
            if (forceRefresh) PrayerUpdates.refreshAsync(context)
        } catch (failure: CancellationException) { throw failure }
        catch (failure: Exception) { error = PrayerRepository.readableError(failure) }
        finally { loading = false }
    }
    LaunchedEffect(city?.id, adjacentDate) {
        surrounding = emptyList()
        if (city != null && adjacentDate != null) surrounding = withContext(Dispatchers.IO) {
            runCatching { repository.getDay(city, adjacentDate) }.getOrNull()?.let(::listOf).orEmpty()
        }
    }

    val moments = remember(visibleDay, surrounding) {
        (listOfNotNull(visibleDay) + surrounding).flatMap { entry ->
            Prayer.entries.map { prayer -> PrayerMoment(prayer, entry.date, entry.time(prayer)) }
        }.sortedBy { it.epoch }
    }
    val current = moments.lastOrNull { it.epoch <= nowEpoch }
    val next = moments.firstOrNull { it.epoch > nowEpoch }

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Namaz vakitleri", style = MaterialTheme.typography.headlineMedium)
                    Text(now.format(prayerDate), style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                }
                IconButton(onClick = { if (!loading && city != null) reload++ }, enabled = !loading && city != null) {
                    if (loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Outlined.Refresh, "Namaz vakitlerini yenile", Modifier.size(22.dp))
                }
            }
            OutlinedButton(onClick = { picker = true }, enabled = !citySaving, shape = RoundedCornerShape(15.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Icon(Icons.Outlined.LocationOn, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(city?.displayName ?: "İl ve ilçe seç", Modifier.weight(1f), textAlign = TextAlign.Start)
                Text(if (city == null) "Seç" else "Değiştir", style = MaterialTheme.typography.labelMedium)
            }
            if (city?.usesProvinceTimes == true) Text(
                "Bu ilçenin ayrı resmî tablosu yok; ${city.basisLabel} gösterilir.",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                modifier = Modifier.padding(top = 9.dp))
            if (city != null) {
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 10.dp)) {
                        Text("Kilit ekranı bildirimi", style = MaterialTheme.typography.titleSmall)
                        Text(if (!lockScreenEnabled) "Kapalı" else if (notificationAllowed) "Sıradaki namaza canlı geri sayım" else "Bildirim izni gerekli",
                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(top = 3.dp))
                    }
                    Switch(checked = lockScreenEnabled, onCheckedChange = ::setLockScreen, enabled = !notificationSaving)
                }
                TextButton(onClick = { lockScreenHelp = !lockScreenHelp }, contentPadding = PaddingValues(vertical = 4.dp)) {
                    Text("Kilit ekranına nasıl eklenir?", modifier = Modifier.weight(1f), textAlign = TextAlign.Start)
                    Icon(if (lockScreenHelp) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        if (lockScreenHelp) "Kurulum yardımını kapat" else "Kurulum yardımını aç", Modifier.size(20.dp))
                }
                if (lockScreenHelp) {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.surfaceContainer).padding(15.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Kilit ekranı widget’ı", style = MaterialTheme.typography.titleSmall)
                        Text("sade · Vakit, sıradaki namazın başlamasına kalan süreyi gösterir.",
                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        Text(if (isSamsung) "1. İlini ve ilçeni seç.\n2. Good Lock içinden LockStar’ı aç.\n3. Telefonun destekliyorsa Uygulama widget’ları (App Widgets) → sade · Vakit’i seç ve kilit ekranında istediğin yere yerleştir."
                            else "İlini ve ilçeni seç. Telefonunun kilit ekranı düzenleyicisi Android widget’larını destekliyorsa Widget ekle → sade · Vakit’i seç ve yerleştir.",
                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        Text(if (isSamsung) "Kilit ekranına özel widget eklemek One UI ve LockStar sürümünün desteğine bağlıdır. Hava durumu yanındaki küçük widget listesinde görünmeyebilir."
                            else "Kilit ekranında widget desteği telefonunun markasına ve Android sürümüne bağlıdır. Bu seçenek yoksa widget’ı ana ekranda kullanabilirsin.",
                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        Text("Ana ekranda da kullanabilirsin: boş bir alana basılı tut → Widget’lar → sade → sade · Vakit.",
                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        if (canPinWidget) OutlinedButton(onClick = {
                            widgetMessage = null
                            runCatching {
                                val requested = widgetManager.requestPinAppWidget(ComponentName(context, PrayerWidgetProvider::class.java), null, null)
                                widgetMessage = if (requested) "Eklemeyi ana ekranının onay penceresinden tamamla."
                                    else "Ana ekran ekleme isteğini açamadı. Boş bir alana basılı tutup Widget’lar bölümünden ekleyebilirsin."
                            }.onFailure { widgetMessage = "Widget ekleme ekranı açılamadı. Ana ekranındaki Widget’lar bölümünden ekleyebilirsin." }
                        }, shape = RoundedCornerShape(12.dp)) { Text("Ana ekrana widget ekle") }
                        widgetMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
                        HorizontalDivider(color = colors.outlineVariant)
                        Text("İsteğe bağlı: sessiz bildirim", style = MaterialTheme.typography.titleSmall)
                        Text("Yukarıdaki anahtar yalnız kilit ekranı bildirimini açıp kapatır; widget ayrı kullanılır. Bildirimi istersen aç ve istenirse bildirim izni ver.",
                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        Text(if (isSamsung) "Samsung’da Ayarlar → Kilit ekranı ve AOD → Bildirim stili bölümünden Kartlar’ı seç; bildirim içeriğinin görünmesine izin ver. Bazı sürümlerde bu ayarlar Bildirimler → Kilit ekranı bildirimleri bölümündedir."
                            else "Telefonunun bildirim ayarlarında sade. için kilit ekranında göstermeyi ve bildirim içeriğini aç. Menü adları Android sürümüne ve markaya göre değişebilir.",
                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
                if (lockScreenHelp || (lockScreenEnabled && !notificationAllowed)) TextButton(onClick = {
                    runCatching { context.startActivity(PrayerUpdates.notificationSettingsIntent(context)) }
                        .onFailure { notificationError = "Bildirim ayarları açılamadı. Telefon ayarlarından sade. bildirimlerini açabilirsin." }
                }, contentPadding = PaddingValues(vertical = 4.dp)) { Text("Bildirim ayarlarını aç") }
                notificationError?.let { Text(it, color = colors.error, style = MaterialTheme.typography.bodySmall) }
                Text("Her gün otomatik yenilenir.", style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant, modifier = Modifier.padding(top = 7.dp))
            }
            Spacer(Modifier.height(20.dp))
        }
        if (city == null) {
            item {
                Column(Modifier.fillMaxWidth().padding(vertical = 42.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Vaktine göre planla.", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
                    Text("İlini ve ilçeni seç; güneş doğuşu dahil günün vakitlerini gör, planlarını bu vakitlere göre ekle.",
                        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(top = 12.dp, start = 16.dp, end = 16.dp), textAlign = TextAlign.Center)
                    Button(onClick = { picker = true }, modifier = Modifier.padding(top = 22.dp), shape = RoundedCornerShape(16.dp)) {
                        Text("İl ve ilçe seç")
                    }
                }
            }
        }
        error?.let { message -> item {
            Text(message, color = colors.error, style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp))
            if (!loading) TextButton(onClick = { reload++ }) { Text("Yeniden dene") }
        } }
        if (visibleDay != null) {
            item {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(colors.primaryContainer).padding(20.dp)) {
                    Text(if (current == null) "SIRADAKİ VAKİT" else "ŞİMDİ", style = MaterialTheme.typography.labelSmall,
                        color = colors.onPrimaryContainer)
                    val featured = current ?: next
                    if (featured != null) {
                        Row(Modifier.fillMaxWidth().padding(top = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(featured.prayer.label, style = MaterialTheme.typography.headlineMedium,
                                color = colors.onPrimaryContainer, modifier = Modifier.weight(1f))
                            Text(featured.time.format(prayerClock), fontSize = 25.sp, fontWeight = FontWeight.Medium,
                                color = colors.onPrimaryContainer)
                        }
                    }
                    if (next != null && current != null) Text(
                        "Sonraki ${next.prayer.label.lowercase(prayerLocale)} · ${next.time.format(prayerClock)}${if (next.date > date) " · yarın" else ""}",
                        style = MaterialTheme.typography.bodySmall, color = colors.onPrimaryContainer,
                        modifier = Modifier.padding(top = 8.dp))
                }
                Spacer(Modifier.height(20.dp))
            }
            items(Prayer.entries, key = { it.name }) { prayer ->
                val active = current?.prayer == prayer && current?.date == date
                Row(Modifier.fillMaxWidth().padding(vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(if (active) colors.primary else colors.outlineVariant))
                    Text(if (prayer == Prayer.SABAH) "Sabah (imsak)" else prayer.label, style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.weight(1f).padding(start = 13.dp), color = if (active) colors.primary else colors.onSurface)
                    Text(visibleDay.time(prayer).format(prayerClock), fontSize = 21.sp, fontWeight = FontWeight.Medium,
                        color = if (active) colors.primary else colors.onSurface)
                }
                HorizontalDivider(color = colors.outlineVariant)
            }
            item {
                Text(PrayerRepository.SOURCE_LABEL, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(top = 13.dp))
                Text("Sabah vakti, imsak girişidir. ${visibleDay.city.basisLabel} gösterilir.",
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(top = 5.dp))
                TextButton(onClick = { runCatching { uriHandler.openUri(visibleDay.city.pageUrl) } }, contentPadding = PaddingValues(0.dp)) {
                    Text("Resmî vakit sayfasını aç", style = MaterialTheme.typography.bodySmall)
                }
            }
        } else if (loading) item {
            Text("${city?.displayName.orEmpty()} için resmî vakitler alınıyor…", style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant, modifier = Modifier.padding(vertical = 26.dp))
        }
        item {
            HorizontalDivider(Modifier.padding(top = 18.dp), color = colors.outlineVariant)
            Text("“İkindi namazından sonra yürüyüş ekle”", style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))
            Text("“Güneş vaktinde hatırlat” dersen doğuş saatiyle eklenir.",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 7.dp))
            Text("Önce veya sonra dersen 15 dakika pay bırakılır. “İkindiden 30 dakika sonra” gibi bir süre de söyleyebilirsin. Plan, seçilen günün vaktine göre bir kez kaydedilir.",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }

    if (picker) PrayerCityPicker(selected = selected, enabled = !citySaving, onDismiss = { picker = false }, onSelect = { choice ->
        if (!citySaving) {
            citySaving = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) { repository.selectCity(choice) }
                    selected = choice; reload = 0; consumedReload = 0; picker = false
                    PrayerUpdates.onLocationChanged(context)
                    onCityChanged(choice)
                    if (lockScreenEnabled) requestNotificationPermission()
                } catch (failure: CancellationException) { throw failure }
                catch (failure: Exception) { error = PrayerRepository.readableError(failure) }
                finally { citySaving = false }
            }
        }
    })
}

private data class PrayerMoment(val prayer: Prayer, val date: LocalDate, val time: LocalTime) {
    val epoch: Long get() = date.atTime(time).atZone(PrayerZone).toInstant().toEpochMilli()
}

@Composable
private fun PrayerCityPicker(selected: PrayerCity?, enabled: Boolean, onDismiss: () -> Unit, onSelect: (PrayerCity) -> Unit) {
    val colors = MaterialTheme.colorScheme
    var provinceId by rememberSaveable { mutableStateOf<Int?>(null) }
    var provinceSearch by rememberSaveable { mutableStateOf("") }
    var districtSearch by rememberSaveable { mutableStateOf("") }
    val province = PrayerCities.all.firstOrNull { it.id == provinceId }
    val query = citySearchKey(if (province == null) provinceSearch else districtSearch)
    val choices = remember(province?.id, query) {
        if (province == null) PrayerCities.all.filter { citySearchKey(it.name).contains(query) }
        else PrayerCities.districts(province.id).filter { citySearchKey(it.districtName).contains(query) }
            .sortedWith(compareBy<PrayerCity> { it.districtName != "Merkez" }.thenBy { citySearchKey(it.districtName) })
    }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = colors.surface,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (province != null) IconButton(onClick = { provinceId = null }, enabled = enabled) {
                    Icon(Icons.Outlined.ArrowBack, "İl seçimine dön", Modifier.size(22.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(if (province == null) "İl seç" else "İlçe seç", style = MaterialTheme.typography.headlineMedium)
                    Text(province?.name ?: "Türkiye", style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp, bottom = 16.dp))
                }
            }
            OutlinedTextField(value = if (province == null) provinceSearch else districtSearch,
                onValueChange = { if (province == null) provinceSearch = it.take(80) else districtSearch = it.take(80) },
                label = { Text(if (province == null) "İl ara" else "İlçe ara") },
                leadingIcon = { Icon(Icons.Outlined.Search, null, Modifier.size(20.dp)) },
                singleLine = true, enabled = enabled, shape = RoundedCornerShape(15.dp), modifier = Modifier.fillMaxWidth())
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 410.dp).padding(top = 10.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(choices, key = { it.id }) { choice ->
                    val chosen = if (province == null) selected?.provinceId == choice.id else selected?.id == choice.id
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(enabled = enabled) {
                        if (province == null) { provinceId = choice.id; districtSearch = "" }
                        else onSelect(choice)
                    }.padding(horizontal = 10.dp, vertical = 15.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(if (province == null) choice.name else choice.districtName,
                                style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (province != null && choice.usesProvinceTimes) Text("İl merkezi vakitleri",
                                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                                modifier = Modifier.padding(top = 3.dp))
                        }
                        if (chosen) Icon(Icons.Outlined.Check, if (province == null) "Seçili il" else "Seçili ilçe",
                            Modifier.size(20.dp), tint = colors.primary)
                    }
                }
                if (choices.isEmpty()) item {
                    Text(if (province == null) "Bu adla bir il bulunamadı." else "Bu adla bir ilçe bulunamadı.",
                        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp))
                }
            }
        }
    }
}

private fun citySearchKey(text: String): String = Normalizer.normalize(text.lowercase(prayerLocale).replace('ı', 'i'), Normalizer.Form.NFD)
    .replace(Regex("\\p{M}+"), "").trim()
