import com.android.build.gradle.internal.cxx.configure.gradleLocalProperties
import java.net.URI

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("kotlin-parcelize")
    id("com.google.dagger.hilt.android")
    id("com.google.devtools.ksp")
}

val rustCrate = rootProject.layout.projectDirectory.dir("rust/health-export")
val rustLibraries = layout.buildDirectory.dir("generated/rust/jniLibs")
val rustBindings = layout.buildDirectory.dir("generated/rust/kotlin")

android {
    namespace = "com.healthsync"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.healthsync"
        minSdk = 29
        targetSdk = 34
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }

        // The Rust library is only built for ARM phones
        resourceConfigurations += listOf("zh", "en")
        ndk.abiFilters += listOf("arm64-v8a", "armeabi-v7a")

        // Strava OAuth Configuration - values loaded from local.properties or Gradle/system properties
        val localProps = gradleLocalProperties(rootDir)
        fun requiredSecret(name: String): String {
            val value = (project.findProperty(name) as? String)?.takeIf { it.isNotBlank() }
                ?: localProps.getProperty(name)?.takeIf { it.isNotBlank() }
                ?: System.getenv(name)?.takeIf { it.isNotBlank() }

            if (value.isNullOrBlank()) {
                throw GradleException("Missing $name. Add it to local.properties or pass as a Gradle property.")
            }
            return value
        }

        val redirectUri = requiredSecret("STRAVA_REDIRECT_URI")
        val parsedRedirect = URI(redirectUri)

        buildConfigField("String", "STRAVA_CLIENT_ID", "\"${requiredSecret("STRAVA_CLIENT_ID")}\"")
        buildConfigField("String", "STRAVA_CLIENT_SECRET", "\"${requiredSecret("STRAVA_CLIENT_SECRET")}\"")
        buildConfigField("String", "STRAVA_REDIRECT_URI", "\"$redirectUri\"")
        
        // AppAuth redirect scheme
        manifestPlaceholders["appAuthRedirectScheme"] = parsedRedirect.scheme
        manifestPlaceholders["stravaRedirectScheme"] = parsedRedirect.scheme
        manifestPlaceholders["stravaRedirectHost"] = parsedRedirect.host
        manifestPlaceholders["stravaRedirectPath"] = parsedRedirect.path.takeIf { path -> path.isNotBlank() } ?: "/"
    }

    sourceSets["main"].jniLibs.srcDir(rustLibraries)
    sourceSets["main"].kotlin.srcDir(rustBindings)

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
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
    
    kotlinOptions {
        jvmTarget = "17"
    }
    
    buildFeatures {
        compose = true
        buildConfig = true
    }
    
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.6"
    }
    
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            // Only read by Kotlin reflection and the coroutine debugger, which the app does not use
            excludes += listOf("/kotlin/**", "DebugProbesKt.bin", "/META-INF/*.version", "/META-INF/**/*.kotlin_module")
        }
        // Compressed inside the APK: a smaller download, unpacked by Android at install
        jniLibs.useLegacyPackaging = true
        dex.useLegacyPackaging = true
    }
}

// The Rust library in rust/health-export builds the exported files.
// Needs Rust, cargo-ndk and the Android NDK; see README.
val buildRustLibraries by tasks.registering(Exec::class) {
    inputs.dir(rustCrate.dir("src"))
    inputs.files(rustCrate.file("Cargo.toml"), rustCrate.file("Cargo.lock"))
    outputs.dir(rustLibraries)
    workingDir(rustCrate)
    environment("ANDROID_HOME", android.sdkDirectory.path)
    commandLine(
        "cargo", "ndk",
        "--target", "arm64-v8a",
        "--target", "armeabi-v7a",
        "--platform", android.defaultConfig.minSdk.toString(),
        "--output-dir", rustLibraries.get().asFile.path,
        "build", "--release", "--locked"
    )
}

// The library built for this computer: the unit tests load it, and UniFFI reads it.
val buildRustForHost by tasks.registering(Exec::class) {
    workingDir(rustCrate)
    commandLine("cargo", "build", "--locked")
}

// UniFFI reads the finished library and writes the Kotlin code that calls it.
// It needs the symbol names, which the Android libraries leave out to save space.
val generateRustBindings by tasks.registering(Exec::class) {
    dependsOn(buildRustForHost)
    inputs.dir(rustCrate.dir("src"))
    inputs.file(rustCrate.file("uniffi.toml"))
    outputs.dir(rustBindings)
    workingDir(rustCrate)
    commandLine(
        "cargo", "run", "--quiet", "--locked", "--features", "bindgen", "--bin", "uniffi-bindgen", "--",
        "generate", rustCrate.file("target/debug/" + System.mapLibraryName("health_export")).asFile.path,
        "--language", "kotlin", "--no-format",
        "--out-dir", rustBindings.get().asFile.path
    )
}

tasks.named("preBuild") {
    dependsOn(generateRustBindings, buildRustLibraries)
}

tasks.withType<Test>().configureEach {
    dependsOn(buildRustForHost)
    // Robolectric needs this to close files on JDK 17
    jvmArgs("--add-opens=java.base/java.io=ALL-UNNAMED")
    systemProperty("jna.library.path", rustCrate.dir("target/debug").asFile.path)
}

dependencies {
    // Calls into the Rust export library
    implementation("net.java.dev.jna:jna:5.17.0@aar")

    // JSON for stored records
    implementation("com.google.code.gson:gson:2.10.1")

    // Samsung Health Data SDK - Add the AAR file to app/libs/
    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.aar"))))
    
    // AndroidX Core
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.6.2")
    implementation("androidx.activity:activity-compose:1.8.1")
    
    // Jetpack Compose
    implementation(platform("androidx.compose:compose-bom:2023.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.navigation:navigation-compose:2.7.5")
    
    // Hilt Dependency Injection
    implementation("com.google.dagger:hilt-android:2.48.1")
    ksp("com.google.dagger:hilt-compiler:2.48.1")
    implementation("androidx.hilt:hilt-navigation-compose:1.1.0")
    
    // Room Database
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    
    // Networking
    implementation("com.squareup.retrofit2:retrofit:2.9.0")
    implementation("com.squareup.retrofit2:converter-gson:2.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:logging-interceptor:4.12.0")
    
    // OAuth
    implementation("net.openid:appauth:0.11.1")
    
    // WorkManager for background sync
    implementation("androidx.work:work-runtime-ktx:2.9.0")
    implementation("androidx.hilt:hilt-work:1.1.0")
    ksp("androidx.hilt:hilt-compiler:1.1.0")
    
    // DataStore for preferences
    implementation("androidx.datastore:datastore-preferences:1.0.0")
    
    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
    
    // Testing
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.11.1")
    testImplementation("androidx.test:core:1.5.0")
    testImplementation("net.java.dev.jna:jna:5.17.0")
    testImplementation(platform("androidx.compose:compose-bom:2023.10.01"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.1.5")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.5.1")
    androidTestImplementation(platform("androidx.compose:compose-bom:2023.10.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
