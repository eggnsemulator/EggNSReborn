// SPDX-FileCopyrightText: Copyright 2026 Egg NS Reborn contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package org.yuzu.yuzu_emu.utils

import android.content.Context
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipInputStream

/**
 * Python for DroidPlay's tools on the phone (tools/droidplay/python/build_python.sh): python.org's Android build as a program
 * (libdpython.so, in the native library folder where an app may run programs), the standard library and site-packages
 * (Capstone's binding, lz4, fontTools) from assets/droidplay/python.zip, and DroidPlay's tools from core.zip, unpacked once
 * per build into <files>/droidplay/python-<stamp>/.
 */
object DroidPlayPython {
    private const val STAMP = "droidplay/python.stamp"

    fun executable(context: Context): File = File(context.applicationInfo.nativeLibraryDir, "libdpython.so")

    fun isPresent(context: Context): Boolean = executable(context).let { it.isFile && it.canExecute() }

    private fun stamp(context: Context): String =
        context.assets.open(STAMP).bufferedReader().readText().trim()

    /** The unpacked home: prefix (lib/python3.14, site-packages) and core (DroidPlay's tools). Unpacks when needed. */
    @Synchronized
    fun home(context: Context, progress: (String) -> Unit = {}): File {
        val root = File(context.filesDir, "droidplay")
        val home = File(root, "python-${stamp(context)}")
        if (File(home, ".done").isFile) return home.also { link(root, it) }
        root.listFiles()?.filter { it.name.startsWith("python-") && it != home }?.forEach { it.deleteRecursively() }
        home.deleteRecursively()
        progress("Unpacking Python…")
        unzip(context, "droidplay/python.zip", File(home, "prefix"))
        progress("Unpacking DroidPlay's tools…")
        unzip(context, "droidplay/core.zip", File(home, "core"))
        val bin = File(home, "bin").apply { mkdirs() }
        for (name in listOf("python3", "python")) {   // the tools and their tests start Python by name too
            android.system.Os.symlink(executable(context).path, File(bin, name).path)
        }
        File(home, ".done").writeText("ok")
        link(root, home)
        return home
    }

    /** files/droidplay/current → the home: where Python started with a bare environment looks (launcher.c). */
    private fun link(root: File, home: File) {
        val current = File(root, "current")
        if (runCatching { android.system.Os.readlink(current.path) }.getOrNull() == home.path) return
        current.delete()   // the link itself, never what it points to
        android.system.Os.symlink(home.path, current.path)
    }

