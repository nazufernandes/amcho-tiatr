package com.amchogoem.tiatr.reminder

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.amchogoem.tiatr.MainActivity
import com.amchogoem.tiatr.R
import com.amchogoem.tiatr.data.TiatrRepository
import com.amchogoem.tiatr.model.TiatrShow
import java.util.concurrent.TimeUnit

class ShowReminderWorker(
    context: Context,
    params: WorkerParameters
) : Worker(context, params) {

    override fun doWork(): Result {
        val title = inputData.getString(KEY_TITLE) ?: "Tiatr Show"
        val venue = inputData.getString(KEY_VENUE) ?: "South Goa"
        val time = inputData.getString(KEY_TIME) ?: ""

        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Tiatr Show Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Reminders 2 hours before your saved Tiatr show"
            }
            nm.createNotificationChannel(channel)
        }

        val tapIntent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            title.hashCode(),
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val body = buildString {
            append("Starts in 2 hours")
            if (time.isNotBlank()) append(" ($time)")
            append(" at $venue")
        }

        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Tiatrak Ya: $title")
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        nm.notify(title.hashCode(), notification)
        return Result.success()
    }

    companion object {
        private const val CHANNEL_ID = "tiatr_reminders"
        private const val KEY_TITLE = "title"
        private const val KEY_VENUE = "venue"
        private const val KEY_TIME = "time"

        fun uniqueKey(show: TiatrShow): String =
            "reminder_${show.title}_${show.date}_${show.time.orEmpty()}"

        fun schedule(context: Context, show: TiatrShow): Boolean {
            val showMillis = TiatrRepository.parseShowMillis(show) ?: return false
            val twoHoursMs = TimeUnit.HOURS.toMillis(2)
            val triggerAt = showMillis - twoHoursMs
            val now = System.currentTimeMillis()
            if (showMillis <= now) return false

            val delayMs = (triggerAt - now).coerceAtLeast(10_000L)
            val input = Data.Builder()
                .putString(KEY_TITLE, show.title)
                .putString(KEY_VENUE, show.venue)
                .putString(KEY_TIME, show.time.orEmpty())
                .build()

            val request = OneTimeWorkRequestBuilder<ShowReminderWorker>()
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .setInputData(input)
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                uniqueKey(show),
                ExistingWorkPolicy.REPLACE,
                request
            )
            return true
        }

        fun cancel(context: Context, show: TiatrShow) {
            WorkManager.getInstance(context).cancelUniqueWork(uniqueKey(show))
        }
    }
}
