@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.example.ui.lab

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.debloat.DebloatActionType
import com.example.data.debloat.DebloatApp
import com.example.data.debloat.DebloatAppState
import com.example.data.debloat.DebloatRecord
import com.example.data.debloat.DebloatRisk
import com.example.data.privileged.PrivilegeState
import com.example.data.privileged.PrivilegeTier
import com.example.ui.theme.LocalInstrumentColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DebloaterSection(
    privilege: PrivilegeState,
    viewModel: DebloatViewModel,
    onRequestShizuku: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val instrument = LocalInstrumentColors.current

    var sheetApp by remember { mutableStateOf<DebloatApp?>(null) }
    var confirm by remember { mutableStateOf<Pair<DebloatApp, DebloatActionType>?>(null) }
    var batchConfirm by remember { mutableStateOf<DebloatActionType?>(null) }

    val exportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            val json = viewModel.buildPresetJson()
            val ok = runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray(Charsets.UTF_8)) }
            }.isSuccess
            onShowMessage(
                context.getString(
                    if (ok) R.string.debloat_msg_exported else R.string.debloat_msg_import_failed
                )
            )
        }
    }
    val importLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val text = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            }.getOrNull()
            if (text != null) {
                viewModel.importPresetJson(text)
            } else {
                viewModel.showMessage(context.getString(R.string.debloat_msg_import_failed))
            }
        }
    }

    LaunchedEffect(state.message) {
        state.message?.let { msg ->
            onShowMessage(msg)
            viewModel.clearMessage()
        }
    }

    val filtered = remember(state.apps, state.query, state.riskFilter, state.stateFilter) {
        state.apps.asSequence()
            .filter { app ->
                val q = state.query.trim()
                (q.isEmpty() || app.label.contains(q, ignoreCase = true) ||
                    app.packageName.contains(q, ignoreCase = true))
            }
            .filter { app -> state.riskFilter == null || app.risk == state.riskFilter }
            .filter { app -> state.stateFilter == null || app.state == state.stateFilter }
            .sortedWith(
                compareBy<DebloatApp>(
                    { it.state.ordinal },
                    { riskOrder(it.risk) },
                    { it.label.lowercase() }
                )
            )
            .toList()
    }

    val activeCount = state.apps.count { it.state == DebloatAppState.ACTIVE }
    val disabledCount = state.apps.count { it.state == DebloatAppState.DISABLED }
    val uninstalledCount = state.apps.count { it.state == DebloatAppState.UNINSTALLED }

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                DebloatHeaderCard(
                    privilege = privilege,
                    loading = state.loading,
                    activeCount = activeCount,
                    disabledCount = disabledCount,
                    uninstalledCount = uninstalledCount,
                    selectedCount = state.selected.size,
                    onRequestShizuku = onRequestShizuku,
                    onRefresh = { viewModel.refresh(forceUad = false) }
                )
            }

            state.health?.let { health ->
                item {
                    HealthCard(
                        health = health,
                        onCheck = viewModel::checkHealth
                    )
                }
            }

            item {
                PresetCard(
                    uadSource = state.uadSource,
                    uadCount = state.uadCount,
                    loading = state.loading,
                    selectedCount = state.selected.size,
                    onSelectSafe = { viewModel.selectPreset(false) },
                    onSelectAggressive = { viewModel.selectPreset(true) },
                    onRefreshUad = { viewModel.refresh(forceUad = true) },
                    onExport = {
                        if (state.selected.isEmpty()) {
                            viewModel.showMessage(context.getString(R.string.debloat_msg_export_empty))
                        } else {
                            exportLauncher.launch("light-debloat-preset.json")
                        }
                    },
                    onImport = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }
                )
            }

            if (state.busy) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, instrument.photonAmber.copy(alpha = 0.5f))
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.debloat_batch_progress, state.progressDone, state.progressTotal),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            val progress = if (state.progressTotal > 0) {
                                state.progressDone.toFloat() / state.progressTotal.toFloat()
                            } else 0f
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (state.progressLabel.isNotBlank()) {
                                Text(
                                    text = state.progressLabel,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            if (state.selected.isNotEmpty() && !state.busy) {
                item {
                    SelectedBar(
                        selectedCount = state.selected.size,
                        onDisable = { batchConfirm = DebloatActionType.DISABLE },
                        onUninstall = { batchConfirm = DebloatActionType.UNINSTALL },
                        onClear = viewModel::clearSelection
                    )
                }
            }

            item {
                OutlinedTextField(
                    value = state.query,
                    onValueChange = viewModel::updateQuery,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (state.query.isNotEmpty()) {
                            IconButton(onClick = { viewModel.updateQuery("") }) {
                                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.debloat_btn_clear))
                            }
                        }
                    },
                    placeholder = { Text(stringResource(R.string.debloat_search_hint)) }
                )
            }

            item {
                RiskFilterRow(
                    selected = state.riskFilter,
                    onSelect = viewModel::setRiskFilter
                )
            }

            item {
                StateFilterRow(
                    selected = state.stateFilter,
                    onSelect = viewModel::setStateFilter
                )
            }

            if (state.loading && state.apps.isEmpty()) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(stringResource(R.string.debloat_loading))
                    }
                }
            } else if (filtered.isEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.debloat_no_results),
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            items(filtered, key = { it.packageName }) { app ->
                DebloatAppRow(
                    app = app,
                    checked = app.packageName in state.selected,
                    onToggle = { viewModel.toggleSelected(app.packageName) },
                    onClick = { sheetApp = app }
                )
            }

            item {
                HistoryCard(
                    records = state.history,
                    onRestoreRecord = viewModel::restoreRecord,
                    onRestoreAll = viewModel::restoreAll,
                    onClear = viewModel::clearHistory
                )
            }
        }
    }

    val liveSheetApp = sheetApp?.let { chosen ->
        state.apps.firstOrNull { it.packageName == chosen.packageName } ?: chosen
    }
    if (liveSheetApp != null) {
        ModalBottomSheet(
            onDismissRequest = { sheetApp = null },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        ) {
            DebloatActionSheet(
                app = liveSheetApp,
                onDismiss = { sheetApp = null },
                onAction = { action -> confirm = liveSheetApp to action }
            )
        }
    }

    confirm?.let { (app, action) ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(stringResource(R.string.debloat_confirm_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(confirmMessage(app, action))
                    if (app.risk == DebloatRisk.ADVANCED || app.risk == DebloatRisk.EXPERT) {
                        Text(
                            text = stringResource(R.string.debloat_confirm_risk_high),
                            color = instrument.photonAmber,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirm = null
                        sheetApp = null
                        viewModel.runSingle(app, action)
                    },
                    colors = if (action == DebloatActionType.UNINSTALL) {
                        ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    } else ButtonDefaults.buttonColors()
                ) {
                    Text(stringResource(R.string.debloat_confirm_run))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirm = null }) {
                    Text(stringResource(R.string.debloat_action_cancel))
                }
            }
        )
    }

    batchConfirm?.let { action ->
        AlertDialog(
            onDismissRequest = { batchConfirm = null },
            title = { Text(stringResource(R.string.debloat_confirm_title)) },
            text = {
                Text(
                    stringResource(
                        if (action == DebloatActionType.DISABLE) {
                            R.string.debloat_confirm_disable_batch
                        } else {
                            R.string.debloat_confirm_uninstall_batch
                        },
                        state.selected.size
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val act = action
                        batchConfirm = null
                        viewModel.batchApply(act)
                    },
                    colors = if (action == DebloatActionType.UNINSTALL) {
                        ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    } else ButtonDefaults.buttonColors()
                ) {
                    Text(stringResource(R.string.debloat_confirm_run))
                }
            },
            dismissButton = {
                TextButton(onClick = { batchConfirm = null }) {
                    Text(stringResource(R.string.debloat_action_cancel))
                }
            }
        )
    }

    state.pendingFallback?.let { failed ->
        AlertDialog(
            onDismissRequest = viewModel::dismissFallback,
            title = { Text(stringResource(R.string.debloat_fallback_title)) },
            text = { Text(stringResource(R.string.debloat_fallback_msg, failed.label)) },
            confirmButton = {
                Button(onClick = viewModel::disableFallback) {
                    Text(stringResource(R.string.debloat_fallback_yes))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissFallback) {
                    Text(stringResource(R.string.debloat_fallback_no))
                }
            }
        )
    }
}

