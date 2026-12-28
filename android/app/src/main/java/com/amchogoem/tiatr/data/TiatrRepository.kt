package com.amchogoem.tiatr.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import com.amchogoem.tiatr.model.TiatrSchedule
import com.amchogoem.tiatr.model.TiatrShow
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.TimeUnit

enum class ShowStatus {
    UPCOMING,
    ONGOING,
    ENDED
}

data class ScheduleResult(
    val schedule: TiatrSchedule,
    val fromRemoteApi: Boolean
)

data class AppUpdateInfo(
    val latestTag: String,
    val downloadUrl: String
)

object TiatrRepository {

    /**
     * Point this to your deployed JSON endpoint (e.g. GitHub Pages, Cloudflare Worker, or REST API).
     * Automatically falls back to disk cache or bundled assets when offline.
     */
    const val BASE_API_URL = "https://nazufernandes.github.io/amcho-tiatr"
    const val SCHEDULE_API_URL = "$BASE_API_URL/tiatr_shows_2month.json"
    const val LATEST_RELEASE_API_URL = "https://api.github.com/repos/nazufernandes/amcho-tiatr/releases/latest"
    const val LATEST_APK_DOWNLOAD_URL = "https://github.com/nazufernandes/amcho-tiatr/releases/latest/download/AmchoTiatr.apk"

    // In-memory LRU cache (~16 MB) for instant scroll & re-render performance
    private val memoryBitmapCache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    fun fetchSchedule(context: Context, apiUrl: String = SCHEDULE_API_URL): ScheduleResult {
        val cacheFile = File(context.cacheDir, "tiatr_shows_cache.json")

        if (!apiUrl.contains("your-api-domain.com")) {
            val remoteJson = runCatching { httpGetText(apiUrl) }.getOrNull()
            if (!remoteJson.isNullOrBlank()) {
                val parsed = runCatching { parseSchedule(remoteJson, isRemote = true) }.getOrNull()
                if (parsed != null) {
                    runCatching { cacheFile.writeText(remoteJson) }
                    return ScheduleResult(schedule = parsed, fromRemoteApi = true)
                }
            }
        }

        if (cacheFile.exists()) {
            val cached = runCatching {
                parseSchedule(cacheFile.readText(), isRemote = true)
            }.getOrNull()
            if (cached != null) {
                return ScheduleResult(schedule = cached, fromRemoteApi = false)
            }
        }

        val assetJson = runCatching {
            context.assets.open("tiatr_shows.json")
                .bufferedReader()
                .use { it.readText() }
        }.getOrNull()

        val fallbackSchedule = if (assetJson != null) {
            runCatching { parseSchedule(assetJson, isRemote = false) }.getOrNull()
        } else {
            null
        } ?: TiatrSchedule(
            generatedAt = "",
            targetVenue = "South Goa Auditoriums",
            windowMonths = emptyList(),
            shows = emptyList()
        )
        return ScheduleResult(
            schedule = fallbackSchedule,
            fromRemoteApi = false
        )
    }

    private fun parseSchedule(rawJson: String, isRemote: Boolean): TiatrSchedule {
        val root = JSONObject(rawJson)
        val generatedAt = root.optString("generated_at", "")
        val targetVenue = root.optString("target_venue", "Pai Tiatrist Hall, Ravindra Bhavan, Margao")

        val monthsJson = root.optJSONArray("window_months")
        val months = buildList {
            if (monthsJson != null) {
                for (i in 0 until monthsJson.length()) {
                    add(monthsJson.optString(i))
                }
            }
        }

        val showsJson = root.optJSONArray("shows")
        val shows = buildList {
            if (showsJson != null) {
                for (i in 0 until showsJson.length()) {
                    val obj = showsJson.optJSONObject(i) ?: continue
                    val rawThumb = obj.optNullableString("thumbnail")
                    add(
                        TiatrShow(
                            title = obj.optString("title", "Untitled Tiatr"),
                            director = obj.optNullableString("director"),
                            date = obj.optString("date", ""),
                            time = obj.optNullableString("time"),
                            venue = obj.optString("venue", targetVenue),
                            taluka = obj.optNullableString("taluka"),
                            bookingPhone = obj.optNullableString("booking_phone"),
                            ticketInfo = obj.optNullableString("ticket_info"),
                            thumbnailPath = resolveThumbnailPath(rawThumb, isRemote),
                            source = obj.optNullableString("source"),
                            verified = obj.optBoolean("verified", false)
                        )
                    )
                }
            }
        }

        return TiatrSchedule(
            generatedAt = generatedAt,
            targetVenue = targetVenue,
            windowMonths = months,
            shows = shows
        )
    }

