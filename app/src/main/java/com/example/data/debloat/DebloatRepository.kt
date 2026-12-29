package com.example.data.debloat

import android.content.Context
import android.content.pm.PackageManager
import com.example.data.privileged.PrivilegeManager
import com.example.data.privileged.ShellExecutionResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class DebloatRepository(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadHistory(): List<DebloatRecord> {
        val raw = prefs.getString(KEY_HISTORY, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<DebloatRecord>>(raw) }.getOrElse { emptyList() }
    }

    fun addRecord(record: DebloatRecord): List<DebloatRecord> {
        val updated = (listOf(record) + loadHistory()).take(MAX_HISTORY)
        runCatching { prefs.edit().putString(KEY_HISTORY, json.encodeToString(updated)).apply() }
        return updated
    }

    fun clearHistory(): List<DebloatRecord> {
        prefs.edit().remove(KEY_HISTORY).apply()
        return emptyList()
    }

    fun exportPreset(packages: List<String>): String = json.encodeToString(
        DebloatPreset(packages = packages.distinct(), createdAt = System.currentTimeMillis())
    )

    fun parsePreset(text: String): List<String> {
        val preset = json.decodeFromString<DebloatPreset>(text)
        return preset.packages.filter { it.matches(PACKAGE_REGEX) }.distinct()
    }

    private data class ShellState(
        val installed: Set<String>,
        val system: Set<String>,
        val disabled: Set<String>,
        val allKnown: Set<String>
    )

    suspend fun scan(privilege: PrivilegeManager, uad: Map<String, UadEntry>): List<DebloatApp> =
        withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val shell = queryShellState(privilege)
            val installed: Set<String>
            val system: Set<String>
            val disabled: Set<String>
            val allKnown: Set<String>
            if (shell != null) {
                installed = shell.installed
                system = shell.system
                disabled = shell.disabled
                allKnown = shell.allKnown
            } else {
                val infos = runCatching { pm.getInstalledApplications(0) }.getOrElse { emptyList() }
                installed = infos.map { it.packageName }.toSet()
                system = infos.filter { (it.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0 }
                    .map { it.packageName }.toSet()
                disabled = infos.filter { !it.enabled }.map { it.packageName }.toSet()
                allKnown = installed
            }

            val criticalMap = HashMap<String, String>()
            for (pkg in ALWAYS_CRITICAL) criticalMap[pkg] = "core"
            criticalMap[context.packageName] = "self"
            for (pkg in installed) {
                val lower = pkg.lowercase()
                if (lower.contains("axeron") || lower.contains("shizuku") || lower.contains("rikka")) {
                    if (pkg != context.packageName) criticalMap[pkg] = "bridge"
                }
            }
            for ((pkg, reason) in queryDynamicCritical(privilege)) criticalMap[pkg] = reason

            val packages = (installed + allKnown).toSortedSet()
            val apps = ArrayList<DebloatApp>(packages.size)
            for (pkg in packages) {
                val state = when {
                    pkg in installed && pkg in disabled -> DebloatAppState.DISABLED
                    pkg in installed -> DebloatAppState.ACTIVE
                    pkg in allKnown -> DebloatAppState.UNINSTALLED
                    else -> DebloatAppState.ACTIVE
                }
                if (pkg in allKnown && pkg !in installed && pkg in disabled) {
                    // Listed as disabled even though uninstalled for user 0: treat as uninstalled.
                    apps.add(buildApp(pm, pkg, DebloatAppState.UNINSTALLED, pkg in system, uad, criticalMap))
                } else {
                    apps.add(buildApp(pm, pkg, state, pkg in system, uad, criticalMap))
                }
            }
            apps
        }

    private fun buildApp(
        pm: PackageManager,
        pkg: String,
        state: DebloatAppState,
        isSystem: Boolean,
        uad: Map<String, UadEntry>,
        criticalMap: Map<String, String>
    ): DebloatApp {
        val label = runCatching {
            val info = pm.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES)
            pm.getApplicationLabel(info).toString()
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: pkg
        return DebloatApp(
            packageName = pkg,
            label = label,
            isSystem = isSystem,
            state = state,
            uad = uad[pkg],
            critical = criticalMap.containsKey(pkg),
            criticalReason = criticalMap[pkg]
        )
    }

    private suspend fun queryShellState(privilege: PrivilegeManager): ShellState? {
        val res = runCatching {
            privilege.executeCommand(
                "echo __I__; pm list packages; " +
                    "echo __S__; pm list packages -s; " +
                    "echo __D__; pm list packages -d; " +
                    "echo __U__; pm list packages -u"
            )
        }.getOrNull()
        if (res == null || !res.success) return null
        val sections = HashMap<String, MutableSet<String>>()
        var current = ""
        for (raw in res.output.lines()) {
            val line = raw.trim()
            if (line.startsWith("__") && line.endsWith("__")) {
                current = line.trim('_')
                sections.getOrPut(current) { mutableSetOf() }
                continue
            }
            if (line.startsWith("package:")) {
                sections.getOrPut(current) { mutableSetOf() }.add(line.removePrefix("package:").trim())
            }
        }
        val installed = sections["I"] ?: return null
        if (installed.isEmpty()) return null
        return ShellState(
            installed = installed,
            system = sections["S"] ?: emptySet(),
            disabled = sections["D"] ?: emptySet(),
            allKnown = sections["U"] ?: installed
        )
    }

    private suspend fun queryDynamicCritical(privilege: PrivilegeManager): Map<String, String> {
        val out = HashMap<String, String>()
        val res = runCatching {
            privilege.executeCommand(
                "echo __IME__; ime list -s; " +
                    "echo __HOME__; cmd shortcut get-default-launcher 2>/dev/null; " +
                    "pm resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME 2>/dev/null | tail -n 1"
            )
        }.getOrNull() ?: return out
        if (!res.success) return out
        var section = ""
        val pkgRegex = Regex("^([a-zA-Z][a-zA-Z0-9_]*(?:\\.[a-zA-Z0-9_]+)+)(?:/|$)")
        val componentRegex = Regex("([a-zA-Z][a-zA-Z0-9_]*(?:\\.[a-zA-Z0-9_]+)+)/")
        for (raw in res.output.lines()) {
            val line = raw.trim()
            if (line == "__IME__" || line == "__HOME__") {
                section = line
                continue
            }
            if (line.isBlank() || line.startsWith("ERR_")) continue
            if (section == "__IME__") {
                val pkg = line.substringBefore('/').trim()
                if (pkg.matches(PACKAGE_REGEX)) out[pkg] = "ime"
            } else if (section == "__HOME__") {
                val match = componentRegex.find(line) ?: pkgRegex.find(line)
                val pkg = match?.groupValues?.getOrNull(1)
                if (pkg != null && pkg.matches(PACKAGE_REGEX)) out[pkg] = "launcher"
            }
        }
        return out
    }

    suspend fun executeAction(
        privilege: PrivilegeManager,
        pkg: String,
        action: DebloatActionType
    ): ShellExecutionResult {
        if (!pkg.matches(PACKAGE_REGEX)) {
            return ShellExecutionResult(false, "Invalid package name", privilege.state.value.tier)
        }
        val cmd = when (action) {
            DebloatActionType.UNINSTALL -> "pm uninstall --user 0 $pkg"
            DebloatActionType.DISABLE -> "pm disable-user --user 0 $pkg"
            DebloatActionType.ENABLE -> "pm enable --user 0 $pkg"
            DebloatActionType.RESTORE -> "cmd package install-existing --user 0 $pkg; pm enable --user 0 $pkg"
            DebloatActionType.FORCE_STOP -> "am force-stop $pkg"
        }
        val result = privilege.executeCommand(cmd)
        val failedText = result.output.contains("Failure", ignoreCase = true) ||
            result.output.contains("DELETE_FAILED", ignoreCase = true) ||
            result.output.contains("not allowed", ignoreCase = true)
        return if (result.success && !failedText) result else result.copy(success = false)
    }

    suspend fun healthCheck(privilege: PrivilegeManager, criticalPackages: Set<String>): DebloatHealth =
        withContext(Dispatchers.IO) {
            val res = runCatching {
                privilege.executeCommand(
                    "echo __D__; pm list packages -d; " +
                        "echo __P__; pidof com.android.systemui; echo __END__"
                )
            }.getOrNull() ?: return@withContext DebloatHealth()
            if (!res.success) return@withContext DebloatHealth()
            val disabled = mutableSetOf<String>()
            var section = ""
            var systemUiPid = ""
            for (raw in res.output.lines()) {
                val line = raw.trim()
                when {
                    line == "__D__" -> section = "D"
                    line == "__P__" -> section = "P"
                    line == "__END__" -> section = ""
                    section == "D" && line.startsWith("package:") ->
                        disabled.add(line.removePrefix("package:").trim())
                    section == "P" && line.isNotBlank() && !line.startsWith("__") &&
                        !line.startsWith("ERR_") -> systemUiPid = line
                }
            }
            DebloatHealth(
                disabledCritical = criticalPackages.intersect(disabled).sorted(),
                systemUiRunning = systemUiPid.isNotBlank()
            )
        }

    companion object {
        private const val PREFS_NAME = "debloat_store"
        private const val KEY_HISTORY = "history_v1"
        private const val MAX_HISTORY = 300
        val PACKAGE_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+$")
        val ALWAYS_CRITICAL = setOf(
            "android",
            "com.android.systemui",
            "com.android.settings",
            "com.android.phone",
            "com.android.server.telecom",
            "com.android.permissioncontroller",
            "com.android.providers.settings",
            "com.android.providers.media",
            "com.android.providers.telephony",
            "com.android.providers.contacts",
            "com.android.providers.userdictionary",
            "com.android.shell",
            "com.android.keychain",
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
            "com.android.launcher3",
            "com.android.inputmethod.latin",
            "com.google.android.gms",
            "com.google.android.gsf",
            "moe.shizuku.privileged.api"
        )
    }
}
