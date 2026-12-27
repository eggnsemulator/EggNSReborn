// SPDX-FileCopyrightText: Copyright 2026 Egg NS Reborn
// SPDX-License-Identifier: GPL-3.0-or-later

package org.yuzu.yuzu_emu.utils

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import org.yuzu.yuzu_emu.NativeLibrary
import org.yuzu.yuzu_emu.BuildConfig
import org.yuzu.yuzu_emu.R

/**
 * Keeps the last app crash (a Kotlin or Java exception) in a file, and shows it on the next
 * launch so it can be copied into a bug report. Crashes in the emulator core are written by the
 * native recorder (native_crash.cpp) to their own file and shown the same way. When Android ends
 * the app itself (out of memory, a kill signal, a freeze) neither recorder runs, so on Android 11
 * and newer the reason Android kept for that exit is shown as well.
 */
object CrashReporter {
    private const val FILE_NAME = "last_crash.txt"
    private const val NATIVE_FILE_NAME = "last_native_crash.txt"
    private const val PREFS = "eggns_crash_reporter"
    private const val LAST_EXIT_KEY = "last_exit_timestamp"
    private const val SESSION_FILE_NAME = "emulation_session"

    /** Notes that a game is running in this process; [markSessionEnded] removes the note. */
    fun markSessionStarted(context: Context) {
        try {
            File(context.filesDir, SESSION_FILE_NAME).writeText(android.os.Process.myPid().toString())
        } catch (_: Exception) {
        }
    }

    fun markSessionEnded(context: Context) {
        File(context.filesDir, SESSION_FILE_NAME).delete()
    }

    /**
     * True when the last game's session note is from another process: that process ended while
     * the game ran, though it may have looked like only the game stopped (Android can reopen the
     * app where it was).
     */
    private fun sessionEndedAbnormally(context: Context): Boolean {
        val file = File(context.filesDir, SESSION_FILE_NAME)
        if (!file.exists()) {
            return false
        }
        val pid = file.readText().trim().toIntOrNull()
        if (pid == android.os.Process.myPid()) {
            return false
        }
        file.delete()
        return true
    }

