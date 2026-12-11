plugins {
    id("com.android.application")
}

// Release signing comes from the environment (or -P properties), never from the repository:
//   ALARMA_KEYSTORE, ALARMA_KEYSTORE_PASSWORD, ALARMA_KEY_ALIAS, ALARMA_KEY_PASSWORD
// Without them the release APK is signed with the local debug key (fine for your own phone).
fun secret(name: String): String? =
    (project.findProperty(name) as String?) ?: System.getenv(name)

android {
    namespace = "app.alarma.sync"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.alarma.sync"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
    }

    signingConfigs {
        val keystore = secret("ALARMA_KEYSTORE")
        if (keystore != null) {
            create("release") {
                storeFile = file(keystore)
                storePassword = secret("ALARMA_KEYSTORE_PASSWORD")
                keyAlias = secret("ALARMA_KEY_ALIAS")
                keyPassword = secret("ALARMA_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = true
    }

    dependenciesInfo {
        // no dependency metadata block in the APK
        includeInApk = false
        includeInBundle = false
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
}