@Composable
private fun DebloatHeaderCard(
    privilege: PrivilegeState,
    loading: Boolean,
    activeCount: Int,
    disabledCount: Int,
    uninstalledCount: Int,
    selectedCount: Int,
    onRequestShizuku: () -> Unit,
    onRefresh: () -> Unit
) {
    val instrument = LocalInstrumentColors.current
    val ready = privilege.tier == PrivilegeTier.ROOT_READY || privilege.tier == PrivilegeTier.SHIZUKU_READY
    val statusColor = when (privilege.tier) {
        PrivilegeTier.ROOT_READY, PrivilegeTier.SHIZUKU_READY -> instrument.emeraldLock
        PrivilegeTier.SHIZUKU_PERMISSION_REQUIRED -> instrument.photonAmber
        PrivilegeTier.STANDARD -> MaterialTheme.colorScheme.error
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.55f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Filled.DeleteSweep, contentDescription = null, tint = statusColor)
                    Column {
                        Text(
                            text = stringResource(R.string.debloat_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = stringResource(R.string.debloat_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = onRefresh, enabled = !loading) {
                    if (loading) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.debloat_btn_refresh))
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.Security, contentDescription = null, modifier = Modifier.size(16.dp), tint = statusColor)
                Text(
                    text = when (privilege.tier) {
                        PrivilegeTier.ROOT_READY -> stringResource(R.string.wb_tier_root)
                        PrivilegeTier.SHIZUKU_READY -> stringResource(R.string.wb_tier_shizuku)
                        PrivilegeTier.SHIZUKU_PERMISSION_REQUIRED -> stringResource(R.string.debloat_need_privilege)
                        PrivilegeTier.STANDARD -> stringResource(R.string.debloat_need_privilege)
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = statusColor,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                if (!ready) {
                    OutlinedButton(onClick = onRequestShizuku) {
                        Text(stringResource(R.string.wb_grant_shizuku))
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatBox(
                    modifier = Modifier.weight(1f),
                    value = activeCount.toString(),
                    label = stringResource(R.string.debloat_stat_active)
                )
                StatBox(
                    modifier = Modifier.weight(1f),
                    value = disabledCount.toString(),
                    label = stringResource(R.string.debloat_stat_disabled)
                )
                StatBox(
                    modifier = Modifier.weight(1f),
                    value = uninstalledCount.toString(),
                    label = stringResource(R.string.debloat_stat_uninstalled)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatBox(
                    modifier = Modifier.weight(1f),
                    value = selectedCount.toString(),
                    label = stringResource(R.string.debloat_stat_selected)
                )
                StatBox(
                    modifier = Modifier.weight(1f),
                    value = stringResource(R.string.debloat_saved_ram_value, (disabledCount + uninstalledCount) * 30),
                    label = stringResource(R.string.debloat_saved_ram_note)
                )
            }
        }
    }
}

@Composable
private fun StatBox(modifier: Modifier = Modifier, value: String, label: String) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        shape = RoundedCornerShape(10.dp)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun HealthCard(health: com.example.data.debloat.DebloatHealth, onCheck: () -> Unit) {
    val instrument = LocalInstrumentColors.current
    val color = if (health.ok) instrument.emeraldLock else MaterialTheme.colorScheme.error
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, color.copy(alpha = 0.5f))
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (health.ok) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                contentDescription = null,
                tint = color
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.debloat_health_title),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                if (health.ok) {
                    Text(
                        text = stringResource(R.string.debloat_health_ok),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    if (health.disabledCritical.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.debloat_health_issue_disabled, health.disabledCritical.joinToString(", ")),
                            style = MaterialTheme.typography.bodySmall,
                            color = color
                        )
                    }
                    if (!health.systemUiRunning) {
                        Text(
                            text = stringResource(R.string.debloat_health_systemui_down),
                            style = MaterialTheme.typography.bodySmall,
                            color = color
                        )
                    }
                }
            }
            TextButton(onClick = onCheck) {
                Text(stringResource(R.string.debloat_health_check))
            }
        }
    }
}

