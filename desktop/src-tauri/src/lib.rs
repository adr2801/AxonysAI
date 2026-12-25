// Axonys Desktop — phase 1 : socle (login Google loopback PKCE via
// échange backend, jeton en trousseau OS, sonde machine, chat SSE).
// Voir docs/plan-desktop-agent-code-2026-12-22.md §5 et
// docs/desktop-plan-suivi.md (phase 1). Aucun secret client dans l'app :
// l'échange code->jeton se fait côté backend (POST
// /v1/auth/desktop/exchange). L'id_token n'est jamais journalisé.

use std::io::{BufRead, BufReader, Read, Write};
use std::net::TcpListener;
use std::time::{Duration, SystemTime, UNIX_EPOCH};

use base64::{engine::general_purpose::URL_SAFE_NO_PAD, Engine as _};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use tauri_plugin_opener::OpenerExt;

/// Client ID OAuth public du type « Desktop app » (surchargeable au build
/// par AXONYS_DESKTOP_CLIENT_ID). Identifiant public, jamais un secret.
const DEFAULT_DESKTOP_CLIENT_ID: &str =
    "449010615326-qgujhtobvates3df7le8d60fu5979954.apps.googleusercontent.com";
const KEYRING_SERVICE: &str = "com.axonys.desktop.session";
const KEYRING_ACCOUNT: &str = "axonys-session";
const DEFAULT_BASE_URL: &str = "https://axonysai.duckdns.org";

fn desktop_client_id() -> String {
    std::env::var("AXONYS_DESKTOP_CLIENT_ID")
        .ok()
        .filter(|v| !v.trim().is_empty())
        .unwrap_or_else(|| DEFAULT_DESKTOP_CLIENT_ID.to_string())
}

fn now_unix() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_secs() as i64)
        .unwrap_or(0)
}

/// Normalise l'URL du backend : https uniquement (http toléré en dev
/// local uniquement), slash final retiré, suffixe `/api` retiré une fois
/// — même esprit que les profils de machines côté Android.
fn normalize_base_url(raw: &str) -> Result<String, String> {
    let mut base = raw.trim().trim_end_matches('/').to_string();
    if let Some(stripped) = base.strip_suffix("/api") {
        base = stripped.trim_end_matches('/').to_string();
    }
    let loopback_dev = base.starts_with("http://127.0.0.1:") || base.starts_with("http://localhost:");
    if base.starts_with("https://") || loopback_dev {
        Ok(base)
    } else {
        Err("URL du serveur invalide : https requis (http toléré en loopback local seulement)".into())
    }
}

fn base_url() -> Result<String, String> {
    let raw = std::env::var("AXONYS_DESKTOP_SERVER_URL")
        .ok()
        .filter(|v| !v.trim().is_empty())
        .unwrap_or_else(|| DEFAULT_BASE_URL.to_string());
    normalize_base_url(&raw)
}

fn random_bytes(n: usize) -> Result<Vec<u8>, String> {
    let mut buf = vec![0u8; n];
    getrandom::fill(&mut buf).map_err(|e| e.to_string())?;
    Ok(buf)
}

fn b64url(bytes: &[u8]) -> String {
    URL_SAFE_NO_PAD.encode(bytes)
}

/// Verifier PKCE : 32 octets aléatoires encodés base64url (43 caractères,
/// dans la fourchette RFC 7636 de 43 à 128).
fn new_pkce_verifier() -> Result<String, String> {
    Ok(b64url(&random_bytes(32)?))
}

fn pkce_challenge(verifier: &str) -> String {
    let mut hasher = Sha256::new();
    hasher.update(verifier.as_bytes());
    b64url(&hasher.finalize())
}

fn percent_encode(value: &str) -> String {
    let mut out = String::new();
    for byte in value.bytes() {
        match byte {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'.' | b'_' | b'~' => {
                out.push(byte as char)
            }
            _ => out.push_str(&format!("%{byte:02X}")),
        }
    }
    out
}

fn percent_decode(value: &str) -> String {
    let bytes = value.as_bytes();
    let mut out: Vec<u8> = Vec::with_capacity(bytes.len());
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i] == b'%' && i + 2 < bytes.len() {
            if let Ok(byte) = u8::from_str_radix(&value[i + 1..i + 3], 16) {
                out.push(byte);
                i += 3;
                continue;
            }
        }
        out.push(if bytes[i] == b'+' { b' ' } else { bytes[i] });
        i += 1;
    }
    String::from_utf8_lossy(&out).to_string()
}

fn build_authorize_url(client_id: &str, redirect_uri: &str, challenge: &str, state: &str) -> String {
    format!(
        "https://accounts.google.com/o/oauth2/v2/auth?response_type=code&client_id={}&redirect_uri={}&scope={}&state={}&code_challenge={}&code_challenge_method=S256&prompt={}&access_type=offline",
        percent_encode(client_id),
        percent_encode(redirect_uri),
        percent_encode("openid email profile"),
        percent_encode(state),
        percent_encode(challenge),
        percent_encode("select_account consent"),
    )
}

/// Extrait `code` et `state` de la première ligne d'une requête HTTP
/// (callback loopback). Pur et testé unitairement.
fn parse_callback_params(request: &str) -> (Option<String>, Option<String>) {
    let mut code = None;
    let mut state = None;
    let Some(target) = request.lines().next().and_then(|l| l.split_whitespace().nth(1)) else {
        return (None, None);
    };
    let Some(query) = target.split('?').nth(1) else {
        return (None, None);
    };
    for pair in query.split('&') {
        if let Some(v) = pair.strip_prefix("code=") {
            if !v.is_empty() {
                code = Some(percent_decode(v));
            }
        } else if let Some(v) = pair.strip_prefix("state=") {
            if !v.is_empty() {
                state = Some(percent_decode(v));
            }
        }
    }
    (code, state)
}

/// Décode le payload d'un JWT SANS vérifier la signature — affichage et
/// contrôles locaux seulement (exp) ; l'autorité reste le backend, qui
/// revérifie chaque appel. Retourne None si le format est inattendu.
fn decode_jwt_payload(token: &str) -> Option<serde_json::Value> {
    let segment = token.split('.').nth(1)?;
    let bytes = URL_SAFE_NO_PAD.decode(segment).ok()?;
    serde_json::from_slice(&bytes).ok()
}

fn jwt_exp(token: &str) -> Option<i64> {
    decode_jwt_payload(token)?.get("exp")?.as_i64()
}

// --- Session stockée (trousseau OS, repli fichier 0600) -----------------

#[derive(Serialize, Deserialize, Clone)]
struct StoredSession {
    token: String,
    sub: String,
    email: Option<String>,
    expires_at: i64,
    // Présent seulement si Google a émis un refresh_token (connexion
    // avec accès hors-ligne) : permet le renouvellement silencieux.
    #[serde(default)]
    refresh_token: Option<String>,
    // Libellé du lieu de stockage : recalculé à la lecture selon la
    // source réellement trouvée (le champ persisté n'est qu'un repli).
    #[serde(default)]
    storage: String,
}

#[derive(Serialize)]
struct SessionInfo {
    connected: bool,
    expired: bool,
    email: Option<String>,
    sub: Option<String>,
    storage: Option<String>,
}

fn session_file_path() -> Option<std::path::PathBuf> {
    let base = std::env::var("XDG_DATA_HOME")
        .ok()
        .filter(|v| !v.is_empty())
        .map(std::path::PathBuf::from)
        .or_else(|| std::env::var("HOME").ok().filter(|v| !v.is_empty()).map(|h| {
            std::path::PathBuf::from(h).join(".local").join("share")
        }))?;
    Some(base.join("axonys-desktop").join("session.json"))
}

fn save_session(session: &StoredSession) -> Result<String, String> {
    let json = serde_json::to_string(session).map_err(|e| e.to_string())?;
    // Constat du 22/12 (machine réelle + conteneur) : le backend
    // trousseau du crate peut accuser réception (set + relecture dans
    // le même process) sans rien persister de retrouvable ensuite —
    // session perdue après un échange pourtant réussi. Le fichier
    // 0600 devient donc le stockage **primaire et toujours écrit** ;
    // le trousseau reste tenté en bonus, jamais cru sur parole.
    let mut file_ok = false;
    if let Some(path) = session_file_path() {
        if let Some(parent) = path.parent() {
            let _ = std::fs::create_dir_all(parent);
        }
        if std::fs::write(&path, &json).is_ok() {
            #[cfg(unix)]
            {
                use std::os::unix::fs::PermissionsExt;
                let _ = std::fs::set_permissions(&path, std::fs::Permissions::from_mode(0o600));
            }
            file_ok = true;
        }
    }
    let mut keyring_ok = false;
    if let Ok(entry) = keyring::Entry::new(KEYRING_SERVICE, KEYRING_ACCOUNT) {
        if entry.set_password(&json).is_ok()
            && entry.get_password().map(|v| v == json).unwrap_or(false)
        {
            keyring_ok = true;
        }
    }
    match (file_ok, keyring_ok) {
        (true, true) => Ok("fichier local 0600 + trousseau OS".to_string()),
        (true, false) => Ok("fichier local 0600 (trousseau OS indisponible ou non fiable)".to_string()),
        (false, true) => Ok("trousseau OS".to_string()),
        (false, false) => Err("aucun stockage local disponible pour la session".to_string()),
    }
}

fn load_session() -> Option<StoredSession> {
    // Fichier d'abord (stockage primaire fiable) ; le libellé est
    // recalculé selon la source réellement trouvée.
    if let Some(path) = session_file_path() {
        if let Ok(json) = std::fs::read_to_string(&path) {
            if let Ok(mut session) = serde_json::from_str::<StoredSession>(&json) {
                session.storage = "fichier local 0600".to_string();
                return Some(session);
            }
        }
    }
    if let Ok(entry) = keyring::Entry::new(KEYRING_SERVICE, KEYRING_ACCOUNT) {
        if let Ok(json) = entry.get_password() {
            if let Ok(mut session) = serde_json::from_str::<StoredSession>(&json) {
                session.storage = "trousseau OS".to_string();
                return Some(session);
            }
        }
    }
    None
}

fn clear_session() {
    if let Ok(entry) = keyring::Entry::new(KEYRING_SERVICE, KEYRING_ACCOUNT) {
        let _ = entry.delete_credential();
    }
    if let Some(path) = session_file_path() {
        let _ = std::fs::remove_file(path);
    }
}

fn blocking_client(timeout_secs: u64) -> Result<reqwest::blocking::Client, String> {
    reqwest::blocking::Client::builder()
        .timeout(Duration::from_secs(timeout_secs))
        .build()
        .map_err(|e| e.to_string())
}

/// Échange du code contre l'id_token via le backend (le secret éventuel
/// reste côté serveur). Ne journalise jamais code/verifier/jeton.
fn exchange_code_via_backend(
    base: &str,
    code: &str,
    verifier: &str,
    redirect_uri: &str,
) -> Result<(String, String, Option<String>, i64, Option<String>), String> {
    let client = blocking_client(20)?;
    let response = client
        .post(format!("{base}/v1/auth/desktop/exchange"))
        .json(&serde_json::json!({
            "code": code,
            "code_verifier": verifier,
            "redirect_uri": redirect_uri,
        }))
        .send()
        .map_err(|_| "Backend Axonys injoignable pour l'échange de code".to_string())?;
    let status = response.status().as_u16();
    let payload: serde_json::Value = response
        .json()
        .map_err(|_| "Réponse d'échange illisible".to_string())?;
    if status != 200 {
        // `detail` backend est générique par construction ; ne pas
        // renvoyer le corps brut au frontend au-delà d'un message plat.
        return Err(format!("Échange de code refusé (HTTP {status})"));
    }
    let id_token = payload
        .get("id_token")
        .and_then(|v| v.as_str())
        .filter(|v| !v.is_empty())
        .ok_or("Réponse d'échange sans jeton")?
        .to_string();
    let sub = payload
        .get("sub")
        .and_then(|v| v.as_str())
        .unwrap_or_default()
        .to_string();
    let email = payload.get("email").and_then(|v| v.as_str()).map(|s| s.to_string());
    let expires_in = payload.get("expires_in").and_then(|v| v.as_i64()).unwrap_or(3600);
    let expires_at = jwt_exp(&id_token).unwrap_or_else(|| now_unix() + expires_in);
    let refresh_token = payload
        .get("refresh_token")
        .and_then(|v| v.as_str())
        .filter(|v| !v.is_empty())
        .map(|v| v.to_string());
    Ok((id_token, sub, email, expires_at, refresh_token))
}

