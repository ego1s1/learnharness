plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.learnharness.android"
    compileSdk = 37
    compileSdkMinor = 2
    // Pinned so the QuickJS build uses the same NDK as the compile spike.
    ndkVersion = "27.2.12479018"

    defaultConfig {
        // Placeholder: needs operator confirmation before release.
        applicationId = "com.learnharness.android"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"

        // libquickjs.so is built for arm64 only; the spike measured this ABI.
        ndk {
            abiFilters += "arm64-v8a"
        }

        externalNativeBuild {
            cmake {
                // Android 15+ needs 16 KB page-aligned LOAD segments; NDK 27
                // still defaults arm64 to 4 KB. CMakeLists.txt repeats the
                // flag so a direct CMake build keeps the same alignment.
                arguments += "-DCMAKE_SHARED_LINKER_FLAGS=-Wl,-z,max-page-size=16384"
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all { test ->
                // Golden fixtures are real user data read through production
                // projections; tests never write to them.
                test.systemProperty(
                    "learnharness.goldenDataDir",
                    rootProject.file("../tests/fixtures/golden-data").absolutePath,
                )
            }
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

ksp {
    // Versioned Room schemas so later migrations can be written and tested.
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)

    debugImplementation(libs.androidx.compose.ui.tooling)
}

// Stage the session-notes plugin frontend (built dist) into assets for the
// WebView host. Missing dist warns instead of failing ordinary builds; the
// host surfaces the absence as diagnostics.
val stageSessionNotesPlugin by tasks.registering(Copy::class) {
    val dist = rootProject.file("../plugins/session-notes/dist")
    if (dist.exists()) {
        from(dist)
        into(file("src/main/assets/plugins/session-notes"))
    } else {
        doFirst { logger.warn("session-notes dist missing; plugin host will show diagnostics. Build it with npm run build in plugins/session-notes.") }
    }
}
tasks.matching { it.name.startsWith("merge") && it.name.endsWith("Assets") }.configureEach {
    dependsOn(stageSessionNotesPlugin)
}
