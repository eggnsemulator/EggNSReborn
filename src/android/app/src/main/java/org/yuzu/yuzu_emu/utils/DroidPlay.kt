// SPDX-FileCopyrightText: Copyright 2026 Egg NS Reborn contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package org.yuzu.yuzu_emu.utils

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import org.json.JSONObject
import org.nxnative.android.BuildConfig as DroidPlayBuild
import org.nxnative.android.EggNsGameStart
import org.yuzu.yuzu_emu.R
import org.yuzu.yuzu_emu.model.Game

/**
 * DroidPlay Core games in Egg NS Reborn. A game is prepared on a computer with DroidPlay (Manage › Build a game app,
 * or build_android_from_nsp.py --game-apk), by the DroidPlay release Egg NS carries (DroidPlayBuild.DROIDPLAY_VERSION).
 * Its game app APK holds the game's host (lib/arm64-v8a/libdmhost_<title ID>.so) and the game's files (assets/game/,
 * laid out as DroidPlay's games/<title ID>/); a game too big for an APK has its RomFS beside it as <name>.romfs.
 *
 * Import puts them where DroidPlay's game screen looks: the files in <external files>/games/<title ID>/ (the RomFS
 * too, when the APK holds it), the host in <internal files>/droidplay/<title ID>/ (src/android/droidplay loader.c).
 * A .romfs file is read where it lies, through a persistable grant, as DroidPlay's game apps do.
 */
object DroidPlay {
    val version: String get() = DroidPlayBuild.DROIDPLAY_VERSION

    private const val ROMFS = "RomFS.img"
    private const val SPV_ZIP = "spv.zip"
    private const val MARK = ".eggns_import"

    fun titleId(game: Game): String = game.programIdHex.uppercase(Locale.ROOT).padStart(16, '0')

    private fun gameDir(context: Context, id: String): File =
        File(context.getExternalFilesDir(null) ?: context.filesDir, "games/$id")

    private fun hostFile(context: Context, id: String): File =
        File(context.filesDir, "droidplay/$id/libdmhost_$id.so")

    private fun romfsKey(id: String) = "droidplay_romfs_$id"

    private fun gameJson(context: Context, id: String): JSONObject? = runCatching {
        JSONObject(File(gameDir(context, id), "game.json").readText())
    }.getOrNull()

    /** Whether the game is imported: its host and its code are in place. */
    fun isImported(context: Context, game: Game): Boolean {
        val id = titleId(game)
        return hostFile(context, id).isFile &&
            File(gameDir(context, id), "code/main.fixups.tsv").isFile
    }

    /** The DroidPlay version the imported game was built with, or null. */
    fun importedVersion(context: Context, game: Game): String? = runCatching {
        File(gameDir(context, titleId(game)), MARK).readText().trim()
    }.getOrNull()

    /** The RomFS size game.json gives (0: none). */
    fun romfsBytes(context: Context, game: Game): Long =
        gameJson(context, titleId(game))?.optLong("romfs_bytes", 0) ?: 0

    /** Whether the game's data is a .romfs file beside its game app, which the player picks. */
    fun usesDataFile(context: Context, game: Game): Boolean {
        val dir = gameDir(context, titleId(game))
        return romfsBytes(context, game) > 0 && !File(dir, ROMFS).isFile && !File(dir, "RomFS").isDirectory
    }

    /** Whether the game's data is in its folder (the APK held it) or a picked .romfs file is known. */
    fun hasData(context: Context, game: Game): Boolean {
        val id = titleId(game)
        if (File(gameDir(context, id), ROMFS).isFile || File(gameDir(context, id), "RomFS").isDirectory) {
            return true
        }
        if (romfsBytes(context, game) <= 0) {
            return true
        }
        return romfsUri(context, id) != null
    }

    private fun romfsUri(context: Context, id: String): Uri? =
        PreferenceManager.getDefaultSharedPreferences(context).getString(romfsKey(id), null)?.let { Uri.parse(it) }