/// Renouvellement silencieux via le backend (refresh_token → id_token).
/// Retour : (id_token, expires_at, refresh_token éventuellement tourné,
/// sub, email). Aucune valeur journalisée.
fn refresh_via_backend(
    base: &str,
    refresh_token: &str,
) -> Result<(String, i64, Option<String>, String, Option<String>), String> {
    let client = blocking_client(20)?;
    let response = client
        .post(format!("{base}/v1/auth/desktop/refresh"))
        .json(&serde_json::json!({ "refresh_token": refresh_token }))
        .send()
        .map_err(|_| "Backend Axonys injoignable pour le renouvellement".to_string())?;
    let status = response.status().as_u16();
    let payload: serde_json::Value = response
        .json()
        .map_err(|_| "Réponse de renouvellement illisible".to_string())?;
    if status != 200 {
        return Err(format!("Renouvellement refusé (HTTP {status})"));
    }
    let id_token = payload
        .get("id_token")
        .and_then(|v| v.as_str())
        .filter(|v| !v.is_empty())
        .ok_or("Réponse de renouvellement sans jeton")?
        .to_string();
    let expires_in = payload.get("expires_in").and_then(|v| v.as_i64()).unwrap_or(3600);
    let expires_at = jwt_exp(&id_token).unwrap_or_else(|| now_unix() + expires_in);
    let new_refresh = payload
        .get("refresh_token")
        .and_then(|v| v.as_str())
        .filter(|v| !v.is_empty())
        .map(|v| v.to_string());
    let sub = payload
        .get("sub")
        .and_then(|v| v.as_str())
        .unwrap_or_default()
        .to_string();
    let email = payload.get("email").and_then(|v| v.as_str()).map(|s| s.to_string());
    Ok((id_token, expires_at, new_refresh, sub, email))
}

// --- Commandes exposées au frontend -------------------------------------

#[tauri::command]
async fn login_with_google(app: tauri::AppHandle) -> Result<SessionInfo, String> {
    let base = base_url()?;
    let state = b64url(&random_bytes(16)?);
    let verifier = new_pkce_verifier()?;
    let challenge = pkce_challenge(&verifier);

    let listener = TcpListener::bind("127.0.0.1:0").map_err(|e| e.to_string())?;
    listener.set_nonblocking(true).map_err(|e| e.to_string())?;
    let port = listener.local_addr().map_err(|e| e.to_string())?.port();
    let redirect_uri = format!("http://127.0.0.1:{port}/callback");
    let auth_url = build_authorize_url(&desktop_client_id(), &redirect_uri, &challenge, &state);

    app.opener()
        .open_url(&auth_url, None::<&str>)
        .map_err(|e| format!("ouverture du navigateur impossible : {e}"))?;

    // Attente du callback (5 min max), puis échange — tout en bloquant
    // dans un thread dédié pour ne pas geler l'UI.
    let expected_state = state.clone();
    let handle = tauri::async_runtime::spawn_blocking(move || -> Result<StoredSession, String> {
        let deadline = std::time::Instant::now() + Duration::from_secs(300);
        let mut stream_opt = None;
        while std::time::Instant::now() < deadline {
            match listener.accept() {
                Ok((stream, _)) => {
                    stream_opt = Some(stream);
                    break;
                }
                Err(ref e) if e.kind() == std::io::ErrorKind::WouldBlock => {
                    std::thread::sleep(Duration::from_millis(100));
                }
                Err(e) => return Err(format!("écouteur loopback : {e}")),
            }
        }
        let mut stream = stream_opt.ok_or("délai de connexion dépassé (aucun retour Google)")?;
        let mut buf = [0u8; 8192];
        let n = stream.read(&mut buf).map_err(|e| e.to_string())?;
        let request = String::from_utf8_lossy(&buf[..n]).to_string();
        let _ = stream.write_all(
            "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nConnection: close\r\n\r\n<html><body>Connexion Axonys terminee, vous pouvez fermer cet onglet.</body></html>"
                .as_bytes(),
        );
        let (code, returned_state) = parse_callback_params(&request);
        if returned_state.as_deref() != Some(expected_state.as_str()) {
            return Err("callback Google invalide (state différent)".into());
        }
        let code = code.ok_or("callback Google sans paramètre code")?;
        let (token, sub, email, expires_at, refresh_token) =
            exchange_code_via_backend(&base, &code, &verifier, &redirect_uri)?;
        Ok(StoredSession {
            token,
            sub,
            email,
            expires_at,
            refresh_token,
            storage: String::new(),
        })
    });
    let mut session = handle.await.map_err(|e| e.to_string())??;
    session.storage = save_session(&session)?;
    Ok(SessionInfo {
        connected: true,
        expired: session.expires_at <= now_unix(),
        email: session.email.clone(),
        sub: Some(session.sub.clone()),
        storage: Some(session.storage.clone()),
    })
}

#[tauri::command]
fn session_status() -> SessionInfo {
    match load_session() {
        Some(session) => SessionInfo {
            connected: true,
            expired: session.expires_at <= now_unix(),
            email: session.email,
            sub: Some(session.sub),
            storage: Some(session.storage),
        },
        None => SessionInfo {
            connected: false,
            expired: false,
            email: None,
            sub: None,
            storage: None,
        },
    }
}

#[tauri::command]
fn logout() -> Result<(), String> {
    clear_session();
    Ok(())
}

#[tauri::command]
async fn probe_machine() -> Result<serde_json::Value, String> {
    let base = base_url()?;
    let handle = tauri::async_runtime::spawn_blocking(move || -> Result<serde_json::Value, String> {
        let client = blocking_client(10)?;
        let response = client
            .get(format!("{base}/v1/public/status"))
            .send()
            .map_err(|_| format!("machine injoignable : {base}"))?;
        if !response.status().is_success() {
            return Err(format!("statut HTTP {}", response.status()));
        }
        response
            .json::<serde_json::Value>()
            .map_err(|_| "réponse de statut illisible".to_string())
    });
    handle.await.map_err(|e| e.to_string())?
}

/// Chat SSE minimal (phase 1) : POST /chat/stream authentifié, chaque
/// `chunk` du flux part au frontend via le canal. Le jeton ne quitte
/// jamais Rust (le frontend ne le voit pas).
#[tauri::command]
async fn chat_send(
    prompt: String,
    thread_id: Option<String>,
    continues_message_id: Option<i64>,
    model: Option<String>,
    channel: tauri::ipc::Channel<String>,
) -> Result<(), String> {
    let thread_id = valid_thread_id(thread_id.as_deref().unwrap_or("main"))?;
    let session = fresh_session().await?;
    let base = base_url()?;
    let handle = tauri::async_runtime::spawn_blocking(move || -> Result<(), String> {
        let client = blocking_client(120)?;
        let mut payload = serde_json::json!({
            "prompt": prompt,
            "user_id": session.sub,
            "user_name": "Utilisateur",
            "thread_id": thread_id,
            "continues_message_id": continues_message_id,
        });
        if let Some(model) = model.filter(|value| !value.trim().is_empty()) {
            payload["model"] = serde_json::Value::String(model);
        }
        let response = client
            .post(format!("{base}/chat/stream"))
            .header("Authorization", format!("Bearer {}", session.token))
            .json(&payload)
            .send()
            .map_err(|_| "backend Axonys injoignable".to_string())?;
        if !response.status().is_success() {
            return Err(format!("chat refusé (HTTP {})", response.status()));
        }
        let reader = BufReader::new(response);
        for line in reader.lines() {
            let line = line.map_err(|e| e.to_string())?;
            let Some(data) = line.strip_prefix("data: ") else {
                continue;
            };
            let Ok(value) = serde_json::from_str::<serde_json::Value>(data) else {
                continue;
            };
            if value.get("status").and_then(|v| v.as_str()) == Some("started") {
                channel
                    .send(serde_json::json!({
                        "event": "started",
                        "request_id": value.get("request_id").cloned().unwrap_or(serde_json::Value::Null),
                    }).to_string())
                    .map_err(|e| e.to_string())?;
            } else if let Some(chunk) = value.get("chunk").and_then(|v| v.as_str()) {
                channel
                    .send(serde_json::json!({"event": "chunk", "text": chunk}).to_string())
                    .map_err(|e| e.to_string())?;
            } else if let Some(tool_name) = value.get("tool_use").and_then(|v| v.as_str()) {
                channel
                    .send(serde_json::json!({"event": "tool_use", "name": tool_name}).to_string())
                    .map_err(|e| e.to_string())?;
            } else if value.get("tool_done").and_then(|v| v.as_bool()) == Some(true) {
                channel
                    .send(serde_json::json!({"event": "tool_done"}).to_string())
                    .map_err(|e| e.to_string())?;
            } else if let Some(error) = value.get("error").and_then(|v| v.as_str()) {
                channel
                    .send(serde_json::json!({
                        "event": "error",
                        "text": format!("[erreur serveur] {}", &error[..error.len().min(300)])
                    }).to_string())
                    .map_err(|e| e.to_string())?;
                break;
            } else if value.get("done").and_then(|v| v.as_bool()) == Some(true) {
                channel
                    .send(serde_json::json!({
                        "event": "done",
                        "status": value.get("status").and_then(|v| v.as_str()).unwrap_or("interrupted"),
                        "message_id": value.get("message_id").cloned().unwrap_or(serde_json::Value::Null),
                    }).to_string())
                    .map_err(|e| e.to_string())?;
                break;
            }
        }
        Ok(())
    });
    handle.await.map_err(|e| e.to_string())?
}

#[tauri::command]
async fn chat_cancel(request_id: String) -> Result<serde_json::Value, String> {
    if request_id.len() != 32 || !request_id.bytes().all(|b| b.is_ascii_hexdigit()) {
        return Err("identifiant de requête invalide".into());
    }
    // Le SSE annonce `started` juste avant que le moteur enregistre son point
    // d’annulation. Quelques tentatives bornées absorbent cette course.
    let session = fresh_session().await?;
    let base = base_url()?;
    let handle = tauri::async_runtime::spawn_blocking(move || -> Result<serde_json::Value, String> {
        for attempt in 0..6 {
            let result = api_json_request(
                &base,
                &session,
                "POST",
                &format!("/chat/{request_id}/cancel"),
                None,
            )?;
            if result.get("cancelled").and_then(|v| v.as_bool()) == Some(true) {
                return Ok(result);
            }
            if attempt < 5 {
                std::thread::sleep(Duration::from_millis(180));
            }
        }
        Ok(serde_json::json!({"cancelled": false, "request_id": request_id}))
    });
    handle.await.map_err(|error| error.to_string())?
}

// --- Phase 2 : proactif desktop (API existantes, aucune route neuve) ---
// Le jeton reste côté Rust ; le frontend ne reçoit que des valeurs JSON
// déjà filtrées par le backend pour ce compte.

/// Session fraîche : si l'id_token est expiré et qu'un refresh_token
/// est stocké, renouvellement silencieux via le backend (puis
/// re-sauvegarde). Sans refresh_token, l'erreur invite à se reconnecter
/// (une seule connexion avec accès hors-ligne suffit ensuite).
async fn fresh_session() -> Result<StoredSession, String> {
    let mut session = load_session().ok_or("non connecté")?;
    if session.expires_at > now_unix() {
        return Ok(session);
    }
    let Some(refresh_token) = session.refresh_token.clone().filter(|s| !s.is_empty()) else {
        return Err("session expirée : reconnecte-toi".into());
    };
    let base = base_url()?;
    let refreshed = tauri::async_runtime::spawn_blocking(move || refresh_via_backend(&base, &refresh_token))
        .await
        .map_err(|e| e.to_string())?;
    match refreshed {
        Ok((token, expires_at, new_refresh, sub, email)) => {
            session.token = token;
            session.expires_at = expires_at;
            if new_refresh.is_some() {
                session.refresh_token = new_refresh;
            }
            if !sub.is_empty() {
                session.sub = sub;
            }
            if email.is_some() {
                session.email = email;
            }
            let label = save_session(&session).unwrap_or_default();
            if !label.is_empty() {
                session.storage = label;
            }
            Ok(session)
        }
        Err(_) => Err("session expirée : reconnecte-toi".into()),
    }
}

#[tauri::command]
async fn session_refresh_now() -> SessionInfo {
    match fresh_session().await {
        Ok(session) => SessionInfo {
            connected: true,
            expired: session.expires_at <= now_unix(),
            email: session.email.clone(),
            sub: Some(session.sub.clone()),
            storage: Some(session.storage.clone()),
        },
        Err(_) => match load_session() {
            Some(session) => SessionInfo {
                connected: true,
                expired: true,
                email: session.email.clone(),
                sub: Some(session.sub.clone()),
                storage: Some(session.storage.clone()),
            },
            None => SessionInfo {
                connected: false,
                expired: false,
                email: None,
                sub: None,
                storage: None,
            },
        },
    }
}

fn api_json_request(
    base: &str,
    session: &StoredSession,
    method: &str,
    path: &str,
    body: Option<serde_json::Value>,
) -> Result<serde_json::Value, String> {
    let client = blocking_client(30)?;
    let url = format!("{base}{path}");
    let mut request = match method {
        "POST" => client.post(&url),
        "PATCH" => client.patch(&url),
        "PUT" => client.put(&url),
        _ => client.get(&url),
    }
    .header("Authorization", format!("Bearer {}", session.token));
    if let Some(body) = body {
        request = request.json(&body);
    }
    let response = request
        .send()
        .map_err(|_| "backend Axonys injoignable".to_string())?;
    let status = response.status().as_u16();
    let text = response.text().unwrap_or_default();
    let value: serde_json::Value = if text.trim().is_empty() {
        serde_json::Value::Null
    } else {
        serde_json::from_str(&text).unwrap_or(serde_json::Value::Null)
    };
    if !(200..300).contains(&status) {
        // Le `detail` backend est un message métier générique (jamais de
        // secret) : on le remonte tronqué pour guider l'utilisateur.
        let detail = value
            .get("detail")
            .and_then(|v| v.as_str())
            .map(|d| &d[..d.len().min(300)])
            .unwrap_or("erreur inconnue");
        return Err(format!("HTTP {status} : {detail}"));
    }
    Ok(value)
}

