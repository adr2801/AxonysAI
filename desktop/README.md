# AxonysAI Desktop

Application desktop Linux/macOS/Windows (Tauri v2 + frontend web) :
agent proactif Axonys + onglet Code (agent de code local/distant).
Design et phasage : `../docs/plan-desktop-agent-code-2026-12-22.md` ;
suivi exécutable : `../docs/desktop-plan-suivi.md`.

**Phase 1 (22/12/2026)** : socle — login Google loopback PKCE (échange
fait par le backend : `POST /v1/auth/desktop/exchange`, aucun secret
client dans l'app), jeton en trousseau OS (repli fichier 0600 signalé
dans l'UI), sonde de machine (`/v1/public/status`), chat SSE minimal
(`/chat/stream`, le jeton reste côté Rust).

## Prérequis

- Rust (rustup) + Node 22.
- Linux Fedora : `sudo dnf install webkit2gtk4.1-devel openssl-devel
  curl wget file libappindicator-gtk3-devel librsvg2-devel
  libxdo-devel` + `sudo dnf group install "c-development"`
  (liste officielle Tauri). macOS : Xcode Command Line Tools.
  Windows : C++ Build Tools « Desktop development with C++ » +
  WebView2 (déjà présent sur Windows récents).
- Sans sudo (ci/dev Linux) : build en conteneur Fedora, voir la
  commande de référence dans `../docs/desktop-plan-suivi.md` (phase 0).

## Développement

```bash
cd desktop
npm install
npm run tauri dev      # fenêtre + rechargement à chaud
cargo test --manifest-path src-tauri/Cargo.toml   # pont natif (PKCE, callbacks, URLs)
```

## Packaging (phase 6, builds NON SIGNÉS — décision D7)

```bash
cd desktop
npm install
npm run tauri -- build --bundles deb,rpm,appimage   # Linux
npm run tauri -- build --bundles dmg                 # macOS (sur Mac)
npm run tauri -- build --bundles msi,nsis            # Windows (sur Windows)
```

Sorties dans `src-tauri/target/release/bundle/`. CI GitHub Actions
(`.github/workflows/desktop.yml`, matrice Linux/macOS/Windows) produit
les mêmes bundles en artefacts étiquetés « NON-SIGNE ».

⚠️ **Packages non signés (choix assumé D7)** : macOS Gatekeeper et
Windows SmartScreen afficheront des avertissements (« développeur non
identifié » / « Windows a protégé votre PC ») — les utilisateurs
passent outre en connaissance de cause. La signature (Apple
~99 $/an ; Authenticode Windows) et les Stores seront envisagés
seulement si le produit est adopté ; l'**updater automatique est
différé** avec la signature (Tauri updater exige des bundles signés) :
mises à jour manuelles par réinstallation en attendant.

## Configuration

- Client ID OAuth **public** (type Desktop app) intégré comme valeur
  par défaut dans `src-tauri/src/lib.rs` ; surcharge build :
  `AXONYS_DESKTOP_CLIENT_ID=...` (build) / variable d'environnement
  au lancement.
- URL du backend : `https://axonysai.duckdns.org` par défaut ;
  surcharge lancement : `AXONYS_DESKTOP_SERVER_URL=https://<machine>`
  (https requis ; http toléré en loopback local pour le dev).
- Le secret client éventuel ne vit que côté serveur backend
  (`GOOGLE_DESKTOP_CLIENT_SECRET`, optionnel) — jamais ici, jamais
  dans le dépôt.
