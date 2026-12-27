// SPDX-FileCopyrightText: Copyright 2026 Egg NS Reborn contributors
// SPDX-License-Identifier: GPL-3.0-or-later

// DroidPlay Core (https://github.com/enjoyerofslop/droidplay-core, MIT) built into Egg NS Reborn: its game screen's
// Java classes (upstream/, copied by tools/android/sync_droidplay.sh at the release UPSTREAM.txt names) and a loader
// (src/main/cpp). A game's host comes with the game, imported from a DroidPlay game app built by that same release.

plugins {
    id("com.android.library")
}

val upstream: Map<String, String> = file("UPSTREAM.txt").readLines()
    .filter { '=' in it && !it.startsWith("#") }
    .associate { it.substringBefore('=').trim() to it.substringAfter('=').trim() }

android {
    namespace = "org.nxnative.android"
    compileSdk = 36
    ndkVersion = "28.2.13676358"

    defaultConfig {
        minSdk = 29
        consumerProguardFiles("consumer-rules.pro")
        buildConfigField("String", "DROIDPLAY_VERSION", "\"${upstream.getValue("version")}\"")
        buildConfigField("String", "DROIDPLAY_COMMIT", "\"${upstream.getValue("commit")}\"")
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    buildTypes {
        create("relWithDebInfo") {
            initWith(getByName("release"))
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.31.5"
        }
    }

    sourceSets.getByName("main") {
        java.srcDirs("upstream/java", "src/main/java")
    }

    lint {
        abortOnError = false
    }
}
