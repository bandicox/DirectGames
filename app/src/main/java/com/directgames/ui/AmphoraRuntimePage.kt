package com.directgames.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import build.amphora.sdk.AmphoraSdk
import build.amphora.sdk.engine.RuntimeState
import build.amphora.sdk.library.AddResult
import build.amphora.sdk.session.LaunchExtras
import build.amphora.sdk.session.LaunchPresentation
import build.amphora.sdk.session.LaunchResult
import build.amphora.sdk.session.LaunchTarget
import build.amphora.sdk.session.SessionState
import com.directgames.MainActivity
import com.directgames.core.GameEntry
import com.directgames.core.Runner
import com.directgames.core.Settings
import com.directgames.core.Words
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Amphora owns its own Wine host, session surface and per-game prefixes. */
@Composable
internal fun AmphoraRuntimePage(activity: MainActivity, games: List<GameEntry>) {
    val sdk = remember(activity.applicationContext) { AmphoraSdk.get(activity.applicationContext) }
    val runtime by sdk.runtime.state.collectAsState()
    val session by sdk.sessions.state.collectAsState()
    val scope = rememberCoroutineScope()
    var feedback by remember { mutableStateOf<String?>(null) }

    // Migrate a verified archive left by the previous staging-only installer.
    LaunchedEffect(sdk) {
        val initial = sdk.runtime.state.first { it !is RuntimeState.Checking && it !is RuntimeState.Working }
        if (initial !is RuntimeState.Ready) {
            withContext(Dispatchers.IO) {
                stageLegacyArchive(activity.filesDir, sdk.recipe.runtime.name, sdk.sideloadDir)
            }
            sdk.runtime.refresh()
        }
    }

    val installed = runtime is RuntimeState.Ready
    val working = runtime is RuntimeState.Checking || runtime is RuntimeState.Working
    val idle = session is SessionState.Idle
    val progress = (runtime as? RuntimeState.Working)?.fraction ?: 0f

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(Words.of("Amphora Engine"), style = MaterialTheme.typography.headlineMedium)
        Text(Words.of("Runtime installed"), style = MaterialTheme.typography.bodyMedium)

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceVariant,
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    Words.of(
                        when (runtime) {
                            RuntimeState.Checking -> "Preparing installation"
                            is RuntimeState.Missing -> "Not installed"
                            is RuntimeState.Working -> "Preparing installation"
                            is RuntimeState.Ready -> "Runtime installed"
                            is RuntimeState.Failed -> "Installation failed"
                        }
                    ),
                    style = MaterialTheme.typography.titleMedium,
                )
                if (runtime is RuntimeState.Ready) {
                    Text((runtime as RuntimeState.Ready).runtime.manifest.name, style = MaterialTheme.typography.bodySmall)
                }
                if (runtime is RuntimeState.Working) {
                    LinearProgressIndicator(
                        progress = { progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("${(progress * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        if (runtime is RuntimeState.Missing || runtime is RuntimeState.Failed) {
            Button(
                enabled = !working && idle,
                onClick = {
                    feedback = null
                    sdk.runtime.install()
                },
            ) {
                Text(Words.of("Download & install"))
            }
        }
        if (installed) {
            OutlinedButton(
                enabled = idle && !working,
                onClick = {
                    scope.launch {
                        try {
                            sdk.runtime.uninstall()
                            feedback = Words.of("Amphora runtime removed")
                        } catch (_: Exception) {
                            feedback = Words.of("Installation failed")
                        }
                    }
                },
            ) {
                Text(Words.of("Remove"))
            }
        }

        when (session) {
            is SessionState.Launching -> Text(
                Words.of("Starting the game directly") + ": " + (session as SessionState.Launching).title,
                style = MaterialTheme.typography.bodyMedium,
            )
            is SessionState.Live -> {
                Text(
                    Words.of("Running game") + ": " + (session as SessionState.Live).session.title,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { sdk.sessions.resume() }) { Text(Words.of("Resume")) }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                try {
                                    sdk.sessions.end()
                                    feedback = Words.of("Quit game")
                                } catch (_: Exception) {
                                    feedback = Words.of("The game did not start")
                                }
                            }
                        },
                    ) {
                        Text(Words.of("Quit game"))
                    }
                }
            }
            is SessionState.Idle -> Unit
        }

        feedback?.let { Text(Words.of(it), style = MaterialTheme.typography.bodyMedium) }

        Text(Words.of("Games"), style = MaterialTheme.typography.titleMedium)
        if (games.isEmpty()) {
            Text(Words.of("No games found"), style = MaterialTheme.typography.bodyMedium)
        } else {
            games.forEach { entry ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(entry.name, style = MaterialTheme.typography.titleSmall)
                            Text(entry.exe, style = MaterialTheme.typography.bodySmall)
                        }
                        Button(
                            enabled = installed && idle && !working,
                            onClick = {
                                scope.launch {
                                    feedback = Words.of("Starting the game directly")
                                    try {
                                        val (optionEnv, args) = Runner.startOptions(entry.arguments)
                                        val env = Runner.variables(Settings.variables) +
                                            Runner.variables(entry.variables) + optionEnv
                                        val added = sdk.library.add(File(entry.exe), title = entry.name)
                                        val sdkGame = when (added) {
                                            is AddResult.Added -> added.game
                                            is AddResult.AlreadyAdded -> added.game
                                            is AddResult.Rejected -> {
                                                feedback = Words.of(added.reason)
                                                return@launch
                                            }
                                        }
                                        when (
                                            val result = sdk.sessions.launch(
                                                LaunchTarget.Play(sdkGame),
                                                LaunchPresentation(hostActivity = activity),
                                                LaunchExtras(args = args, env = env),
                                            )
                                        ) {
                                            is LaunchResult.Started -> feedback = Words.of("Running game")
                                            is LaunchResult.Busy -> feedback = Words.of("Close the game first")
                                            LaunchResult.RuntimeNotReady -> feedback = Words.of("Not installed")
                                            is LaunchResult.Failed -> feedback = Words.of("The game did not start")
                                        }
                                    } catch (_: Exception) {
                                        feedback = Words.of("The game did not start")
                                    }
                                }
                            },
                        ) {
                            Text(Words.of("Play"))
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}

/** Move a verified legacy archive into the SDK's side-load folder. */
private fun stageLegacyArchive(filesDir: File, runtimeName: String, sideloadDir: File?) {
    if (sideloadDir == null || !runtimeName.matches(Regex("[A-Za-z0-9._-]{1,180}"))) return
    val root = File(filesDir, "amphora")
    val oldArchive = File(root, "archives/$runtimeName.tar.xz")
    val oldHash = File(root, "archives/$runtimeName.tar.xz.sha256")
    if (!oldArchive.isFile || !oldHash.isFile) return
    val expected = oldHash.readText().trim().lowercase()
    if (!expected.matches(Regex("[0-9a-f]{64}")) || sha256(oldArchive) != expected) return

    sideloadDir.mkdirs()
    val target = File(sideloadDir, "$runtimeName.tar.xz")
    if (!target.isFile || sha256(target) != expected) {
        val temporary = File(sideloadDir, ".$runtimeName.tar.xz.partial")
        temporary.delete()
        oldArchive.copyTo(temporary, overwrite = true)
        check(sha256(temporary) == expected) { "Legacy archive failed SHA-256 verification" }
        if (!temporary.renameTo(target)) {
            temporary.copyTo(target, overwrite = true)
            temporary.delete()
        }
    }

    // The prior installer marked its expanded copy here; it is not an SDK-managed install.
    val marker = File(root, "active")
    if (marker.isFile && marker.readText().trim() == runtimeName) {
        File(root, "runtimes/$runtimeName").deleteRecursively()
        marker.delete()
        oldArchive.delete()
        oldHash.delete()
    }
}

private fun sha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().buffered().use { input ->
        val buffer = ByteArray(128 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
