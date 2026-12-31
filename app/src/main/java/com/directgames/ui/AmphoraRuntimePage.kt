package com.directgames.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.directgames.MainActivity
import com.directgames.core.AmphoraRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Manages Amphora as a separate runtime bundle; it is not a DirectGames WineDirect part. */
@Composable
internal fun AmphoraRuntimePage(activity: MainActivity) {
    val scope = rememberCoroutineScope()
    var installed by remember { mutableStateOf(AmphoraRuntime.installed()) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0f) }
    var status by remember { mutableStateOf("Runtime belum dipasang") }
    var problem by remember { mutableStateOf<String?>(null) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Amphora Engine", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Runtime Windows ARM64 terpadu dari Amphora. Paket diunduh sebagai arsip .tar.xz, " +
                "diverifikasi dengan SHA-256, lalu diekstrak ke penyimpanan privat DirectGames.",
            style = MaterialTheme.typography.bodyMedium,
        )

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceVariant,
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (installed == null) "Belum terpasang" else "Runtime terpasang", style = MaterialTheme.typography.titleMedium)
                installed?.let {
                    Text(it.name, style = MaterialTheme.typography.bodySmall)
                    Text("Wine ${it.wineVersion} · Android API minimum ${it.minSdk}", style = MaterialTheme.typography.bodyMedium)
                    Text("Arsip tersimpan: ${it.archive.length() / (1024 * 1024)} MiB", style = MaterialTheme.typography.bodySmall)
                    Text("SHA-256: ${it.sha256}", style = MaterialTheme.typography.bodySmall)
                } ?: Text("Unduh runtime resmi dari recipe Amphora saat tombol instalasi ditekan.", style = MaterialTheme.typography.bodySmall)
            }
        }

        Text(status, style = MaterialTheme.typography.bodyMedium)
        if (busy) {
            LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            Text("${(progress * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                enabled = !busy,
                onClick = {
                    busy = true
                    progress = 0f
                    problem = null
                    status = "Menyiapkan instalasi"
                    scope.launch {
                        try {
                            val result = withContext(Dispatchers.IO) {
                                AmphoraRuntime.installLatest { value, message ->
                                    activity.runOnUiThread {
                                        progress = value
                                        status = message
                                    }
                                }
                            }
                            installed = result
                            progress = 1f
                            status = "Runtime Amphora siap tersimpan"
                        } catch (e: Exception) {
                            problem = e.message ?: "Instalasi Amphora gagal"
                            status = "Instalasi gagal"
                        } finally {
                            busy = false
                        }
                    }
                },
            ) { Text(if (installed == null) "Unduh & pasang" else "Periksa / perbarui") }

            OutlinedButton(
                enabled = !busy && installed != null,
                onClick = {
                    busy = true
                    problem = null
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { AmphoraRuntime.remove() }
                            installed = null
                            progress = 0f
                            status = "Runtime Amphora dihapus"
                        } catch (e: Exception) {
                            problem = e.message ?: "Gagal menghapus runtime"
                        } finally {
                            busy = false
                        }
                    }
                },
            ) { Text("Hapus") }
        }
        problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

        Spacer(Modifier.height(4.dp))
        Text("Batas integrasi saat ini", style = MaterialTheme.typography.titleMedium)
        Text(
            "Runtime disimpan terpisah dari komponen Wine/Proton DirectGames. Peluncuran game melalui " +
                "Amphora belum diaktifkan: itu membutuhkan host SDK Amphora (SessionService dan SurfaceHost), " +
                "bukan hanya mengganti path wine. Karena itu runtime ini tidak akan otomatis dipilih oleh game " +
                "dan tidak mengubah instalasi Proton atau prefix yang sudah ada.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            "Catatan perangkat: Amphora menargetkan Android ARM64. Jalur Vulkan Wrapper tersedia untuk GPU non-Adreno, " +
                "tetapi performa dan stabilitas khusus Helio G100 / Mali-G57 tetap perlu diuji langsung.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
