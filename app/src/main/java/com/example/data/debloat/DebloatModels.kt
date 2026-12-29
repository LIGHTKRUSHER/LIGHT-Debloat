package com.example.data.debloat

import kotlinx.serialization.Serializable

enum class DebloatRisk {
    RECOMMENDED,
    ADVANCED,
    EXPERT,
    UNSAFE,
    UNKNOWN;

    companion object {
        fun fromUad(raw: String?): DebloatRisk = when (raw?.trim()?.lowercase()) {
            "recommended" -> RECOMMENDED
            "advanced" -> ADVANCED
            "expert" -> EXPERT
            "unsafe" -> UNSAFE
            else -> UNKNOWN
        }
    }
}

enum class DebloatAppState {
    ACTIVE,
    DISABLED,
    UNINSTALLED
}

enum class DebloatActionType {
    UNINSTALL,
    DISABLE,
    ENABLE,
    RESTORE,
    FORCE_STOP
}

data class UadEntry(
    val packageName: String,
    val list: String = "",
    val description: String = "",
    val removal: DebloatRisk = DebloatRisk.UNKNOWN,
    val dependencies: List<String> = emptyList(),
    val neededBy: List<String> = emptyList()
)

data class DebloatApp(
    val packageName: String,
    val label: String,
    val isSystem: Boolean,
    val state: DebloatAppState,
    val uad: UadEntry?,
    val critical: Boolean,
    val criticalReason: String? = null
) {
    val risk: DebloatRisk
        get() = uad?.removal ?: DebloatRisk.UNKNOWN
}

data class DebloatHealth(
    val disabledCritical: List<String> = emptyList(),
    val systemUiRunning: Boolean = true
) {
    val ok: Boolean
        get() = disabledCritical.isEmpty() && systemUiRunning
}

@Serializable
data class DebloatRecord(
    val packageName: String,
    val label: String = "",
    val action: String,
    val timestamp: Long,
    val success: Boolean,
    val detail: String = ""
)

@Serializable
data class DebloatPreset(
    val name: String = "LIGHT Debloat Preset",
    val packages: List<String> = emptyList(),
    val createdAt: Long = 0L
)
