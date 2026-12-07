@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package dev.sade.app.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.sade.app.google.GoogleCalendarAccount
import dev.sade.app.google.GoogleCalendarRepository
import dev.sade.app.google.GoogleCalendarStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Connects a Google calendar already synchronized by Android; the mailbox is never read. */
@Composable
fun GoogleConnectSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val operations = remember { Mutex() }
    var pendingOperations by remember { mutableIntStateOf(0) }
    val busy = pendingOperations > 0
    var status by remember { mutableStateOf(GoogleCalendarStatus(null, 0L, 0, null)) }
    var permissionGranted by remember { mutableStateOf(GoogleCalendarRepository.hasPermission(context)) }
    var permissionDenied by remember { mutableStateOf(false) }
    var accounts by remember { mutableStateOf(emptyList<GoogleCalendarAccount>()) }
    var selectedAccount by remember { mutableStateOf(status.accountName) }
    var message by remember { mutableStateOf<String?>(null) }
    val colors = MaterialTheme.colorScheme

    fun operate(action: suspend () -> Unit) {
        // Resume and permission-result callbacks can arrive together. Read fresh data serially.
        pendingOperations++
        scope.launch {
            try {
                operations.withLock { action() }
            } catch (error: CancellationException) {
                throw error
            } catch (_: SecurityException) {
                permissionGranted = false
                accounts = emptyList()
                selectedAccount = null
                status = withContext(Dispatchers.IO) {
                    runCatching { GoogleCalendarRepository.refresh(context) }
                        .getOrElse { GoogleCalendarRepository.status(context) }
                }
                message = "Takvim izni kapalı. Hesabını bağlamak için takvim erişimine izin ver."
            } catch (_: Exception) {
                message = "Google takvimleri okunamadı. Takvim eşitlemesini kontrol edip yeniden dene."
            } finally {
                pendingOperations--
            }
        }
    }

    val repositoryRevision by GoogleCalendarRepository.revision.collectAsState()
    LaunchedEffect(repositoryRevision) {
        operate {
            val snapshot = withContext(Dispatchers.IO) {
                GoogleCalendarRepository.hasPermission(context) to GoogleCalendarRepository.status(context)
            }
            permissionGranted = snapshot.first
            status = snapshot.second
            if (!snapshot.first) {
                accounts = emptyList()
                selectedAccount = null
            }
        }
    }

    fun reload(refreshLinked: Boolean = false) {
        operate {
            val snapshot = withContext(Dispatchers.IO) {
                val allowed = GoogleCalendarRepository.hasPermission(context)
                val current = GoogleCalendarRepository.status(context)
                val refreshed = if (!allowed || refreshLinked && current.accountName != null)
                    GoogleCalendarRepository.refresh(context) else current
                GoogleSheetSnapshot(allowed, refreshed,
                    if (allowed) GoogleCalendarRepository.accounts(context) else emptyList())
            }
            permissionGranted = snapshot.allowed
            status = snapshot.status
            accounts = snapshot.accounts
            selectedAccount = selectedAccount?.takeIf { selected -> accounts.any { it.accountName == selected } }
                ?: status.accountName?.takeIf { linked -> accounts.any { it.accountName == linked } }
                ?: accounts.singleOrNull()?.accountName
        }
    }

    val calendarPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionDenied = !granted
        permissionGranted = granted
        message = if (granted) null else "Hesabını bağlamak için takvim erişimine izin ver."
        reload()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) reload(refreshLinked = true)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun openSettings(intent: Intent) {
        message = null
        runCatching { context.startActivity(intent) }.onFailure {
            message = "Telefon ayarları açılamadı. Ayarlar’dan Google hesabını ve takvim eşitlemesini kontrol et."
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = colors.surface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)
            .padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Google Takvim", style = MaterialTheme.typography.headlineMedium)
            Text("Google Takvim’deki etkinlikler burada görünür. Gmail’in takvime eklediği bilet ve rezervasyonlar da eşitlenir.",
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            Text("Yalnız telefonda eşitlenen takvimlerine erişilir. E-postaların okunmaz.",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            Text("Son 31 gün ve gelecek 1 yıl gösterilir.",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)

            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())

            status.accountName?.let { linked ->
                Surface(shape = RoundedCornerShape(16.dp), color = colors.surfaceVariant) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("Bağlı hesap", style = MaterialTheme.typography.labelMedium, color = colors.primary)
                        Text(linked, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${status.eventCount} etkinlik eşitlendi", style = MaterialTheme.typography.bodySmall)
                        if (status.lastSyncMillis > 0L) {
                            val lastSync = remember(status.lastSyncMillis) {
                                Instant.ofEpochMilli(status.lastSyncMillis).atZone(ZoneId.systemDefault())
                                    .format(DateTimeFormatter.ofPattern("d MMMM · HH.mm", Locale.forLanguageTag("tr-TR")))
                            }
                            Text("Son eşitleme: $lastSync", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(enabled = !busy, modifier = Modifier.weight(1f), onClick = {
                        message = null
                        operate {
                            status = withContext(Dispatchers.IO) { GoogleCalendarRepository.refresh(context) }
                        }
                    }) { Text("Şimdi eşitle") }
                    TextButton(enabled = !busy, onClick = {
                        message = null
                        operate {
                            withContext(Dispatchers.IO) { GoogleCalendarRepository.disconnect(context) }
                            status = GoogleCalendarRepository.status(context)
                            selectedAccount = null
                        }
                    }) { Text("Bağlantıyı kes") }
                }
            }

            if (!permissionGranted) {
                Button(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
                    message = null
                    calendarPermission.launch(Manifest.permission.READ_CALENDAR)
                }) { Text("Google hesabını bağla") }
                if (permissionDenied) TextButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
                    openSettings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
                }) { Text("Takvim iznini aç") }
            } else {
                if (accounts.isNotEmpty()) {
                    Text(if (status.accountName == null) "Hesabını seç" else "Bağlanılacak hesap", style = MaterialTheme.typography.titleSmall)
                    accounts.forEach { account ->
                        Surface(shape = RoundedCornerShape(14.dp), tonalElevation = if (selectedAccount == account.accountName) 2.dp else 0.dp) {
                            Row(Modifier.fillMaxWidth().clickable(enabled = !busy) {
                                selectedAccount = account.accountName; message = null
                            }.padding(vertical = 8.dp, horizontal = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = selectedAccount == account.accountName, enabled = !busy,
                                    onClick = { selectedAccount = account.accountName; message = null })
                                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(account.accountName, style = MaterialTheme.typography.titleSmall,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    val names = account.calendarNames.take(2).joinToString(" · ") +
                                        if (account.calendarNames.size > 2) " · +${account.calendarNames.size - 2} takvim" else ""
                                    if (names.isNotBlank()) Text(names, style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                    if (selectedAccount != status.accountName) Button(enabled = !busy && selectedAccount != null,
                        modifier = Modifier.fillMaxWidth(), onClick = {
                            val account = selectedAccount ?: return@Button
                            message = null
                            operate {
                                status = withContext(Dispatchers.IO) { GoogleCalendarRepository.connect(context, account) }
                            }
                        }) { Text(if (status.accountName == null) "Bağla" else "Bu hesaba geç") }
                } else if (!busy) {
                    Text("Telefonda eşitlenen Google takvimi bulunamadı. Google hesabının takvim eşitlemesini açıp yeniden dene.",
                        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    OutlinedButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = { message = null; reload() }) {
                        Text("Yeniden kontrol et")
                    }
                }
                TextButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
                    openSettings(Intent(Settings.ACTION_ADD_ACCOUNT).putExtra(Settings.EXTRA_ACCOUNT_TYPES, arrayOf("com.google")))
                }) { Text("Google hesabı ekle") }
                TextButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
                    openSettings(Intent(Settings.ACTION_SYNC_SETTINGS))
                }) { Text("Takvim eşitleme ayarları") }
            }

            (message ?: status.error)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.error) }
            Text("Bilet ve rezervasyonlar için Google Takvim’de ‘Gmail’den etkinlikler’ ayarı açık olmalı.",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

private data class GoogleSheetSnapshot(
    val allowed: Boolean,
    val status: GoogleCalendarStatus,
    val accounts: List<GoogleCalendarAccount>,
)
