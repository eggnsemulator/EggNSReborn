// SPDX-FileCopyrightText: Copyright 2026 Egg NS Reborn contributors
// SPDX-License-Identifier: MIT
//
// The NativeActivity's library for DroidPlay games in Egg NS Reborn (AndroidManifest.xml android.app.lib_name), after
// DroidPlay Core's dm/android/loader.c (MIT). DroidPlay's own app carries a host per game in its lib/ folder; Egg NS
// carries none: a game imported from a DroidPlay game app brings its host, libdmhost_<title ID>.so, which the import
// keeps in <internal files>/droidplay/<title ID>/. The activity's intent extra "game" names the title ID; this loader
// opens that game's host from there and forwards ANativeActivity_onCreate to it. The game runs in a process of its
// own (android:process=":game"): a host cannot be loaded twice, so every start is a fresh process.
#include <android/log.h>
#include <android/native_activity.h>
#include <dlfcn.h>
#include <jni.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#define LOG(...) __android_log_print(ANDROID_LOG_INFO, "DroidPlay", __VA_ARGS__)   // the host's tag (front_android.c)

static int intent_game(ANativeActivity *a, char *game, size_t cap) {
    JNIEnv *e = a->env; jobject act = a->clazz; game[0] = 0;
    jclass ac = (*e)->GetObjectClass(e, act);
    jmethodID gi = (*e)->GetMethodID(e, ac, "getIntent", "()Landroid/content/Intent;");
    jobject in = gi ? (*e)->CallObjectMethod(e, act, gi) : NULL;
    if (!in) { (*e)->ExceptionClear(e); return 0; }
    jclass ic = (*e)->GetObjectClass(e, in);
    jmethodID gs = (*e)->GetMethodID(e, ic, "getStringExtra", "(Ljava/lang/String;)Ljava/lang/String;");
    jstring key = (*e)->NewStringUTF(e, "game");
    jstring v = gs ? (jstring)(*e)->CallObjectMethod(e, in, gs, key) : NULL;
    if (v) { const char *s = (*e)->GetStringUTFChars(e, v, NULL); if (s) { snprintf(game, cap, "%s", s); (*e)->ReleaseStringUTFChars(e, v, s); } }
    (*e)->ExceptionClear(e);
    return game[0] != 0;
}

static int valid_id(const char *s) {   // 16 hexadecimal digits: no path can be made of it
    if (strlen(s) != 16) return 0;
    for (const char *p = s; *p; p++) if (!((*p >= '0' && *p <= '9') || (*p >= 'A' && *p <= 'F'))) return 0;
    return 1;
}

__attribute__((visibility("default"))) void ANativeActivity_onCreate(ANativeActivity *a, void *saved, size_t saved_size) {
    char game[64];
    if (!intent_game(a, game, sizeof game) || !valid_id(game)) {
        LOG("[RED] loader: started without a game (intent extra \"game\" = a title ID in capitals): nothing to run"); ANativeActivity_finish(a); return; }
    char lib[1024];
    snprintf(lib, sizeof lib, "%s/droidplay/%s/libdmhost_%s.so", a->internalDataPath, game, game);
    void *h = dlopen(lib, RTLD_NOW | RTLD_GLOBAL);
    if (!h) { LOG("[RED] loader: %s can't be opened (%s): import the game's DroidPlay app in Egg NS again", lib, dlerror()); ANativeActivity_finish(a); return; }
    void (*create)(ANativeActivity *, void *, size_t) = (void (*)(ANativeActivity *, void *, size_t))dlsym(h, "ANativeActivity_onCreate");
    if (!create) { LOG("[RED] loader: %s has no ANativeActivity_onCreate", lib); ANativeActivity_finish(a); return; }
    LOG("loader: %s", lib);
    create(a, saved, saved_size);
}
