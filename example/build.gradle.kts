plugins {
    id("com.android.application")
    id("com.ncorti.ktfmt.gradle")
}

android {
    namespace = "com.example.shop"
    compileSdk = 36

    defaultConfig {
        minSdk = 23
        targetSdk = 36
        versionCode = 7
        versionName = "1.2.0"
        // From the setup page of your project:
        // ./gradlew :example:installRelease -PapiKey=dp_… -Phost=https://…
        buildConfigField(
            "String",
            "API_KEY",
            "\"${providers.gradleProperty("apiKey").getOrElse("dp_…")}\"",
        )
        buildConfigField(
            "String",
            "HOST",
            "\"${providers.gradleProperty("host").getOrElse("https://…")}\"",
        )
    }

    buildFeatures { buildConfig = true }

    buildTypes {
        release {
            // As in the store, to show that the SDK needs no rules of its own.
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

ktfmt { kotlinLangStyle() }

dependencies { implementation(project(":")) }
