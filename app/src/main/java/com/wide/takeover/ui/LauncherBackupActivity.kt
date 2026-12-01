package com.wide.takeover.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.repository.WallpaperRepository
import com.wide.takeover.BuildConfig
import com.wide.takeover.R
import com.wide.takeover.config.AppConfig
import com.wide.takeover.config.getConfigString
import com.wide.takeover.config.putConfig
import com.wide.takeover.ui.compose.theme.EdgeXAccent
import com.wide.takeover.ui.compose.theme.EdgeXTheme
import java.io.IOException

class LauncherBackupActivity : ComponentActivity() {

    private val createBackupDocument =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            if (uri != null) exportBackup(uri)
        }

    private val openBackupDocument =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) importBackup(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val accent = EdgeXAccent.fromId(
                getConfigString(AppConfig.UI_ACCENT, EdgeXAccent.Default.id),
            )
            EdgeXTheme(darkTheme = true, accent = accent) {
                BackupScreen(
                    showDeveloperTools = BuildConfig.DEBUG,
                    onExport = {
                        createBackupDocument.launch("Takeover-Launcher-Backup.json")
                    },
                    onImport = {
                        openBackupDocument.launch(arrayOf("application/json", "text/json", "text/plain"))
                    },
                    onLoadPersonalPreset = ::loadPersonalPreset,
                    onBack = { finish() },
                )
            }
        }
    }

    private fun exportBackup(uri: Uri) {
        val raw = LauncherLayoutBackup.readRaw(this)
        if (raw.isNullOrBlank()) {
            Toast.makeText(this, R.string.launcher_backup_nothing_to_export, Toast.LENGTH_LONG).show()
            return
        }
        runCatching {
            contentResolver.openOutputStream(uri, "wt")?.use { stream ->
                stream.write(raw.toByteArray(Charsets.UTF_8))
            } ?: throw IOException("Unable to open the selected file")
        }.onSuccess {
            Toast.makeText(this, R.string.launcher_backup_exported, Toast.LENGTH_SHORT).show()
        }.onFailure { error ->
            Toast.makeText(
                this,
                getString(R.string.launcher_backup_failed, error.message ?: error.javaClass.simpleName),
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    private fun importBackup(uri: Uri) {
        val raw = runCatching {
            contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: throw IOException("Unable to read the selected file")
        }.getOrElse { error ->
            Toast.makeText(
                this,
                getString(R.string.launcher_backup_failed, error.message ?: error.javaClass.simpleName),
                Toast.LENGTH_LONG,
            ).show()
            return
        }
        restoreJson(raw)
    }

    private fun loadPersonalPreset() {
        val raw = runCatching {
            assets.open("launcher-personal-layout.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrElse { error ->
            Toast.makeText(
                this,
                getString(R.string.launcher_backup_failed, error.message ?: error.javaClass.simpleName),
                Toast.LENGTH_LONG,
            ).show()
            return
        }
        restoreJson(raw)
    }

    private fun restoreJson(raw: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val installed = packageManager.queryIntentActivities(intent, 0)
                .mapNotNull { info ->
                    val activity = info.activityInfo ?: return@mapNotNull null
                    val packageName = activity.packageName ?: return@mapNotNull null
                    LaunchableAppEntry(
                        packageName = packageName,
                        activityName = activity.name.orEmpty(),
                        label = runCatching { info.loadLabel(packageManager).toString() }
                            .getOrDefault(packageName),
                    )
                }
                .distinctBy { it.packageName }
            val pageCount = WallpaperRepository.getInstance(applicationContext)
                .appState.value.calibration.pageCount.coerceIn(1, 7)
            val restored = LauncherLayoutBackup.decode(
                raw = raw,
                installedApps = installed,
                targetPageCount = pageCount,
            )
            LauncherLayoutBackup.save(this, restored.layout)
            this.putConfig(
                AppConfig.LAUNCHER_HOME_PAGE_INDEX,
                restored.layout.homePageIndex.toString(),
            )
            restored
        }.onSuccess { result ->
            setResult(Activity.RESULT_OK)
            val restoredItemCount =
                result.layout.pages.sumOf { page -> page.count { !it.isSpacer } } +
                    result.layout.dockItems.size
            val message = if (result.missingApps.isEmpty()) {
                getString(R.string.launcher_backup_restored, restoredItemCount)
            } else {
                getString(
                    R.string.launcher_backup_restored_with_missing,
                    restoredItemCount,
                    result.missingApps.size,
                )
            }
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            finish()
        }.onFailure { error ->
            Toast.makeText(
                this,
                getString(R.string.launcher_backup_failed, error.message ?: error.javaClass.simpleName),
                Toast.LENGTH_LONG,
            ).show()
        }
    }
}

@Composable
private fun BackupScreen(
    showDeveloperTools: Boolean,
    onExport: () -> Unit,
    onImport: () -> Unit,
    onLoadPersonalPreset: () -> Unit,
    onBack: () -> Unit,
) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = stringResource(R.string.launcher_backup_title),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = stringResource(R.string.launcher_backup_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.launcher_backup_includes_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(R.string.launcher_backup_includes),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            Button(onClick = onExport, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.launcher_backup_export))
            }
            Button(onClick = onImport, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.launcher_backup_import))
            }
            if (showDeveloperTools) {
                Spacer(Modifier.height(10.dp))
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.launcher_developer_area),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = stringResource(R.string.launcher_developer_area_description),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(onClick = onLoadPersonalPreset, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.launcher_load_personal_preset))
                        }
                    }
                }
            }
            Button(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.compose_back))
            }
        }
    }
}