async fn api_get(path: String) -> Result<serde_json::Value, String> {
    let session = fresh_session().await?;
    let base = base_url()?;
    let handle = tauri::async_runtime::spawn_blocking(move || {
        api_json_request(&base, &session, "GET", &path, None)
    });
    handle.await.map_err(|e| e.to_string())?
}

async fn api_patch(path: String, body: serde_json::Value) -> Result<serde_json::Value, String> {
    let session = fresh_session().await?;
    let base = base_url()?;
    let handle = tauri::async_runtime::spawn_blocking(move || {
        api_json_request(&base, &session, "PATCH", &path, Some(body))
    });
    handle.await.map_err(|e| e.to_string())?
}

#[tauri::command]
async fn patch_settings(body: serde_json::Value) -> Result<serde_json::Value, String> {
    api_patch("/v1/agent/settings".to_string(), body).await
}

async fn api_put(path: String, body: serde_json::Value) -> Result<serde_json::Value, String> {
    let session = fresh_session().await?;
    let base = base_url()?;
    let handle = tauri::async_runtime::spawn_blocking(move || {
        api_json_request(&base, &session, "PUT", &path, Some(body))
    });
    handle.await.map_err(|e| e.to_string())?
}

// Centre de contrôle (parité Android) : lectures/écritures existantes,
// aucune route backend nouvelle.
#[tauri::command]
async fn get_readiness() -> Result<serde_json::Value, String> {
    api_get("/v1/agent/readiness".to_string()).await
}

#[tauri::command]
async fn get_usage() -> Result<serde_json::Value, String> {
    api_get("/v1/account/usage".to_string()).await
}

#[tauri::command]
async fn get_attention(days: i64) -> Result<serde_json::Value, String> {
    api_get(format!("/v1/agent/attention?days={}", days.clamp(1, 90))).await
}

#[tauri::command]
async fn get_identity() -> Result<serde_json::Value, String> {
    api_get("/v1/agent/identity".to_string()).await
}

#[tauri::command]
async fn put_identity(body: serde_json::Value) -> Result<serde_json::Value, String> {
    api_put("/v1/agent/identity".to_string(), body).await
}

fn valid_thread_id(thread_id: &str) -> Result<String, String> {
    let t = thread_id.trim();
    if t.is_empty()
        || t.len() > 120
        || !t.chars().all(|c| c.is_ascii_alphanumeric() || matches!(c, '.' | '_' | '-'))
    {
        return Err("identifiant de fil invalide".into());
    }
    Ok(t.to_string())
}

#[tauri::command]
async fn chat_threads() -> Result<serde_json::Value, String> {
    let session = load_session().ok_or("non connecté")?;
    api_get(format!(
        "/threads?user_id={}",
        percent_encode(&session.sub)
    ))
    .await
}

#[tauri::command]
async fn chat_history(thread_id: String) -> Result<serde_json::Value, String> {
    let thread = valid_thread_id(&thread_id)?;
    let session = load_session().ok_or("non connecté")?;
    api_get(format!(
        "/history/{}?user_id={}",
        percent_encode(&thread),
        percent_encode(&session.sub)
    ))
    .await
}

async fn api_post(path: String, body: Option<serde_json::Value>) -> Result<serde_json::Value, String> {
    let session = fresh_session().await?;
    let base = base_url()?;
    let handle = tauri::async_runtime::spawn_blocking(move || {
        api_json_request(&base, &session, "POST", &path, body)
    });
    handle.await.map_err(|e| e.to_string())?
}

fn bounded_limit(limit: i64) -> i64 {
    limit.clamp(1, 100)
}

#[tauri::command]
async fn get_notifications(limit: i64) -> Result<serde_json::Value, String> {
    api_get(format!("/v1/agent/notifications?limit={}", bounded_limit(limit))).await
}

#[tauri::command]
async fn ack_notification(id: String) -> Result<serde_json::Value, String> {
    api_post(format!("/v1/agent/notifications/{id}/ack"), None).await
}

#[tauri::command]
async fn get_proposals(limit: i64) -> Result<serde_json::Value, String> {
    api_get(format!("/v1/agent/proposals?limit={}", bounded_limit(limit))).await
}

#[tauri::command]
async fn confirm_proposal(id: String) -> Result<serde_json::Value, String> {
    api_post(format!("/v1/agent/proposals/{id}/confirm"), None).await
}

#[tauri::command]
async fn proposal_snooze(id: String) -> Result<serde_json::Value, String> {
    api_post(
        format!("/v1/agent/proposals/{id}/snooze"),
        Some(serde_json::json!({ "duration_minutes": 60 })),
    )
    .await
}

#[tauri::command]
async fn dismiss_proposal(id: String) -> Result<serde_json::Value, String> {
    api_post(
        format!("/v1/agent/proposals/{id}/dismiss"),
        Some(serde_json::json!({})),
    )
    .await
}

#[tauri::command]
async fn get_responsibilities(limit: i64) -> Result<serde_json::Value, String> {
    api_get(format!("/v1/agent/responsibilities?limit={}", bounded_limit(limit))).await
}

#[tauri::command]
async fn answer_responsibility(id: String, answer: String) -> Result<serde_json::Value, String> {
    let answer = answer.split_whitespace().collect::<Vec<_>>().join(" ");
    if answer.is_empty() || answer.chars().count() > 240 {
        return Err("réponse invalide (1 à 240 caractères)".into());
    }
    api_post(
        format!("/v1/agent/responsibilities/{id}/answer"),
        Some(serde_json::json!({ "answer": answer })),
    )
    .await
}

#[tauri::command]
async fn get_activity(limit: i64) -> Result<serde_json::Value, String> {
    api_get(format!("/v1/agent/activity?limit={}", bounded_limit(limit))).await
}

#[tauri::command]
async fn get_settings() -> Result<serde_json::Value, String> {
    api_get("/v1/agent/settings".to_string()).await
}

/// Notification OS locale (phase 2) : affichée par l'app elle-même après
/// polling authentifié ; le clic dépend de l'OS (au mieux focus de la
/// fenêtre) — le chemin fiable reste la liste dans l'app.
#[tauri::command]
fn notify_os(app: tauri::AppHandle, title: String, body: String) -> Result<(), String> {
    use tauri_plugin_notification::NotificationExt;
    app.notification()
        .builder()
        .title(title)
        .body(body)
        .show()
        .map_err(|e| e.to_string())
}

// --- Phase 3 : onglet Code — workspaces confinés, diffs, git, one-shot ---
// Grille §4.4 du plan : mode (plan/build) × sandbox (readonly/workspace/
// full) × confirmations (always/sensitive/never), règles bash par motifs
// allow/ask/deny. Tout est appliqué côté Rust (autorité), le frontend ne
// fait qu'exprimer le geste de l'utilisateur. Audit local append-only.

use std::process::{Command, Stdio};
use std::sync::{
    atomic::{AtomicBool, Ordering},
    Arc, Mutex as StdMutex,
};

#[derive(Serialize, Deserialize, Clone)]
struct BashRule {
    pattern: String,
    action: String, // allow | ask | deny
}

#[derive(Serialize, Deserialize, Clone)]
struct WorkspaceEntry {
    path: String,
    mode: String,    // plan | build
    sandbox: String, // readonly | workspace | full
    confirm: String, // always | sensitive | never (local uniquement)
    #[serde(default)]
    bash_rules: Vec<BashRule>,
}

impl Default for WorkspaceEntry {
    fn default() -> Self {
        Self {
            path: String::new(),
            mode: "plan".to_string(),
            sandbox: "workspace".to_string(),
            confirm: "always".to_string(),
            bash_rules: Vec::new(),
        }
    }
}

#[derive(Serialize, Deserialize, Default)]
struct WorkspacesFile {
    workspaces: Vec<WorkspaceEntry>,
}

struct ExecState {
    pid: StdMutex<Option<u32>>,
    cancel: Arc<AtomicBool>,
    checkpoint: StdMutex<Option<std::path::PathBuf>>,
}

fn data_dir() -> Option<std::path::PathBuf> {
    let base = std::env::var("XDG_DATA_HOME")
        .ok()
        .filter(|v| !v.is_empty())
        .map(std::path::PathBuf::from)
        .or_else(|| {
            std::env::var("HOME").ok().filter(|v| !v.is_empty()).map(|h| {
                std::path::PathBuf::from(h).join(".local").join("share")
            })
        })?;
    Some(base.join("axonys-desktop"))
}

fn workspaces_path() -> Option<std::path::PathBuf> {
    data_dir()?.parent().map(|d| d.join("workspaces.json"))
}

fn audit_path() -> Option<std::path::PathBuf> {
    data_dir()?.parent().map(|d| d.join("audit.log"))
}

fn load_workspaces() -> WorkspacesFile {
    let Some(path) = workspaces_path() else { return WorkspacesFile::default() };
    let Ok(text) = std::fs::read_to_string(&path) else { return WorkspacesFile::default() };
    serde_json::from_str(&text).unwrap_or_default()
}

fn save_workspaces(file: &WorkspacesFile) -> Result<(), String> {
    let path = workspaces_path().ok_or("dossier de données introuvable")?;
    if let Some(parent) = path.parent() {
        std::fs::create_dir_all(parent).map_err(|e| e.to_string())?;
    }
    let tmp = path.with_extension("json.tmp");
    let text = serde_json::to_string_pretty(file).map_err(|e| e.to_string())?;
    std::fs::write(&tmp, text).map_err(|e| e.to_string())?;
    std::fs::rename(&tmp, &path).map_err(|e| e.to_string())
}

fn append_audit_line(path: &std::path::Path, line: &str) {
    if let Some(parent) = path.parent() {
        let _ = std::fs::create_dir_all(parent);
    }
    if let Ok(mut file) = std::fs::OpenOptions::new().create(true).append(true).open(path) {
        let _ = writeln!(file, "{line}");
    }
}

fn audit_event(action: &str, detail: &str, workspace: Option<&WorkspaceEntry>, result: &str) {
    let Some(path) = audit_path() else { return };
    let event = serde_json::json!({
        "ts": now_unix(),
        "action": action,
        "detail": &detail[..detail.len().min(500)],
        "workspace": workspace.map(|w| w.path.clone()),
        "mode": workspace.map(|w| w.mode.clone()),
        "sandbox": workspace.map(|w| w.sandbox.clone()),
        "confirm": workspace.map(|w| w.confirm.clone()),
        "result": result,
    });
    append_audit_line(&path, &event.to_string());
}

fn expand_user(raw: &str) -> std::path::PathBuf {
    let trimmed = raw.trim();
    if trimmed == "~" {
        if let Ok(home) = std::env::var("HOME") {
            return std::path::PathBuf::from(home);
        }
    }
    if let Some(rest) = trimmed.strip_prefix("~/") {
        if let Ok(home) = std::env::var("HOME") {
            return std::path::PathBuf::from(home).join(rest);
        }
    }
    std::path::PathBuf::from(trimmed)
}

fn resolve_root(input: &str) -> Result<std::path::PathBuf, String> {
    let expanded = expand_user(input);
    let canon = expanded
        .canonicalize()
        .map_err(|e| format!("dossier introuvable : {e}"))?;
    if !canon.is_dir() {
        return Err("le chemin n'est pas un dossier".into());
    }
    Ok(canon)
}

fn find_workspace<'a>(file: &'a WorkspacesFile, root: &std::path::Path) -> Option<&'a WorkspaceEntry> {
    let key = root.to_string_lossy().to_string();
    file.workspaces.iter().find(|w| w.path == key)
}

fn require_trusted_workspace(input: &str) -> Result<(std::path::PathBuf, WorkspaceEntry), String> {
    let root = resolve_root(input)?;
    let file = load_workspaces();
    match find_workspace(&file, &root) {
        Some(entry) => Ok((root, entry.clone())),
        None => Err("workspace non marqué de confiance".into()),
    }
}

