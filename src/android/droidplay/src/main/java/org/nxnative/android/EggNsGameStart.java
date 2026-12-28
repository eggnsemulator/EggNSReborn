// SPDX-FileCopyrightText: Copyright 2026 Egg NS Reborn contributors
// SPDX-License-Identifier: MIT
package org.nxnative.android;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.system.Os;
import android.util.Log;
import android.widget.Toast;
import java.io.FileInputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.util.regex.Pattern;

/**
 * Starts a DroidPlay game imported into Egg NS Reborn, in the game's process (":game", as GameActivity), the way
 * DroidPlay's GameStart does for a game app: what the host must find at its start goes into this process's
 * environment first, then GameActivity starts here.
 *
 * Extras: "game" (title ID, capitals), "romfs" (a content URI of the game's .romfs file, when its RomFS is not in
 * the game's folder) or "romfs_path" (its path, an imported folder's RomFS.img left on another volume), "romfs_bytes" (its size from game.json), "save" (Egg NS's save folder of the game, shared with
 * the emulator; DroidPlay keeps the same files in its own saves/<title ID>), "opmode" ("0" handheld, "1" docked).
 */
public class EggNsGameStart extends Activity {
    static final String TAG = "DroidPlay";
    static final Pattern ID = Pattern.compile("[0-9A-F]{16}");

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Intent in = getIntent();
        String id = in.getStringExtra("game");
        if (id == null || !ID.matcher(id).matches()) { fail("No game to start"); return; }
        try {
            String romfs = in.getStringExtra("romfs"), romfsPath = in.getStringExtra("romfs_path");
            if (romfs != null || romfsPath != null) {
                ParcelFileDescriptor p = romfsPath != null
                    ? ParcelFileDescriptor.open(new java.io.File(romfsPath), ParcelFileDescriptor.MODE_READ_ONLY)
                    : getContentResolver().openFileDescriptor(Uri.parse(romfs), "r");
                if (p == null) { fail("The game's data file can't be opened: pick it again on the game's page"); return; }
                long size = p.getStatSize(), want = in.getLongExtra("romfs_bytes", -1);
                if (want > 0 && size >= 0 && size < want) { p.close(); fail("The game's data file is shorter than the game needs: pick the right .romfs file"); return; }
                if (!romfsMark(p)) { p.close(); fail("The picked file isn't a RomFS image: pick the game's .romfs file"); return; }
                int fd = p.detachFd();   // stays open for the process's life: the host reads the RomFS through it
                Os.setenv("DM_ROMFS", "fd:" + fd + ":0:" + (want > 0 ? want : size), true);
            }
            String save = in.getStringExtra("save");
            if (save != null && !save.isEmpty()) {
                new java.io.File(save).mkdirs();
                Os.setenv("DM_SAVE", save, true);
            }
            String opmode = in.getStringExtra("opmode");
            if (opmode != null) Os.setenv("DM_OPMODE", opmode, false);
        } catch (Exception e) {
            Log.e(TAG, "start", e); fail("Couldn't start the game: " + e.getMessage()); return;
        }
        Intent g = new Intent(this, GameActivity.class).putExtra("game", id).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
        startActivity(g);
        finish();
        overridePendingTransition(0, 0);
    }

    // DroidPlay's RomFS image begins with its mark, "DMROMFS1" (dm/host/romfs_image.h checks the rest)
    static boolean romfsMark(ParcelFileDescriptor p) {
        try {
            FileChannel ch = new FileInputStream(p.getFileDescriptor()).getChannel();
            ByteBuffer bb = ByteBuffer.allocate(8);
            if (ch.read(bb, 0) < 8) return false;
            return new String(bb.array(), java.nio.charset.StandardCharsets.US_ASCII).equals("DMROMFS1");
        } catch (Exception e) { return false; }
    }

    void fail(String why) {
        Log.e(TAG, "[RED] " + why);
        Toast.makeText(this, why, Toast.LENGTH_LONG).show();
        finish();
        // nothing of the game started in this process: end it, so the next start is a fresh one
        android.os.Process.killProcess(android.os.Process.myPid());
    }
}