    fun loadThumbnailBitmap(context: Context, pathOrUrl: String?): Bitmap? {
        if (pathOrUrl.isNullOrBlank()) return null

        // 1. In-memory cache hit
        memoryBitmapCache.get(pathOrUrl)?.let { return it }

        val bitmap: Bitmap? = if (pathOrUrl.startsWith("http://") || pathOrUrl.startsWith("https://")) {
            val diskDir = File(context.cacheDir, "thumbnails").apply { mkdirs() }
            val diskFile = File(diskDir, "${sha256(pathOrUrl)}.jpg")

            // 2. Fresh disk cache hit (re-fetch after 12 hours so updated posters appear)
            val cacheFresh = diskFile.exists() &&
                (System.currentTimeMillis() - diskFile.lastModified() < TimeUnit.HOURS.toMillis(12))
            if (cacheFresh) {
                runCatching { BitmapFactory.decodeFile(diskFile.absolutePath) }.getOrNull()
            } else {
                // 3. Download and persist to disk cache (fallback to stale disk cache if offline)
                runCatching {
                    val conn = URL(pathOrUrl).openConnection() as HttpURLConnection
                    conn.connectTimeout = 5000
                    conn.readTimeout = 5000
                    val bytes = conn.inputStream.use { it.readBytes() }
                    diskFile.writeBytes(bytes)
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }.getOrNull() ?: if (diskFile.exists()) {
                    runCatching { BitmapFactory.decodeFile(diskFile.absolutePath) }.getOrNull()
                } else {
                    null
                }
            }
        } else {
            runCatching {
                context.assets.open(pathOrUrl).use { BitmapFactory.decodeStream(it) }
            }.getOrNull()
        }

        if (bitmap != null) {
            memoryBitmapCache.put(pathOrUrl, bitmap)
        }
        return bitmap
    }

    fun formatDisplayDate(isoDate: String): String {
        return runCatching {
            val parser = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            val formatter = SimpleDateFormat("EEE, dd MMM yyyy", Locale.US)
            val parsed = parser.parse(isoDate)
            if (parsed != null) formatter.format(parsed) else isoDate
        }.getOrDefault(isoDate)
    }

    fun formatMonthChip(yyyyMm: String): String {
        return runCatching {
            val parser = SimpleDateFormat("yyyy-MM", Locale.US)
            val formatter = SimpleDateFormat("MMM yyyy", Locale.US)
            val parsed = parser.parse(yyyyMm)
            if (parsed != null) formatter.format(parsed) else yyyyMm
        }.getOrDefault(yyyyMm)
    }

    fun parseShowMillis(show: TiatrShow): Long? {
        val dateStr = show.date.trim()
        if (dateStr.isEmpty()) return null
        val timeStr = show.time?.trim()
        return runCatching {
            if (!timeStr.isNullOrEmpty()) {
                val fmt = SimpleDateFormat("yyyy-MM-dd hh:mm a", Locale.US)
                fmt.parse("$dateStr $timeStr")?.time
            } else {
                null
            }
        }.getOrNull() ?: runCatching {
            val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
            fmt.parse("$dateStr 23:59")?.time
        }.getOrNull()
    }

    private val TIATR_DURATION_MS = TimeUnit.MINUTES.toMillis(270) // 4h 30m

    fun getShowStatus(show: TiatrShow, nowMillis: Long = System.currentTimeMillis()): ShowStatus {
        val startMillis = parseShowMillis(show) ?: return ShowStatus.UPCOMING
        val endMillis = startMillis + TIATR_DURATION_MS
        return when {
            nowMillis < startMillis -> ShowStatus.UPCOMING
            nowMillis <= endMillis -> ShowStatus.ONGOING
            else -> ShowStatus.ENDED
        }
    }

    fun isShowElapsed(show: TiatrShow, nowMillis: Long = System.currentTimeMillis()): Boolean =
        getShowStatus(show, nowMillis) == ShowStatus.ENDED

    fun dayBadge(isoDate: String, nowMillis: Long = System.currentTimeMillis()): String? {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val today = fmt.format(cal.time)
        if (isoDate == today) return "Today • Aiz"
        cal.add(Calendar.DAY_OF_YEAR, 1)
        val tomorrow = fmt.format(cal.time)
        if (isoDate == tomorrow) return "Tomorrow • Faleam"
        return null
    }

    fun visibleMonthChips(schedule: TiatrSchedule?, nowMillis: Long = System.currentTimeMillis()): List<String> {
        if (schedule == null) return emptyList()
        val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val dayOfMonth = cal.get(Calendar.DAY_OF_MONTH)
        val baseMonths = schedule.windowMonths.toMutableList()
        if (dayOfMonth <= 2) {
            cal.add(Calendar.MONTH, -1)
            val prevYm = SimpleDateFormat("yyyy-MM", Locale.US).format(cal.time)
            val hasPrevShows = schedule.shows.any { it.yearMonth == prevYm }
            if (hasPrevShows && prevYm !in baseMonths) {
                baseMonths.add(0, prevYm)
            }
        }
        return baseMonths
    }

