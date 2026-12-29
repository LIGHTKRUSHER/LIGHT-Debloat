package com.example.ui.lab

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.data.debloat.DebloatActionType
import com.example.data.debloat.DebloatApp
import com.example.data.debloat.DebloatAppState
import com.example.data.debloat.DebloatHealth
import com.example.data.debloat.DebloatRecord
import com.example.data.debloat.DebloatRepository
import com.example.data.debloat.DebloatRisk
import com.example.data.debloat.UadEntry
import com.example.data.debloat.UadRepository
import com.example.data.privileged.PrivilegeManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DebloatUiState(
    val loading: Boolean = false,
    val apps: List<DebloatApp> = emptyList(),
    val query: String = "",
    val riskFilter: DebloatRisk? = null,
    val stateFilter: DebloatAppState? = null,
    val selected: Set<String> = emptySet(),
    val busy: Boolean = false,
    val progressDone: Int = 0,
    val progressTotal: Int = 0,
    val progressLabel: String = "",
    val history: List<DebloatRecord> = emptyList(),
    val uadSource: String = "",
    val uadCount: Int = 0,
    val health: DebloatHealth? = null,
    val pendingFallback: DebloatApp? = null,
    val message: String? = null
)

class DebloatViewModel(application: Application) : AndroidViewModel(application) {

    private val uadRepo = UadRepository(application)
    private val repo = DebloatRepository(application)
    private var privilegeManager: PrivilegeManager? = null
    private var uadEntries: Map<String, UadEntry> = emptyMap()

    private val _uiState = MutableStateFlow(DebloatUiState(history = repo.loadHistory()))
    val uiState: StateFlow<DebloatUiState> = _uiState.asStateFlow()

    fun attachPrivilegeManager(manager: PrivilegeManager) {
        privilegeManager = manager
        if (uadEntries.isEmpty() && !_uiState.value.loading) {
            refresh(forceUad = false)
        }
    }

    fun updateQuery(query: String) {
        _uiState.update { it.copy(query = query) }
    }

    fun setRiskFilter(risk: DebloatRisk?) {
        _uiState.update { it.copy(riskFilter = risk) }
    }

    fun setStateFilter(state: DebloatAppState?) {
        _uiState.update { it.copy(stateFilter = state) }
    }

