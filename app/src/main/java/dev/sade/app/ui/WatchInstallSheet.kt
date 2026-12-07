@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package dev.sade.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Watch
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.google.android.gms.wearable.Wearable
import dev.sade.app.wear.install.DiscoveredWatch
import dev.sade.app.wear.install.WatchDiscovery
import dev.sade.app.wear.install.WatchInstaller
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/** Automatic address discovery; the watch still authorizes the first installation. */
@Composable
fun WatchInstallSheet(autoStart: Boolean = false, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val installer = remember { WatchInstaller(context) }
    val discovery = remember { WatchDiscovery(context) }
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf(installer.savedConnection()) }
    var host by remember { mutableStateOf(saved.host) }
    var connectionPort by remember { mutableStateOf(saved.connectionPort) }
    var pairingPort by remember { mutableStateOf("") }
    var pairingCode by remember { mutableStateOf("") }
    var needsPairing by remember { mutableStateOf(!saved.paired) }
    var manual by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var targets by remember { mutableStateOf(emptyList<DiscoveredWatch>()) }
    var selectedIdentity by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }
    var outcome by remember { mutableStateOf<String?>(null) }
    var success by remember { mutableStateOf(false) }
    var guideOpen by remember { mutableStateOf(false) }
    var attemptToken by remember { mutableIntStateOf(0) }
    var cancelling by remember { mutableStateOf(false) }
    var initialActionConsumed by remember { mutableStateOf(false) }
    var connectedWatch by remember { mutableStateOf("Bluetooth bağlantısı kontrol ediliyor…") }
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)

    fun select(target: DiscoveredWatch) {
        selectedIdentity = target.identity
        host = target.host
        connectionPort = target.connectionPort?.toString().orEmpty()
        pairingPort = target.pairingPort?.toString().orEmpty()
        outcome = null
    }
    fun search() {
        if (busy || searching) return
        searching = true; outcome = null; targets = emptyList(); selectedIdentity = null
        if (needsPairing && !manual) { host = ""; connectionPort = ""; pairingPort = "" }
        scope.launch {
            try {
                val found = discovery.scan().filter { if (needsPairing) it.pairingPort != null else it.host == saved.host }
                targets = found
                if (found.size == 1) select(found.single())
                if (found.isEmpty()) outcome = "Bağlantı bulunamadı. Saatle aynı Wi-Fi ağına bağlan; saatte Kablosuz hata ayıklama ve Yeni cihaz eşleştir ekranını açık tut."
            } catch (error: CancellationException) { throw error }
            catch (_: Exception) { outcome = "Saat araması tamamlanamadı. Aynı Wi-Fi ağına bağlanıp tekrar dene." }
            finally { searching = false }
        }
    }
    fun startInstall() {
        if (busy || searching) return
        attemptToken += 1
        val token = attemptToken
        val pairedThisAttempt = AtomicBoolean(false)
        val address = host; val connect = connectionPort
        val pair = if (needsPairing) pairingPort else null
        val code = if (needsPairing) pairingCode else null
        busy = true; outcome = null; success = false; cancelling = false; progress = "Hazırlanıyor…"
        scope.launch {
            try {
                val result = installer.install(address, connect, pair, code,
                    onPaired = { pairedThisAttempt.set(true) }) { status ->
                    scope.launch { if (token == attemptToken && !cancelling) progress = status }
                }
                if (token == attemptToken) { success = true; outcome = result; manual = false }
            } catch (error: Exception) {
                if (token == attemptToken) outcome = WatchInstaller.friendlyError(error)
            } finally {
                if (token == attemptToken) {
                    saved = installer.savedConnection()
                    if (success || pairedThisAttempt.get()) {
                        needsPairing = false; pairingCode = ""
                        host = saved.host; connectionPort = saved.connectionPort
                    }
                    busy = false; cancelling = false
                }
            }
        }
    }

    LaunchedEffect(autoStart) {
        if (!initialActionConsumed) {
            initialActionConsumed = true
            if (autoStart && saved.paired && runCatching { WatchInstaller.validatedAddress(saved.host) }.isSuccess) startInstall()
            else if (!saved.paired) search()
        }
    }
    LaunchedEffect(Unit) {
        runCatching {
            Wearable.getNodeClient(context).connectedNodes.addOnSuccessListener { nodes ->
                connectedWatch = if (nodes.isEmpty()) "Bluetooth ile bağlı saat görünmüyor. Galaxy Wearable’ı kontrol et."
                    else "Bluetooth bağlantısı: ${nodes.joinToString { it.displayName }}"
            }.addOnFailureListener { connectedWatch = "Galaxy Wearable bağlantısı kontrol edilemedi." }
        }.onFailure { connectedWatch = "Galaxy Wearable bağlantısı kontrol edilemedi." }
    }
    DisposableEffect(installer, discovery) { onDispose { discovery.close(); installer.close() } }

    ModalBottomSheet(onDismissRequest = { discovery.close(); installer.close(); onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = colors.surface) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 26.dp).padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Outlined.Watch, null, tint = colors.primary)
                Text("Saatine taşı.", style = MaterialTheme.typography.headlineMedium)
            }
            Text(connectedWatch, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            Text("Adres ve portları uygulama bulur. İlk kurulumda saatte bir kez izin verip 6 haneli kodu girmen gerekiyor. Kurulum aynı Wi-Fi ağından yapılır; Bluetooth bağlantısı tek başına özel APK kuramaz.",
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            if (needsPairing) {
                Surface(color = colors.surfaceVariant, shape = shape) {
                    Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Saatte Yeni cihaz eşleştir ekranını aç", style = MaterialTheme.typography.titleSmall)
                        Text("Kablosuz hata ayıklamayı açıp bu ekranı açık bırak. Sonra aşağıdan Saati bul’a dokun.",
                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        TextButton(onClick = { guideOpen = !guideOpen }) { Text(if (guideOpen) "Adımları gizle" else "Bu ekran nerede?") }
                        if (guideOpen) Text("Saatte Ayarlar → Saat hakkında → Yazılım bilgileri → Yazılım sürümü’ne 5 kez dokun. Geliştirici seçenekleri → Kablosuz hata ayıklama → Yeni cihaz eşleştir. Saat ve telefon aynı Wi-Fi ağında olsun.",
                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
            } else {
                Surface(color = colors.primaryContainer, shape = shape) {
                    Text("Saat eşleştirmesi kayıtlı. Saate kur / güncelle ile aktarım doğrudan başlar.", Modifier.fillMaxWidth().padding(15.dp),
                        style = MaterialTheme.typography.bodyMedium, color = colors.onPrimaryContainer)
                }
            }
            OutlinedButton(onClick = ::search, enabled = !busy && !searching, modifier = Modifier.fillMaxWidth()) {
                Text(if (searching) "Saat aranıyor…" else "Saati bul")
            }
            if (searching) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (targets.isNotEmpty()) {
                Text(if (targets.size == 1) "Bağlantı bulundu" else "Bulunan bağlantıyı seç", style = MaterialTheme.typography.titleSmall)
                Text("Ağdaki ad cihaz türünü doğrulamaz. APK aktarımından önce Samsung saat olduğu ayrıca denetlenir.",
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                targets.forEachIndexed { index, target ->
                    Row(Modifier.fillMaxWidth().clickable(enabled = !busy && !searching) { select(target) }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selectedIdentity == target.identity, onClick = { select(target) }, enabled = !busy && !searching)
                        Text("Bağlantı ${index + 1} · ${target.name.take(42)}", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            if (needsPairing && (host.isNotBlank() || manual)) {
                OutlinedTextField(pairingCode, { pairingCode = it.filter(Char::isDigit).take(6) },
                    label = { Text("Saatteki 6 haneli kod") }, enabled = !busy && !searching, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), shape = shape, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
            }
            TextButton(onClick = { manual = !manual }, enabled = !busy && !searching) {
                Text(if (manual) "Gelişmiş bağlantıyı gizle" else "Otomatik bulamıyorsa: gelişmiş bağlantı")
            }
            if (manual) {
                OutlinedTextField(host, { host = it.filter { c -> c.isDigit() || c == '.' }.take(15) }, label = { Text("Saatin IP adresi") },
                    enabled = !busy && !searching, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = shape,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                OutlinedTextField(connectionPort, { connectionPort = it.filter(Char::isDigit).take(5) }, label = { Text("Bağlantı portu") },
                    enabled = !busy && !searching, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = shape,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                if (needsPairing) OutlinedTextField(pairingPort, { pairingPort = it.filter(Char::isDigit).take(5) }, label = { Text("Eşleştirme portu") },
                    enabled = !busy && !searching, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = shape,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            }
            if (!needsPairing) TextButton(onClick = {
                needsPairing = true; pairingCode = ""; targets = emptyList(); selectedIdentity = null; search()
            }, enabled = !busy && !searching) { Text("Yeni saatle eşleştir") }
            if (busy) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator(Modifier.size(19.dp), strokeWidth = 2.dp)
                Text(progress, style = MaterialTheme.typography.bodyMedium)
            }
            outcome?.let { message ->
                Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (success) Icon(Icons.Outlined.CheckCircle, null, tint = colors.primary, modifier = Modifier.size(19.dp))
                    Text(message, color = if (success) colors.primary else colors.error, style = MaterialTheme.typography.bodyMedium)
                }
            }
            Button(onClick = ::startInstall, enabled = !busy && !searching && host.isNotBlank() &&
                (!needsPairing || pairingPort.isNotBlank() && pairingCode.length == 6),
                shape = CircleShape, modifier = Modifier.fillMaxWidth().height(54.dp)) {
                Text(if (needsPairing) "Eşleştir ve saate kur" else "Saate kur / güncelle")
            }
            if (busy) TextButton(onClick = { cancelling = true; installer.cancel(); outcome = "Kurulum durduruluyor…" },
                modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Durdur") }
            Text("Kurulum sırasında saatini açık ve kablosuz hata ayıklamayı etkin tut. Kurulumdan sonra Galaxy Wearable → Kartlar bölümünden sade kartını ekleyebilirsin.",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}