/// Résout un chemin relatif **confiné** au workspace : absolu refusé,
/// sortie par `..` ou lien symbolique refusée. Normalisation lexicale
/// d'abord (pile de composantes, `..` qui remonte au-delà de la racine
/// = refus), puis canonisation de l'ancêtre existant le plus proche
/// (un nouveau fichier dans un nouveau sous-dossier reste permis).
fn confined_path(root: &std::path::Path, rel: &str) -> Result<std::path::PathBuf, String> {
    use std::path::Component;
    let trimmed = rel.trim();
    if trimmed.starts_with('/') || trimmed.starts_with('\\') {
        return Err("chemin absolu refusé dans le workspace".into());
    }
    let mut stack: Vec<std::ffi::OsString> = Vec::new();
    for component in std::path::Path::new(trimmed).components() {
        match component {
            Component::CurDir => {}
            Component::ParentDir => {
                if stack.pop().is_none() {
                    return Err("chemin hors du workspace refusé".into());
                }
            }
            Component::Normal(name) => stack.push(name.to_os_string()),
            Component::RootDir | Component::Prefix(_) => {
                return Err("chemin absolu refusé dans le workspace".into())
            }
        }
    }
    let mut candidate = root.to_path_buf();
    for name in &stack {
        candidate.push(name);
    }
    // Canonise l'ancêtre existant le plus proche puis rattache le suffixe.
    let mut ancestor = candidate.clone();
    let mut suffix: Vec<std::ffi::OsString> = Vec::new();
    while !ancestor.exists() {
        match ancestor.file_name() {
            Some(name) => {
                suffix.push(name.to_os_string());
                ancestor.pop();
            }
            None => return Err("chemin invalide".into()),
        }
    }
    let mut resolved = ancestor.canonicalize().map_err(|e| e.to_string())?;
    for name in suffix.iter().rev() {
        resolved.push(name);
    }
    if resolved.starts_with(root) {
        Ok(resolved)
    } else {
        Err("chemin hors du workspace refusé".into())
    }
}

/// Motifs glob simples (`*` seul métacaractère), façon règles OpenCode.
fn glob_match(pattern: &str, text: &str) -> bool {
    if !pattern.contains('*') {
        return pattern == text;
    }
    let parts: Vec<&str> = pattern.split('*').collect();
    let mut pos = 0usize;
    for (i, part) in parts.iter().enumerate() {
        if part.is_empty() {
            continue;
        }
        if i == 0 {
            if !text[pos..].starts_with(part) {
                return false;
            }
            pos += part.len();
        } else if i == parts.len() - 1 {
            return text.len() >= pos && text.ends_with(part) && text.len() - part.len() >= pos;
        } else {
            match text[pos..].find(part) {
                Some(idx) => pos += idx + part.len(),
                None => return false,
            }
        }
    }
    true
}

/// Dernière règle correspondante gagne (ordre d'écriture = priorité).
fn matching_rule_action(rules: &[BashRule], command: &str) -> Option<String> {
    let mut found = None;
    for rule in rules {
        if glob_match(&rule.pattern, command) {
            found = Some(rule.action.clone());
        }
    }
    found
}

fn is_sensitive_command(command: &str) -> bool {
    let c = command.to_lowercase();
    const MARKERS: &[&str] = &[
        "rm ", "sudo ", "git push", "git reset --hard", "curl", "wget", " nc ", "ncat ",
        "dd if=", "mkfs", "chmod -r", "chown -r", "kill ", "pkill", "killall", "shutdown",
        "reboot", "| sh", "|sh", "| bash", "|bash", "> /dev/", "dd of=",
    ];
    MARKERS.iter().any(|m| c.contains(m))
}

fn validate_enums(mode: &str, sandbox: &str, confirm: &str) -> Result<(), String> {
    if !matches!(mode, "plan" | "build") {
        return Err("mode invalide (plan | build)".into());
    }
    if !matches!(sandbox, "readonly" | "workspace" | "full") {
        return Err("sandbox invalide (readonly | workspace | full)".into());
    }
    if !matches!(confirm, "always" | "sensitive" | "never") {
        return Err("confirmations invalides (always | sensitive | never)".into());
    }
    Ok(())
}

/// Décision d'exécution (autorité Rust) : refus ou passage, avec ou sans
/// validation explicite de l'utilisateur. `validated` = geste UI réel
/// (clic Exécuter), jamais fourni par un contenu lu.
fn decide_exec(
    entry: &WorkspaceEntry,
    command: &str,
    validated: bool,
) -> Result<bool, String> {
    if let Some(action) = matching_rule_action(&entry.bash_rules, command) {
        match action.as_str() {
            "deny" => return Err("commande refusée par une règle deny du workspace".into()),
            "allow" => return Ok(true),
            "ask" => {
                return if validated {
                    Ok(true)
                } else {
                    Err("validation requise (règle ask)".into())
                }
            }
            _ => {}
        }
    }
    if entry.sandbox == "readonly" && entry.mode == "build" {
        return Err("sandbox lecture seule : exécution refusée en mode build".into());
    }
    let needs_validation = if entry.mode == "plan" {
        true
    } else {
        match entry.confirm.as_str() {
            "always" => true,
            "sensitive" => is_sensitive_command(command),
            _ => false, // never : « tout exécuter » local explicite
        }
    };
    if needs_validation && !validated {
        return Err("validation requise pour cette commande (mode/confirmations du workspace)".into());
    }
    Ok(true)
}

fn write_token(old: &str, new: &str, rel: &str) -> String {
    let mut hasher = Sha256::new();
    hasher.update(old.as_bytes());
    hasher.update(b"\0");
    hasher.update(new.as_bytes());
    hasher.update(b"\0");
    hasher.update(rel.as_bytes());
    b64url(&hasher.finalize())
}

fn read_text_capped(path: &std::path::Path, cap: usize) -> Result<(String, bool, u64), String> {
    let metadata = std::fs::metadata(path).map_err(|e| e.to_string())?;
    let size = metadata.len();
    let mut file = std::fs::File::open(path).map_err(|e| e.to_string())?;
    let mut buf = vec![0u8; (size as usize).min(cap)];
    file.read_exact(&mut buf).map_err(|e| e.to_string())?;
    if buf.contains(&0) {
        return Err("fichier binaire : aperçu texte refusé".into());
    }
    let truncated = (size as usize) > cap;
    Ok((String::from_utf8_lossy(&buf).to_string(), truncated, size))
}

fn run_capture(root: &std::path::Path, args: &[&str]) -> Result<String, String> {
    let output = Command::new("git")
        .arg("-C")
        .arg(root)
        .args(args)
        .output()
        .map_err(|e| format!("git indisponible : {e}"))?;
    let mut text = String::from_utf8_lossy(&output.stdout).to_string();
    if !output.status.success() {
        let err = String::from_utf8_lossy(&output.stderr).to_string();
        text.push_str(&format!("\n[git exit {}] {}", output.status.code().unwrap_or(-1), err.trim()));
    }
    if text.len() > 200_000 {
        text.truncate(200_000);
        text.push_str("\n…(tronqué)");
    }
    Ok(text)
}

#[cfg(unix)]
fn shell_command(wrapped: &str) -> Command {
    let mut cmd = Command::new("sh");
    cmd.arg("-c").arg(wrapped);
    cmd
}

#[cfg(not(unix))]
fn shell_command(wrapped: &str) -> Command {
    let mut cmd = Command::new("powershell");
    cmd.args(["-NoProfile", "-Command"]).arg(wrapped);
    cmd
}

#[derive(Serialize)]
struct ExecResult {
    exit_code: Option<i32>,
    cancelled: bool,
    timed_out: bool,
}

#[tauri::command]
fn ws_list_workspaces() -> serde_json::Value {
    serde_json::json!({ "workspaces": load_workspaces().workspaces })
}

#[tauri::command]
fn ws_open(path: String) -> Result<serde_json::Value, String> {
    let root = resolve_root(&path)?;
    let file = load_workspaces();
    let trusted = find_workspace(&file, &root).cloned();
    Ok(serde_json::json!({
        "path": root.to_string_lossy(),
        "trusted": trusted.is_some(),
        "mode": trusted.as_ref().map(|w| w.mode.clone()).unwrap_or_else(|| "plan".into()),
        "sandbox": trusted.as_ref().map(|w| w.sandbox.clone()).unwrap_or_else(|| "workspace".into()),
        "confirm": trusted.as_ref().map(|w| w.confirm.clone()).unwrap_or_else(|| "always".into()),
        "bash_rules": trusted.map(|w| w.bash_rules).unwrap_or_default(),
    }))
}

#[tauri::command]
fn ws_trust(path: String) -> Result<serde_json::Value, String> {
    let root = resolve_root(&path)?;
    let mut file = load_workspaces();
    let key = root.to_string_lossy().to_string();
    if find_workspace(&file, &root).is_none() {
        let mut entry = WorkspaceEntry::default();
        entry.path = key.clone();
        file.workspaces.push(entry);
        save_workspaces(&file)?;
    }
    let entry = find_workspace(&file, &root).cloned().expect("workspace inséré");
    audit_event("ws_trust", &key, Some(&entry), "ok");
    Ok(serde_json::to_value(&entry).unwrap_or(serde_json::Value::Null))
}

#[tauri::command]
fn ws_untrust(path: String) -> Result<(), String> {
    let root = resolve_root(&path)?;
    let key = root.to_string_lossy().to_string();
    let mut file = load_workspaces();
    let before = file.workspaces.len();
    file.workspaces.retain(|w| w.path != key);
    if file.workspaces.len() != before {
        save_workspaces(&file)?;
        audit_event("ws_untrust", &key, None, "ok");
    }
    Ok(())
}

#[tauri::command]
fn ws_set_mode(
    path: String,
    mode: String,
    sandbox: String,
    confirm_level: String,
) -> Result<serde_json::Value, String> {
    validate_enums(&mode, &sandbox, &confirm_level)?;
    let root = resolve_root(&path)?;
    let mut file = load_workspaces();
    let key = root.to_string_lossy().to_string();
    let entry = file
        .workspaces
        .iter_mut()
        .find(|w| w.path == key)
        .ok_or("workspace non marqué de confiance")?;
    entry.mode = mode;
    entry.sandbox = sandbox;
    entry.confirm = confirm_level;
    let snapshot = entry.clone();
    save_workspaces(&file)?;
    audit_event("ws_set_mode", &key, Some(&snapshot), "ok");
    Ok(serde_json::to_value(&snapshot).unwrap_or(serde_json::Value::Null))
}

#[tauri::command]
fn ws_set_bash_rules(path: String, rules: Vec<BashRule>) -> Result<serde_json::Value, String> {
    for rule in &rules {
        if !matches!(rule.action.as_str(), "allow" | "ask" | "deny") {
            return Err("action de règle invalide (allow | ask | deny)".into());
        }
        if rule.pattern.trim().is_empty() || rule.pattern.chars().count() > 200 {
            return Err("motif de règle invalide".into());
        }
    }
    let root = resolve_root(&path)?;
    let mut file = load_workspaces();
    let key = root.to_string_lossy().to_string();
    let entry = file
        .workspaces
        .iter_mut()
        .find(|w| w.path == key)
        .ok_or("workspace non marqué de confiance")?;
    entry.bash_rules = rules.into_iter().take(50).collect();
    let snapshot = entry.clone();
    save_workspaces(&file)?;
    audit_event("ws_set_bash_rules", &key, Some(&snapshot), "ok");
    Ok(serde_json::to_value(&snapshot).unwrap_or(serde_json::Value::Null))
}

#[tauri::command]
fn ws_list_files(path: String, rel: String) -> Result<serde_json::Value, String> {
    let (root, _entry) = require_trusted_workspace(&path)?;
    let dir = confined_path(&root, &rel)?;
    if !dir.is_dir() {
        return Err("pas un dossier".into());
    }
    let mut entries = Vec::new();
    let mut count = 0usize;
    for item in std::fs::read_dir(&dir).map_err(|e| e.to_string())? {
        count += 1;
        if count > 200 {
            break;
        }
        let item = item.map_err(|e| e.to_string())?;
        let name = item.file_name().to_string_lossy().to_string();
        let is_dir = item.file_type().map(|t| t.is_dir()).unwrap_or(false);
        let size = item.metadata().map(|m| m.len()).unwrap_or(0);
        let child_rel = if rel.trim().is_empty() {
            name.clone()
        } else {
            format!("{}/{}", rel.trim(), name)
        };
        entries.push(serde_json::json!({
            "name": name, "rel": child_rel, "is_dir": is_dir, "size": size,
        }));
    }
    entries.sort_by(|a, b| {
        let da = a.get("is_dir").and_then(|v| v.as_bool()).unwrap_or(false);
        let db = b.get("is_dir").and_then(|v| v.as_bool()).unwrap_or(false);
        db.cmp(&da)
            .then_with(|| a["name"].as_str().cmp(&b["name"].as_str()))
    });
    Ok(serde_json::json!({ "entries": entries, "truncated": count > 200 }))
}

#[tauri::command]
fn ws_read_file(path: String, rel: String) -> Result<serde_json::Value, String> {
    let (root, _entry) = require_trusted_workspace(&path)?;
    let target = confined_path(&root, &rel)?;
    if !target.is_file() {
        return Err("pas un fichier".into());
    }
    let (text, truncated, size) = read_text_capped(&target, 256 * 1024)?;
    Ok(serde_json::json!({ "text": text, "truncated": truncated, "size": size }))
}

fn image_mime_for_ext(ext: &str) -> Option<&'static str> {
    match ext.to_lowercase().as_str() {
        "png" => Some("image/png"),
        "jpg" | "jpeg" => Some("image/jpeg"),
        "gif" => Some("image/gif"),
        "webp" => Some("image/webp"),
        _ => None,
    }
}