@Composable
private fun PresetCard(
    uadSource: String,
    uadCount: Int,
    loading: Boolean,
    selectedCount: Int,
    onSelectSafe: () -> Unit,
    onSelectAggressive: () -> Unit,
    onRefreshUad: () -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.debloat_preset_title),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(onClick = onSelectSafe, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.debloat_preset_safe), maxLines = 2)
                }
                OutlinedButton(onClick = onSelectAggressive, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.debloat_preset_aggressive), maxLines = 2)
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(onClick = onExport, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.debloat_preset_export), maxLines = 1)
                }
                OutlinedButton(onClick = onImport, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.debloat_preset_import), maxLines = 1)
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val sourceLabel = when (uadSource) {
                    "online" -> stringResource(R.string.debloat_uad_source_online)
                    "cache" -> stringResource(R.string.debloat_uad_source_cache)
                    "bundled" -> stringResource(R.string.debloat_uad_source_bundled)
                    else -> stringResource(R.string.debloat_uad_source_bundled)
                }
                Text(
                    text = stringResource(R.string.debloat_uad_loaded, sourceLabel, uadCount),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onRefreshUad, enabled = !loading) {
                    Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.debloat_uad_refresh))
                }
            }
            if (selectedCount > 0) {
                Text(
                    text = stringResource(R.string.debloat_selected_count, selectedCount),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun SelectedBar(
    selectedCount: Int,
    onDisable: () -> Unit,
    onUninstall: () -> Unit,
    onClear: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.debloat_selected_count, selectedCount),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(onClick = onDisable, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.Block, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.debloat_btn_disable))
                }
                OutlinedButton(
                    onClick = onUninstall,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.debloat_btn_uninstall))
                }
            }
            TextButton(onClick = onClear, modifier = Modifier.align(Alignment.Start)) {
                Text(stringResource(R.string.debloat_btn_clear))
            }
        }
    }
}

