package com.amchogoem.tiatr.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.amchogoem.tiatr.model.TiatrSchedule
import com.amchogoem.tiatr.model.TiatrShow
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class ScheduleResult(
    val schedule: TiatrSchedule,
    val fromRemoteApi: Boolean
)

object TiatrRepository {

    /**
     * Point this to your deployed JSON endpoint (e.g. GitHub Pages, Cloudflare Worker, or REST API).
     * Leave as-is or unreachable to automatically fall back to bundled assets.
     */
    const val BASE_API_URL = "https://nazufernandes.github.io/amcho-tiatr"
    const val SCHEDULE_API_URL = "$BASE_API_URL/tiatr_shows_2month.json"

    fun fetchSchedule(context: Context, apiUrl: String = SCHEDULE_API_URL): ScheduleResult {
        if (!apiUrl.contains("your-api-domain.com")) {
            val remoteJson = runCatching { httpGetText(apiUrl) }.getOrNull()
            if (!remoteJson.isNullOrBlank()) {
                val parsed = runCatching { parseSchedule(remoteJson, isRemote = true) }.getOrNull()
                if (parsed != null) {
                    return ScheduleResult(schedule = parsed, fromRemoteApi = true)
                }
            }
        }

        val assetJson = context.assets.open("tiatr_shows.json")
            .bufferedReader()
            .use { it.readText() }
        return ScheduleResult(
            schedule = parseSchedule(assetJson, isRemote = false),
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
        if (pathOrUrl.startsWith("http://") || pathOrUrl.startsWith("https://")) {
            return runCatching {
                val conn = URL(pathOrUrl).openConnection() as HttpURLConnection
                conn.connectTimeout = 5000
                conn.readTimeout = 5000
                conn.inputStream.use { BitmapFactory.decodeStream(it) }
            }.getOrNull()
        }
        return runCatching {
            context.assets.open(pathOrUrl).use { BitmapFactory.decodeStream(it) }
        }.getOrNull()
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

    fun isShowElapsed(show: TiatrShow, nowMillis: Long = System.currentTimeMillis()): Boolean {
        val dateStr = show.date.trim()
        if (dateStr.isEmpty()) return false
        val timeStr = show.time?.trim()
        val parsedMillis = runCatching {
            if (!timeStr.isNullOrEmpty()) {
                val fmt = SimpleDateFormat("yyyy-MM-dd hh:mm a", Locale.US)
                fmt.parse("$dateStr $timeStr")?.time
            } else {
                null
            }
        }.getOrNull() ?: runCatching {
            val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
            fmt.parse("$dateStr 23:59")?.time
        }.getOrNull() ?: return false

        return parsedMillis < nowMillis
    }

    fun isTodayOrYesterday(isoDate: String, nowMillis: Long = System.currentTimeMillis()): Boolean {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val today = fmt.format(cal.time)
        cal.add(Calendar.DAY_OF_YEAR, -1)
        val yesterday = fmt.format(cal.time)
        return isoDate == today || isoDate == yesterday
    }

    private fun httpGetText(urlStr: String): String {
        val conn = URL(urlStr).openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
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

    private fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val value = optString(key, "").trim()
        return if (value.isEmpty() || value == "null") null else value
    }
}