    private fun unzip(context: Context, asset: String, dst: File) {
        val root = dst.canonicalPath + File.separator
        val buf = ByteArray(1 shl 16)
        ZipInputStream(context.assets.open(asset).buffered(1 shl 16)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val out = File(dst, e.name)
                if (!out.canonicalPath.startsWith(root)) throw java.io.IOException("a file outside the folder: ${e.name}")
                if (e.isDirectory) {
                    out.mkdirs()
                    continue
                }
                out.parentFile?.mkdirs()
                out.outputStream().use { o ->
                    while (true) {
                        val n = z.read(buf)
                        if (n <= 0) break
                        o.write(buf, 0, n)
                    }
                }
            }
        }
    }

    /** Runs Python with [args] in [cwd] (DroidPlay's tools by default): (exit code, what it printed). */
    fun run(
        context: Context,
        args: List<String>,
        cwd: File? = null,
        env: Map<String, String> = emptyMap(),
        timeoutSeconds: Long = 600
    ): Pair<Int, String> {
        val home = home(context)
        val libs = context.applicationInfo.nativeLibraryDir
        val pb = ProcessBuilder(listOf(executable(context).path) + args)
            .directory(cwd ?: File(home, "core"))
            .redirectErrorStream(true)
        pb.environment().apply {
            put("PATH", File(home, "bin").path + ":" + (System.getenv("PATH") ?: "/system/bin"))
            put("PYTHONHOME", File(home, "prefix").path)
            put("PYTHONPATH", File(home, "prefix/site-packages").path)
            put("PYTHONUNBUFFERED", "1")
            put("PYTHONDONTWRITEBYTECODE", "1")
            put("LIBCAPSTONE_PATH", libs)
            put("LD_LIBRARY_PATH", libs)
            put("HOME", context.filesDir.path)
            put("TMPDIR", context.cacheDir.path)
            put("DM_REWRITE_J", "1")   // patch_nso.py's workers: Android's Python has no _multiprocessing
            put("DROIDPLAY_XLATE", DroidPlayXlate.executable(context).path)
            putAll(env)
        }
        val p = pb.start()
        val out = StringBuilder()
        val reader = Thread { p.inputStream.bufferedReader().forEachLine { synchronized(out) { out.appendLine(it) } } }
        reader.start()
        if (!p.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
            p.destroyForcibly()
            reader.join(1000)
            return -1 to synchronized(out) { out.toString() } + "\n(timed out after $timeoutSeconds s)"
        }
        reader.join(5000)
        return p.exitValue() to synchronized(out) { out.toString() }
    }

    /**
     * DroidPlay's Python tests on the phone (python_selftest.txt: those that pass from the same core.zip on a computer with
     * only Python). Each test file runs in its own process, two at a time. A report to show.
     */
    fun selfTest(context: Context, progress: (String) -> Unit): String {
        if (!isPresent(context)) return "Python isn't in this build (libdpython.so)."
        val started = System.nanoTime()
        home(context, progress)
        val (vc, version) = run(context, listOf("-c", "import sys, capstone, lz4; print(sys.version.split()[0], capstone.__version__, lz4.__version__)"), timeoutSeconds = 60)
        if (vc != 0) {
            return "Failed: Python doesn't start.\n\n" + version.lines().takeLast(12).joinToString("\n")
        }
        // a line: a test file, then the names of its tests the phone can't run (eggns_selftest.py skips them)
        val tests = context.assets.open("droidplay/python_selftest.txt").bufferedReader().readLines()
            .map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        val done = AtomicInteger()
        val ran = AtomicInteger()
        val skipped = AtomicInteger()
        val failed = java.util.Collections.synchronizedList(mutableListOf<Pair<String, String>>())
        val pool = Executors.newFixedThreadPool(2)
        tests.forEach { t ->
            pool.execute {
                val (code, text) = run(context, listOf("eggns_selftest.py") + t.split(Regex("""\s+""")), timeoutSeconds = 300)
                Regex("""^Ran (\d+) test""", RegexOption.MULTILINE).find(text)?.let { ran.addAndGet(it.groupValues[1].toInt()) }
                Regex("""skipped=(\d+)""").find(text)?.let { skipped.addAndGet(it.groupValues[1].toInt()) }
                if (code != 0) failed += t to text
                progress("Running DroidPlay's tests… ${done.incrementAndGet()} of ${tests.size}")
            }
        }
        pool.shutdown()
        pool.awaitTermination(2, TimeUnit.HOURS)
        val seconds = (System.nanoTime() - started) / 1e9
        val report = buildString {
            appendLine(
                if (failed.isEmpty()) "Passed: DroidPlay's tools run on the phone as on a computer."
                else "Failed: ${failed.size} of ${tests.size} test files fail on the phone."
            )
            appendLine()
            appendLine("Python, Capstone, lz4: ${version.trim()}")
            appendLine("${tests.size} test files, ${ran.get()} tests (${skipped.get()} skipped), in ${"%.0f".format(seconds)} s")
            failed.sortedBy { it.first }.take(6).forEach { (t, text) ->
                appendLine()
                appendLine(t.substringAfterLast('/'))
                val lines = text.lines()
                val err = lines.indexOfFirst { it.startsWith("ERROR:") || it.startsWith("FAIL:") }
                val tail = if (err >= 0) lines.drop(err).filter { it.isNotBlank() }.take(8) else lines.filter { it.isNotBlank() }.takeLast(8)
                tail.forEach { appendLine("  " + it.take(160)) }
            }
        }
        failed.forEach { (t, text) -> Log.info("[DroidPlay] python self-test $t failed:\n${text.takeLast(4000)}") }
        return report
    }
}
