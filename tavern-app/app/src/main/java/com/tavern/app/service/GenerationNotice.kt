package com.tavern.app.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.tavern.app.ApplicationState
import com.tavern.app.R
import com.tavern.app.console.GenerationState
import com.tavern.app.console.SettingsState

/**
 * Tells the reader that a reply they walked away from has ended.
 *
 * A reply from a hosted model can take minutes, and the natural thing to do with a wait that long
 * is to leave. Coming back to a screen that looks exactly as it did makes it impossible to tell
 * "still writing" from "stopped a while ago", and the failure case — the provider refused, the
 * network dropped, the quota ran out — looks identical to the success case until the reader scrolls
 * and counts messages.
 *
 * Posted whenever the tavern is not the surface in front, which includes the console: a reader
 * reading memory there is as far from the reply as one in another app.
 */
object GenerationNotice {

    /**
     * One channel, and it vibrates. Importance and sound are fixed when a channel is created, so a
     * choice of delivery styles is one channel per style; on a device with its notification volume
     * at zero the chosen style then arrives as a row with neither sound nor motion, which reads as
     * no notice at all.
     */
    private const val CHANNEL = "generation_channel_vibrate"

    // 1001 is the foreground service's permanent row; this one has to be a separate id or posting
    // it would replace the row that says the server is running.
    private const val NOTIFICATION_ID = 1002

    /**
     * Time a reply's end waits for a continuation to start before it is announced. It lives here
     * rather than in the page because a hidden WebView throttles JavaScript timers, which held the
     * notice back until the reader opened the app again.
     */
    private const val END_SETTLE_MS = 400L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val pendingLock = Any()
    private var pendingEnd: Runnable? = null

    /**
     * The page reported that a reply ended.
     *
     * [produced] is whether the chat grew while the reply was being written, which is the only
     * thing the page can actually observe. It is not a verdict on why: an empty result covers a
     * refused request, an exhausted quota, a dropped connection and a reply the reader stopped.
     */
    private const val SHORTCUT_ID = "stctrl_reply"
    private const val SENDER_KEY = "stctrl"

    /**
     * A dynamic shortcut with the conversation category is what makes Android treat the notice
     * as a conversation rather than an ordinary one; without it the sender avatar never appears
     * in the row's left slot. Published before every post because a shortcut the user removed
     * or the system pruned must not take the notice down with it.
     */
    private fun publishShortcut(context: Context, sender: Person) {
        try {
            val shortcut = ShortcutInfoCompat.Builder(context, SHORTCUT_ID)
                .setShortLabel(context.getString(R.string.app_name))
                .setLongLabel(context.getString(R.string.app_name))
                .setIcon(IconCompat.createWithResource(context, R.drawable.ic_notification_avatar))
                .setPerson(sender)
                .setCategories(setOf("android.shortcut.conversation"))
                .setLongLived(true)
                .setIntent(
                    Intent(context, com.tavern.app.MainActivity::class.java).apply {
                        action = TavernForegroundService.ACTION_ENTER_TAVERN
                    },
                )
                .build()
            ShortcutManagerCompat.setDynamicShortcuts(context, listOf(shortcut))
        } catch (_: Exception) {
            // A shortcut that cannot be published only costs the avatar, never the notice.
        }
    }

    fun finished(context: Context, reason: String, produced: Boolean, floor: Int) {
        // One line per reply, in logcat only. A notice that never arrives is the hardest thing to
        // report, and without this the next one has to be reproduced to be understood.
        android.util.Log.i(
            "GenNotice",
            "reason=$reason produced=$produced floor=$floor visible=${ApplicationState.appVisible} " +
                "tavern=${ApplicationState.tavernPageOpen} screen=${tavernOnScreen(context)}",
        )
        if (tavernOnScreen(context)) return
        if (!SettingsState.notifyGenerationEnd()) return
        if (!canPost(context)) return

        // Two outcomes, not four. A stop cannot reach here — pressing it needs the page on screen —
        // and a reply that produced nothing and one that was cut off are the same thing to the
        // reader: the reply they were waiting for is not there.
        val failed = !produced || reason == "interrupted"
        val what = if (failed) {
            context.getString(R.string.generation_notice_failed)
        } else {
            context.getString(R.string.generation_notice_done)
        }
        // The floor leads: with a notice sitting in the shade for hours, "which reply" is the
        // first thing the reader needs, and it is the only part that tells two notices apart.
        val title = if (floor > 0) {
            context.getString(R.string.generation_notice_floor, floor, what)
        } else {
            what
        }

        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, com.tavern.app.MainActivity::class.java).apply {
                // The reader tapped this to see the reply, not to browse settings: the entry
                // action opens the page, the plain launch would land on the console.
                action = TavernForegroundService.ACTION_ENTER_TAVERN
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        // A conversation row: on Android 12+ the left slot of an ordinary notification is the
        // app icon, so the reply notice looked exactly like the permanent one. A conversation
        // carries its sender's avatar there, and the platform only treats it as one when the
        // notification names a long-lived conversation shortcut.
        val sender = Person.Builder()
            .setName(context.getString(R.string.app_name))
            .setKey(SENDER_KEY)
            .setIcon(IconCompat.createWithResource(context, R.drawable.ic_notification_avatar))
            .build()
        publishShortcut(context, sender)

        val style = NotificationCompat.MessagingStyle(sender)
            .addMessage(title, System.currentTimeMillis(), sender)

        val builder = NotificationCompat.Builder(context, CHANNEL)
            // The cup in the status bar, the app mark on the permanent row: the two notices are
            // told apart by their glyph before any text is read.
            .setSmallIcon(R.drawable.ic_notification)
            .setShortcutId(SHORTCUT_ID)
            .setStyle(style)
            .setAutoCancel(true)
            .setContentIntent(open)

        // Set on the notification as well as on the channel: a reader who edited the channel in
        // system settings keeps their choice there, and the channel wins.
        builder
            .setSound(null)
            .setVibrate(longArrayOf(0, 220, 140, 220))
            .setDefaults(0)
            .setPriority(NotificationCompat.PRIORITY_HIGH)

        try {
            ContextCompat.getSystemService(context, NotificationManager::class.java)
                ?.notify(NOTIFICATION_ID, builder.build())
        } catch (_: Exception) {
            // A notification that cannot be posted is not worth failing a reply over.
        }
        // The channel asks for vibration as well, but a system that suppresses notification
        // vibration leaves the reader with a silent row. The device is asked directly so the
        // motion happens either way.
        vibrate(context)
    }