@Composable
private fun RiskFilterRow(selected: DebloatRisk?, onSelect: (DebloatRisk?) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FilterChip(
            selected = selected == null,
            onClick = { onSelect(null) },
            label = { Text(stringResource(R.string.debloat_filter_all)) }
        )
        DebloatRisk.entries.forEach { risk ->
            FilterChip(
                selected = selected == risk,
                onClick = { onSelect(if (selected == risk) null else risk) },
                label = { Text(riskLabel(risk)) }
            )
        }
    }
}

@Composable
private fun StateFilterRow(selected: DebloatAppState?, onSelect: (DebloatAppState?) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FilterChip(
            selected = selected == null,
            onClick = { onSelect(null) },
            label = { Text(stringResource(R.string.debloat_filter_all)) }
        )
        DebloatAppState.entries.forEach { appState ->
            FilterChip(
                selected = selected == appState,
                onClick = { onSelect(if (selected == appState) null else appState) },
                label = { Text(stateLabel(appState)) }
            )
        }
    }
}

@Composable
private fun DebloatAppRow(
    app: DebloatApp,
    checked: Boolean,
    onToggle: () -> Unit,
    onClick: () -> Unit
) {
    val instrument = LocalInstrumentColors.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = if (checked) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f))
        } else {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = checked,
                onCheckedChange = { onToggle() },
                enabled = !app.critical && app.state == DebloatAppState.ACTIVE
            )
            AppIcon(packageName = app.packageName, size = 40)
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = app.label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = app.packageName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RiskBadge(app.risk)
                    if (app.state != DebloatAppState.ACTIVE) {
                        BadgeChip(
                            text = stateLabel(app.state),
                            color = if (app.state == DebloatAppState.DISABLED) instrument.photonAmber else Color(0xFF00E5FF)
                        )
                    }
                    if (app.critical) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            Icon(
                                Icons.Filled.Lock,
                                contentDescription = null,
                                modifier = Modifier.size(12.dp),
                                tint = MaterialTheme.colorScheme.error
                            )
                            Text(
                                text = stringResource(R.string.debloat_badge_critical),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppIcon(packageName: String, size: Int) {
    val context = LocalContext.current
    val bitmap = remember(packageName) {
        runCatching {
            context.packageManager.getApplicationIcon(packageName).toBitmap(96, 96).asImageBitmap()
        }.getOrNull()
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            modifier = Modifier.size(size.dp).clip(RoundedCornerShape(10.dp))
        )
    } else {
        Box(
            modifier = Modifier
                .size(size.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Filled.Android, contentDescription = null, modifier = Modifier.size((size * 0.55f).dp))
        }
    }
}

