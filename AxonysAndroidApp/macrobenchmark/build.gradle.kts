import java.util.Properties

plugins {
    alias(libs.plugins.android.test)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.baselineprofile)
}

android {
    namespace = "com.axonys.ai.macrobenchmark"
    compileSdk = 37

    defaultConfig {
        minSdk = 31
        targetSdk = 37
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        targetProjectPath = ":app"
        // Le manifeste fusionné du module de test hérite du meta-data Ads de
        // l'app : sans placeholder explicite ici, MobileAdsInitProvider
        // crashe au démarrage du process de test (« Missing application ID »).
        val secretsFile = rootProject.file("secrets.properties")
        val secrets = Properties().apply {
            if (secretsFile.exists()) load(secretsFile.inputStream())
        }
        // Module de mesure jamais livré (aucun APK/AAB produit depuis lui) :
        // le placeholder de test ne sert qu'à laisser le process de bench
        // démarrer quand aucun identifiant réel n'est configuré localement.
        val admobAppId = secrets.getProperty("ADMOB_APP_ID")?.trim().orEmpty()
            .ifBlank { "ca-app-pub-3940256099942544~3347511713" }
        manifestPlaceholders["ADMOB_APP_ID"] = admobAppId
    }

    // Aucun build type sur mesure : le plugin baselineprofile crée les
    // variantes benchmarkRelease alignées sur l'app (tâche generate côté :app).

    experimentalProperties["android.experimental.self-instrumenting"] = true

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    kotlinOptions {
        jvmTarget = "21"
    }
}

dependencies {
    implementation(project(":app"))
    implementation(libs.androidx.benchmark.macro.junit4)
    implementation(libs.androidx.uiautomator)
    implementation(libs.androidx.junit)
    // Alignement sur l'app (core 1.10.1) : les versions transitives récentes
    // de benchmark-macro référencent des APIs supprimées de SDK 37 (échec R8).
    implementation(libs.androidx.core.ktx)
    implementation(libs.error.prone.annotations)
}
