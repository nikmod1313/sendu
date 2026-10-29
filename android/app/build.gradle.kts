plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// Firebase phone login switches on when android/app/google-services.json exists (never committed).
// Without it (CI, fresh clones) the app builds with dev auth against a local server. -Psendu.auth=dev forces dev auth.
val hasFirebaseConfig = file("google-services.json").exists()
val useFirebaseAuth = hasFirebaseConfig && project.findProperty("sendu.auth") != "dev"
if (hasFirebaseConfig) apply(plugin = "com.google.gms.google-services")

android {
    namespace = "app.sendu"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.sendu"
        minSdk = 29
        targetSdk = 35
        versionCode = 5
        versionName = "0.5.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Where the app talks to. Override per machine in ~/.gradle/gradle.properties or with -P, e.g.
        // -Psendu.apiBase=http://192.168.1.20:8787 -Psendu.webBase=http://192.168.1.20:5173
        val apiBase = (project.findProperty("sendu.apiBase") as String?) ?: "http://10.0.2.2:8787"
        val webBase = (project.findProperty("sendu.webBase") as String?) ?: "http://10.0.2.2:5173"
        buildConfigField("String", "API_BASE", "\"$apiBase\"")
        buildConfigField("String", "WEB_BASE", "\"$webBase\"")
        buildConfigField("boolean", "FIREBASE_AUTH", "$useFirebaseAuth")
    }

    buildTypes {
        release {
            // R8: shrinks and optimises the code; Compose screens open several times faster than in debug.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Test releases are signed with the local debug key so they install over debug builds.
            // Play Store builds get a real upload key in Phase 10.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }

    // Cross-platform crypto vectors live in /shared; both JVM and device tests read the same file.
    sourceSets["test"].resources.srcDir(layout.buildDirectory.dir("generated/vectors"))
    sourceSets["androidTest"].assets.srcDir(layout.buildDirectory.dir("generated/vectors"))
    testOptions.unitTests.isReturnDefaultValues = true
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

val copyVectors by tasks.registering(Copy::class) {
    from(rootProject.file("../shared/test-vectors.json"))
    into(layout.buildDirectory.dir("generated/vectors"))
}
tasks.matching { it.name.startsWith("process") && (it.name.contains("UnitTest") || it.name.contains("AndroidTest")) }
    .configureEach { dependsOn(copyVectors) }
tasks.matching { it.name.contains("AndroidTestAssets") || it.name.contains("UnitTestJavaRes") }
    .configureEach { dependsOn(copyVectors) }

dependencies {
    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.service)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.work.runtime)
    implementation(libs.hilt.work)
    ksp(libs.hilt.androidx.compiler)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.coroutines.play.services)
    implementation(libs.okhttp)
    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx)

    implementation(libs.exifinterface)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.lazysodium.android) {
        artifact { type = "aar" }
        exclude(group = "net.java.dev.jna") // the JNA aar below carries the Android native libs
    }
    implementation(libs.jna) { artifact { type = "aar" } }

    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.lazysodium.java)
    testImplementation(libs.jna)
    testImplementation(libs.okhttp.mockwebserver)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext)
    androidTestImplementation(libs.room.testing)
    androidTestImplementation(libs.coroutines.test)
}
