plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose)
}

android {
    namespace = "com.purefiles.explorer"
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "com.purefiles.explorer"
        minSdk = 30
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = 10
        versionName = "1.0.8"
    }
    buildTypes {
        debug { versionNameSuffix = "-dev" }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        create("performance") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            versionNameSuffix = "-perf"
            matchingFallbacks += "release"
        }
    }
    sourceSets.getByName("performance").manifest.srcFile("src/debug/AndroidManifest.xml")
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { jvmToolchain(17) }

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.activity.compose)
    implementation(libs.material3)
    implementation(libs.icons)
    implementation(libs.lifecycle.compose)
    implementation(libs.viewmodel)
    implementation(libs.datastore)
    testImplementation(libs.junit)
    androidTestImplementation(libs.android.runner)
    androidTestImplementation(libs.junit)
}


if (providers.gradleProperty("pfRustTest").orNull == "true") {
    android.sourceSets.getByName("androidTest").jniLibs.srcDir(layout.buildDirectory.dir("rustTest"))
}
