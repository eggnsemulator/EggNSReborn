// SPDX-FileCopyrightText: Copyright 2026 Egg NS Reborn
// SPDX-License-Identifier: GPL-3.0-or-later

package org.yuzu.yuzu_emu.utils

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import org.yuzu.yuzu_emu.BuildConfig
import org.yuzu.yuzu_emu.R

/**
 * Keeps the last app crash (a Kotlin or Java exception) in a file, and shows it on the next
 * launch so it can be copied into a bug report. Crashes in the emulator core are written by the
 * native recorder (native_crash.cpp) to their own file and shown the same way.
 */
object CrashReporter {
    private const val FILE_NAME = "last_crash.txt"
    private const val NATIVE_FILE_NAME = "last_native_crash.txt"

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
        if (files.isEmpty()) {
            return
        }
        val report = files.joinToString("\n\n") { it.readText() }.take(12000)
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
}
