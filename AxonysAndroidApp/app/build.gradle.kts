import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.kapt)
    alias(libs.plugins.paparazzi)
}

android {
    namespace = "com.axonys.ai"
    compileSdk = 37

    val secretsFile = rootProject.file("secrets.properties")
    val secrets = Properties().apply {
        if (secretsFile.exists()) {
            load(secretsFile.inputStream())
        }
    }

    defaultConfig {
        applicationId = "com.axonys.ai"
        minSdk = 31
        targetSdk = 37
        versionCode = 24
        versionName = "1.7.2"

        // Surchargeable au build pour le banc de simulation :
        // ./gradlew ... -PaxonysServerUrl=http://10.0.2.2:8000/
        val defaultServerUrl = (project.findProperty("axonysServerUrl") as String?)
            ?: secrets.getProperty("SERVER_URL")
            ?: "https://axonysai.duckdns.org/"

        buildConfigField("String", "GOOGLE_CLIENT_ID", "\"${secrets.getProperty("GOOGLE_CLIENT_ID") ?: ""}\"")
        buildConfigField("String", "DEFAULT_SERVER_URL", "\"$defaultServerUrl\"")
        buildConfigField("String", "MODEL_DOWNLOAD_KEY", "\"${secrets.getProperty("MODEL_DOWNLOAD_KEY") ?: ""}\"")
        buildConfigField("String", "FIREBASE_API_KEY", "\"${secrets.getProperty("FIREBASE_API_KEY") ?: ""}\"")
        buildConfigField("String", "FIREBASE_APP_ID", "\"${secrets.getProperty("FIREBASE_APP_ID") ?: ""}\"")
        buildConfigField("String", "FIREBASE_PROJECT_ID", "\"${secrets.getProperty("FIREBASE_PROJECT_ID") ?: ""}\"")
        buildConfigField("String", "FIREBASE_SENDER_ID", "\"${secrets.getProperty("FIREBASE_SENDER_ID") ?: ""}\"")
        val configuredAdmobAppId = secrets.getProperty("ADMOB_APP_ID")?.trim().orEmpty()
        val manifestAdmobAppId = configuredAdmobAppId.ifBlank {
            "ca-app-pub-3940256099942544~3347511713"
        }
        val configuredBannerId = secrets.getProperty("ADMOB_SETTINGS_BANNER_ID")?.trim().orEmpty()
        val manifestBannerId = configuredBannerId.ifBlank {
            "ca-app-pub-3940256099942544/6300978111"
        }
        val configuredRewardedId = secrets.getProperty("ADMOB_REWARDED_ID")?.trim().orEmpty()
        val manifestRewardedId = configuredRewardedId.ifBlank {
            "ca-app-pub-3940256099942544/5224354917"
        }
        buildConfigField("String", "ADMOB_APP_ID", "\"$manifestAdmobAppId\"")
        buildConfigField("String", "ADMOB_SETTINGS_BANNER_ID", "\"$manifestBannerId\"")
        buildConfigField("String", "ADMOB_REWARDED_ID", "\"$manifestRewardedId\"")
        manifestPlaceholders["ADMOB_APP_ID"] = manifestAdmobAppId

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    kotlinOptions {
        jvmTarget = "21"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

base {
    archivesName.set("AxonysAI")
}

dependencies {
    testImplementation(libs.junit)
    testImplementation(libs.paparazzi)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(platform(libs.firebase.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.commonmark)
    
    // Coil pour les images
    implementation(libs.coil.compose)
    
    // Retrofit pour Hugging Face API
    implementation(libs.retrofit)
    implementation(libs.converter.gson)
    
    // WorkManager pour les tâches en arrière-plan (Morning Briefing)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.kotlinx.coroutines.android)
    
    // Google Sign-In
    implementation(libs.play.services.auth)
    
    // Google Location
    implementation(libs.play.services.location)
    implementation(libs.firebase.messaging)
    implementation(libs.play.services.ads)
    implementation(libs.user.messaging.platform)
    implementation(libs.play.billing)
    
    // Security for EncryptedSharedPreferences
    implementation(libs.androidx.security.crypto)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    kapt(libs.androidx.room.compiler)

    // LiteRT-LM est le runtime recommandé pour les LLM locaux.
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.16.1")

    // Axonys XR Module
    implementation(project(":axonys-xr"))
}