    fun install(context: Context) {
        val file = File(context.filesDir, FILE_NAME)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                file.writeText(
                    buildString {
                        appendLine("Egg NS Reborn ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                        appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
                        appendLine("Thread: ${thread.name}")
                        appendLine()
                        append(throwable.stackTraceToString())
                    }
                )
            } catch (_: Exception) {
                // Never let the report get in the way of the crash itself.
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    fun showIfCrashed(activity: AppCompatActivity) {
        val files = listOf(FILE_NAME, NATIVE_FILE_NAME)
            .map { File(activity.filesDir, it) }
            .filter { it.exists() }
        val abnormal = sessionEndedAbnormally(activity)
        var exitReport = readExitReasons(activity, includeAll = abnormal)
        if (abnormal && exitReport.isEmpty()) {
            exitReport = "The last game stopped without shutting down, and Android kept no " +
                "reason for it."
        } else if (abnormal) {
            exitReport = "The last game stopped without shutting down.\n" + exitReport
        }
        if (files.isEmpty() && exitReport.isEmpty()) {
            return
        }
        val report = (listOf(exitReport) + files.map { it.readText() })
            .filter { it.isNotBlank() }
            .joinToString("\n\n")
            .take(12000)
        files.forEach { it.delete() }
        if (report.isBlank()) {
            return
        }

        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.eggns_crash_title)
            .setMessage(activity.getString(R.string.eggns_crash_body) + "\n\n" + report.lines().take(14).joinToString("\n"))
            .setPositiveButton(R.string.eggns_crash_copy) { _, _ ->
                val clipboard = activity.getSystemService(ClipboardManager::class.java)
                clipboard.setPrimaryClip(ClipData.newPlainText("Egg NS Reborn crash", report))
                Toast.makeText(activity, R.string.eggns_crash_copied, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    /**
     * Returns why Android ended the app since the last launch, if it was not the user or the app
     * itself. Only exits newer than the last one reported are returned, so each is shown once.
     */
    private fun readExitReasons(context: Context, includeAll: Boolean = false): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return ""
        }
        return try {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val lastSeen = prefs.getLong(LAST_EXIT_KEY, 0L)
            val manager = context.getSystemService(ActivityManager::class.java) ?: return ""
            val exits = manager.getHistoricalProcessExitReasons(context.packageName, 0, 8)
            val newest = exits.maxOfOrNull { it.timestamp } ?: 0L
            // With no exit on record yet, mark now: otherwise the first crash after installing
            // would be taken for an old exit and never shown.
            val mark = if (lastSeen == 0L) maxOf(newest, System.currentTimeMillis()) else newest
            prefs.edit().putLong(LAST_EXIT_KEY, maxOf(mark, lastSeen)).apply()
            if (lastSeen == 0L && !includeAll) {
                // First launch with this reporter: older exits may be from long ago.
                return ""
            }
            exits.filter { it.timestamp > lastSeen && (includeAll || isUnexpected(it.reason)) }
                .sortedBy { it.timestamp }
                .joinToString("\n\n") { describeExit(it) }
                .let {
                    if (it.isEmpty()) {
                        it
                    } else {
                        "Egg NS Reborn ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\n" +
                            "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), " +
                            "${Build.MANUFACTURER} ${Build.MODEL}\n\n" + it
                    }
                }
        } catch (_: Exception) {
            ""
        }
    }

    private fun isUnexpected(reason: Int): Boolean =
        when (reason) {
            ApplicationExitInfo.REASON_EXIT_SELF,
            ApplicationExitInfo.REASON_USER_REQUESTED,
            ApplicationExitInfo.REASON_USER_STOPPED,
            ApplicationExitInfo.REASON_PACKAGE_UPDATED,
            ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE,
            ApplicationExitInfo.REASON_PERMISSION_CHANGE -> false
            else -> true
        }

    /**
     * Writes how the app's last three processes ended to the log file, whatever the reason, at
     * each start: the log of a session Android ended stops without a word, and its reason is only
     * known from the next start.
     */
    fun logRecentExits(context: Context) {
        // The last emulator crash too: the pop-up deletes its file once shown, and the log is
        // what gets sent with a report.
        try {
            File(context.filesDir, NATIVE_FILE_NAME).takeIf { it.exists() }?.readText()
                ?.lines()?.take(80)?.forEach { NativeLibrary.logFrontend("Previous crash: $it") }
        } catch (_: Exception) {
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return
        }
        try {
            val manager = context.getSystemService(ActivityManager::class.java) ?: return
            manager.getHistoricalProcessExitReasons(context.packageName, 0, 8).forEach { exit ->
                describeExit(exit).lines().forEach { NativeLibrary.logFrontend("Previous exit: $it") }
            }
        } catch (_: Exception) {
        }
    }

    private fun describeExit(info: ApplicationExitInfo): String {
        val reason = when (info.reason) {
            ApplicationExitInfo.REASON_LOW_MEMORY -> "Android closed it to free memory (low memory)"
            ApplicationExitInfo.REASON_SIGNALED ->
                "Android sent it signal ${info.status}" +
                    if (info.status == 9) " (killed, often to free memory)" else ""
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "Native crash"
            ApplicationExitInfo.REASON_CRASH -> "Java crash"
            ApplicationExitInfo.REASON_ANR -> "Stopped responding (ANR)"
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "Used too much of a system resource"
            ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "Failed to start"
            ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "A process it depends on died"
            ApplicationExitInfo.REASON_FREEZER -> "Ended while frozen by Android"
            else -> "Other (code ${info.reason})"
        }
        val pssMb = info.pss / 1024
        val rssMb = info.rss / 1024
        return buildString {
            appendLine("Android exit report: $reason")
            appendLine("Process: ${info.processName}, at ${java.util.Date(info.timestamp)}")
            appendLine("Memory at exit: PSS $pssMb MB, RSS $rssMb MB, importance ${info.importance}")
            info.description?.takeIf { it.isNotBlank() }?.let { appendLine("Detail: $it") }
        }.trimEnd()
    }
}
