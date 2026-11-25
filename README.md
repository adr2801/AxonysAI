# AxonysAI Android

Application Android Kotlin/Jetpack Compose. Le projet Gradle se trouve dans
[`AxonysAndroidApp/`](AxonysAndroidApp/).

## Construire l'APK debug

Depuis `AxonysAndroidApp/` :

```bash
./gradlew :app:assembleDebug
```

L'APK est générée dans `app/build/outputs/apk/debug/`.

## Build automatique

Le workflow GitHub Actions `.github/workflows/build.yml` se lance sur chaque
push. Il exécute les tests unitaires et les snapshots Paparazzi, construit
l'APK debug puis la conserve 30 jours dans les artefacts du run. Un tag `v*`
publie également une pré-release GitHub contenant l'APK.

La configuration machine `local.properties` et les clés dans
`secrets.properties` ne sont pas versionnées. Le build utilise les valeurs par
défaut déclarées par l'application si aucun fichier de secrets n'est présent.