#[tauri::command]
fn ws_read_image(path: String, rel: String) -> Result<serde_json::Value, String> {
    let (root, _entry) = require_trusted_workspace(&path)?;
    let target = confined_path(&root, &rel)?;
    if !target.is_file() {
        return Err("pas un fichier".into());
    }
    let ext = target.extension().and_then(|e| e.to_str()).unwrap_or("");
    let mime = image_mime_for_ext(ext).ok_or("format image non pris en charge (png/jpg/gif/webp)")?;
    let size = std::fs::metadata(&target).map_err(|e| e.to_string())?.len();
    if size > 2 * 1024 * 1024 {
        return Err("image trop volumineuse (2 Mo max)".into());
    }
    let bytes = std::fs::read(&target).map_err(|e| e.to_string())?;
    Ok(serde_json::json!({
        "mime": mime,
        "data_base64": base64::engine::general_purpose::STANDARD.encode(bytes),
        "size": size,
    }))
}

#[tauri::command]
fn ws_prepare_write(path: String, rel: String, content: String) -> Result<serde_json::Value, String> {
    let (root, entry) = require_trusted_workspace(&path)?;
    if entry.sandbox == "readonly" {
        audit_event("write_prepare", &rel, Some(&entry), "refused_readonly");
        return Err("sandbox lecture seule : écriture refusée".into());
    }
    if content.len() > 1024 * 1024 {
        return Err("contenu trop volumineux (1 Mo max)".into());
    }
    let target = confined_path(&root, &rel)?;
    let old = if target.exists() {
        let (text, truncated, _) = read_text_capped(&target, 256 * 1024)?;
        if truncated {
            return Err("fichier source trop volumineux pour un aperçu sûr".into());
        }
        text
    } else {
        String::new()
    };
    let diff = similar::TextDiff::from_lines(&old, &content)
        .unified_diff()
        .context_radius(3)
        .header("avant", "après")
        .to_string();
    let token = write_token(&old, &content, &rel);
    audit_event("write_prepare", &rel, Some(&entry), "ok");
    Ok(serde_json::json!({
        "diff": &diff[..diff.len().min(200_000)],
        "token": token,
        "exists": target.exists(),
        "old_text": old,
    }))
}

#[tauri::command]
fn ws_write_token(old_text: String, content: String, rel: String) -> String {
    write_token(&old_text, &content, &rel)
}

#[tauri::command]
fn ws_apply_write(
    path: String,
    rel: String,
    content: String,
    token: Option<String>,
) -> Result<serde_json::Value, String> {
    let (root, entry) = require_trusted_workspace(&path)?;
    if entry.sandbox == "readonly" {
        audit_event("write_apply", &rel, Some(&entry), "refused_readonly");
        return Err("sandbox lecture seule : écriture refusée".into());
    }
    let target = confined_path(&root, &rel)?;
    let needs_token = entry.mode == "plan" || entry.confirm == "always";
    if needs_token {
        let current = if target.exists() {
            read_text_capped(&target, 256 * 1024)?.0
        } else {
            String::new()
        };
        let expected = write_token(&current, &content, &rel);
        if token.as_deref() != Some(expected.as_str()) {
            audit_event("write_apply", &rel, Some(&entry), "token_mismatch");
            return Err("fichier modifié depuis l'aperçu : prépare à nouveau le diff".into());
        }
    }
    if let Some(parent) = target.parent() {
        std::fs::create_dir_all(parent).map_err(|e| e.to_string())?;
    }
    std::fs::write(&target, &content).map_err(|e| e.to_string())?;
    audit_event("write_apply", &rel, Some(&entry), "ok");
    Ok(serde_json::json!({ "ok": true }))
}

#[tauri::command]
fn git_status(path: String) -> Result<serde_json::Value, String> {
    let (root, entry) = require_trusted_workspace(&path)?;
    let text = run_capture(&root, &["status", "--porcelain=v1", "-b"])?;
    audit_event("git_status", "", Some(&entry), "ok");
    Ok(serde_json::json!({ "text": text }))
}

#[tauri::command]
fn git_diff(path: String) -> Result<serde_json::Value, String> {
    let (root, entry) = require_trusted_workspace(&path)?;
    let text = run_capture(&root, &["diff", "--stat", "HEAD"])?;
    let full = run_capture(&root, &["diff", "HEAD"])?;
    audit_event("git_diff", "", Some(&entry), "ok");
    Ok(serde_json::json!({ "stat": text, "diff": &full[..full.len().min(200_000)] }))
}

#[tauri::command]
async fn exec_one_shot(
    state: tauri::State<'_, ExecState>,
    command: String,
    path: String,
    cwd_rel: String,
    timeout_secs: u64,
    validated: bool,
    channel: tauri::ipc::Channel<String>,
) -> Result<ExecResult, String> {
    let (root, entry) = require_trusted_workspace(&path)?;
    let cwd = confined_path(&root, &cwd_rel)?;
    if !cwd.is_dir() {
        return Err("dossier de travail invalide".into());
    }
    if command.trim().is_empty() || command.chars().count() > 4000 {
        return Err("commande invalide".into());
    }
    if let Err(reason) = decide_exec(&entry, &command, validated) {
        audit_event("exec", &command, Some(&entry), "refused");
        return Err(reason);
    }
    let timeout = if timeout_secs == 0 { 120 } else { timeout_secs.min(3600) };
    let cancel = state.cancel.clone();
    cancel.store(false, Ordering::SeqCst);
    if let Ok(mut slot) = state.pid.lock() {
        *slot = None;
    }
    let sandbox = entry.sandbox.clone();
    let audit_command = command.clone();
    let handle = tauri::async_runtime::spawn_blocking(move || -> ExecResult {
        let wrapped = format!("{{ {command}; }} 2>&1");
        let mut child_cmd = shell_command(&wrapped);
        child_cmd.current_dir(&cwd).stdout(Stdio::piped());
        if sandbox == "workspace" {
            // Confinement applicatif : environnement nettoyé des secrets
            // évidents (jamais d'isolation noyau promise, cf. plan §4.4).
            child_cmd.env_clear();
            for key in ["PATH", "HOME", "LANG", "LC_ALL", "TERM", "USER", "SHELL"] {
                if let Ok(value) = std::env::var(key) {
                    child_cmd.env(key, value);
                }
            }
            child_cmd.env("TERM", "xterm");
        }
        let mut child = match child_cmd.spawn() {
            Ok(c) => c,
            Err(_e) => {
                return ExecResult { exit_code: None, cancelled: false, timed_out: false };
            }
        };
        let (tx, rx) = std::sync::mpsc::channel::<String>();
        if let Some(stdout) = child.stdout.take() {
            std::thread::spawn(move || {
                for line in BufReader::new(stdout).lines() {
                    match line {
                        Ok(l) => {
                            if tx.send(l).is_err() {
                                break;
                            }
                        }
                        Err(_) => break,
                    }
                }
            });
        }
        let deadline = std::time::Instant::now() + Duration::from_secs(timeout);
        let mut cancelled = false;
        let mut timed_out = false;
        loop {
            match rx.recv_timeout(Duration::from_millis(100)) {
                Ok(line) => {
                    let _ = channel.send(line);
                }
                Err(std::sync::mpsc::RecvTimeoutError::Timeout) => {
                    if cancel.load(Ordering::SeqCst) {
                        cancelled = true;
                        let _ = child.kill();
                        break;
                    }
                    if std::time::Instant::now() >= deadline {
                        timed_out = true;
                        let _ = child.kill();
                        break;
                    }
                    match child.try_wait() {
                        Ok(Some(_)) => break,
                        Ok(None) => continue,
                        Err(_) => break,
                    }
                }
                Err(std::sync::mpsc::RecvTimeoutError::Disconnected) => break,
            }
        }
        let status = child.wait().ok();
        ExecResult {
            exit_code: status.and_then(|s| s.code()),
            cancelled,
            timed_out,
        }
    });
    let result = handle.await.map_err(|e| e.to_string())?;
    if let Ok(mut slot) = state.pid.lock() {
        *slot = None;
    }
    audit_event(
        "exec",
        &audit_command,
        Some(&entry),
        if result.cancelled {
            "cancelled"
        } else if result.timed_out {
            "timeout"
        } else {
            "ok"
        },
    );
    Ok(result)
}

// --- Phase 4 : mode Build — relais modèle + outils locaux gatés ---
// La boucle vit côté frontend (messages/anti-boucle) ; chaque outil
// repasse par Rust : décision (règles/mode/sandbox/confirmations),
// confirmation interactive si requis, checkpoint avant écritures,
// audit. Le modèle ne peut ni s'auto-valider ni lire un .env sans ask.

fn is_env_sensitive(rel: &str) -> bool {
    let base = rel.rsplit('/').next().unwrap_or(rel);
    base.starts_with(".env") && base != ".env.example"
}

fn ensure_checkpoint(
    state: &ExecState,
    root: &std::path::Path,
    rel: &str,
) -> Result<std::path::PathBuf, String> {
    let mut slot = state.checkpoint.lock().map_err(|e| e.to_string())?;
    if slot.is_none() {
        let base = data_dir()
            .ok_or("dossier de données introuvable")?
            .parent()
            .ok_or("dossier de données introuvable")?
            .join("checkpoints")
            .join(format!("{}-{}", now_unix(), std::process::id()));
        std::fs::create_dir_all(&base).map_err(|e| e.to_string())?;
        *slot = Some(base);
    }
    let checkpoint_dir = slot.clone().expect("checkpoint créé");
    // Copie l'état actuel du fichier touché (s'il existe) une seule fois
    // par run : la restauration repartira de cet instantané.
    let target = confined_path(root, rel)?;
    let saved = checkpoint_dir.join(rel.trim_start_matches('/'));
    if target.exists() && !saved.exists() {
        if let Some(parent) = saved.parent() {
            std::fs::create_dir_all(parent).map_err(|e| e.to_string())?;
        }
        std::fs::copy(&target, &saved).map_err(|e| e.to_string())?;
    }
    Ok(checkpoint_dir)
}

fn collect_files_recursive(dir: &std::path::Path, out: &mut Vec<std::path::PathBuf>) {
    let Ok(entries) = std::fs::read_dir(dir) else { return };
    for entry in entries.flatten() {
        let path = entry.path();
        if path.is_dir() {
            collect_files_recursive(&path, out);
        } else {
            out.push(path);
        }
    }
}

#[tauri::command]
fn code_run_begin(state: tauri::State<'_, ExecState>, path: String) -> Result<serde_json::Value, String> {
    let (_root, entry) = require_trusted_workspace(&path)?;
    if let Ok(mut slot) = state.checkpoint.lock() {
        *slot = None;
    }
    audit_event("build_run_begin", "", Some(&entry), "ok");
    Ok(serde_json::json!({ "ok": true }))
}

#[tauri::command]
fn code_checkpoint_restore(
    state: tauri::State<'_, ExecState>,
    path: String,
) -> Result<serde_json::Value, String> {
    let (root, entry) = require_trusted_workspace(&path)?;
    let checkpoint_dir = {
        let slot = state.checkpoint.lock().map_err(|e| e.to_string())?;
        slot.clone().ok_or("aucun checkpoint pour ce run")?
    };
    let mut files = Vec::new();
    collect_files_recursive(&checkpoint_dir, &mut files);
    let mut restored = 0usize;
    for file in files {
        let rel = file
            .strip_prefix(&checkpoint_dir)
            .map_err(|e| e.to_string())?
            .to_string_lossy()
            .to_string();
        let target = confined_path(&root, &rel)?;
        if let Some(parent) = target.parent() {
            std::fs::create_dir_all(parent).map_err(|e| e.to_string())?;
        }
        std::fs::copy(&file, &target).map_err(|e| e.to_string())?;
        restored += 1;
    }
    audit_event("checkpoint_restore", &format!("{restored} fichiers"), Some(&entry), "ok");
    Ok(serde_json::json!({ "ok": true, "restored": restored }))
}

#[tauri::command]
async fn code_tool_exec(
    state: tauri::State<'_, ExecState>,
    command: String,
    path: String,
    cwd_rel: String,
    timeout_secs: u64,
    validated: bool,
    channel: tauri::ipc::Channel<String>,
) -> Result<serde_json::Value, String> {
    let (root, entry) = require_trusted_workspace(&path)?;
    let cwd = confined_path(&root, &cwd_rel)?;
    if !cwd.is_dir() {
        return Ok(serde_json::json!({"status": "error", "error": "dossier de travail invalide"}));
    }
    match decide_exec(&entry, &command, validated) {
        Err(reason) if reason.contains("validation requise") => {
            audit_event("exec_tool", &command, Some(&entry), "needs_confirmation");
            return Ok(serde_json::json!({"status": "needs_confirmation", "reason": reason}));
        }
        Err(reason) => {
            audit_event("exec_tool", &command, Some(&entry), "refused");
            return Ok(serde_json::json!({"status": "error", "error": reason}));
        }
        Ok(_) => {}
    }
    // Décision prise : la garde d'exec_one_shot (validated=true) laisse passer.
    let result = exec_one_shot(state, command, path, cwd_rel, timeout_secs, true, channel).await?;
    Ok(serde_json::json!({
        "status": "done",
        "exit_code": result.exit_code,
        "cancelled": result.cancelled,
        "timed_out": result.timed_out,
    }))
}

