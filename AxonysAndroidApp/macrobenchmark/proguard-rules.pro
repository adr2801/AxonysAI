# Module macrobenchmark seul : APIs absentes des dépendances de test
# (core-ktx via :app en compileOnly, annotations error-prone de androidx.test).
# Noms exacts générés par R8 (missing_rules.txt du build benchmarkRelease).
-dontwarn android.hardware.fingerprint.FingerprintManager$AuthenticationCallback
-dontwarn android.hardware.fingerprint.FingerprintManager$AuthenticationResult
-dontwarn android.hardware.fingerprint.FingerprintManager$CryptoObject
-dontwarn android.hardware.fingerprint.FingerprintManager
-dontwarn com.google.errorprone.annotations.CanIgnoreReturnValue
-dontwarn com.google.errorprone.annotations.MustBeClosed
-dontwarn javax.lang.model.element.Modifier
