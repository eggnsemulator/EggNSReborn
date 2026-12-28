// SPDX-FileCopyrightText: Copyright 2026 Egg NS Reborn contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package org.yuzu.yuzu_emu.utils

import android.content.Context
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject

/**
 * DroidPlay's shader translator (dmsh_xlate) on the phone: the first part of preparing a game without a computer. It is a
 * native program (NativeAOT, tools/droidplay/build_xlate.sh) shipped as libdmsh_xlate.so, so Android unpacks it where an app
 * may run programs (its native library folder).
 */
object DroidPlayXlate {
    private const val SELFTEST = "droidplay/xlate_selftest.json"

    fun executable(context: Context): File = File(context.applicationInfo.nativeLibraryDir, "libdmsh_xlate.so")

    fun isPresent(context: Context): Boolean = executable(context).let { it.isFile && it.canExecute() }

    /** Runs the translator: (exit code, what it printed). */
    fun run(context: Context, vararg args: String, timeoutSeconds: Long = 600): Pair<Int, String> {
        val p = ProcessBuilder(listOf(executable(context).path) + args)
            .redirectErrorStream(true)
            .start()
        val out = StringBuilder()
        val reader = Thread { p.inputStream.bufferedReader().forEachLine { out.appendLine(it) } }
        reader.start()
        if (!p.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
            p.destroyForcibly()
            reader.join(1000)
            return -1 to out.toString() + "\n(timed out after $timeoutSeconds s)"
        }
        reader.join(5000)
        return p.exitValue() to out.toString()
    }

    private fun sha256(f: File): String =
        MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }

    /**
     * The self-test (tools/droidplay/make_xlate_selftest.sh): the calls DroidPlay's translator tests make, recorded with the
     * SHA-256 of what DroidPlay's own translator wrote. Each runs here; every file must come out the same. A report to show.
     */
    fun selfTest(context: Context, progress: (String) -> Unit): String {
        if (!isPresent(context)) {
            return "The shader translator isn't in this build (libdmsh_xlate.so)."
        }
        val fx = JSONObject(context.assets.open(SELFTEST).bufferedReader().readText())
        val work = File(context.cacheDir, "xlate_selftest")
        work.deleteRecursively()
        val inputs = File(work, "in").apply { mkdirs() }
        val names = fx.getJSONObject("inputs")
        for (h in names.keys()) {
            File(inputs, "$h.bin").writeBytes(hexBytes(names.getString(h)))
        }

        val started = System.nanoTime()
        val (shaCode, shaOut) = run(context, "--source-sha", timeoutSeconds = 60)
        val sha = shaOut.trim()
        val calls = fx.getJSONArray("calls")
        var files = 0
        var bad = 0
        val details = StringBuilder()
        for (i in 0 until calls.length()) {
            if (i % 10 == 0) progress("Translating test shaders… ${i + 1} of ${calls.length()}")
            val call = calls.getJSONObject(i)
            val dir = File(work, "call$i").apply { mkdirs() }
            val jobs = File(dir, "jobs.json")
            jobs.writeText(fix(call.getJSONArray("jobs"), inputs).toString())
            val out = File(dir, "out")
            val (code, printed) = run(context, jobs.path, out.path)
            val want = call.getJSONObject("outputs")
            val got = (out.listFiles() ?: emptyArray()).filter { it.isFile }.associate { it.name to sha256(it) }
            files += want.length()
            val same = code == call.getInt("rc") && got.size == want.length() &&
                got.all { (name, h) -> want.optString(name) == h }
            if (!same) {
                bad++
                if (bad <= 5) {
                    details.appendLine(
                        "Run ${i + 1}: exit $code (expected ${call.getInt("rc")}), " +
                            "${got.count { (n, h) -> want.optString(n) == h }} of ${want.length()} files the same. " +
                            printed.lines().take(3).joinToString(" ")
                    )
                }
            }
        }
        val seconds = (System.nanoTime() - started) / 1e9
        work.deleteRecursively()
        val expectSha = fx.getString("source_sha")
        return buildString {
            appendLine(
                if (bad == 0 && shaCode == 0 && sha == expectSha) {
                    "Passed: the phone translated every test shader exactly as DroidPlay does on a computer."
                } else {
                    "Failed: $bad of ${calls.length()} runs differ from DroidPlay's translator."
                }
            )
            appendLine()
            appendLine("Translator: $sha (DroidPlay's: $expectSha)")
            appendLine("${calls.length()} runs, $files files, in ${"%.1f".format(seconds)} s")
            if (details.isNotEmpty()) {
                appendLine()
                append(details)
            }
        }
    }

    private fun fix(v: Any, inputs: File): Any = when (v) {
        is String -> if (v.startsWith("@")) File(inputs, v.substring(1) + ".bin").path else v
        is JSONArray -> JSONArray().also { a -> for (i in 0 until v.length()) a.put(fix(v.get(i), inputs)) }
        is JSONObject -> JSONObject().also { o -> for (k in v.keys()) o.put(k, fix(v.get(k), inputs)) }
        else -> v
    }

    private fun hexBytes(s: String): ByteArray = ByteArray(s.length / 2) { i ->
        ((Character.digit(s[2 * i], 16) shl 4) or Character.digit(s[2 * i + 1], 16)).toByte()
    }
}