    /** Keeps the picked .romfs file (a persistable read grant). Null when it fits the game, else why not. */
    fun setRomfs(context: Context, game: Game, uri: Uri): String? {
        val id = titleId(game)
        val want = romfsBytes(context, game)
        val pfd = runCatching { context.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
            ?: return context.getString(R.string.droidplay_unreadable)
        pfd.use {
            val mark = ByteArray(8)
            val read = runCatching {
                java.io.FileInputStream(it.fileDescriptor).use { s -> s.read(mark) }
            }.getOrDefault(-1)
            if (read < 8 || String(mark, Charsets.US_ASCII) != "DMROMFS1") {
                return context.getString(R.string.droidplay_romfs_not_romfs)
            }
            if (want > 0 && it.statSize in 0 until want) {
                return context.getString(R.string.droidplay_romfs_too_small)
            }
        }
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        PreferenceManager.getDefaultSharedPreferences(context).edit { putString(romfsKey(id), uri.toString()) }
        return null
    }

    /**
     * Imports a DroidPlay game app ([apk]) for [game]. [progress] hears what it is doing. Null when it is in, else
     * why not. Blocks for minutes on a big game: call it off the main thread.
     */
    fun import(context: Context, game: Game, apk: Uri, progress: (String) -> Unit): String? {
        val id = titleId(game)
        val pfd = runCatching { context.contentResolver.openFileDescriptor(apk, "r") }.getOrNull()
            ?: return context.getString(R.string.droidplay_unreadable)
        return pfd.use { descriptor ->
            val path = "/proc/self/fd/${descriptor.fd}"
            val info = runCatching {
                context.packageManager.getPackageArchiveInfo(path, PackageManager.GET_META_DATA)
            }.getOrNull() ?: return@use context.getString(R.string.droidplay_not_game_app)
            if (!info.packageName.startsWith("org.nxnative.game.")) {
                return@use context.getString(R.string.droidplay_not_game_app)
            }
            val built = (info.versionName ?: "").removePrefix("v")
            if (built != version.removePrefix("v")) {
                return@use context.getString(R.string.droidplay_wrong_version, built.ifEmpty { "?" }, version)
            }
            try {
                ZipFile(File(path)).use { zip -> unpack(context, zip, id, built, progress) }
            } catch (e: Exception) {
                e.message ?: e.toString()
            }
        }
    }

    private fun unpack(context: Context, zip: ZipFile, id: String, built: String, progress: (String) -> Unit): String? {
        val json = zip.getEntry("assets/game/game.json")
            ?: return context.getString(R.string.droidplay_not_game_app)
        val meta = JSONObject(zip.getInputStream(json).bufferedReader().readText())
        val gameId = meta.optString("title_id").uppercase(Locale.ROOT)
        if (gameId != id) {
            return context.getString(R.string.droidplay_other_game, meta.optString("name", gameId), gameId)
        }
        val hostEntry = zip.getEntry("lib/arm64-v8a/libdmhost_$id.so")
            ?: return context.getString(R.string.droidplay_no_host)

        val dir = gameDir(context, id)
        // What the host reads is replaced whole (a new build can drop files); env.txt and launcher.txt stay
        for (top in listOf("code", "spv", "font", "aoc", ROMFS, MARK)) {
            File(dir, top).deleteRecursively()
        }
        dir.mkdirs()
        val root = dir.canonicalPath + File.separator
        val buf = ByteArray(1 shl 16)
        val entries = zip.entries().toList().filter { !it.isDirectory && it.name.startsWith("assets/game/") }
        entries.forEachIndexed { index, entry ->
            val name = entry.name.removePrefix("assets/game/")
            if (index % 50 == 0) {
                progress(context.getString(R.string.droidplay_import_files, index + 1, entries.size))
            }
            if (name == SPV_ZIP) {
                zip.getInputStream(entry).use { unzip(it, File(dir, "spv"), buf) { n ->
                    progress(context.getString(R.string.droidplay_import_shaders, n))
                } }
                return@forEachIndexed
            }
            val out = File(dir, name)
            if (!out.canonicalPath.startsWith(root)) throw IOException("a file outside the game's folder: $name")
            if (name == ROMFS) progress(context.getString(R.string.droidplay_import_data))
            out.parentFile?.mkdirs()
            zip.getInputStream(entry).use { input -> FileOutputStream(out).use { copy(input, it, buf) } }
        }

        progress(context.getString(R.string.droidplay_import_engine))
        val host = hostFile(context, id)
        host.parentFile?.mkdirs()
        val part = File(host.path + ".part")
        part.delete()
        zip.getInputStream(hostEntry).use { input -> FileOutputStream(part).use { copy(input, it, buf) } }
        host.delete()
        if (!part.renameTo(host)) throw IOException("the game's engine could not be put in place")
        host.setReadOnly()   // loaded code stays unwritten (Android 14's rule for dynamically loaded code)

        File(dir, MARK).writeText(built)
        if (File(dir, ROMFS).isFile) {
            PreferenceManager.getDefaultSharedPreferences(context).edit { remove(romfsKey(id)) }
        }
        return null
    }

    private fun copy(input: InputStream, output: java.io.OutputStream, buf: ByteArray) {
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            output.write(buf, 0, n)
        }
    }

    // spv.zip, a stored ZIP of the translated shaders, into dst (as DroidPlay's GameStart.unzip)
    private fun unzip(input: InputStream, dst: File, buf: ByteArray, count: (Int) -> Unit) {
        val root = dst.canonicalPath + File.separator
        var n = 0
        ZipInputStream(input).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val out = File(dst, e.name)
                if (!out.canonicalPath.startsWith(root)) throw IOException("a file outside the folder: ${e.name}")
                if (e.isDirectory) {
                    out.mkdirs()
                    continue
                }
                out.parentFile?.mkdirs()
                FileOutputStream(out).use { copy(z, it, buf) }
                if (++n % 2000 == 0) count(n)
            }
        }
    }

    /** Deletes the imported game (files, engine, data grant). Its save stays. */
    fun remove(context: Context, game: Game) {
        val id = titleId(game)
        gameDir(context, id).deleteRecursively()
        File(context.filesDir, "droidplay/$id").deleteRecursively()
        File(context.filesDir, "cache/$id").deleteRecursively()
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        prefs.getString(romfsKey(id), null)?.let { uri ->
            runCatching {
                context.contentResolver.releasePersistableUriPermission(
                    Uri.parse(uri), Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        }
        prefs.edit { remove(romfsKey(id)) }
    }

    /** Starts the imported game in DroidPlay's game screen, with Egg NS's save folder for it. */
    fun launch(activity: Activity, game: Game) {
        val id = titleId(game)
        val intent = Intent(activity, EggNsGameStart::class.java)
            .putExtra("game", id)
            .putExtra("save", game.saveDir)
        if (!File(gameDir(activity, id), ROMFS).isFile) {
            romfsUri(activity, id)?.let {
                intent.putExtra("romfs", it.toString())
                intent.putExtra("romfs_bytes", romfsBytes(activity, game))
            }
        }
        activity.startActivity(intent)
    }
}
