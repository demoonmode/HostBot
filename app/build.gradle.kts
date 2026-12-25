import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.hostbot"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.hostbot"
        minSdk = 26
        targetSdk = 35
        versionCode = 24
        versionName = "2.4"
    }

    // Release signing key is NOT stored in the repo.
    // Locally: put hostbot.jks next to this file and create ../keystore.properties.
    // GitHub Actions: secrets KEYSTORE_BASE64, KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD.
    val ksProps = Properties().apply {
        val f = rootProject.file("keystore.properties")
        if (f.exists()) f.inputStream().use { load(it) }
    }
    fun ks(name: String, env: String): String? = ksProps.getProperty(name) ?: System.getenv(env)
    val ksFile = ks("storeFile", "KEYSTORE_FILE")?.let { rootProject.file(it) }
    val hasKey = ksFile != null && ksFile.exists()

    signingConfigs {
        if (hasKey) create("hostbot") {
            storeFile = ksFile
            storePassword = ks("storePassword", "KEYSTORE_PASSWORD")
            keyAlias = ks("keyAlias", "KEY_ALIAS")
            keyPassword = ks("keyPassword", "KEY_PASSWORD")
        }
    }

    buildTypes {
        getByName("debug") {
            if (hasKey) signingConfig = signingConfigs.getByName("hostbot")
        }
        getByName("release") {
            isMinifyEnabled = false
            // Without the key the release APK is signed with the debug key (test builds only).
            signingConfig = if (hasKey) signingConfigs.getByName("hostbot") else signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
}

tasks.withType<Test>().configureEach {
    // Screenshot tests write PNGs here (override with -Dshots.dir=...)
    systemProperty("shots.dir", System.getProperty("shots.dir") ?: layout.buildDirectory.dir("shots").get().asFile.path)
    System.getenv("ROBOLECTRIC_REPO")?.let { systemProperty("robolectric.dependency.repo.url", it) }
    maxHeapSize = "3g"
}