#[tauri::command]
fn code_tool_write(
    state: tauri::State<'_, ExecState>,
    path: String,
    rel: String,
    content: String,
    validated: bool,
    token: Option<String>,
) -> Result<serde_json::Value, String> {
    let (root, entry) = require_trusted_workspace(&path)?;
    if entry.sandbox == "readonly" {
        audit_event("write_tool", &rel, Some(&entry), "refused_readonly");
        return Ok(serde_json::json!({"status": "error", "error": "sandbox lecture seule : écriture refusée"}));
    }
    if content.len() > 1024 * 1024 {
        return Ok(serde_json::json!({"status": "error", "error": "contenu trop volumineux (1 Mo max)"}));
    }
    let target = confined_path(&root, &rel)?;
    let current = if target.exists() {
        match read_text_capped(&target, 256 * 1024) {
            Ok((text, truncated, _)) if !truncated => text,
            Ok(_) => return Ok(serde_json::json!({"status": "error", "error": "fichier source trop volumineux"})),
            Err(e) => return Ok(serde_json::json!({"status": "error", "error": e})),
        }
    } else {
        String::new()
    };
    let diff = similar::TextDiff::from_lines(&current, &content)
        .unified_diff()
        .context_radius(3)
        .header("avant", "après")
        .to_string();
    let expected_token = write_token(&current, &content, &rel);
    let needs_confirmation = !validated
        && (entry.mode == "plan"
            || entry.confirm == "always"
            || entry.confirm == "sensitive"
            || is_env_sensitive(&rel));
    if needs_confirmation && token.is_none() {
        audit_event("write_tool", &rel, Some(&entry), "needs_confirmation");
        return Ok(serde_json::json!({
            "status": "needs_confirmation",
            "diff": &diff[..diff.len().min(200_000)],
            "token": expected_token,
        }));
    }
    if let Some(supplied) = &token {
        if *supplied != expected_token {
            audit_event("write_tool", &rel, Some(&entry), "token_mismatch");
            return Ok(serde_json::json!({"status": "error", "error": "fichier modifié depuis l'aperçu : relis le fichier puis réécris"}));
        }
    }
    // Checkpoint avant la première écriture du run (restaurable).
    let _checkpoint = ensure_checkpoint(&state, &root, &rel);
    if let Some(parent) = target.parent() {
        std::fs::create_dir_all(parent).map_err(|e| e.to_string())?;
    }
    std::fs::write(&target, &content).map_err(|e| e.to_string())?;
    audit_event("write_tool", &rel, Some(&entry), "ok");
    Ok(serde_json::json!({"status": "done", "diff": &diff[..diff.len().min(200_000)]}))
}

#[tauri::command]
fn code_tool_read(
    path: String,
    rel: String,
    validated: bool,
) -> Result<serde_json::Value, String> {
    let (root, entry) = require_trusted_workspace(&path)?;
    if is_env_sensitive(&rel) && !validated {
        audit_event("read_tool", &rel, Some(&entry), "needs_confirmation");
        return Ok(serde_json::json!({
            "status": "needs_confirmation",
            "reason": "lecture d'un fichier de secrets (.env) : confirmation requise",
        }));
    }
    let target = match confined_path(&root, &rel) {
        Ok(t) => t,
        Err(e) => return Ok(serde_json::json!({"status": "error", "error": e})),
    };
    if !target.is_file() {
        return Ok(serde_json::json!({"status": "error", "error": "pas un fichier"}));
    }
    match read_text_capped(&target, 256 * 1024) {
        Ok((text, truncated, size)) => {
            audit_event("read_tool", &rel, Some(&entry), "ok");
            Ok(serde_json::json!({"status": "done", "text": text, "truncated": truncated, "size": size}))
        }
        Err(e) => Ok(serde_json::json!({"status": "error", "error": e})),
    }
}

/// Un tour du relais modèle backend (phase 4) : le jeton reste côté
/// Rust ; messages/outils sont fournis par la boucle frontend.
#[tauri::command]
async fn code_relay_turn(
    messages: serde_json::Value,
    tools: serde_json::Value,
    thread_id: Option<String>,
    max_tokens: Option<u64>,
    model: Option<String>,
) -> Result<serde_json::Value, String> {
    let session = fresh_session().await?;
    let base = base_url()?;
    let handle = tauri::async_runtime::spawn_blocking(move || -> Result<serde_json::Value, String> {
        let client = blocking_client(120)?;
        // `model` n'est joint que s'il est renseigné : un backend plus
        // ancien (schéma strict sans ce champ) ne doit pas 422 le run.
        let mut payload = serde_json::json!({
            "messages": messages,
            "tools": tools,
            "thread_id": thread_id,
            "max_tokens": max_tokens.unwrap_or(1024),
        });
        if let Some(m) = model.filter(|v| !v.trim().is_empty()) {
            payload["model"] = serde_json::Value::String(m);
        }
        let response = client
            .post(format!("{base}/v1/code/relay/turn"))
            .header("Authorization", format!("Bearer {}", session.token))
            .json(&payload)
            .send()
            .map_err(|_| "backend Axonys injoignable pour le relais modèle".to_string())?;
        let status = response.status().as_u16();
        let text = response.text().unwrap_or_default();
        let value: serde_json::Value =
            serde_json::from_str(&text).unwrap_or(serde_json::Value::Null);
        if !(200..300).contains(&status) {
            let detail = value
                .get("detail")
                .and_then(|v| v.as_str())
                .map(|d| &d[..d.len().min(300)])
                .unwrap_or("erreur inconnue");
            return Err(format!("relais modèle refusé (HTTP {status}) : {detail}"));
        }
        Ok(value)
    });
    handle.await.map_err(|e| e.to_string())?
}

// --- Phase 5 : distant téléphone -> PC (appairage, règles, ordres) ---
// Le desktop interroge le backend en sortant (aucun port entrant) ;
// chaque ordre est confirmé localement ou couvert par une règle locale
// expirante, puis exécuté par la même garde que le terminal manuel.

#[derive(Serialize, Deserialize, Clone)]
struct OrderRule {
    id: String,
    workspace: String,
    prefix: String,
    expires_at: i64,
}

fn orders_rules_path() -> Option<std::path::PathBuf> {
    data_dir()?.parent().map(|d| d.join("orders_rules.json"))
}

fn load_order_rules() -> Vec<OrderRule> {
    let Some(path) = orders_rules_path() else { return Vec::new() };
    let Ok(text) = std::fs::read_to_string(&path) else { return Vec::new() };
    let rules: Vec<OrderRule> = serde_json::from_str(&text).unwrap_or_default();
    let now = now_unix();
    rules.into_iter().filter(|r| r.expires_at > now).collect()
}

fn save_order_rules(rules: &[OrderRule]) -> Result<(), String> {
    let path = orders_rules_path().ok_or("dossier de données introuvable")?;
    if let Some(parent) = path.parent() {
        std::fs::create_dir_all(parent).map_err(|e| e.to_string())?;
    }
    let tmp = path.with_extension("json.tmp");
    let text = serde_json::to_string_pretty(rules).map_err(|e| e.to_string())?;
    std::fs::write(&tmp, text).map_err(|e| e.to_string())?;
    std::fs::rename(&tmp, &path).map_err(|e| e.to_string())
}

#[tauri::command]
fn orders_rules_list() -> Result<serde_json::Value, String> {
    let rules = load_order_rules();
    let _ = save_order_rules(&rules); // purge des expirées
    Ok(serde_json::json!({ "rules": rules }))
}

#[tauri::command]
fn orders_rules_add(
    workspace: String,
    prefix: String,
    ttl_hours: u64,
) -> Result<serde_json::Value, String> {
    let (root, _entry) = require_trusted_workspace(&workspace)?;
    let prefix = prefix.trim().to_string();
    if prefix.is_empty() || prefix.chars().count() > 200 {
        return Err("préfixe de commande invalide".into());
    }
    let rule = OrderRule {
        id: b64url(&random_bytes(9)?),
        workspace: root.to_string_lossy().to_string(),
        prefix,
        expires_at: now_unix() + (ttl_hours.clamp(1, 720) as i64) * 3600,
    };
    let mut rules = load_order_rules();
    rules.push(rule.clone());
    save_order_rules(&rules)?;
    audit_event("orders_rule_add", &rule.prefix, None, "ok");
    Ok(serde_json::to_value(&rule).unwrap_or(serde_json::Value::Null))
}

#[tauri::command]
fn orders_rules_delete(id: String) -> Result<(), String> {
    let mut rules = load_order_rules();
    rules.retain(|r| r.id != id);
    save_order_rules(&rules)?;
    audit_event("orders_rule_delete", &id, None, "ok");
    Ok(())
}

#[tauri::command]
fn orders_rule_matches(path: String, command: String) -> Result<serde_json::Value, String> {
    let root = resolve_root(&path)?;
    let key = root.to_string_lossy().to_string();
    let matched = load_order_rules()
        .iter()
        .any(|r| r.workspace == key && command.starts_with(&r.prefix));
    Ok(serde_json::json!({ "matched": matched }))
}

#[tauri::command]
async fn orders_pairing_start(name: String, platform: String) -> Result<serde_json::Value, String> {
    api_post(
        "/v1/agent/devices/pairing/start".to_string(),
        Some(serde_json::json!({ "name": name, "platform": platform })),
    )
    .await
}

#[tauri::command]
async fn orders_pairing_status(pairing_id: String) -> Result<serde_json::Value, String> {
    api_get(format!("/v1/agent/devices/pairing/{pairing_id}")).await
}

#[tauri::command]
async fn orders_devices_list() -> Result<serde_json::Value, String> {
    api_get("/v1/agent/devices".to_string()).await
}

#[tauri::command]
async fn orders_device_revoke(device_id: String) -> Result<serde_json::Value, String> {
    api_post(format!("/v1/agent/devices/{device_id}/revoke"), None).await
}

#[tauri::command]
fn set_badge(app: tauri::AppHandle, count: Option<i64>) -> Result<(), String> {
    use tauri::Manager;
    if let Some(window) = app.get_webview_window("main") {
        let _ = window.set_badge_count(count);
    }
    Ok(())
}

#[tauri::command]
async fn orders_poll(device_id: String) -> Result<serde_json::Value, String> {
    api_get(format!("/v1/agent/device-orders?device_id={device_id}")).await
}

#[tauri::command]
async fn orders_report(
    order_id: String,
    status: String,
    exit_code: Option<i64>,
    output: Option<String>,
) -> Result<serde_json::Value, String> {
    api_post(
        format!("/v1/agent/device-orders/{order_id}/result"),
        Some(serde_json::json!({
            "status": status,
            "exit_code": exit_code,
            "output": output,
        })),
    )
    .await
}

// --- Atelier Code : création/suppression confinées + terminal interactif ---
// La création/suppression explicites (boutons de l'arbre) sont des gestes
// utilisateur directs : même confinement que la lecture, sandbox
// lecture seule respecté, audit systématique.

#[tauri::command]
fn ws_create(path: String, rel: String, is_dir: bool) -> Result<serde_json::Value, String> {
    let (root, entry) = require_trusted_workspace(&path)?;
    if entry.sandbox == "readonly" {
        audit_event("ws_create", &rel, Some(&entry), "refused_readonly");
        return Err("sandbox lecture seule : création refusée".into());
    }
    if rel.trim().is_empty() {
        return Err("nom invalide".into());
    }
    let target = confined_path(&root, &rel)?;
    if target.exists() {
        return Err("existe déjà".into());
    }
    if is_dir {
        std::fs::create_dir_all(&target).map_err(|e| e.to_string())?;
    } else {
        if let Some(parent) = target.parent() {
            std::fs::create_dir_all(parent).map_err(|e| e.to_string())?;
        }
        std::fs::write(&target, "").map_err(|e| e.to_string())?;
    }
    audit_event("ws_create", &rel, Some(&entry), "ok");
    Ok(serde_json::json!({ "ok": true, "rel": rel }))
}

#[tauri::command]
fn ws_delete(path: String, rel: String) -> Result<serde_json::Value, String> {
    let (root, entry) = require_trusted_workspace(&path)?;
    if entry.sandbox == "readonly" {
        audit_event("ws_delete", &rel, Some(&entry), "refused_readonly");
        return Err("sandbox lecture seule : suppression refusée".into());
    }
    if rel.trim().is_empty() {
        return Err("suppression du workspace refusée".into());
    }
    let target = confined_path(&root, &rel)?;
    if !target.exists() {
        return Err("introuvable".into());
    }
    if target.is_dir() {
        std::fs::remove_dir_all(&target).map_err(|e| e.to_string())?;
    } else {
        std::fs::remove_file(&target).map_err(|e| e.to_string())?;
    }
    audit_event("ws_delete", &rel, Some(&entry), "ok");
    Ok(serde_json::json!({ "ok": true, "rel": rel }))
}

