plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.sniperoftdm.emberfrost.nativecore"
    compileSdk = libs.versions.compileSdk.get().toInt()
    ndkVersion = libs.versions.ndkVersion.get()

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
        consumerProguardFiles("consumer-rules.pro")

        ndk {
            val dualAbi = findProperty("emberfrost.dualAbi")?.toString()?.toBoolean() == true
            abiFilters += if (dualAbi) listOf("arm64-v8a", "x86_64") else listOf("arm64-v8a")
        }

        externalNativeBuild {
            cmake {
                cppFlags += listOf("-std=c++20", "-O3", "-fno-exceptions", "-fno-rtti")
                arguments += listOf(
                    "-DANDROID_STL=c++_shared",
                    "-DEMBERFROST_BUILD_ANDROID=ON",
                    "-DEMBERFROST_BUILD_TESTS=OFF"
                )
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("CMakeLists.txt")
            version = libs.versions.cmakeVersion.get()
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    testImplementation(libs.junit4)
}
