# Migration GoogleSignIn → CredentialManager (API 33+)

## Contexte
- **Dépréciation** : `GoogleSignInAccount`, `GoogleSignInOptions`, `GoogleSignInClient` dépréciés depuis Google Play Services 23.0 (2023)
- **Remplacement** : `CredentialManager` + `GetCredentialRequest` + `GoogleIdTokenCredential` (API 33+)
- **Impact** : Warnings de compilation dans `SettingsScreen.kt`, `AuthManager.kt`, `OnboardingEntryScreen.kt`

## État actuel
- Code fonctionnel, compatibilité arrière maintenue via `GoogleSignInCompat`
- 3 warnings de dépréciation à la compilation (non bloquants)

## Plan de migration (quand décidé)

### 1. Dépendances
```kotlin
// build.gradle.kts (:app)
implementation("androidx.credentials:credentials:1.5.0")
implementation("androidx.credentials:credentials-play-services-auth:1.5.0")
// Optionnel : pour passkeys
implementation("androidx.credentials:credentials-passkeys:1.5.0")
```

### 2. AuthManager.kt — Points à migrer
| Méthode actuelle | Remplacement CredentialManager |
|------------------|--------------------------------|
| `startSignIn()` → `GoogleSignInClient.signInIntent` | `GetCredentialRequest` + `GetGoogleIdTokenOption` |
| `handleSignInResult()` → `GoogleSignIn.getSignedInAccountFromIntent` | `credentialManager.getCredential()` → cast `GoogleIdTokenCredential` |
| `signOut()` → `GoogleSignInClient.signOut()` | `credentialManager.clearCredentialState()` |
| `getFreshIdentityToken()` → `GoogleAuthUtil.getToken()` | Même API (fonctionne avec les deux) |

### 3. Gestion API < 33
```kotlin
if (Build.VERSION.SDK_INT >= 33) {
    // CredentialManager path
} else {
    // GoogleSignIn fallback (déprécié mais nécessaire)
}
```

### 4. Scopes Workspace
- Actuellement demandés via `GoogleSignInOptions.Builder().requestScopes()`
- Avec CredentialManager : `GetGoogleIdTokenOption(serverClientId, filterByAuthorizedAccounts, nonce)`
- Les scopes additionnels (Calendar, Gmail, Drive) restent gérés côté serveur via OAuth complet (pas via Sign-In)

### 5. Tests à mettre à jour
- `AuthManagerIdentityCacheTest` (5 tests)
- `AxonysAuthInterceptorTest` (3 tests)
- `OnboardingDraftTest` (8 tests) — si onboarding utilise Sign-In
- `AxonysAuthInterceptorTest.legacyRequestReceivesIdentityBearer` — token JWT valide déjà corrigé

## Critères de lancement
- [ ] `minSdk` ≥ 33 (actuellement 31) — ou gestion bifurquée robuste
- [ ] Tests d'intégration réels (device/emulator) passés
- [ ] Pas de régression sur flux onboarding + Workspace connect
- [ ] Documentation utilisateur mise à jour (écran PermissionsScreen)

## Estimation effort
- **3-5 jours** : implémentation + tests + validation device
- **Risque** : flux OAuth Workspace (scopes additionnels) — bien tester `signInWorkspace()` vs `signInIdentityOnly()`

## Références
- [CredentialManager docs](https://developer.android.com/jetpack/androidx/releases/credentials)
- [GoogleIdTokenCredential migration guide](https://developers.google.com/identity/gsi/android/guides/migration)
- AGENTS.md §7 (Piège Android) : wrapper Gradle, JDK, tests