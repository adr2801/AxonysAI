package android.hardware.fingerprint;

/**
 * Stub de compilation/R8 pour le module macrobenchmark uniquement : SDK 37 a
 * retiré ces APIs masquées référencées par androidx.core (transitif de
 * benchmark-macro), ce qui faisait échouer minifyBenchmarkReleaseWithR8.
 * Jamais invoqué par le générateur (parcours UI UiAutomator seul).
 */
public class FingerprintManager {

    public static abstract class AuthenticationCallback {
        public void onAuthenticationSucceeded(AuthenticationResult result) {
        }
    }

    public static class AuthenticationResult {
    }

    public static class CryptoObject {
    }
}