    private fun vibrate(context: Context) {
        try {
            val vibrator = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                ContextCompat.getSystemService(context, android.os.VibratorManager::class.java)
                    ?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                ContextCompat.getSystemService(context, android.os.Vibrator::class.java)
            } ?: return
            if (!vibrator.hasVibrator()) return
            val effect = android.os.VibrationEffect
                .createWaveform(longArrayOf(0, 220, 140, 220), -1)
            // Tagged as a notification on purpose. A vibration with no usage is filed under
            // UNKNOWN, and a device whose intensity table sets UNKNOWN to OFF drops it without a
            // trace — the reader gets a row and no motion.
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                vibrator.vibrate(
                    effect,
                    android.os.VibrationAttributes.Builder()
                        .setUsage(android.os.VibrationAttributes.USAGE_NOTIFICATION)
                        .build(),
                )
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(
                    effect,
                    android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION)
                        .build(),
                )
            }
        } catch (_: Exception) {}
    }

    /**
     * Queues the notice for a reply the page just reported as ended, giving an automatic
     * continuation a moment to start. A continuation cancels this through [cancelScheduled].
     */
    fun scheduleEnd(context: Context, reason: String, produced: Boolean, floor: Int) {
        val app = context.applicationContext
        val task = object : Runnable {
            override fun run() {
                val run = synchronized(pendingLock) {
                    if (pendingEnd === this) {
                        pendingEnd = null
                        true
                    } else {
                        false
                    }
                }
                if (run) finished(app, reason, produced, floor)
            }
        }
        synchronized(pendingLock) {
            pendingEnd?.let { mainHandler.removeCallbacks(it) }
            pendingEnd = task
            mainHandler.postDelayed(task, END_SETTLE_MS)
        }
    }

    fun cancelScheduled() {
        synchronized(pendingLock) {
            pendingEnd?.let { mainHandler.removeCallbacks(it) }
            pendingEnd = null
        }
    }

    fun createChannels(context: Context) {
        val manager = ContextCompat.getSystemService(context, NotificationManager::class.java) ?: return
        try {
            // A channel created without a pattern asks the system for "the default one", and a
            // device that has no default for a silent channel plays nothing. The pattern is
            // written in, and a channel from an earlier build is replaced once to pick it up:
            // Android ignores changes to a channel that already exists.
            val existing = manager.getNotificationChannel(CHANNEL)
            if (existing != null && existing.vibrationPattern == null) {
                manager.deleteNotificationChannel(CHANNEL)
            }
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL,
                    context.getString(R.string.generation_channel_vibrate),
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = context.getString(R.string.generation_channel_desc)
                    setSound(null, null)
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0, 220, 140, 220)
                    setShowBadge(true)
                }
            )
            // A channel nothing is posted to still shows up in the system list, where it reads as
            // a setting for a notice that never arrives.
            listOf(
                "generation_channel_silent",
                "generation_channel_sound",
                "generation_channel",
            ).forEach { manager.deleteNotificationChannel(it) }
        } catch (_: Exception) {}
    }

    /** Clears a notice the reader has already acted on. */
    fun clear(context: Context) {
        cancelScheduled()
        try {
            ContextCompat.getSystemService(context, NotificationManager::class.java)
                ?.cancel(NOTIFICATION_ID)
        } catch (_: Exception) {}
    }

    /** Reports an end that needs no continuation window. */
    fun finishedNow(context: Context, reason: String, produced: Boolean, floor: Int) {
        cancelScheduled()
        finished(context, reason, produced, floor)
    }

    /**
     * Whether the reader is actually looking at the tavern.
     *
     * The screen counts as much as the page does: a phone left face up with the display timed out
     * still reports the activity as visible, and a notice suppressed on that basis never reaches
     * anyone — the wait it was meant to end had already sent the reader away.
     */
    private fun tavernOnScreen(context: Context): Boolean {
        if (!ApplicationState.appVisible || !ApplicationState.tavernPageOpen) return false
        val power = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        return power?.isInteractive ?: true
    }

    private fun canPost(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    /** The reply is over; the memory pass may queue behind it again. */
    fun markFinished() {
        GenerationState.set(false)
    }
}
