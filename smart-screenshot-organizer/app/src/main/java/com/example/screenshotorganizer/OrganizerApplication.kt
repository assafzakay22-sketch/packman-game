package com.example.screenshotorganizer

import android.app.Application
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.screenshotorganizer.data.OrganizerRepository
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class OrganizerApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val handler = Handler(Looper.getMainLooper())
        val enqueue = Runnable { scheduleScan(this) }
        contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true,
            object : ContentObserver(handler) {
                override fun onChange(selfChange: Boolean) {
                    if (OrganizerRepository(this@OrganizerApplication).autoOrganize) {
                        handler.removeCallbacks(enqueue)
                        handler.postDelayed(enqueue, 3000)
                    }
                }
            })
        configurePeriodic(this)
    }

    companion object {
        fun scheduleScan(context: android.content.Context) {
            WorkManager.getInstance(context).enqueueUniqueWork("screenshot-scan", ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<ScanWorker>().build())
        }

        fun configurePeriodic(context: android.content.Context) {
            val work = WorkManager.getInstance(context)
            if (OrganizerRepository(context).autoOrganize) {
                work.enqueueUniquePeriodicWork("screenshot-periodic", ExistingPeriodicWorkPolicy.KEEP,
                    PeriodicWorkRequestBuilder<ScanWorker>(12, TimeUnit.HOURS).build())
            } else {
                work.cancelUniqueWork("screenshot-periodic")
                work.cancelUniqueWork("screenshot-scan")
            }
        }
    }
}

class ScanWorker(context: android.content.Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val repository = OrganizerRepository(applicationContext)
        if (!repository.autoOrganize || !repository.hasReadPermission()) return Result.success()
        return try {
            repository.scan()
            if (repository.autoMove) {
                withContext(Dispatchers.IO) {
                    repository.all().filter { repository.needsMove(it) }.forEach {
                        try {
                            repository.move(it)
                        } catch (_: SecurityException) {
                            // Consent must be requested from the foreground activity.
                        } catch (_: IllegalStateException) {
                            // A later scan can retry unavailable images.
                        }
                    }
                }
            }
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: SecurityException) {
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
