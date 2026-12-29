plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "fr.nouvellesdumonde.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "fr.nouvellesdumonde.app"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    // Seule dépendance externe : la tâche quotidienne de 9 h (notification).
    implementation("androidx.work:work-runtime-ktx:2.9.0")
}
