plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.sniperoftdm.emberfrost"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.sniperoftdm.emberfrost"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 33
        versionName = "3.1.0-stage1b"

        ndk {
            val dualAbi = findProperty("emberfrost.dualAbi")?.toString()?.toBoolean() == true
            abiFilters += if (dualAbi) listOf("arm64-v8a", "x86_64") else listOf("arm64-v8a")
        }

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables.useSupportLibrary = true
    }

    signingConfigs {
        val ksPath = System.getenv("EMBERFROST_KEYSTORE_PATH")
            ?: findProperty("emberfrost.keystorePath")?.toString()
        val ksPass = System.getenv("EMBERFROST_KEYSTORE_PASSWORD")
            ?: findProperty("emberfrost.keystorePassword")?.toString()
        val ksAlias = System.getenv("EMBERFROST_KEY_ALIAS")
            ?: findProperty("emberfrost.keyAlias")?.toString()
        val ksKeyPass = System.getenv("EMBERFROST_KEY_PASSWORD")
            ?: findProperty("emberfrost.keyPassword")?.toString()

        create("release") {
            if (!ksPath.isNullOrBlank() && file(ksPath).exists() &&
                !ksPass.isNullOrBlank() && !ksAlias.isNullOrBlank() && !ksKeyPass.isNullOrBlank()
            ) {
                storeFile = file(ksPath)
                storePassword = ksPass
                keyAlias = ksAlias
                keyPassword = ksKeyPass
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            val releaseSign = signingConfigs.getByName("release")
            val hasReleaseKeystore = releaseSign.storeFile?.exists() == true
            if (hasReleaseKeystore) {
                signingConfig = releaseSign
            } else {
                val isCi = System.getenv("CI")?.equals("true", ignoreCase = true) == true
                if (isCi) {
                    throw org.gradle.api.GradleException(
                        "Missing release keystore in CI! Set EMBERFROST_KEYSTORE_PATH, EMBERFROST_KEYSTORE_PASSWORD, EMBERFROST_KEY_ALIAS, EMBERFROST_KEY_PASSWORD."
                    )
                } else {
                    logger.warn(
                        "WARNING: Release keystore not configured (EMBERFROST_KEYSTORE_PATH missing). " +
                            "Leaving release APK unsigned/debug-fallback for local verification only — NEVER ship as production-signed."
                    )
                    signingConfig = signingConfigs.getByName("debug")
                }
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":core-camera"))
    implementation(project(":core-video"))
    implementation(project(":core-native"))
    implementation(project(":core-gl"))
    implementation(project(":core-ml"))
    implementation(project(":core-storage"))
    implementation(project(":core-field"))
    implementation(project(":core-root"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit4)
    androidTestImplementation(libs.androidx.test.ext.junit)
}

tasks.register("verifyCameraZeroInternet") {
    group = "verification"
    description = "Fails if EmberFrost Camera release manifest declares INTERNET or ACCESS_NETWORK_STATE."
    dependsOn("processReleaseMainManifest")
    doLast {
        val mergedManifest = layout.buildDirectory
            .file("intermediates/merged_manifest/release/processReleaseMainManifest/AndroidManifest.xml")
            .get().asFile
        if (!mergedManifest.exists()) {
            throw org.gradle.api.GradleException("Merged camera release manifest not found at ${mergedManifest.path}")
        }
        val text = mergedManifest.readText()
        val forbidden = listOf("android.permission.INTERNET", "android.permission.ACCESS_NETWORK_STATE")
        val violations = forbidden.filter { text.contains(it) }
        if (violations.isNotEmpty()) {
            throw org.gradle.api.GradleException(
                "PRIVACY GATE FAILED: :app release manifest contains forbidden permissions: $violations"
            )
        }
        logger.lifecycle("PRIVACY GATE PASSED: :app release has ZERO internet permissions.")
    }
}
