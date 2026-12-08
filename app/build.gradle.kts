plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.spindle.vinyl"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "com.spindle.vinyl"
        minSdk = 29
        targetSdk = 36
        versionCode = 3
        versionName = "1.0.2"
    }

    //The release key and its passwords live outside the repo, in ~/.gradle/gradle.properties
    //(SPINDLE_RELEASE_*). Without them (a fresh clone) release builds fall back to the debug key,
    //so they still build and install, but can't update an install signed with the release key.
    val releaseStore = providers.gradleProperty("SPINDLE_RELEASE_STORE_FILE").orNull
        ?.let { file(it) }?.takeIf { it.isFile }
    signingConfigs {
        if (releaseStore != null) create("release") {
            storeFile = releaseStore
            storePassword = providers.gradleProperty("SPINDLE_RELEASE_STORE_PASSWORD").get()
            keyAlias = providers.gradleProperty("SPINDLE_RELEASE_KEY_ALIAS").get()
            keyPassword = providers.gradleProperty("SPINDLE_RELEASE_KEY_PASSWORD").get()
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
        //The release build plus a launch extra that forces an effects level (src/perf DemoMode),
        //for measuring frame rates on a device without touching its settings. Never published.
        create("perf") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.media:media:1.8.0")
    implementation("androidx.palette:palette-ktx:1.1.0")
    implementation("androidx.datastore:datastore-preferences:1.3.0")

    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")

    //Backdrop blur ("frosted glass") and refractive Liquid Glass surfaces
    implementation("dev.chrisbanes.haze:haze:2.2.0")
    implementation("dev.chrisbanes.haze:haze-blur:2.2.0")
    implementation("dev.chrisbanes.haze:haze-blur-materials:2.2.0")
    implementation("dev.chrisbanes.haze:haze-glass:2.2.0")

    //Home screen widget
    implementation("androidx.glance:glance-appwidget:1.2.0")
    implementation("androidx.glance:glance-material3:1.2.0")
    //Glance runs widget updates through WorkManager and pulls in 2.7.1, whose shrinker rules don't
    //keep its Room database under R8 full mode (release crash at startup); the current one does
    implementation("androidx.work:work-runtime-ktx:2.12.0")

    //Lyrics parser / title matcher tests (plain JVM)
    testImplementation("junit:junit:4.13.2")
}
