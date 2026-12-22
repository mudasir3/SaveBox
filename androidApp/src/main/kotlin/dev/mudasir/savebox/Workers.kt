package dev.mudasir.savebox

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDateTime
import java.time.temporal.TemporalAdjusters
import java.util.concurrent.TimeUnit

object Workers {
    private const val EXPIRY = "savebox-expiry"
    private const val WEEKLY_REVIEW = "savebox-weekly-review"
    private fun reminderName(saveId: Long) = "savebox-reminder-$saveId"

    fun scheduleRecurring(context: Context) {
        val wm = WorkManager.getInstance(context)
        wm.enqueueUniquePeriodicWork(
            EXPIRY,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<ExpiryWorker>(1, TimeUnit.DAYS).build(),
        )
        wm.enqueueUniquePeriodicWork(
            WEEKLY_REVIEW,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<WeeklyReviewWorker>(7, TimeUnit.DAYS)
                .setInitialDelay(delayUntilNextSunday11am(), TimeUnit.MILLISECONDS)
                .build(),
        )
    }

    fun scheduleReminder(context: Context, saveId: Long, atMillis: Long, title: String) {
        val delay = (atMillis - System.currentTimeMillis()).coerceAtLeast(0)
        val request = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(ReminderWorker.KEY_SAVE_ID to saveId, ReminderWorker.KEY_TITLE to title))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(reminderName(saveId), ExistingWorkPolicy.REPLACE, request)
    }

    fun cancelReminder(context: Context, saveId: Long) {
        WorkManager.getInstance(context).cancelUniqueWork(reminderName(saveId))
    }

    private fun delayUntilNextSunday11am(): Long {
        val now = LocalDateTime.now()
        var next = now.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)).withHour(11).withMinute(0).withSecond(0).withNano(0)
        if (!next.isAfter(now)) next = next.plusWeeks(1)
        return Duration.between(now, next).toMillis()
    }
}

class ExpiryWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val repo = applicationContext.container.repository
        repo.runExpiry(repo.expiryDays())
        return Result.success()
    }
}

class WeeklyReviewWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val open = applicationContext.container.repository.countOpen()
        if (open > 0) Notifications.showWeeklyReview(applicationContext, open)
        return Result.success()
    }
}

class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val saveId = inputData.getLong(KEY_SAVE_ID, -1L)
        if (saveId < 0) return Result.success()
        val save = applicationContext.container.repository.getSave(saveId) ?: return Result.success()
        if (save.status.isOpen) {
            Notifications.showReminder(applicationContext, saveId, inputData.getString(KEY_TITLE) ?: save.displayTitle)
        }
        applicationContext.container.repository.setReminder(saveId, null)
        return Result.success()
    }

    companion object {
        const val KEY_SAVE_ID = "save_id"
        const val KEY_TITLE = "title"
    }
}