@Composable
private fun RiskBadge(risk: DebloatRisk) {
    val instrument = LocalInstrumentColors.current
    val color = when (risk) {
        DebloatRisk.RECOMMENDED -> instrument.emeraldLock
        DebloatRisk.ADVANCED, DebloatRisk.EXPERT -> instrument.photonAmber
        DebloatRisk.UNSAFE -> MaterialTheme.colorScheme.error
        DebloatRisk.UNKNOWN -> MaterialTheme.colorScheme.secondary
    }
    BadgeChip(text = riskLabel(risk), color = color)
}

@Composable
private fun BadgeChip(text: String, color: Color) {
    Surface(
        color = color.copy(alpha = 0.16f),
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, color.copy(alpha = 0.45f))
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = color,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DebloatActionSheet(
    app: DebloatApp,
    onDismiss: () -> Unit,
    onAction: (DebloatActionType) -> Unit
) {
    val instrument = LocalInstrumentColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp)
            .padding(bottom = 26.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppIcon(packageName = app.packageName, size = 48)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app.label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = app.packageName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    RiskBadge(app.risk)
                    BadgeChip(text = stateLabel(app.state), color = instrument.photonAmber)
                }
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.debloat_action_cancel))
            }
        }

        HorizontalDivider()

        if (app.critical) {
            Surface(
                color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f))
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Filled.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Text(
                        text = stringResource(
                            R.string.debloat_sheet_critical_block,
                            criticalReasonLabel(app.criticalReason)
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        if (app.uad != null && app.uad.description.isNotBlank()) {
            Text(
                text = stringResource(R.string.debloat_sheet_details),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = app.uad.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Text(
                text = stringResource(R.string.debloat_sheet_no_uad),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (app.uad != null && app.uad.neededBy.isNotEmpty()) {
            Text(
                text = stringResource(R.string.debloat_sheet_needed_by, app.uad.neededBy.joinToString(", ")),
                style = MaterialTheme.typography.bodySmall,
                color = instrument.photonAmber,
                fontWeight = FontWeight.SemiBold
            )
        }
        if (app.uad != null && app.uad.dependencies.isNotEmpty()) {
            Text(
                text = stringResource(R.string.debloat_sheet_depends, app.uad.dependencies.joinToString(", ")),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        HorizontalDivider()

        Text(
            text = stringResource(R.string.debloat_sheet_actions),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold
        )

        val canDestructive = !app.critical && app.state == DebloatAppState.ACTIVE
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { onAction(DebloatActionType.DISABLE) },
                enabled = canDestructive,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Filled.Block, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.debloat_action_disable))
            }
            Button(
                onClick = { onAction(DebloatActionType.UNINSTALL) },
                enabled = canDestructive,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                )
            ) {
                Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.debloat_action_uninstall))
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { onAction(DebloatActionType.ENABLE) },
                enabled = app.state == DebloatAppState.DISABLED,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Filled.Replay, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.debloat_action_enable))
            }
            OutlinedButton(
                onClick = { onAction(DebloatActionType.RESTORE) },
                enabled = app.state == DebloatAppState.UNINSTALLED,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Filled.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.debloat_action_restore))
            }
        }
        OutlinedButton(
            onClick = { onAction(DebloatActionType.FORCE_STOP) },
            enabled = !app.critical && app.state == DebloatAppState.ACTIVE,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Filled.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.debloat_action_force_stop))
        }
    }
}

