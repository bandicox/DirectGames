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
import com.directgames.core.Words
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
    var status by remember { mutableStateOf(Words.of("Not installed")) }
    var problem by remember { mutableStateOf<String?>(null) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(Words.of("Amphora Engine"), style = MaterialTheme.typography.headlineMedium)
        Text(
            Words.of(
                "Integrated Windows ARM64 runtime from Amphora. The app downloads a compressed .tar.xz archive, " +
                    "verifies its SHA-256, and extracts it into DirectGames private storage."
            ),
            style = MaterialTheme.typography.bodyMedium,
        )

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceVariant,
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    Words.of(if (installed == null) "Not installed" else "Runtime installed"),
                    style = MaterialTheme.typography.titleMedium,
                )
                installed?.let {
                    Text(it.name, style = MaterialTheme.typography.bodySmall)
                    Text(
                        Words.of("Wine {} · minimum Android API {}", it.wineVersion, it.minSdk.toString()),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        Words.of("Archive retained: {} MiB", (it.archive.length() / (1024 * 1024)).toString()),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(Words.of("SHA-256: {} ", it.sha256).trim(), style = MaterialTheme.typography.bodySmall)
                } ?: Text(
                    Words.of("The official Amphora runtime recipe is checked when installation starts."),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        Text(Words.of(status), style = MaterialTheme.typography.bodyMedium)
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
                    status = Words.of("Preparing installation")
                    scope.launch {
                        try {
                            val result = withContext(Dispatchers.IO) {
                                AmphoraRuntime.installLatest { value, message ->
                                    activity.runOnUiThread {
                                        progress = value
                                        status = Words.of(message)
                                    }
                                }
                            }
                            installed = result
                            progress = 1f
                            status = Words.of("Amphora runtime is ready")
                        } catch (e: Exception) {
                            problem = e.message ?: Words.of("Amphora installation failed")
                            status = Words.of("Installation failed")
                        } finally {
                            busy = false
                        }
                    }
                },
            ) {
                Text(Words.of(if (installed == null) "Download & install" else "Check / update"))
            }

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
                            status = Words.of("Amphora runtime removed")
                        } catch (e: Exception) {
                            problem = e.message ?: Words.of("Could not remove Amphora runtime")
                        } finally {
                            busy = false
                        }
                    }
                },
            ) {
                Text(Words.of("Remove"))
            }
        }
        problem?.let { Text(Words.of(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

        Spacer(Modifier.height(4.dp))
        Text(Words.of("Integration boundary"), style = MaterialTheme.typography.titleMedium)
        Text(
            Words.of(
                "The Amphora runtime is stored separately from DirectGames Wine/Proton components. " +
                    "Launching games through Amphora is not enabled yet: that requires the Amphora SDK host " +
                    "(SessionService and SurfaceHost), not just changing the Wine path. The runtime therefore " +
                    "will not be selected automatically and will not alter existing Proton installations or prefixes."
            ),
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            Words.of(
                "Device note: Amphora targets Android ARM64. Its Vulkan Wrapper supports non-Adreno GPU paths, " +
                    "but performance and stability on Helio G100 / Mali-G57 still need on-device testing."
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
