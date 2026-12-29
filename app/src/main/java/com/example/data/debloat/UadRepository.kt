package com.example.data.debloat

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Loads the community Universal Android Debloater (UAD-ng) recommendation list.
 * The list is fetched online and cached locally; a small curated fallback is used
 * when the device is offline on first run.
 */
class UadRepository(private val context: Context) {

    data class LoadResult(
        val entries: Map<String, UadEntry>,
        val source: String
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val cacheFile = File(context.filesDir, CACHE_NAME)
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    suspend fun load(forceRefresh: Boolean = false): LoadResult = withContext(Dispatchers.IO) {
        val cacheFresh = cacheFile.exists() &&
            (System.currentTimeMillis() - prefs.getLong(KEY_TS, 0L)) < CACHE_TTL_MS
        if (!forceRefresh && cacheFresh) {
            parseFile(cacheFile)?.let { return@withContext LoadResult(it, "cache") }
        }
        val remote = runCatching { fetchRemote() }.getOrNull()
        if (!remote.isNullOrBlank()) {
            runCatching {
                cacheFile.writeText(remote)
                prefs.edit().putLong(KEY_TS, System.currentTimeMillis()).apply()
            }
            val parsed = runCatching { parseText(remote) }.getOrNull()
            if (!parsed.isNullOrEmpty()) {
                return@withContext LoadResult(parsed, "online")
            }
        }
        if (cacheFile.exists()) {
            parseFile(cacheFile)?.let { return@withContext LoadResult(it, "cache") }
        }
        LoadResult(fallbackEntries(), "bundled")
    }

    private fun fetchRemote(): String {
        val conn = (URL(UAD_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 12000
            requestMethod = "GET"
            setRequestProperty("Accept", "application/json")
        }
        return try {
            val code = conn.responseCode
            if (code !in 200..299) error("HTTP $code")
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun parseFile(file: File): Map<String, UadEntry>? = runCatching {
        parseText(file.readText(Charsets.UTF_8))
    }.getOrNull()?.takeIf { it.isNotEmpty() }

    private fun parseText(text: String): Map<String, UadEntry> {
        val root = json.parseToJsonElement(text).jsonObject
        val out = HashMap<String, UadEntry>(root.size)
        for ((pkg, el) in root) {
            val obj = el as? JsonObject ?: continue
            out[pkg] = UadEntry(
                packageName = pkg,
                list = (obj["list"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
                description = (obj["description"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
                removal = DebloatRisk.fromUad((obj["removal"] as? JsonPrimitive)?.contentOrNull),
                dependencies = stringList(obj["dependencies"]),
                neededBy = stringList(obj["neededBy"])
            )
        }
        return out
    }

    private fun stringList(el: Any?): List<String> {
        val arr = el as? JsonArray ?: return emptyList()
        return arr.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
    }

    private fun fallbackEntries(): Map<String, UadEntry> {
        fun e(pkg: String, risk: DebloatRisk, list: String, desc: String) =
            pkg to UadEntry(pkg, list, desc, risk)
        return mapOf(
            e("com.facebook.katana", DebloatRisk.RECOMMENDED, "Misc", "Facebook app. Preinstalled on some devices; safe to remove if you do not use it."),
            e("com.facebook.services", DebloatRisk.RECOMMENDED, "Misc", "Facebook Services background component. Safe to remove if you do not use Facebook."),
            e("com.facebook.appmanager", DebloatRisk.RECOMMENDED, "Misc", "Facebook App Manager. Safe to remove if you do not use Facebook."),
            e("com.facebook.system", DebloatRisk.RECOMMENDED, "Misc", "Facebook system component. Safe to remove if you do not use Facebook."),
            e("com.instagram.android", DebloatRisk.RECOMMENDED, "Misc", "Instagram app. Safe to remove if you do not use it."),
            e("com.google.android.youtube", DebloatRisk.RECOMMENDED, "Google", "YouTube app. Safe to remove if you do not use it."),
            e("com.google.android.apps.maps", DebloatRisk.RECOMMENDED, "Google", "Google Maps. Safe to remove if you do not use it."),
            e("com.google.android.apps.photos", DebloatRisk.RECOMMENDED, "Google", "Google Photos. Safe to remove if you do not use it."),
            e("com.google.android.apps.docs", DebloatRisk.RECOMMENDED, "Google", "Google Drive. Safe to remove if you do not use it."),
            e("com.google.android.gm", DebloatRisk.RECOMMENDED, "Google", "Gmail. Safe to remove if you do not use it."),
            e("com.google.android.apps.tachyon", DebloatRisk.RECOMMENDED, "Google", "Google Meet / Duo. Safe to remove if you do not use it."),
            e("com.google.android.videos", DebloatRisk.RECOMMENDED, "Google", "Google TV / Play Movies. Safe to remove if you do not use it."),
            e("com.google.android.apps.youtube.music", DebloatRisk.RECOMMENDED, "Google", "YouTube Music. Safe to remove if you do not use it."),
            e("com.google.android.play.games", DebloatRisk.RECOMMENDED, "Google", "Google Play Games. Safe to remove if you do not use it."),
            e("com.google.android.feedback", DebloatRisk.RECOMMENDED, "Google", "Google Feedback. Safe to remove."),
            e("com.google.android.googlequicksearchbox", DebloatRisk.ADVANCED, "Google", "Google app / Search. Removing disables Google search, Assistant and Discover feed."),
            e("com.android.chrome", DebloatRisk.ADVANCED, "Aosp", "Google Chrome. Safe to remove if you use another browser."),
            e("com.google.android.apps.wellbeing", DebloatRisk.RECOMMENDED, "Google", "Digital Wellbeing. Safe to remove."),
            e("com.google.android.partnersetup", DebloatRisk.ADVANCED, "Google", "Google Partner Setup. Helps partner apps setup; usually safe to remove."),
            e("com.google.android.tts", DebloatRisk.ADVANCED, "Google", "Google Text-to-Speech engine. Removing breaks speech synthesis unless another TTS is installed."),
            e("com.google.android.printservice.recommendation", DebloatRisk.RECOMMENDED, "Google", "Print service recommendation. Safe to remove."),
            e("com.android.printspooler", DebloatRisk.ADVANCED, "Aosp", "Android Print Spooler. Removing breaks printing."),
            e("com.android.bips", DebloatRisk.ADVANCED, "Aosp", "Built-in Print Service. Removing breaks printing."),
            e("com.android.email", DebloatRisk.ADVANCED, "Aosp", "Built-in Email client. Safe to remove if you use another mail app.")
        )
    }

    companion object {
        private const val UAD_URL =
            "https://raw.githubusercontent.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation/main/resources/assets/uad_lists.json"
        private const val CACHE_NAME = "uad_lists_cache.json"
        private const val PREFS_NAME = "debloat_uad_prefs"
        private const val KEY_TS = "uad_fetched_at"
        private const val CACHE_TTL_MS = 24L * 60L * 60L * 1000L
    }
}