/// Recherche textuelle confinée dans le workspace (sous-chaîne littérale,
/// aucun suivi de lien symbolique, dossiers lourds ignorés, plafonds
/// durs sur les fichiers scannés et les résultats).
#[tauri::command]
fn ws_grep(path: String, query: String, rel: String) -> Result<serde_json::Value, String> {
    let (root, _entry) = require_trusted_workspace(&path)?;
    let q = query.trim();
    if q.is_empty() || q.len() > 200 {
        return Err("requête vide ou trop longue (200 caractères max)".into());
    }
    let base = if rel.trim().is_empty() {
        root.clone()
    } else {
        confined_path(&root, &rel)?
    };
    const SKIP_DIRS: [&str; 10] = [
        ".git", "node_modules", "target", ".venv", "__pycache__", "build", "dist", ".gradle",
        ".idea", ".cache",
    ];
    let mut results: Vec<serde_json::Value> = Vec::new();
    let mut scanned: usize = 0;
    let mut stack: Vec<std::path::PathBuf> = vec![base];
    'outer: while let Some(dir) = stack.pop() {
        let read = match std::fs::read_dir(&dir) {
            Ok(r) => r,
            Err(_) => continue,
        };
        let mut items: Vec<_> = read.flatten().collect();
        items.sort_by_key(|e| e.file_name());
        // Dossiers en dernier niveau (profondeur d'abord inversée via pile).
        for item in items.into_iter().rev() {
            let p = item.path();
            let name = item.file_name().to_string_lossy().to_string();
            let ft = match item.file_type() {
                Ok(f) => f,
                Err(_) => continue,
            };
            if ft.is_dir() {
                if SKIP_DIRS.contains(&name.as_str()) {
                    continue;
                }
                stack.push(p);
            } else if ft.is_file() {
                if scanned >= 1500 || results.len() >= 120 {
                    break 'outer;
                }
                scanned += 1;
                let meta = match std::fs::metadata(&p) {
                    Ok(m) => m,
                    Err(_) => continue,
                };
                if meta.len() > 512 * 1024 {
                    continue;
                }
                let bytes = match std::fs::read(&p) {
                    Ok(b) => b,
                    Err(_) => continue,
                };
                if bytes[..bytes.len().min(4096)].contains(&0) {
                    continue;
                }
                let text = String::from_utf8_lossy(&bytes);
                let relp = p
                    .strip_prefix(&root)
                    .map(|s| s.to_string_lossy().to_string())
                    .unwrap_or_default();
                for (idx, line) in text.lines().enumerate() {
                    if line.contains(q) {
                        results.push(serde_json::json!({
                            "rel": relp,
                            "line": idx + 1,
                            "text": line.trim().chars().take(240).collect::<String>(),
                        }));
                        if results.len() >= 120 {
                            break 'outer;
                        }
                    }
                }
            }
        }
    }
    Ok(serde_json::json!({
        "results": results,
        "scanned": scanned,
        "truncated": scanned >= 1500 || results.len() >= 120,
    }))
}

/// Renommage confiné (même patron que création/suppression) : source et
/// cible confinées, cible inexistante, sandbox lecture seule respecté.
#[tauri::command]
fn ws_rename(path: String, rel: String, new_rel: String) -> Result<serde_json::Value, String> {
    let (root, entry) = require_trusted_workspace(&path)?;
    if entry.sandbox == "readonly" {
        audit_event("ws_rename", &rel, Some(&entry), "refused_readonly");
        return Err("sandbox lecture seule : renommage refusé".into());
    }
    if rel.trim().is_empty() || new_rel.trim().is_empty() {
        return Err("nom invalide".into());
    }
    let from = confined_path(&root, &rel)?;
    let to = confined_path(&root, &new_rel)?;
    if !from.exists() {
        return Err("introuvable".into());
    }
    if to.exists() {
        return Err("existe déjà".into());
    }
    if let Some(parent) = to.parent() {
        std::fs::create_dir_all(parent).map_err(|e| e.to_string())?;
    }
    std::fs::rename(&from, &to).map_err(|e| e.to_string())?;
    audit_event("ws_rename", &format!("{rel} -> {new_rel}"), Some(&entry), "ok");
    Ok(serde_json::json!({ "ok": true, "rel": new_rel }))
}

struct PtySession {
    writer: Box<dyn std::io::Write + Send>,
    master: Box<dyn portable_pty::MasterPty + Send>,
    child: Box<dyn portable_pty::Child + Send>,
}

#[derive(Default)]
struct PtyState {
    sessions: Arc<StdMutex<std::collections::HashMap<String, PtySession>>>,
}

#[cfg(unix)]
fn pty_shell() -> String {
    std::env::var("SHELL").unwrap_or_else(|_| "/bin/bash".to_string())
}

#[cfg(not(unix))]
fn pty_shell() -> String {
    "powershell.exe".to_string()
}

#[tauri::command]
async fn pty_spawn(
    state: tauri::State<'_, PtyState>,
    path: String,
    channel: tauri::ipc::Channel<String>,
) -> Result<String, String> {
    let (root, entry) = require_trusted_workspace(&path)?;
    let session_id = b64url(&random_bytes(9)?);
    let id_clone = session_id.clone();
    let sessions_arc = state.sessions.clone();
    let handle = tauri::async_runtime::spawn_blocking(move || -> Result<String, String> {
        use portable_pty::{native_pty_system, CommandBuilder, PtySize};
        let pty_system = native_pty_system();
        let pair = pty_system
            .openpty(PtySize { rows: 24, cols: 80, pixel_width: 0, pixel_height: 0 })
            .map_err(|e| e.to_string())?;
        let mut cmd = CommandBuilder::new(pty_shell());
        cmd.cwd(&root);
        cmd.env("TERM", "xterm-256color");
        let mut child = pair.slave.spawn_command(cmd).map_err(|e| e.to_string())?;
        let mut reader = pair.master.try_clone_reader().map_err(|e| e.to_string())?;
        let writer = pair.master.take_writer().map_err(|e| e.to_string())?;
        let (tx, rx) = std::sync::mpsc::channel::<String>();
        std::thread::spawn(move || {
            let mut buf = [0u8; 4096];
            loop {
                match reader.read(&mut buf) {
                    Ok(0) => break,
                    Ok(n) => {
                        let text = String::from_utf8_lossy(&buf[..n]).to_string();
                        if tx.send(text).is_err() {
                            break;
                        }
                    }
                    Err(_) => break,
                }
            }
        });
        std::thread::spawn(move || {
            for text in rx {
                if channel.send(text).is_err() {
                    break;
                }
            }
        });
        let mut sessions = sessions_arc.lock().map_err(|e| e.to_string())?;
        sessions.insert(
            id_clone.clone(),
            PtySession { writer, master: pair.master, child },
        );
        Ok(id_clone)
    });
    let session_id = handle.await.map_err(|e| e.to_string())??;
    audit_event("pty_open", &session_id, Some(&entry), "ok");
    Ok(session_id)
}

#[tauri::command]
fn pty_write(state: tauri::State<'_, PtyState>, id: String, data: String) -> Result<(), String> {
    let mut sessions = state.sessions.lock().map_err(|e| e.to_string())?;
    let session = sessions.get_mut(&id).ok_or("session terminal introuvable")?;
    session.writer.write_all(data.as_bytes()).map_err(|e| e.to_string())?;
    session.writer.flush().map_err(|e| e.to_string())
}

#[tauri::command]
fn pty_resize(
    state: tauri::State<'_, PtyState>,
    id: String,
    cols: u64,
    rows: u64,
) -> Result<(), String> {
    use portable_pty::PtySize;
    let mut sessions = state.sessions.lock().map_err(|e| e.to_string())?;
    let session = sessions.get_mut(&id).ok_or("session terminal introuvable")?;
    session
        .master
        .resize(PtySize {
            rows: rows.clamp(5, 400) as u16,
            cols: cols.clamp(20, 600) as u16,
            pixel_width: 0,
            pixel_height: 0,
        })
        .map_err(|e| e.to_string())
}

#[tauri::command]
fn pty_close(state: tauri::State<'_, PtyState>, id: String) -> Result<(), String> {
    let mut sessions = state.sessions.lock().map_err(|e| e.to_string())?;
    if let Some(mut session) = sessions.remove(&id) {
        let _ = session.child.kill();
        let _ = session.child.wait();
    }
    Ok(())
}

#[tauri::command]
fn exec_cancel(state: tauri::State<'_, ExecState>) -> Result<(), String> {
    state.cancel.store(true, Ordering::SeqCst);
    Ok(())
}

#[tauri::command]
fn ws_audit_tail(limit: i64) -> Result<serde_json::Value, String> {
    let Some(path) = audit_path() else {
        return Ok(serde_json::json!({ "lines": [] }));
    };
    let text = std::fs::read_to_string(&path).unwrap_or_default();
    let keep = (limit.clamp(1, 200)) as usize;
    let all: Vec<&str> = text.lines().collect();
    let start = all.len().saturating_sub(keep);
    let lines: Vec<String> = all[start..].iter().map(|l| l.to_string()).collect();
    Ok(serde_json::json!({ "lines": lines }))
}

#[cfg(test)]
mod tests {
    // Sérialise les tests qui partagent le fichier workspaces.json global.
    static WS_FILE_TEST_LOCK: std::sync::Mutex<()> = std::sync::Mutex::new(());
    use super::*;

    #[test]
    fn regles_preautorisation_aller_retour() {
        let _ws_guard = WS_FILE_TEST_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        // Workspace de test marqué de confiance pour la durée du test.
        let base = std::env::temp_dir().join(format!("axonys-regles-{}", std::process::id()));
        std::fs::create_dir_all(&base).expect("mkdir règles");
        let root = base.canonicalize().expect("canon règles");
        let root_str = root.to_string_lossy().to_string();
        let mut entry = WorkspaceEntry::default();
        entry.path = root_str.clone();
        save_workspaces(&WorkspacesFile { workspaces: vec![entry] }).expect("save ws test");

        let added = orders_rules_add(root_str.clone(), "git status".to_string(), 1).expect("règle ajoutée");
        let rule_id = added.get("id").and_then(|v| v.as_str()).expect("id de règle").to_string();
        let matched = orders_rule_matches(root_str.clone(), "git status --porcelain".to_string())
            .expect("match");
        assert_eq!(matched.get("matched").and_then(|v| v.as_bool()), Some(true));
        let unmatched = orders_rule_matches(root_str.clone(), "rm -rf x".to_string()).expect("no match");
        assert_eq!(unmatched.get("matched").and_then(|v| v.as_bool()), Some(false));
        orders_rules_delete(rule_id).expect("règle supprimée");
        let after = orders_rule_matches(root_str.clone(), "git status".to_string()).expect("match après suppression");
        assert_eq!(after.get("matched").and_then(|v| v.as_bool()), Some(false));
        let _ = std::fs::remove_dir_all(&base);
    }

    #[test]
    fn creation_suppression_confinees() {
        let _ws_guard = WS_FILE_TEST_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        let base = std::env::temp_dir().join(format!("axonys-ateler-{}", std::process::id()));
        std::fs::create_dir_all(&base).expect("mkdir atelier");
        let root = base.canonicalize().expect("canon atelier");
        let mut entry = WorkspaceEntry::default();
        entry.path = root.to_string_lossy().to_string();
        save_workspaces(&WorkspacesFile { workspaces: vec![entry] }).expect("save ws atelier");
        let root_str = root.to_string_lossy().to_string();

        ws_create(root_str.clone(), "nouveau/dossier".to_string(), true).expect("crée dossier");
        ws_create(root_str.clone(), "nouveau/fichier.txt".to_string(), false).expect("crée fichier");
        assert!(root.join("nouveau/fichier.txt").exists());
        // Hors workspace : refusé par le confinement.
        assert!(ws_create(root_str.clone(), "../echappee.txt".to_string(), false).is_err());
        assert!(ws_delete(root_str.clone(), "../echappee.txt".to_string()).is_err());
        ws_delete(root_str.clone(), "nouveau/fichier.txt".to_string()).expect("supprime fichier");
        assert!(!root.join("nouveau/fichier.txt").exists());
        let _ = std::fs::remove_dir_all(&base);
    }