    fun getDarkMode(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_DARK_MODE, false)

    fun setDarkMode(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DARK_MODE, enabled)
            .apply()
    }

    fun getRemindedKeys(context: Context): Set<String> =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getStringSet(KEY_REMINDERS, emptySet())
            .orEmpty()
            .toSet()

    fun setRemindedKey(context: Context, key: String, reminded: Boolean) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val updated = prefs.getStringSet(KEY_REMINDERS, emptySet()).orEmpty().toMutableSet()
        if (reminded) updated.add(key) else updated.remove(key)
        prefs.edit().putStringSet(KEY_REMINDERS, updated).apply()
    }

    fun getSelectedVenue(context: Context): String? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.contains(KEY_SELECTED_VENUE)) return "Pai Hall"
        val saved = prefs.getString(KEY_SELECTED_VENUE, null)
        return if (saved == VENUE_ALL_SENTINEL) null else saved
    }

    fun setSelectedVenue(context: Context, venue: String?) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SELECTED_VENUE, venue ?: VENUE_ALL_SENTINEL)
            .apply()
    }

    private const val PREFS_NAME = "amcho_tiatr_prefs"
    private const val KEY_DARK_MODE = "dark_mode"
    private const val KEY_REMINDERS = "reminded_shows"
    private const val KEY_SELECTED_VENUE = "selected_venue"
    private const val VENUE_ALL_SENTINEL = "__ALL_VENUES__"

    fun isTodayOrYesterday(isoDate: String, nowMillis: Long = System.currentTimeMillis()): Boolean {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val today = fmt.format(cal.time)
        cal.add(Calendar.DAY_OF_YEAR, -1)
        val yesterday = fmt.format(cal.time)
        return isoDate == today || isoDate == yesterday
    }

    fun formatGeneratedAt(raw: String): String? {
        val clean = raw.trim()
        if (clean.isEmpty()) return null
        val inFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
        val parsed = runCatching { inFmt.parse(clean.take(19)) }.getOrNull() ?: return null
        val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val timeFmt = SimpleDateFormat("hh:mm a", Locale.US)
        val today = dayFmt.format(Calendar.getInstance().time)
        val parsedDay = dayFmt.format(parsed)
        return if (parsedDay == today) {
            "Updated today, ${timeFmt.format(parsed)}"
        } else {
            val outFmt = SimpleDateFormat("dd MMM, hh:mm a", Locale.US)
            "Updated ${outFmt.format(parsed)}"
        }
    }

    fun checkForAppUpdate(currentVersion: String): AppUpdateInfo? {
        val json = runCatching { httpGetText(LATEST_RELEASE_API_URL) }.getOrNull() ?: return null
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val tagName = root.optString("tag_name", "").trim()
        if (tagName.isEmpty() || !isNewerVersion(tagName, currentVersion)) return null
        return AppUpdateInfo(latestTag = tagName, downloadUrl = LATEST_APK_DOWNLOAD_URL)
    }

    internal fun isNewerVersion(remoteTag: String, currentVersion: String): Boolean {
        val remoteParts = remoteTag.trimStart('v', 'V').split('.').mapNotNull { it.toIntOrNull() }
        val localParts = currentVersion.trimStart('v', 'V').split('.').mapNotNull { it.toIntOrNull() }
        if (remoteParts.isEmpty() || localParts.isEmpty()) return false
        val maxLen = maxOf(remoteParts.size, localParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val l = localParts.getOrElse(i) { 0 }
            if (r > l) return true
            if (r < l) return false
        }
        return false
    }

    private fun httpGetText(urlStr: String): String {
        val conn = URL(urlStr).openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.setRequestProperty("User-Agent", "AmchoTiatr-Android")
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.connectTimeout = 5000
        conn.readTimeout = 5000
        return conn.inputStream.bufferedReader().use { it.readText() }
    }

    private fun resolveThumbnailPath(rawPath: String?, isRemote: Boolean): String? {
        if (rawPath.isNullOrBlank()) return null
        if (rawPath.startsWith("http://") || rawPath.startsWith("https://")) return rawPath
        val relative = rawPath.removePrefix("pipeline/").trimStart('/')
        return if (isRemote) "$BASE_API_URL/$relative" else relative
    }

    private fun sha256(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }

    private fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val value = optString(key, "").trim()
        return if (value.isEmpty() || value == "null") null else value
    }
}