    fun toggleSelected(packageName: String) {
        _uiState.update { state ->
            val app = state.apps.firstOrNull { it.packageName == packageName } ?: return@update state
            if (app.critical || app.state != DebloatAppState.ACTIVE) return@update state
            val next = state.selected.toMutableSet()
            if (!next.add(packageName)) next.remove(packageName)
            state.copy(selected = next)
        }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selected = emptySet()) }
    }

    fun selectPreset(aggressive: Boolean) {
        _uiState.update { state ->
            val target = state.apps.asSequence()
                .filter { it.state == DebloatAppState.ACTIVE && !it.critical }
                .filter { app ->
                    val risk = app.uad?.removal ?: DebloatRisk.UNKNOWN
                    if (aggressive) {
                        risk == DebloatRisk.RECOMMENDED || risk == DebloatRisk.ADVANCED
                    } else {
                        risk == DebloatRisk.RECOMMENDED
                    }
                }
                .map { it.packageName }
                .toSet()
            state.copy(selected = target, message = null)
        }
    }

    fun refresh(forceUad: Boolean = false) {
        val mgr = privilegeManager ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(loading = true) }
            val uadResult = if (forceUad || uadEntries.isEmpty()) uadRepo.load(forceUad) else null
            if (uadResult != null) {
                uadEntries = uadResult.entries
            }
            val apps = runCatching { repo.scan(mgr, uadEntries) }.getOrElse { emptyList() }
            val critical = apps.filter { it.critical }.map { it.packageName }.toSet()
            val health = runCatching { repo.healthCheck(mgr, critical) }.getOrNull()
            val source = when {
                uadResult != null -> uadResult.source
                _uiState.value.uadSource.isNotEmpty() -> _uiState.value.uadSource
                else -> ""
            }
            _uiState.update { state ->
                val activePkgs = apps.filter { it.state == DebloatAppState.ACTIVE && !it.critical }
                    .map { it.packageName }.toSet()
                state.copy(
                    loading = false,
                    apps = apps,
                    uadSource = source,
                    uadCount = uadEntries.size,
                    health = health,
                    selected = state.selected.intersect(activePkgs)
                )
            }
        }
    }

    private suspend fun refreshInternal(mgr: PrivilegeManager) {
        val apps = runCatching { repo.scan(mgr, uadEntries) }.getOrElse { emptyList() }
        val critical = apps.filter { it.critical }.map { it.packageName }.toSet()
        val health = runCatching { repo.healthCheck(mgr, critical) }.getOrNull()
        _uiState.update { state ->
            state.copy(apps = apps, health = health)
        }
    }

    fun runSingle(app: DebloatApp, action: DebloatActionType) {
        val mgr = privilegeManager ?: return
        if (app.critical && action != DebloatActionType.FORCE_STOP) {
            setMessage(app.getStringSafe(R.string.debloat_msg_critical_block))
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    busy = true,
                    progressDone = 0,
                    progressTotal = 1,
                    progressLabel = app.label
                )
            }
            val res = repo.executeAction(mgr, app.packageName, action)
            val history = repo.addRecord(
                DebloatRecord(
                    packageName = app.packageName,
                    label = app.label,
                    action = action.name,
                    timestamp = System.currentTimeMillis(),
                    success = res.success,
                    detail = res.output.take(180)
                )
            )
            _uiState.update { state ->
                state.copy(
                    busy = false,
                    progressDone = 1,
                    progressLabel = "",
                    history = history,
                    pendingFallback = if (action == DebloatActionType.UNINSTALL && !res.success) app else state.pendingFallback,
                    message = if (res.success) {
                        app.getStringSafe(R.string.debloat_msg_action_success, app.label)
                    } else {
                        app.getStringSafe(R.string.debloat_msg_action_failed, app.label)
                    }
                )
            }
            refreshInternal(mgr)
        }
    }

    fun batchApply(action: DebloatActionType) {
        val mgr = privilegeManager ?: return
        val state = _uiState.value
        val targets = state.apps.filter {
            it.packageName in state.selected && !it.critical && it.state == DebloatAppState.ACTIVE
        }
        if (targets.isEmpty()) {
            setMessage(getApplication<Application>().getString(R.string.debloat_msg_no_selection))
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(busy = true, progressDone = 0, progressTotal = targets.size, progressLabel = "")
            }
            var history = _uiState.value.history
            var failedUninstall: DebloatApp? = null
            var successCount = 0
            for ((index, app) in targets.withIndex()) {
                _uiState.update { it.copy(progressDone = index, progressLabel = app.label) }
                val res = repo.executeAction(mgr, app.packageName, action)
                if (res.success) successCount++
                if (action == DebloatActionType.UNINSTALL && !res.success && failedUninstall == null) {
                    failedUninstall = app
                }
                history = repo.addRecord(
                    DebloatRecord(
                        packageName = app.packageName,
                        label = app.label,
                        action = action.name,
                        timestamp = System.currentTimeMillis(),
                        success = res.success,
                        detail = res.output.take(180)
                    )
                )
            }
            _uiState.update { stateUi ->
                stateUi.copy(
                    busy = false,
                    progressDone = targets.size,
                    progressLabel = "",
                    history = history,
                    pendingFallback = failedUninstall,
                    selected = emptySet(),
                    message = getApplication<Application>()
                        .getString(R.string.debloat_msg_batch_done, successCount)
                )
            }
            refreshInternal(mgr)
        }
    }

    fun dismissFallback() {
        _uiState.update { it.copy(pendingFallback = null) }
    }

    fun disableFallback() {
        val app = _uiState.value.pendingFallback ?: return
        _uiState.update { it.copy(pendingFallback = null) }
        runSingle(app, DebloatActionType.DISABLE)
    }

    fun restoreAll() {
        val mgr = privilegeManager ?: return
        val targets = _uiState.value.apps.filter { it.state != DebloatAppState.ACTIVE }
        if (targets.isEmpty()) {
            setMessage(getApplication<Application>().getString(R.string.debloat_msg_nothing_restore))
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(busy = true, progressDone = 0, progressTotal = targets.size, progressLabel = "")
            }
            var history = _uiState.value.history
            var successCount = 0
            for ((index, app) in targets.withIndex()) {
                _uiState.update { it.copy(progressDone = index, progressLabel = app.label) }
                val action = if (app.state == DebloatAppState.DISABLED) {
                    DebloatActionType.ENABLE
                } else {
                    DebloatActionType.RESTORE
                }
                val res = repo.executeAction(mgr, app.packageName, action)
                if (res.success) successCount++
                history = repo.addRecord(
                    DebloatRecord(
                        packageName = app.packageName,
                        label = app.label,
                        action = action.name,
                        timestamp = System.currentTimeMillis(),
                        success = res.success,
                        detail = res.output.take(180)
                    )
                )
            }
            _uiState.update { stateUi ->
                stateUi.copy(
                    busy = false,
                    progressDone = targets.size,
                    progressLabel = "",
                    history = history,
                    message = getApplication<Application>()
                        .getString(R.string.debloat_msg_batch_done, successCount)
                )
            }
            refreshInternal(mgr)
        }
    }

    fun restoreRecord(record: DebloatRecord) {
        val mgr = privilegeManager ?: return
        val app = _uiState.value.apps.firstOrNull { it.packageName == record.packageName }
        if (app != null && app.critical) {
            setMessage(app.getStringSafe(R.string.debloat_msg_critical_block))
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(busy = true, progressDone = 0, progressTotal = 1, progressLabel = record.label.ifBlank { record.packageName })
            }
            val action = if (app?.state == DebloatAppState.DISABLED) DebloatActionType.ENABLE else DebloatActionType.RESTORE
            val res = repo.executeAction(mgr, record.packageName, action)
            val history = repo.addRecord(
                DebloatRecord(
                    packageName = record.packageName,
                    label = record.label,
                    action = action.name,
                    timestamp = System.currentTimeMillis(),
                    success = res.success,
                    detail = res.output.take(180)
                )
            )
            _uiState.update { stateUi ->
                stateUi.copy(
                    busy = false,
                    progressDone = 1,
                    progressLabel = "",
                    history = history,
                    message = if (res.success) {
                        stateUi.apps.firstOrNull()?.getStringSafe(R.string.debloat_msg_action_success, record.label.ifBlank { record.packageName })
                            ?: getApplication<Application>().getString(R.string.debloat_msg_action_success, record.label.ifBlank { record.packageName })
                    } else {
                        getApplication<Application>().getString(R.string.debloat_msg_action_failed, record.label.ifBlank { record.packageName })
                    }
                )
            }
            refreshInternal(mgr)
        }
    }

    fun clearHistory() {
        _uiState.update { it.copy(history = repo.clearHistory()) }
    }

    fun checkHealth() {
        val mgr = privilegeManager ?: return
        viewModelScope.launch {
            val critical = _uiState.value.apps.filter { it.critical }.map { it.packageName }.toSet()
            val health = repo.healthCheck(mgr, critical)
            _uiState.update {
                it.copy(
                    health = health,
                    message = getApplication<Application>().getString(R.string.debloat_msg_health_checked)
                )
            }
        }
    }

    fun buildPresetJson(): String = repo.exportPreset(_uiState.value.selected.toList())

    fun importPresetJson(text: String) {
        val parsed = runCatching { repo.parsePreset(text) }.getOrNull()
        if (parsed == null) {
            _uiState.update {
                it.copy(message = getApplication<Application>().getString(R.string.debloat_msg_import_failed))
            }
            return
        }
        val state = _uiState.value
        val eligible = state.apps.filter {
            it.packageName in parsed && !it.critical && it.state == DebloatAppState.ACTIVE
        }.map { it.packageName }.toSet()
        _uiState.update {
            it.copy(
                selected = eligible,
                message = getApplication<Application>().getString(R.string.debloat_msg_imported, eligible.size)
            )
        }
    }

    fun showMessage(text: String) {
        _uiState.update { it.copy(message = text) }
    }

    fun clearMessage() {
        _uiState.update { it.copy(message = null) }
    }

    private fun setMessage(text: String) {
        _uiState.update { it.copy(message = text) }
    }

    private fun DebloatApp.getStringSafe(resId: Int, vararg args: Any): String =
        getApplication<Application>().getString(resId, *args)
}
