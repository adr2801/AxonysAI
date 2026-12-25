import java.time.LocalDate
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.baselineprofile)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.kapt)
    alias(libs.plugins.paparazzi)
}

// Phase 0 (14/12) : empreinte du build. Date du jour de compilation et hash
// git court du HEAD au moment du build ; repli « local » si git est absent
// (build hors dépôt). La version ci-dessous reste l'identité principale,
// incrémentée à chaque tranche.
val buildDateIso = LocalDate.now().toString()
val gitShortHash = runCatching {
    val process = ProcessBuilder("git", "rev-parse", "--short=7", "HEAD")
        .directory(rootProject.projectDir)
        .start()
    val hash = process.inputStream.bufferedReader().readText().trim()
    process.waitFor()
    if (process.exitValue() == 0 && hash.isNotBlank()) hash else "local"
}.getOrDefault("local")

// Phase 8 : signature release optionnelle — lue depuis keystore.properties
// (racine AxonysAndroidApp, JAMAIS versionné : .gitignore). Sans fichier,
// la release reste non signée (debug local inchangé) ; avec fichier
// (CI via secrets), bundles/APK signés reproductibles.
val releaseKeystoreProps = Properties().apply {
    val keystoreFile = rootProject.file("keystore.properties")
    if (keystoreFile.exists()) load(keystoreFile.inputStream())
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

    // Identifiants AdMob configurés (secrets.properties) : AUCUN fallback de
    // test ici (contrôle v13). Les identifiants de test ne vivent que dans le
    // build type `debug` ci-dessous ; un build `release` sans identifiants
    // réels échoue au lieu de publier des unités de test.
    val configuredAdmobAppId = secrets.getProperty("ADMOB_APP_ID")?.trim().orEmpty()
    val configuredBannerId = secrets.getProperty("ADMOB_SETTINGS_BANNER_ID")?.trim().orEmpty()
    val configuredRewardedId = secrets.getProperty("ADMOB_REWARDED_ID")?.trim().orEmpty()

    defaultConfig {
        applicationId = "com.axonys.ai"
        minSdk = 31
        targetSdk = 37
        // Phase 0 (14/12) : 27 / 0.8.7 est resté inchangé pendant plusieurs
        // tranches, rendant les builds indiscernables sur l'appareil.
        // 45 / 0.8.25 (contrôle v20) : tranche P0 isolation de compte +
        // drapeau terminal store — doit être discernable de la v19 (44)
        // en capture appareil.
        // 46 / 0.8.26 : variantes d'état de l'avatar générées une fois
        // (travail-écouteurs, écoute, réflexion…) affichées selon la présence.
        // 47 / 0.8.27 : avatars proposés au choix animés en cercle (états
        // vivants, presets améliorés, hook images IA embarquées).
        // 48 / 0.8.28 : animations d'état en boucle sur images IA (travail,
        // attente, réflexion, parole, pause, erreur), presets IA embarqués.
        // 49 / 0.8.29 : presets IA style minimal + boucles vidéo locales
        // idle/working jouées en cercle (media3), repli image sinon.
        // 50 / 0.8.30 : presets régénérés au prompt universel (argile premium
        // mature, états par édition de référence) ; boucles vidéo en attente
        // de régénération assortie (retirées des assets, repli image+code).
        // 51 / 0.8.31 : premières boucles assorties (Nova, Miette), raccord de
        // boucle fondu à l'encodage, pause qui n'anime plus.
        // 52 / 0.8.32 : application du document « Prompt avatar ultra précis » :
        // clips versionnés 720×720/30 img/s ping-pong, sélection de la version
        // la plus haute, fondu enchaîné 500 ms entre états, douze boucles.
        // 53 / 0.8.33 : garde performance vidéo (phase 2 du plan v21) : aucun
        // décodeur sous 40 dp (messages 28, îlot 24–26), un seul candidat
        // vidéo dans la grille de choix, pause en arrière-plan, bitmaps
        // décodés à la taille d'affichage.
        // 54 / 0.8.34 : clips avatar normés à 3,000 s / 90 images en ping-pong
        // (phase 3), boucle vérifiée 0,68–1,02 %, rapport
        // docs/rapport-clips-v54-2026-12-16.md.
        // 55 / 0.8.35 : phase 5 : jeton de compte revérifié avant application
        // (génération options/variantes, identité, avatar, PUT identité) ;
        // prompt universel runtime, options cohérentes, poses par édition de
        // la référence, contrôle qualité bloquant (vide/hors sujet rejeté).
        // 56 / 0.8.36 : phase 4 : présence dérivée des runs serveur et tâches
        // de fond, carte de tâche avec avatar 56 dp/nom/étape/annulation
        // confirmée, état vide du chat incarné, îlot en working, grande icône
        // de notification avec repli preset embarqué.
        // 57 / 0.8.37 : phase 6 (plan v21) — hash AXON sur tous les
        // arguments, limites budget par défaut prudentes et visibles
        // (readiness), refus honoré par dreaming/bilan/décision d'étape,
        // mesure shadow d'attention exposée, métriques de replay enrichies.
        // 58 / 0.8.38 : contrôle v22 — tranche 1, archive buildable restaurée
        // (configuration, compilation, assembleDebug hors ligne OK) et contrôle
        // bloquant d'archive par noms (.pytest_cache, home, caches, artefacts,
        // secrets) avec tâche verifyArchiveClean : échec bruyant avant tout zip.
        // 59 / 0.8.39 : contrôle v22 — tranche 2, avatar central 88 dp et
        // bandeau en fondu sur l'en-tête Discussion, tap avatar ouvrant le
        // centre de contrôle repensé en trois entrées (Identité, Confiance,
        // Avancé caché), priorité working (ACTION) avant attente, signal de
        // présence journalisé (AxonysPresence) pour le diagnostic appareil.
        // 60 / 0.8.40 : retour captures 17/12 — Réglages restauré en accès
        // direct (page 4 + barre 5 entrées), centre par avatar devenu réel
        // (Identité/Confiance/Avancé persistés, nom choisi), Priorités
        // saisie personnelle d'abord puis liste puis préparées en
        // complément, en-tête chat fondu sans ligne dure et avatar réduit
        // au défilement, photo seule envoyable et transmise au modèle vision.
        // 62 / 0.8.42 : contrôle v27 — build identifiable pour la recette
        // appareil du parcours proactif et de la navigation.
        // 63 / 0.8.43 : Play/XR, ticket 6-1283000041581 (appel accepté sous
        // condition le 25/12, PAS une réintégration) — route B mobile seule :
        // le module :axonys-xr est retiré du bundle (voir dependencies),
        // aucune déclaration XR_PROJECTED ne subsiste dans le manifest
        // fusionné, version incrémentée (jamais le même bundle resoumis).
        versionCode = 63
        versionName = "0.8.43"
        buildConfigField("String", "BUILD_DATE", "\"$buildDateIso\"")
        buildConfigField("String", "GIT_HASH", "\"$gitShortHash\"")

        // Surchargeable au build pour le banc de simulation :
        // ./gradlew ... -PaxonysServerUrl=http://10.0.2.2:8000/
        val defaultServerUrl = (project.findProperty("axonysServerUrl") as String?)
            ?: secrets.getProperty("SERVER_URL")
            ?: "https://axonysai.duckdns.org/"

        buildConfigField("String", "GOOGLE_CLIENT_ID", "\"${secrets.getProperty("GOOGLE_CLIENT_ID") ?: ""}\"")
        buildConfigField("String", "DEFAULT_SERVER_URL", "\"$defaultServerUrl\"")
        buildConfigField("String", "FIREBASE_API_KEY", "\"${secrets.getProperty("FIREBASE_API_KEY") ?: ""}\"")
        buildConfigField("String", "FIREBASE_APP_ID", "\"${secrets.getProperty("FIREBASE_APP_ID") ?: ""}\"")
        buildConfigField("String", "FIREBASE_PROJECT_ID", "\"${secrets.getProperty("FIREBASE_PROJECT_ID") ?: ""}\"")
        buildConfigField("String", "FIREBASE_SENDER_ID", "\"${secrets.getProperty("FIREBASE_SENDER_ID") ?: ""}\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    signingConfigs {
        create("release") {
            val storeFilePath = releaseKeystoreProps.getProperty("storeFile")
            if (!storeFilePath.isNullOrBlank()) {
                storeFile = file(storeFilePath)
                storePassword = releaseKeystoreProps.getProperty("storePassword")
                keyAlias = releaseKeystoreProps.getProperty("keyAlias")
                keyPassword = releaseKeystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            // Seul endroit où les identifiants AdMob de test sont tolérés.
            val debugAdmobAppId = configuredAdmobAppId.ifBlank {
                "ca-app-pub-3940256099942544~3347511713"
            }
            val debugBannerId = configuredBannerId.ifBlank {
                "ca-app-pub-3940256099942544/6300978111"
            }
            val debugRewardedId = configuredRewardedId.ifBlank {
                "ca-app-pub-3940256099942544/5224354917"
            }
            buildConfigField("String", "ADMOB_APP_ID", "\"$debugAdmobAppId\"")
            buildConfigField("String", "ADMOB_SETTINGS_BANNER_ID", "\"$debugBannerId\"")
            buildConfigField("String", "ADMOB_REWARDED_ID", "\"$debugRewardedId\"")
            manifestPlaceholders["ADMOB_APP_ID"] = debugAdmobAppId
        }
        release {
            // Les identifiants de test restent refusés même s'ils sont écrits
            // dans secrets.properties (contrôle v14). L'absence d'identifiants
            // est sanctionnée au moment du graphe de tâches (whenReady) par
            // les noms RÉELS des tâches — une abréviation CLI type
            // `assembleRel` ne peut plus contourner la garde.
            val testIds = setOf(
                "ca-app-pub-3940256099942544~3347511713",
                "ca-app-pub-3940256099942544/6300978111",
                "ca-app-pub-3940256099942544/5224354917"
            )
            if (configuredAdmobAppId in testIds || configuredBannerId in testIds ||
                configuredRewardedId in testIds) {
                throw GradleException(
                    "Identifiants AdMob de TEST détectés pour la release : " +
                        "configure les identifiants réels dans secrets.properties.")
            }
            buildConfigField("String", "ADMOB_APP_ID", "\"$configuredAdmobAppId\"")
            buildConfigField("String", "ADMOB_SETTINGS_BANNER_ID", "\"$configuredBannerId\"")
            buildConfigField("String", "ADMOB_REWARDED_ID", "\"$configuredRewardedId\"")
            manifestPlaceholders["ADMOB_APP_ID"] = configuredAdmobAppId
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (!releaseKeystoreProps.getProperty("storeFile").isNullOrBlank()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    // Échec seulement quand une tâche release est réellement dans le graphe :
    // les builds debug/tests restent possibles sans identifiants réels, mais
    // aucune tâche *Release (même abrégée en CLI) ne passe sans eux.
    gradle.taskGraph.whenReady {
        val releaseRequested = allTasks.any { it.name.contains("Release") }
        if (releaseRequested &&
            (configuredAdmobAppId.isBlank() || configuredBannerId.isBlank() ||
                configuredRewardedId.isBlank())) {
            throw GradleException(
                "Identifiants AdMob réels requis en release " +
                    "(secrets.properties : ADMOB_APP_ID, ADMOB_SETTINGS_BANNER_ID, " +
                    "ADMOB_REWARDED_ID) — aucun fallback de test en release.")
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

// Tests Robolectric/Room isolés : leur runtime natif entre en conflit avec
// le bridge Paparazzi dans un même fork JVM (« Failed to init Bridge »).
// HistoryMergeRoomTest est donc exclu de testDebugUnitTest et rejoué dans
// testRoomJvm (mêmes classes, JVM dédiée).
tasks.withType<Test>().configureEach {
    if (name == "testDebugUnitTest") {
        filter {
            excludeTestsMatching("com.axonys.ai.HistoryMergeRoomTest")
        }
    }
}

// La tâche Room dédiée est accrochée à `check` pour ne jamais être oubliée.
tasks.matching { it.name == "check" }.configureEach {
    dependsOn("testRoomJvm")
}

tasks.register<Test>("testRoomJvm") {
    description = "Tests Room sur Robolectric (JVM séparée de Paparazzi)"
    group = "verification"
    val debugTest = tasks.named<Test>("testDebugUnitTest").get()
    testClassesDirs = debugTest.testClassesDirs
    classpath = debugTest.classpath
    filter {
        includeTestsMatching("com.axonys.ai.HistoryMergeRoomTest")
    }
    dependsOn("compileDebugUnitTestKotlin")
}

dependencies {
    testImplementation(libs.junit)
    testImplementation(libs.androidx.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.paparazzi)

    implementation(libs.androidx.core.ktx)
    // Baseline Profiles : installe le profil généré (module :macrobenchmark) à l'installation.
    implementation(libs.androidx.profileinstaller)
    baselineProfile(project(":macrobenchmark"))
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
    // Boucles vidéo locales des presets (assets/videos, muet, répété).
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui)
    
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

    // Axonys XR Module — HORS bundle depuis le 25/12 (route B mobile seule,
    // ticket Play 6-1283000041581) : les reviewers ne pouvaient ni localiser
    // ni démarrer l'expérience lunettes déclarée (XR_PROJECTED), faute de
    // point d'entrée mobile. Sans cette dépendance, ni GlassesMainActivity
    // ni la catégorie XR_PROJECTED n'entrent dans le manifest fusionné ni
    // dans l'AAB. Le module reste dans settings.gradle.kts et compilable
    // seul ; le réintroduire exige la route A complète (point d'entrée
    // mobile explicite, onBack fonctionnel, identifiants de revue, recette
    // reviewer filmée sur appareil/émulateur XR).
    // implementation(project(":axonys-xr"))
}

// --- Contrôle bloquant d'archive (v22, corrigé v23 étape 1 le 17/12) -----
// À exécuter sur le staging AVANT tout zip (scripts/make_archive_sans_secrets.py
// le fait) : échoue bruyamment si un nom interdit est présent (caches,
// secrets, artefacts, répertoires machine-local, IDE) OU si un fichier requis
// pour builder est absent (wrapper, catalogue de versions, settings).
// Défauts v22 corrigés, causes racine de l'archive v22/v23 non buildable :
// « gradle » n'interdit QUE la racine du staging (le gradle d'app
// AxonysAndroidApp/gradle est requis et suivi), « home »/« desktop » restent
// interdits partout (caches machine-local imbriqués type home/adr28/.cache) ;
// « release » ne vise que la sortie de build app/release (baseline-prof/release
// est légitime) ;
// sim/reports et sim/.run sont couverts ; un -ParchiveDir explicite mais
// absent échoue au lieu de passer en silence. Par défaut sans propriété,
// staging absent = rien à vérifier (dev propre).
val archiveDirProp = project.findProperty("archiveDir") as? String
val archiveStagingDir = rootProject.file(archiveDirProp ?: "build/archive-staging")

tasks.register("verifyArchiveClean") {
    group = "verification"
    description = "Échec bruyant si le staging d'archive est pollué ou non buildable avant tout zip."
    doLast {
        if (!archiveStagingDir.exists()) {
            if (archiveDirProp != null) {
                throw GradleException(
                    "ARCHIVE BLOQUÉE — staging explicite absent : $archiveStagingDir"
                )
            }
            println("verifyArchiveClean : répertoire d'archive absent ($archiveStagingDir), rien à bloquer.")
            return@doLast
        }
        val racineBase = archiveStagingDir.toPath()
        // Interdit seulement à la racine du staging (doublon non suivi) :
        // AxonysAndroidApp/gradle/ est requis et ne doit jamais être bloqué.
        val interditsRacine = setOf("gradle")
        // Interdits partout, par nom de fichier/dossier.
        val interditsNoms = setOf(
            ".pytest_cache", "__pycache__", "home", "desktop",
            "secrets.properties", "local.properties",
            "google-services.json", "jarvis_bridge.json",
            "keystore.properties", ".idea", ".vscode", ".gradle", ".kotlin", "build"
        )
        val extensionsArtefacts = setOf(".apk", ".aab", ".jks", ".keystore")
        val sousChainesInterdites = listOf("firebase-adminsdk")
        val trouves = mutableListOf<String>()
        archiveStagingDir.walkTopDown().forEach { f ->
            val nom = f.name
            val chemin = racineBase.relativize(f.toPath()).toString().replace('\\', '/')
            var bloquant = nom in interditsNoms
            if (!bloquant) bloquant = chemin in interditsRacine
            if (!bloquant) bloquant = chemin == "AxonysAndroidApp/app/release" ||
                chemin == "sim/reports" || chemin.startsWith("sim/reports/") ||
                chemin == "sim/.run" || chemin.startsWith("sim/.run/") ||
                chemin == "pwa/config.js"
            if (!bloquant) bloquant = nom == ".env" ||
                (nom.startsWith(".env.") &&
                    listOf(".example", ".sample", ".dist", ".template").none { nom.endsWith(it) })
            if (!bloquant) bloquant = chemin.startsWith("backend/") &&
                chemin.count { it == '/' } == 1 && chemin.endsWith(".json")
            if (!bloquant) bloquant = extensionsArtefacts.any { nom.endsWith(it) }
            if (!bloquant) bloquant = sousChainesInterdites.any { nom.contains(it) }
            if (bloquant) trouves.add(chemin)
        }
        if (trouves.isNotEmpty()) {
            throw GradleException(
                "ARCHIVE BLOQUÉE — noms interdits détectés avant zip :\n" +
                    trouves.sorted().joinToString("\n") +
                    "\nNettoyez ces caches, secrets et artefacts avant toute archive."
            )
        }
        // Présence requise : sans ces fichiers, l'archive extraite ne builde pas.
        val requis = listOf(
            "AxonysAndroidApp/gradlew",
            "AxonysAndroidApp/gradle/wrapper/gradle-wrapper.jar",
            "AxonysAndroidApp/gradle/wrapper/gradle-wrapper.properties",
            "AxonysAndroidApp/gradle/libs.versions.toml",
            "AxonysAndroidApp/settings.gradle.kts",
            "AxonysAndroidApp/app/build.gradle.kts"
        )
        val manquants = requis.filter { !racineBase.resolve(it).toFile().exists() }
        if (manquants.isNotEmpty()) {
            throw GradleException(
                "ARCHIVE NON BUILDABLE — fichiers requis absents du staging :\n" +
                    manquants.joinToString("\n") +
                    "\nRestaurez AxonysAndroidApp/gradle (wrapper + catalogue) avant tout zip."
            )
        }
        println("verifyArchiveClean : staging propre et buildable dans $archiveStagingDir.")
    }
}