    #[test]
    fn grep_et_renommage_confines() {
        let _ws_guard = WS_FILE_TEST_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        let base = std::env::temp_dir().join(format!("axonys-grep-{}\", std::process::id()));
        std::fs::create_dir_all(base.join("src")).expect("mkdir grep");
        std::fs::write(base.join("src/lib.rs"), "fn alpha() {}\nfn beta() { alpha(); }\n")
            .expect("écrit lib");
        std::fs::write(base.join("src/note.txt"), "rien ici\n").expect("écrit note");
        let root = base.canonicalize().expect("canon grep");
        let mut entry = WorkspaceEntry::default();
        entry.path = root.to_string_lossy().to_string();
        save_workspaces(&WorkspacesFile { workspaces: vec![entry] }).expect("save ws grep");
        let root_str = root.to_string_lossy().to_string();

        let found = ws_grep(root_str.clone(), "alpha".to_string(), String::new()).expect("grep alpha");
        let results = found["results"].as_array().expect("résultats grep");
        assert_eq!(results.len(), 2, "deux occurrences d'alpha attendues: {found}");
        assert_eq!(results[0]["rel"], "src/lib.rs");
        assert_eq!(results[0]["line"], 1);
        let none = ws_grep(root_str.clone(), "gamma".to_string(), String::new()).expect("grep gamma");
        assert_eq!(none["results"].as_array().expect("vide").len(), 0);
        assert!(ws_grep(root_str.clone(), "alpha".to_string(), "../hors".to_string()).is_err());

        ws_rename(root_str.clone(), "src/note.txt".to_string(), "src/renomme.txt".to_string())
            .expect("renomme");
        assert!(root.join("src/renomme.txt").exists());
        assert!(ws_rename(root_str.clone(), "src/renomme.txt".to_string(), "../echappee".to_string()).is_err());
        assert!(ws_rename(root_str.clone(), "src/renomme.txt".to_string(), "src/lib.rs".to_string()).is_err());
        let _ = std::fs::remove_dir_all(&base);
    }

    #[test]
    fn mime_image_par_extension() {
        assert_eq!(image_mime_for_ext("png"), Some("image/png"));
        assert_eq!(image_mime_for_ext("JPG"), Some("image/jpeg"));
        assert_eq!(image_mime_for_ext("jpeg"), Some("image/jpeg"));
        assert_eq!(image_mime_for_ext("gif"), Some("image/gif"));
        assert_eq!(image_mime_for_ext("webp"), Some("image/webp"));
        // SVG volontairement refusé : il peut contenir du script.
        assert_eq!(image_mime_for_ext("svg"), None);
        assert_eq!(image_mime_for_ext("txt"), None);
    }

    #[test]
    fn env_sensible_detection() {
        assert!(is_env_sensitive(".env"));
        assert!(is_env_sensitive("config/.env.production"));
        assert!(!is_env_sensitive(".env.example"));
        assert!(!is_env_sensitive("src/main.rs"));
    }

    #[test]
    fn glob_et_sensibilite() {
        assert!(glob_match("git *", "git status"));
        assert!(glob_match("*", "n'importe quoi"));
        assert!(glob_match("rm *", "rm -rf x"));
        assert!(!glob_match("git *", "status git"));
        assert!(glob_match("npm run test*", "npm run test:unit"));
        assert!(is_sensitive_command("git push origin main"));
        assert!(is_sensitive_command("sudo apt update"));
        assert!(!is_sensitive_command("cargo test"));
    }

    #[test]
    fn decision_exec_suit_la_grille() {
        let mut entry = WorkspaceEntry::default(); // plan / workspace / always
        assert!(decide_exec(&entry, "cargo test", false).is_err()); // plan : validation requise
        assert!(decide_exec(&entry, "cargo test", true).is_ok());
        entry.mode = "build".to_string();
        assert!(decide_exec(&entry, "cargo test", false).is_err()); // always
        entry.confirm = "sensitive".to_string();
        assert!(decide_exec(&entry, "cargo test", false).is_ok());
        assert!(decide_exec(&entry, "git push", false).is_err());
        entry.confirm = "never".to_string();
        assert!(decide_exec(&entry, "git push", false).is_ok()); // tout exécuter local
        entry.bash_rules = vec![BashRule { pattern: "rm *".into(), action: "deny".into() }];
        assert!(decide_exec(&entry, "rm -rf x", true).is_err()); // deny prime
        entry.bash_rules = vec![BashRule { pattern: "cargo *".into(), action: "allow".into() }];
        entry.confirm = "always".to_string();
        assert!(decide_exec(&entry, "cargo test", false).is_ok()); // allow prime
        entry.sandbox = "readonly".to_string();
        entry.bash_rules = vec![];
        assert!(decide_exec(&entry, "cargo test", true).is_err()); // readonly + build refusé
    }

    #[test]
    fn confinement_workspace() {
        let base = std::env::temp_dir().join(format!("axonys-confine-{}", std::process::id()));
        let inside = base.join("projet");
        std::fs::create_dir_all(&inside).expect("mkdir test");
        std::fs::write(inside.join("a.txt"), "ok").expect("write test");
        let root = inside.canonicalize().expect("canon");
        assert!(confined_path(&root, "a.txt").is_ok());
        assert!(confined_path(&root, "sous-dossier/nouveau.txt").is_ok());
        assert!(confined_path(&root, "sous-dossier/../b.txt").is_ok()); // .. interne légitime
        assert!(confined_path(&root, "../dehors.txt").is_err());
        assert!(confined_path(&root, "/etc/passwd").is_err());
        let _ = std::fs::remove_dir_all(&base);
    }

    #[test]
    fn token_prepare_rejette_course() {
        let t1 = write_token("ancien", "nouveau", "f.txt");
        let t2 = write_token("ancien modifié entre-temps", "nouveau", "f.txt");
        assert_ne!(t1, t2);
        assert_eq!(t1, write_token("ancien", "nouveau", "f.txt"));
    }

    #[test]
    fn audit_append_puis_queue() {
        let path = std::env::temp_dir().join(format!("axonys-audit-{}.log", std::process::id()));
        append_audit_line(&path, "ligne-1");
        append_audit_line(&path, "ligne-2");
        let text = std::fs::read_to_string(&path).expect("audit lu");
        assert!(text.contains("ligne-1") && text.contains("ligne-2"));
        let _ = std::fs::remove_file(&path);
    }

    #[test]
    fn session_sauvegardee_puis_relue() {
        // Aller-retour réel du stockage (trousseau vérifié par relecture
        // ou repli fichier 0600 selon la machine) — le jeton fictif ne
        // vaut rien hors test.
        let session = StoredSession {
            token: "jeton-fictif-de-test".to_string(),
            sub: "sujet-test".to_string(),
            email: Some("test@example.com".to_string()),
            expires_at: now_unix() + 3600,
            refresh_token: Some("refresh-fictif-de-test".to_string()),
            storage: String::new(),
        };
        let label = save_session(&session).expect("sauvegarde de session");
        assert!(!label.is_empty());
        let loaded = load_session().expect("session relue après sauvegarde");
        assert_eq!(loaded.token, "jeton-fictif-de-test");
        assert_eq!(loaded.sub, "sujet-test");
        assert_eq!(loaded.refresh_token.as_deref(), Some("refresh-fictif-de-test"));
        clear_session();
        assert!(load_session().is_none());
    }

    #[test]
    fn limites_bornees() {
        assert_eq!(bounded_limit(-5), 1);
        assert_eq!(bounded_limit(30), 30);
        assert_eq!(bounded_limit(10000), 100);
    }

    #[test]
    fn pkce_vecteur_rfc7636() {
        // Vecteur de l'annexe B de la RFC 7636.
        assert_eq!(
            pkce_challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"),
            "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"
        );
    }

    #[test]
    fn verifier_longueur_rfc7636() {
        let v = new_pkce_verifier().expect("verifier");
        assert!((43..=128).contains(&v.len()));
        assert!(!v.contains(['+', '/', '=']));
    }

    #[test]
    fn callback_extrait_code_et_state() {
        let req = "GET /callback?state=xyz&code=4%2F0AfJoh_serverel HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n";
        let (code, state) = parse_callback_params(req);
        assert_eq!(code.as_deref(), Some("4/0AfJoh_serverel"));
        assert_eq!(state.as_deref(), Some("xyz"));
    }

    #[test]
    fn callback_absent() {
        let (code, state) = parse_callback_params("GET / HTTP/1.1\r\n\r\n");
        assert_eq!((code, state), (None, None));
    }

    #[test]
    fn url_autorisation_complete() {
        let url = build_authorize_url(
            "client.apps.googleusercontent.com",
            "http://127.0.0.1:1234/callback",
            "challenge-abc",
            "state-xyz",
        );
        assert!(url.starts_with("https://accounts.google.com/o/oauth2/v2/auth?"));
        assert!(url.contains("response_type=code"));
        assert!(url.contains("code_challenge=challenge-abc"));
        assert!(url.contains("code_challenge_method=S256"));
        assert!(url.contains("access_type=offline"));
        assert!(url.contains("prompt=select_account%20consent"));
        assert!(!url.contains("client_secret"));
    }

    #[test]
    fn normalisation_base_url() {
        assert_eq!(normalize_base_url("https://exemple.ts.net/").unwrap(), "https://exemple.ts.net");
        assert_eq!(
            normalize_base_url("https://exemple.ts.net/api").unwrap(),
            "https://exemple.ts.net"
        );
        assert!(normalize_base_url("http://127.0.0.1:8000").is_ok());
        assert!(normalize_base_url("http://reseau-local:8000").is_err());
        assert!(normalize_base_url("").is_err());
    }

    #[test]
    fn exp_peut_etre_lu_dans_un_jwt() {
        // Payload {"exp":1893456000,"sub":"sujet-1"} encodé base64url.
        let jwt = format!("header.{}.signature", b64url(br#"{"exp":1893456000,"sub":"sujet-1"}"#));
        assert_eq!(jwt_exp(&jwt), Some(1893456000));
        assert_eq!(jwt_exp("pas-un-jwt"), None);
    }
}

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    tauri::Builder::default()
        // Instance unique en premier : un second lancement focalise la
        // fenêtre existante au lieu d'ouvrir un doublon (et de dupliquer
        // les pollings desktop).
        .plugin(tauri_plugin_single_instance::init(|app, _args, _cwd| {
            use tauri::Manager;
            if let Some(window) = app.get_webview_window("main") {
                let _ = window.show();
                let _ = window.unminimize();
                let _ = window.set_focus();
            }
        }))
        .plugin(tauri_plugin_window_state::Builder::default().build())
        .manage(ExecState {
            pid: StdMutex::new(None),
            cancel: Arc::new(AtomicBool::new(false)),
            checkpoint: StdMutex::new(None),
        })
        .manage(PtyState::default())
        .plugin(tauri_plugin_opener::init())
        .plugin(tauri_plugin_notification::init())
        .plugin(tauri_plugin_dialog::init())
        .setup(|app| {
            use tauri::menu::{Menu, MenuItem};
            use tauri::tray::{MouseButton, MouseButtonState, TrayIconBuilder, TrayIconEvent};
            use tauri::Manager;

            let open_item = MenuItem::with_id(app, "open", "Ouvrir Axonys", true, None::<&str>)?;
            let quit_item = MenuItem::with_id(app, "quit", "Quitter Axonys", true, None::<&str>)?;
            let menu = Menu::with_items(app, &[&open_item, &quit_item])?;
            let icon = app.default_window_icon().cloned();
            if let Some(icon) = icon {
            TrayIconBuilder::new()
                .icon(icon)
                .tooltip("Axonys Desktop")
                .menu(&menu)
                .on_menu_event(|app, event| match event.id().as_ref() {
                    "quit" => app.exit(0),
                    "open" => {
                        if let Some(window) = app.get_webview_window("main") {
                            let _ = window.show();
                            let _ = window.unminimize();
                            let _ = window.set_focus();
                        }
                    }
                    _ => {}
                })
                .on_tray_icon_event(|tray, event| {
                    if let TrayIconEvent::Click {
                        button: MouseButton::Left,
                        button_state: MouseButtonState::Up,
                        ..
                    } = event
                    {
                        let app = tray.app_handle();
                        if let Some(window) = app.get_webview_window("main") {
                            let _ = window.show();
                            let _ = window.unminimize();
                            let _ = window.set_focus();
                        }
                    }
                })
                .build(app)?;
            }
            // Fermer la fenêtre = la ranger dans le tray (l'app continue :
            // polling notifications/ordres). Quitter se fait depuis le
            // menu du tray (« Quitter Axonys »).
            if let Some(window) = app.get_webview_window("main") {
                let window_clone = window.clone();
                window.on_window_event(move |event| {
                    if let tauri::WindowEvent::CloseRequested { api, .. } = event {
                        api.prevent_close();
                        let _ = window_clone.hide();
                    }
                });
            }
            Ok(())
        })
        .invoke_handler(tauri::generate_handler![
            login_with_google,
            session_status,
            session_refresh_now,
            chat_cancel,
            logout,
            probe_machine,
            chat_send,
            chat_threads,
            chat_history,
            patch_settings,
            get_readiness,
            get_usage,
            get_attention,
            get_identity,
            put_identity,
            get_notifications,
            ack_notification,
            get_proposals,
            confirm_proposal,
            dismiss_proposal,
            proposal_snooze,
            get_responsibilities,
            answer_responsibility,
            get_activity,
            get_settings,
            notify_os,
            ws_list_workspaces,
            ws_open,
            ws_trust,
            ws_untrust,
            ws_set_mode,
            ws_set_bash_rules,
            ws_list_files,
            ws_read_file,
            ws_read_image,
            ws_create,
            ws_delete,
            ws_grep,
            ws_rename,
            pty_spawn,
            pty_write,
            pty_resize,
            pty_close,
            set_badge,
            ws_prepare_write,
            ws_apply_write,
            ws_write_token,
            git_status,
            git_diff,
            exec_one_shot,
            exec_cancel,
            ws_audit_tail,
            code_run_begin,
            code_checkpoint_restore,
            code_tool_exec,
            code_tool_write,
            code_tool_read,
            code_relay_turn,
            orders_rules_list,
            orders_rules_add,
            orders_rules_delete,
            orders_rule_matches,
            orders_pairing_start,
            orders_pairing_status,
            orders_devices_list,
            orders_device_revoke,
            orders_poll,
            orders_report
        ])
        .run(tauri::generate_context!())
        .expect("error while running tauri application");
}
