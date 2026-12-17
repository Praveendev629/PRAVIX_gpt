package com.pravix.gpt.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pravix.gpt.ChatViewModel
import com.pravix.gpt.ModelState
import com.pravix.gpt.data.ModelSpec
import com.pravix.gpt.data.ModelTier
import com.pravix.gpt.ui.theme.PravixOk
import com.pravix.gpt.ui.theme.PravixTextDim
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelsScreen(
    vm: ChatViewModel,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit
) {
    val downloads by vm.downloads.collectAsState()
    val modelState by vm.modelState.collectAsState()
    val installedTick by vm.installedTick.collectAsState()
    val recommended = vm.recommendedTier()
    val totalRam = vm.deviceRamBytes()
    val freeRam = vm.freeRamBytes()

    // recompose when installedTick changes
    @Suppress("UNUSED_EXPRESSION")
    installedTick

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) vm.importModel(uri) }

    Scaffold(
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Models", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent
                )
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                DeviceCard(totalRam = totalRam, freeRam = freeRam, recommended = recommended)
            }
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Install from Hugging Face", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.weight(1f))
                    OutlinedButton(onClick = { importLauncher.launch(arrayOf("*/*")) }) {
                        Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Import GGUF")
                    }
                }
            }

            ModelTier.entries.forEach { tier ->
                val specs = com.pravix.gpt.data.ModelCatalog.forTier(tier)
                if (specs.isNotEmpty()) {
                    item(key = "header_$tier") {
                        Column {
                            Text(
                                "${tier.label} · ${tier.ramHint}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            HorizontalDivider(
                                modifier = Modifier.padding(top = 4.dp),
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                    }
                    items(specs, key = { it.id }) { spec ->
                        ModelCard(
                            spec = spec,
                            recommended = spec.tier == recommended,
                            installed = vm.isInstalled(spec),
                            active = (modelState as? ModelState.Ready)?.spec?.id == spec.id,
                            downloading = downloads[spec.id],
                            onDownload = { vm.downloadModel(spec) },
                            onCancel = { vm.cancelDownload(spec) },
                            onUse = { vm.selectModel(spec) },
                            onDelete = { vm.deleteModel(spec) }
                        )
                    }
                }
            }

            item {
                Text(
                    "Everything runs on-device. Models are downloaded once from Hugging Face, " +
                        "then PRAVIX GPT works with no internet connection.",
                    style = MaterialTheme.typography.bodySmall,
                    color = PravixTextDim,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun DeviceCard(totalRam: Long, freeRam: Long, recommended: ModelTier) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Default.PhoneAndroid,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(30.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column {
                Text("This device", style = MaterialTheme.typography.titleMedium)
                Text(
                    "${formatGb(totalRam)} RAM · ${formatGb(freeRam)} free now",
                    style = MaterialTheme.typography.bodySmall,
                    color = PravixTextDim
                )
                Text(
                    "Recommended: ${recommended.label} models",
                    style = MaterialTheme.typography.bodySmall,
                    color = PravixOk
                )
            }
        }
    }
}

@Composable
private fun ModelCard(
    spec: ModelSpec,
    recommended: Boolean,
    installed: Boolean,
    active: Boolean,
    downloading: com.pravix.gpt.DownloadState?,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onUse: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (active) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surface
        ),
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(spec.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        if (recommended) {
                            Spacer(Modifier.width(6.dp))
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    "BEST FIT",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Text(
                        "${spec.family} · ${spec.quantLabel()} · ${spec.prettySize()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = PravixTextDim
                    )
                }
                if (installed) {
                    Icon(
                        Icons.Default.CheckCircle,
                        contentDescription = "Installed",
                        tint = PravixOk,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Text(spec.description, style = MaterialTheme.typography.bodySmall, color = PravixTextDim)

            Spacer(Modifier.height(12.dp))

            when {
                downloading != null && downloading.running -> {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            LinearProgressIndicator(
                                progress = { downloading.fraction },
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                "${formatGb(downloading.downloaded)} / ${formatGb(downloading.total)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = PravixTextDim
                            )
                            IconButton(onClick = onCancel, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Default.Close, contentDescription = "Cancel", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }

                downloading != null && downloading.error != null -> {
                    Column {
                        Text(
                            downloading.error ?: "Download failed",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                        Spacer(Modifier.height(6.dp))
                        Button(onClick = onDownload) { Text("Retry") }
                    }
                }

                installed && active -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Active", color = PravixOk, style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = onDelete) {
                            Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Remove")
                        }
                    }
                }

                installed -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = onUse) { Text("Use this model") }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = onDelete) {
                            Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Remove")
                        }
                    }
                }

                else -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = onDownload) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Download")
                        }
                        Spacer(Modifier.weight(1f))
                        Text(
                            spec.prettySize(),
                            style = MaterialTheme.typography.bodySmall,
                            color = PravixTextDim
                        )
                    }
                }
            }
        }
    }
}

private fun formatGb(bytes: Long): String {
    val gb = bytes / 1024.0 / 1024.0 / 1024.0
    return if (gb >= 1.0) String.format(Locale.US, "%.1f GB", gb)
    else String.format(Locale.US, "%.0f MB", bytes / 1024.0 / 1024.0)
}

private fun ModelSpec.quantLabel(): String =
    if (file.contains("q8_0", ignoreCase = true)) "Q8_0" else "Q4_K_M"