@Composable
private fun HistoryCard(
    records: List<DebloatRecord>,
    onRestoreRecord: (DebloatRecord) -> Unit,
    onRestoreAll: () -> Unit,
    onClear: () -> Unit
) {
    val formatter = remember { SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()) }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.debloat_history_title),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onRestoreAll) {
                        Text(stringResource(R.string.debloat_history_restore_all))
                    }
                    IconButton(onClick = onClear, enabled = records.isNotEmpty()) {
                        Icon(Icons.Filled.DeleteSweep, contentDescription = stringResource(R.string.debloat_history_clear))
                    }
                }
            }
            if (records.isEmpty()) {
                Text(
                    text = stringResource(R.string.debloat_history_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                records.take(10).forEach { record ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (record.success) Icons.Filled.CheckCircle else Icons.Filled.Error,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = if (record.success) LocalInstrumentColors.current.emeraldLock else MaterialTheme.colorScheme.error
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = record.label.ifBlank { record.packageName },
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${actionLabel(record.action)} • ${formatter.format(Date(record.timestamp))}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (record.success && record.action in setOf("UNINSTALL", "DISABLE", "ENABLE", "RESTORE")) {
                            TextButton(onClick = { onRestoreRecord(record) }) {
                                Text(stringResource(R.string.debloat_history_restore))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun confirmMessage(app: DebloatApp, action: DebloatActionType): String = when (action) {
    DebloatActionType.UNINSTALL -> stringResource(R.string.debloat_confirm_uninstall_msg, app.label, app.packageName)
    DebloatActionType.DISABLE -> stringResource(R.string.debloat_confirm_disable_msg, app.label, app.packageName)
    DebloatActionType.ENABLE -> stringResource(R.string.debloat_confirm_enable_msg, app.label)
    DebloatActionType.RESTORE -> stringResource(R.string.debloat_confirm_restore_msg, app.label)
    DebloatActionType.FORCE_STOP -> stringResource(R.string.debloat_confirm_force_stop_msg, app.label)
}

@Composable
private fun riskLabel(risk: DebloatRisk): String = when (risk) {
    DebloatRisk.RECOMMENDED -> stringResource(R.string.debloat_risk_recommended)
    DebloatRisk.ADVANCED -> stringResource(R.string.debloat_risk_advanced)
    DebloatRisk.EXPERT -> stringResource(R.string.debloat_risk_expert)
    DebloatRisk.UNSAFE -> stringResource(R.string.debloat_risk_unsafe)
    DebloatRisk.UNKNOWN -> stringResource(R.string.debloat_risk_unknown)
}

@Composable
private fun stateLabel(state: DebloatAppState): String = when (state) {
    DebloatAppState.ACTIVE -> stringResource(R.string.debloat_state_active)
    DebloatAppState.DISABLED -> stringResource(R.string.debloat_state_disabled)
    DebloatAppState.UNINSTALLED -> stringResource(R.string.debloat_state_uninstalled)
}

@Composable
private fun actionLabel(action: String): String = when (action) {
    "UNINSTALL" -> stringResource(R.string.debloat_action_uninstall)
    "DISABLE" -> stringResource(R.string.debloat_action_disable)
    "ENABLE" -> stringResource(R.string.debloat_action_enable)
    "RESTORE" -> stringResource(R.string.debloat_action_restore)
    "FORCE_STOP" -> stringResource(R.string.debloat_action_force_stop)
    else -> action
}

@Composable
private fun criticalReasonLabel(reason: String?): String = when (reason) {
    "launcher" -> stringResource(R.string.debloat_critical_launcher)
    "ime" -> stringResource(R.string.debloat_critical_ime)
    "self" -> stringResource(R.string.debloat_critical_self)
    "bridge" -> stringResource(R.string.debloat_critical_bridge)
    else -> stringResource(R.string.debloat_critical_core)
}

private fun riskOrder(risk: DebloatRisk): Int = when (risk) {
    DebloatRisk.RECOMMENDED -> 0
    DebloatRisk.ADVANCED -> 1
    DebloatRisk.EXPERT -> 2
    DebloatRisk.UNKNOWN -> 3
    DebloatRisk.UNSAFE -> 4
}
