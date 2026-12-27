// SPDX-FileCopyrightText: Copyright 2026 Hokkaido contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package org.yuzu.yuzu_emu.utils

import android.app.Application
import android.content.Context
import androidx.core.content.edit
import androidx.fragment.app.FragmentActivity
import androidx.preference.PreferenceManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import org.yuzu.yuzu_emu.R
import org.yuzu.yuzu_emu.YuzuApplication
import org.yuzu.yuzu_emu.model.Game

/**
 * Which engine runs a game: Egg NS Reborn's emulator, or DroidPlay Core (the game's code natively, NVN on Vulkan)
 * for a game imported from a DroidPlay game app (DroidPlay.kt).
 */
object GameEngine {
    enum class Choice { AUTO, EMULATE, NATIVE }

    /** DroidPlay's game process (the :droidplay module's manifest): it runs none of the emulator's setup. */
    fun isEmbeddedProcess(): Boolean = Application.getProcessName()?.endsWith(":game") == true

    private fun key(game: Game) = "game_engine_" + game.programIdHex.uppercase()

    fun choice(context: Context, game: Game): Choice {
        val stored = PreferenceManager.getDefaultSharedPreferences(context)
            .getString(key(game), null)
        return Choice.entries.firstOrNull { it.name == stored } ?: Choice.AUTO
    }

    fun setChoice(context: Context, game: Game, choice: Choice) {
        PreferenceManager.getDefaultSharedPreferences(context).edit {
            if (choice == Choice.AUTO) remove(key(game)) else putString(key(game), choice.name)
        }
    }

    /** Whether DroidPlay can run the game: only an imported game is a choice. */
    fun supports(game: Game): Boolean =
        !game.isHomebrew && DroidPlay.isImported(YuzuApplication.appContext, game)

    /** What Auto picks: DroidPlay for an imported game, the emulator for the rest. */
    fun autoIsNative(game: Game): Boolean = supports(game)

    fun usesNative(context: Context, game: Game): Boolean = when (choice(context, game)) {
        Choice.NATIVE, Choice.AUTO -> supports(game)
        Choice.EMULATE -> false
    }

    fun nativeName(context: Context, game: Game): String = context.getString(R.string.game_engine_native)

    fun describe(context: Context, game: Game): String = when (choice(context, game)) {
        Choice.EMULATE -> context.getString(R.string.game_engine_emulate)
        Choice.NATIVE -> nativeName(context, game)
        Choice.AUTO -> context.getString(
            R.string.game_engine_auto_now,
            if (autoIsNative(game)) nativeName(context, game)
            else context.getString(R.string.game_engine_emulate)
        )
    }

    /**
     * Starts a game in its engine (Game properties › Engine): every way of starting a game comes here.
     * [useCustom] is the game's own settings rather than the global ones; DroidPlay has its own.
     * [emulate] starts it in the emulator.
     */
    fun start(activity: FragmentActivity, game: Game, useCustom: Boolean = true, emulate: () -> Unit) {
        if (!usesNative(activity, game)) {
            emulate()
        } else if (!DroidPlay.hasData(activity, game)) {
            MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.droidplay_needs_data)
                .setMessage(activity.getString(R.string.droidplay_needs_data_description, game.title))
                .setPositiveButton(R.string.game_engine_play_here) { _, _ -> emulate() }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        } else {
            DroidPlay.launch(activity, game)
        }
    }

    /**
     * Removes the game's save folder and what DroidPlay keeps beside it, which would bring the save back (its
     * swap and journal folders, <save>.*, and its device save, <save>_device). Blocks: call it off the main thread.
     * False when something stayed.
     */
    fun deleteSave(context: Context, game: Game): Boolean {
        val save = File(game.saveDir)
        val parent = save.parentFile ?: return !save.exists() || save.deleteRecursively()
        var ok = true
        parent.listFiles()?.filter {
            it.name == save.name || it.name.startsWith(save.name + ".") ||
                it.name.startsWith(save.name + "_device")
        }?.forEach { ok = it.deleteRecursively() && ok }
        return ok
    }
}
