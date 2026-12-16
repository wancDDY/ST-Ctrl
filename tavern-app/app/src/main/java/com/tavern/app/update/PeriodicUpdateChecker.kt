package com.tavern.app.update

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

object PeriodicUpdateChecker {
    const val ACTION_CHECK = "com.stctrl.mobile.UPDATE_CHECK"

    private const val PREFS_NAME = "update_check_prefs"
    private const val KEY_LAST_CHECK_MS = "last_check_ms"
    private const val KEY_PENDING_APP_VERSION = "pending_app_version"
    private const val KEY_PENDING_APP_CHANGELOG = "pending_app_changelog"
    private const val KEY_PERMISSION_PROMPTED = "permission_prompted"
    private const val REQUEST_CODE = 4001
    private const val TAG = "UpdateCheck"
    private const val DAY_MS = 24L * 60L * 60L * 1000L
    private const val CHECK_INTERVAL_DAYS = 3

    private val checking = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // A check runs from an alarm with no screen attached, so the result is kept
    // both in prefs (survives a restart) and in this flow, which is what the
    // console observes to announce the update the next time the app is opened.
    private val _pendingUpdates = MutableStateFlow(PendingUpdates(null))
    val pendingUpdates: StateFlow<PendingUpdates> = _pendingUpdates.asStateFlow()

    data class PendingUpdates(
        val appVersion: String?,
        /**
         * Release notes that came with the version above. The island notice is what
         * sends the reader to the update page, and that page must be able to show what
         * is new even when the check ran days ago or the network is gone, so the notes
         * travel with the announcement instead of being fetched again.
         */
        val appChangelog: String? = null,
    ) {
        val hasUpdate: Boolean get() = !appVersion.isNullOrBlank()

        fun validated(currentAppVersion: String): PendingUpdates {
            val app = appVersion?.takeIf {
                VersionComparator.isNewer(it, currentAppVersion)
            }
            return PendingUpdates(
                appVersion = app,
                // Notes for a version that is no longer pending are dropped with it.
                appChangelog = appChangelog.takeIf { app != null },
            )
        }
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun pending(context: Context): PendingUpdates {
        val stored = PendingUpdates(
            appVersion = prefs(context).getString(KEY_PENDING_APP_VERSION, null),
            appChangelog = prefs(context).getString(KEY_PENDING_APP_CHANGELOG, null),
        )
        val validated = stored.validated(currentAppVersion(context))
        if (validated != stored) {
            persistPending(context, validated)
        } else {
            _pendingUpdates.value = validated
        }
        return validated
    }

    fun initialize(context: Context) {
        // Read before scheduling: the island notice on this launch comes from
        // what the previous alarm found, not from a check that has just started.
        pending(context)
        schedule(context)
    }

    fun checkWhenIdle(context: Context) {
        if (isDue(context)) {
            scope.launch {
                checkIfDue(context)
            }
        }
    }

    suspend fun checkIfDue(context: Context, force: Boolean = false): PendingUpdates? {
        if (!force && !isDue(context)) return pending(context)
        if (!checking.compareAndSet(false, true)) return pending(context)

        try {
            // The core ships inside the APK, so the feed is only asked about the app.
            Log.i(TAG, "Checking app updates")
            val currentAppVersion = currentAppVersion(context)
            val previous = pending(context)

            val release = AppUpdateChecker.check(context).getOrNull()

            // Only a check that actually reached GitHub counts as done: stamping the
            // time before the request meant one failure silenced the next three days.
            if (release != null) {
                prefs(context).edit()
                    .putLong(KEY_LAST_CHECK_MS, System.currentTimeMillis())
                    .apply()
            }

            val appRelease = release
                ?.takeIf { VersionComparator.isNewer(it.version, currentAppVersion) }

            val result = PendingUpdates(
                appVersion = if (release != null) appRelease?.version else previous.appVersion,
                // A check that reached GitHub replaces the announced notes; a failed
                // one keeps the previous announcement, notes included.
                appChangelog = if (release != null) {
                    appRelease?.changelog
                } else {
                    previous.appChangelog
                },
            )
            persistPending(context, result)

            Log.i(TAG, "Update check complete: app=${result.appVersion ?: "-"}")
            return result
        } finally {
            checking.set(false)
            schedule(context)
        }
    }

    fun schedule(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pendingIntent = checkPendingIntent(context)
        val triggerAt = System.currentTimeMillis() + CHECK_INTERVAL_DAYS * DAY_MS
        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            triggerAt,
            pendingIntent
        )
    }

    fun cancel(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.cancel(checkPendingIntent(context))
    }

    fun hasNotificationPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    fun shouldRequestNotificationPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT >= 33 &&
            !hasNotificationPermission(context) &&
            !prefs(context).getBoolean(KEY_PERMISSION_PROMPTED, false)

    fun markNotificationPermissionPrompted(context: Context) {
        prefs(context).edit().putBoolean(KEY_PERMISSION_PROMPTED, true).apply()
    }

    private fun isDue(context: Context): Boolean {
        val last = prefs(context).getLong(KEY_LAST_CHECK_MS, 0L)
        if (last <= 0L) return true
        return System.currentTimeMillis() - last >= CHECK_INTERVAL_DAYS * DAY_MS
    }


    private fun currentAppVersion(context: Context): String = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
    } catch (_: Exception) {
        ""
    }

    private fun persistPending(context: Context, updates: PendingUpdates) {
        prefs(context).edit()
            .putString(KEY_PENDING_APP_VERSION, updates.appVersion)
            .putString(KEY_PENDING_APP_CHANGELOG, updates.appChangelog)
            .apply()
        _pendingUpdates.value = updates
    }

    private fun checkPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, UpdateCheckReceiver::class.java).apply {
            action = ACTION_CHECK
        }
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    class UpdateCheckReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == ACTION_CHECK) {
                schedule(context)
                val pendingResult = goAsync()
                scope.launch {
                    try {
                        checkIfDue(context, force = true)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }
    }

    /**
     * Alarms do not survive a reboot, and the app update path cancels them too,
     * so without re-arming here the "every three days" interval would silently
     * become "until the user happens to open the app".
     */
    class BootReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_BOOT_COMPLETED,
                Intent.ACTION_MY_PACKAGE_REPLACED -> initialize(context)
            }
        }
    }
}
