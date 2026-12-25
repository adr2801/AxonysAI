// Axonys Desktop — phases 1-2 : connexion Google (Rust), proactif
// (polling + notifications OS locales), Décisions, suivis, chat SSE,
// réglages/activité. Le jeton ne transite jamais par ce fichier.
// Tout contenu serveur est rendu en textContent (jamais d'innerHTML).
window.addEventListener("error", (event) => {
  const status = document.querySelector("#status");
  if (status && status.textContent.startsWith("Vérification")) {
    status.textContent = `Erreur interface : ${event.message || "chargement JavaScript"}`;
  }
});
window.addEventListener("unhandledrejection", (event) => {
  const status = document.querySelector("#status");
  if (status && status.textContent.startsWith("Vérification")) {
    status.textContent = `Erreur interface : ${String(event.reason || "promesse rejetée")}`;
  }
});
const { invoke, Channel } = window.__TAURI__.core;

const el = (id) => document.querySelector(id);
let isConnected = false;
let notifPrimed = false;
const seenNotifs = new Set();

function syncBar(on) {
  const bar = el("#sync-bar");
  if (bar) bar.hidden = !on;
}

function setStatus(text) {
  el("#status").textContent = text;
}

function divWithText(className, text) {
  const d = document.createElement("div");
  if (className) d.className = className;
  d.textContent = text;
  return d;
}

function emptyStateEl(iconName, text) {
  const d = document.createElement("div");
  d.className = "empty-state";
  const ic = document.createElement("span");
  ic.className = "empty-icon";
  ic.innerHTML = icon(iconName, 28);
  const p = document.createElement("p");
  p.textContent = text;
  d.append(ic, p);
  return d;
}

function errorStateEl(text, onRetry) {
  const d = document.createElement("div");
  d.className = "error-state";
  const label = document.createElement("span");
  label.textContent = text;
  d.append(label);
  if (onRetry) {
    const btn = document.createElement("button");
    btn.type = "button";
    btn.textContent = "Réessayer";
    btn.addEventListener("click", onRetry);
    d.append(btn);
  }
  return d;
}

function emptyText(container, text) {
  container.replaceChildren(divWithText("", text));
}

// ---------- Session ----------
async function refreshSession(overrideStatus = null) {
  try {
    // Lecture locale d'abord : ne pas bloquer l'écran de démarrage sur un
    // renouvellement réseau quand aucune session n'existe ou qu'elle est
    // encore valide.
    let timerId;
    let s;
    try {
      s = await Promise.race([
        invoke("session_status"),
        new Promise((_, reject) => {
          timerId = setTimeout(() => reject(new Error("lecture de session trop longue")), 6000);
        }),
      ]);
    } finally {
      clearTimeout(timerId);
    }
    if (s.connected && s.expired) {
      const refreshed = await Promise.race([
        invoke("session_refresh_now").catch(() => null),
        new Promise((resolve) => setTimeout(() => resolve(null), 8000)),
      ]);
      if (refreshed && refreshed.connected) s = refreshed;
    }
    isConnected = Boolean(s.connected && !s.expired);
    if (s.connected && !s.expired) {
      setPresence("on");
      const brandStatus = el("#brand-status");
      if (brandStatus) brandStatus.textContent = s.email || "Connecté";
      setStatus(`Connecté${s.email ? " : " + s.email : ""} (jeton : ${s.storage})`);
      el("#login-btn").disabled = true;
      el("#logout-btn").disabled = false;
      el("#chat-input").disabled = false;
      el("#chat-send").disabled = false;
    } else if (s.connected && s.expired) {
      setPresence("expired");
      setStatus("Session expirée : reconnecte-toi.");
      el("#login-btn").disabled = false;
      el("#logout-btn").disabled = false;
    } else {
      setPresence("off");
      // Un échec de login vient d'être affiché : ne pas l'écraser.
      setStatus(overrideStatus || "Non connecté.");
      for (const id of ["#notif-list", "#proposal-list", "#resp-list"]) {
        const c = el(id);
        if (c && c.querySelector(".skeleton")) c.replaceChildren();
      }
      el("#login-btn").disabled = false;
      el("#logout-btn").disabled = true;
      el("#chat-input").disabled = true;
      el("#chat-send").disabled = true;
    }
  } catch (e) {
    isConnected = false;
    setStatus(`Erreur de statut : ${e}`);
    el("#login-btn").disabled = false;
    el("#logout-btn").disabled = true;
    el("#chat-input").disabled = true;
    el("#chat-send").disabled = true;
    for (const id of ["#notif-list", "#proposal-list", "#resp-list"]) {
      const container = el(id);
      if (container?.querySelector(".skeleton")) container.replaceChildren();
    }
  }
  return isConnected;
}

async function refreshAll() {
  syncBar(true);
  try {
    if (!(await refreshSession())) {
      await refreshWorkspaceList();
      return;
    }
    // Ces sections sont indépendantes : les charger en série additionnait
    // leurs délais réseau et laissait la barre active plusieurs minutes.
    await Promise.allSettled([
      refreshNotifications(false),
      refreshProposals(),
      refreshResponsibilities(),
      refreshWorkspaceList(),
      refreshDevices(),
      refreshRules(),
      pollOrdersNow(),
      refreshCentre(),
      refreshSettingsActivity(),
      loadChatThreads(),
    ]);
    // L'historique dépend du fil sélectionné par loadChatThreads.
    await loadChatHistory();
  } finally {
    syncBar(false);
  }
}

async function login() {
  el("#login-btn").disabled = true;
  setStatus("Ouverture du navigateur pour la connexion Google… (tu seras redirigé vers Axonys)");
  try {
    await invoke("login_with_google");
    setStatus("Connexion réussie.");
  } catch (e) {
    await refreshSession(`Échec de connexion : ${e}`);
    return;
  }
  await refreshAll();
}

async function logout() {
  try {
    await invoke("logout");
  } catch (e) {
    setStatus(`Erreur de déconnexion : ${e}`);
  }
  seenNotifs.clear();
  notifPrimed = false;
  emptyText(el("#notif-list"), "Aucune notification chargée.");
  emptyText(el("#proposal-list"), "Aucune proposition chargée.");
  emptyText(el("#resp-list"), "Aucun suivi chargé.");
  el("#settings-out").textContent = "";
  el("#activity-list").replaceChildren();
  el("#ws-panel").hidden = true;
  currentWs = null;
  currentGitBranch = "";
  updateContextBar();
  workspaceRestoreAttempted = false;
  storeDeviceId("");
  handledOrders.clear();
  if (pairingTimer) {
    clearInterval(pairingTimer);
    pairingTimer = null;
  }
  await refreshSession();
}

// Résumé d'accueil (façon tableau de bord Android) : salutation
// datée + compteurs vivants des listes déjà chargées.
let pendingNotifCount = 0;
let pendingProposalCount = 0;
let pendingRespCount = 0;
let lastNotifications = [];
let lastBadgeSent = -1;

function renderBriefing() {
  const box = el("#home-briefing");
  if (!box) return;
  const briefing = lastNotifications.find((n) => n.type === "morning_briefing");
  if (!briefing) {
    box.hidden = true;
    box.replaceChildren();
    return;
  }
  box.hidden = false;
  box.replaceChildren();
  const title = document.createElement("div");
  title.className = "card-title";
  title.textContent = String(briefing.title || "Briefing du matin");
  const body = document.createElement("div");
  body.className = "card-body";
  body.textContent = String(briefing.message || "").slice(0, 400);
  box.append(title, body);
}

function updateHomeSummary() {
  const hour = new Date().getHours();
  const greeting = el("#home-greeting");
  if (greeting) greeting.textContent = hour >= 18 ? "Bonsoir" : "Bonjour";
  const dateEl = el("#home-date");
  if (dateEl) {
    dateEl.textContent = new Date().toLocaleDateString("fr-FR", {
      weekday: "long",
      day: "numeric",
      month: "long",
    });
  }
  const counters = el("#home-counters");
  if (counters) {
    counters.textContent =
      `${pendingNotifCount} notification(s) en attente · ${pendingProposalCount} décision(s) à confirmer`;
  }
  const decisionsBadge = el("#nav-decisions-badge");
  if (decisionsBadge) {
    decisionsBadge.hidden = pendingProposalCount === 0;
    decisionsBadge.textContent = String(pendingProposalCount);
  }
  const gotoBtn = el("#home-goto-decisions");
  if (gotoBtn) gotoBtn.hidden = pendingProposalCount === 0;
  const tileDecisions = el("#tile-decisions-count");
  if (tileDecisions) tileDecisions.textContent = String(pendingProposalCount);
  const tileNotifs = el("#tile-notifs-count");
  if (tileNotifs) tileNotifs.textContent = String(pendingNotifCount);
  const tileSuivis = el("#tile-suivis-count");
  if (tileSuivis) tileSuivis.textContent = String(pendingRespCount);
  renderBriefing();
  const badgeTotal = pendingNotifCount + pendingProposalCount;
  if (badgeTotal !== lastBadgeSent) {
    lastBadgeSent = badgeTotal;
    invoke("set_badge", { count: badgeTotal > 0 ? badgeTotal : null }).catch(() => {});
  }
}

// ---------- Notifications (polling + OS) ----------
async function refreshNotifications(notifyNew) {
  if (!isConnected) return;
  let data;
  try {
    data = await invoke("get_notifications", { limit: 30 });
  } catch (e) {
    const container = el("#notif-list");
    container.replaceChildren(errorStateEl(`Notifications indisponibles : ${e}`, () => refreshNotifications(false)));
    return;
  }
  const list = Array.isArray(data.notifications) ? data.notifications : [];
  const badge = el("#nav-notif-badge");
  if (badge) {
    badge.hidden = list.length === 0;
    badge.textContent = String(list.length);
  }
  pendingNotifCount = list.length;
  lastNotifications = list;
  updateHomeSummary();
  const container = el("#notif-list");
  container.replaceChildren();
  if (list.length === 0) {
    container.append(emptyStateEl("chat", "Aucune notification en attente."));
  }
  for (const n of list) {
    const id = String(n.id ?? "");
    const isNew = id !== "" && !seenNotifs.has(id);
    if (isNew) {
      seenNotifs.add(id);
      if (seenNotifs.size > 300) {
        // Borne mémoire : on oublie les plus anciens identifiants vus.
        seenNotifs.delete(seenNotifs.values().next().value);
      }
      if (notifyNew && notifPrimed) {
        const title = String(n.title || "Axonys");
        const body = String(n.message || "").slice(0, 160);
        invoke("notify_os", { title, body }).catch(() => {});
      }
    }
    const card = divWithText("card", "");
    const titleEl = divWithText("card-title", String(n.title || n.type || "Notification"));
    if (n.type) {
      const chip = document.createElement("span");
      chip.className = "chip";
      chip.textContent = String(n.type).replaceAll("_", " ");
      titleEl.append(chip);
    }
    card.append(titleEl);
    card.append(divWithText("card-body", String(n.message || "")));
    if (n.created_at) {
      const when = new Date(n.created_at);
      card.append(divWithText("card-meta", Number.isNaN(when.getTime()) ? String(n.created_at) : when.toLocaleString("fr-FR")));
    }
    if (id) {
      const btn = document.createElement("button");
      btn.type = "button";
      btn.textContent = "Marquer comme affiché";
      btn.addEventListener("click", async () => {
        btn.disabled = true;
        try {
          await invoke("ack_notification", { id });
          await refreshNotifications(false);
        } catch (e) {
          btn.disabled = false;
          btn.textContent = `Échec : ${e}`;
        }
      });
      card.append(btn);
    }
    container.append(card);
  }
  notifPrimed = true;
}

// ---------- Décisions (propositions) ----------
const PROPOSAL_TYPE_LABELS = {
  task_breakdown: "Découpage de tâches",
  calendar_agenda_prep: "Préparation d'agenda",
  email_follow_up: "Suivi e-mail",
  event_suggestion: "Suggestion d'événement",
  workspace_draft: "Brouillon Workspace",
  commitment_follow_up: "Suivi d'engagement",
  day_replan: "Replanification du jour",
  skill_preview: "Aperçu de routine",
  web_digest: "Résumé web",
};

function proposalTypeLabel(type) {
  return PROPOSAL_TYPE_LABELS[type] || String(type || "Proposition");
}

function proposalStatusLabel(status) {
  return (
    {
      awaiting_confirmation: "À confirmer",
      accepted: "Acceptée",
      completed: "Terminée",
      failed: "Échec",
      dismissed: "Ignorée",
      rejected: "Rejetée",
      expired: "Expirée",
      undone: "Annulée",
    }[status] || String(status || "")
  );
}

function chipClassForStatus(status) {
  if (status === "awaiting_confirmation") return "chip-warn";
  if (status === "completed") return "chip-ok";
  if (status === "failed") return "chip-err";
  return "";
}

function relativeExpiry(iso) {
  const exp = new Date(iso);
  if (Number.isNaN(exp.getTime())) return String(iso);
  const diffMs = exp.getTime() - Date.now();
  if (diffMs <= 0) return "expirée";
  const hours = diffMs / 36e5;
  if (hours < 24) return `expire dans ${Math.max(1, Math.round(hours))} h`;
  return `expire le ${exp.toLocaleDateString("fr-FR")}`;
}

function proposalTitle(p) {
  const a = p.arguments && typeof p.arguments === "object" ? p.arguments : {};
  for (const key of ["title", "subject", "event_title", "summary"]) {
    if (typeof a[key] === "string" && a[key].trim()) return a[key];
  }
  return String(p.type || "Proposition");
}

let lastProposalsList = [];
let decisionsFilter = "all";

function normalizeSearchText(value) {
  return String(value || "")
    .normalize("NFD")
    .replace(/[̀-ͯ]/g, "")
    .toLowerCase();
}

async function refreshProposals() {
  if (!isConnected) return;
  let data;
  try {
    data = await invoke("get_proposals", { limit: 30 });
  } catch (e) {
    const container = el("#proposal-list");
    container.replaceChildren(errorStateEl(`Décisions indisponibles : ${e}`, () => refreshProposals()));
    return;
  }
  lastProposalsList = Array.isArray(data.proposals) ? data.proposals : [];
  if (data.actions_enabled === false) {
    el("#proposals-out").textContent = "Actions Axonys désactivées côté serveur : les confirmations seront refusées tant que l'opérateur ne les active pas.";
  } else {
    el("#proposals-out").textContent = "";
  }
  pendingProposalCount = lastProposalsList.filter((p) => p.status === "awaiting_confirmation").length;
  updateHomeSummary();
  renderProposalsList();
}

function renderProposalsList() {
  const container = el("#proposal-list");
  if (!container) return;
  container.replaceChildren();
  const query = normalizeSearchText(el("#decisions-search")?.value || "");
  const filtered = lastProposalsList.filter((p) => {
    if (decisionsFilter === "pending" && p.status !== "awaiting_confirmation") return false;
    if (decisionsFilter === "done" && !(p.status === "completed" || p.status === "accepted")) return false;
    if (
      decisionsFilter === "refused" &&
      !(p.status === "dismissed" || p.status === "rejected" || p.status === "failed")
    )
      return false;
    if (query) {
      const haystack = normalizeSearchText(
        `${proposalTitle(p)} ${proposalTypeLabel(p.type)} ${p.result_summary || ""} ${JSON.stringify(p.arguments || {})}`,
      );
      if (!haystack.includes(query)) return false;
    }
    return true;
  });
  const subtitle = el("#decisions-subtitle");
  if (subtitle) {
    subtitle.textContent = `${pendingProposalCount} à décider · ${filtered.length} affichée(s) — comme sur Android, tu confirmes ou ignores ici (ou sur le téléphone).`;
  }
  if (filtered.length === 0) {
    container.append(
      emptyStateEl(
        "list",
        query || decisionsFilter !== "all" ? "Aucune proposition ne correspond à ce filtre." : "Aucune proposition récente.",
      ),
    );
    return;
  }
  for (const p of filtered) {
    const card = divWithText("card", "");
    const titleEl = divWithText("card-title", proposalTitle(p));
    const chip = document.createElement("span");
    chip.className = `chip ${chipClassForStatus(p.status)}`;
    chip.textContent = proposalStatusLabel(p.status);
    titleEl.append(chip);
    card.append(titleEl);
    const metaParts = [proposalTypeLabel(p.type)];
    if (p.expires_at && p.status === "awaiting_confirmation") metaParts.push(relativeExpiry(p.expires_at));
    card.append(divWithText("card-meta", metaParts.join(" · ")));
    const args = p.arguments && typeof p.arguments === "object" ? p.arguments : {};
    const bodyText = [args.proposal_text, args.summary, args.body].find(
      (v) => typeof v === "string" && v.trim() && v.trim() !== proposalTitle(p),
    );
    if (bodyText) card.append(divWithText("card-body", String(bodyText)));
    if (typeof args.reason === "string" && args.reason.trim()) {
      card.append(divWithText("card-body", `Pourquoi maintenant : ${args.reason}`));
    }
    if (typeof args.draft_preview === "string" && args.draft_preview.trim()) {
      card.append(divWithText("card-body", `Brouillon préparé :\n${args.draft_preview}`));
    }
    if (Array.isArray(p.prepared_steps) && p.prepared_steps.length) {
      const numbered = p.prepared_steps.map((step, i) => `${i + 1}. ${step}`).join("\n");
      card.append(divWithText("card-body", `Plan préparé (${p.prepared_steps.length} étapes) :\n${numbered}`));
    }
    if (typeof p.result_summary === "string" && p.result_summary) {
      card.append(divWithText("card-body", p.result_summary));
    }
    const expiredByDate = p.expires_at && new Date(p.expires_at).getTime() <= Date.now();
    if (p.status === "awaiting_confirmation" && p.id && !expiredByDate) {
      const row = document.createElement("div");
      row.className = "proposal-actions";
      const confirmBtn = document.createElement("button");
      confirmBtn.type = "button";
      confirmBtn.className = "primary confirm-btn";
      confirmBtn.textContent = "Confirmer";
      confirmBtn.addEventListener("click", async () => {
        confirmBtn.disabled = true;
        try {
          await invoke("confirm_proposal", { id: String(p.id) });
          el("#proposals-out").textContent = "Proposition confirmée.";
        } catch (e) {
          el("#proposals-out").textContent = `Confirmation refusée : ${e}`;
          confirmBtn.disabled = false;
        }
        await refreshProposals();
      });
      const snoozeBtn = document.createElement("button");
      snoozeBtn.type = "button";
      snoozeBtn.className = "btn-outline";
      snoozeBtn.textContent = "Reporter d'1 h";
      snoozeBtn.addEventListener("click", async () => {
        snoozeBtn.disabled = true;
        try {
          await invoke("proposal_snooze", { id: String(p.id) });
          el("#proposals-out").textContent = "Proposition reportée d'1 heure.";
        } catch (e) {
          el("#proposals-out").textContent = `Report refusé : ${e}`;
          snoozeBtn.disabled = false;
        }
        await refreshProposals();
      });
      const dismissBtn = document.createElement("button");
      dismissBtn.type = "button";
      dismissBtn.className = "btn-danger-text";
      dismissBtn.textContent = "Ignorer";
      dismissBtn.addEventListener("click", async () => {
        dismissBtn.disabled = true;
        try {
          await invoke("dismiss_proposal", { id: String(p.id) });
          el("#proposals-out").textContent = "Proposition ignorée.";
        } catch (e) {
          el("#proposals-out").textContent = `Ignorer refusé : ${e}`;
          dismissBtn.disabled = false;
        }
        await refreshProposals();
      });
      row.append(confirmBtn, snoozeBtn, dismissBtn);
      card.append(row);
    }
    container.append(card);
  }
}

// ---------- Suivis (responsabilités) ----------
async function refreshResponsibilities() {
  if (!isConnected) return;
  let data;
  try {
    data = await invoke("get_responsibilities", { limit: 30 });
  } catch (e) {
    emptyText(el("#resp-list"), `Suivis indisponibles : ${e}`);
    return;
  }
  const list = Array.isArray(data.responsibilities) ? data.responsibilities : [];
  pendingRespCount = list.length;
  updateHomeSummary();
  const container = el("#resp-list");
  container.replaceChildren();
  if (list.length === 0) {
    container.append(emptyStateEl("list", "Aucun suivi en cours."));
    return;
  }
  for (const r of list) {
    const card = divWithText("card", "");
    card.append(divWithText("card-title", String(r.title || "Suivi")));
    if (r.expected_outcome) card.append(divWithText("card-body", String(r.expected_outcome)));
    const meta = [r.status, r.due_at ? `échéance ${r.due_at}` : ""].filter(Boolean).join(" · ");
    card.append(divWithText("card-meta", meta));
    if (r.status === "waiting_for_user" && r.id) {
      const input = document.createElement("input");
      input.type = "text";
      input.maxLength = 240;
      input.placeholder = "Ta réponse à Axonys (240 caractères max)…";
      const btn = document.createElement("button");
      btn.type = "button";
      btn.textContent = "Répondre";
      const send = async () => {
        const answer = input.value.trim();
        if (!answer) return;
        btn.disabled = true;
        try {
          await invoke("answer_responsibility", { id: String(r.id), answer });
          await refreshResponsibilities();
        } catch (e) {
          btn.disabled = false;
          input.placeholder = `Échec : ${e}`;
        }
      };
      btn.addEventListener("click", send);
      input.addEventListener("keydown", (e) => { if (e.key === "Enter") send(); });
      card.append(input, btn);
    }
    container.append(card);
  }
}

// ---------- Centre de contrôle (parité Android) ----------
let currentIdentity = null;

function renderCentreRows(targetId, pairs) {
  const box = el(targetId);
  if (!box) return;
  box.replaceChildren();
  const card = divWithText("card", "");
  for (const [k, v] of pairs) {
    const row = document.createElement("div");
    row.className = "centre-row";
    const keyEl = document.createElement("span");
    keyEl.className = "k";
    keyEl.textContent = k;
    const valEl = document.createElement("span");
    valEl.textContent = v === undefined || v === null || v === "" ? "—" : String(v);
    row.append(keyEl, valEl);
    card.append(row);
  }
  box.append(card);
}

function scalarLines(obj, preferred = []) {
  if (!obj || typeof obj !== "object") return "";
  const keys = [...preferred.filter((k) => k in obj), ...Object.keys(obj).filter((k) => !preferred.includes(k))];
  const lines = [];
  for (const k of keys) {
    const v = obj[k];
    if (typeof v === "number" || typeof v === "boolean" || typeof v === "string") {
      lines.push(`${k} : ${v}`);
    }
    if (lines.length >= 14) break;
  }
  return lines.join("\n");
}

async function refreshUsageAttention() {
  if (!isConnected) return;
  try {
    const data = await invoke("get_usage");
    el("#usage-out").textContent =
      scalarLines(data.usage || {}, ["budget_limit", "budget_available", "budget_consumed", "budget_reserved", "usage_percent"]) ||
      "Usage : aucune donnée.";
  } catch (e) {
    el("#usage-out").textContent = `Usage indisponible : ${e}`;
  }
  try {
    const attention = await invoke("get_attention", { days: 7 });
    el("#attention-out").textContent = scalarLines(attention, []) || "Attention (7 jours) : résumé vide.";
  } catch (e) {
    el("#attention-out").textContent = `Attention indisponible : ${e}`;
  }
}

function identityAvatarSrc() {
  const preset = el("#id-preset")?.value || currentIdentity?.avatar_preset || "brume";
  return `assets/presets/${preset}.jpg`;
}

function updatePresetPreview() {
  const img = el("#id-preview");
  if (!img) return;
  img.onerror = () => {
    img.src = "assets/logo.png";
  };
  img.src = identityAvatarSrc();
  // Mêmes avatars dans l'en-tête de discussion et le panneau agent du Code.
  document.querySelectorAll(".identity-avatar").forEach((node) => {
    node.onerror = () => {
      node.src = "assets/logo.png";
    };
    node.src = identityAvatarSrc();
  });
  const nameEl = el("#code-agent-name");
  if (nameEl) {
    nameEl.textContent =
      el("#id-name")?.value?.trim() || String(currentIdentity?.name || "").trim() || "Axonys";
  }
}

async function loadIdentity() {
  try {
    const data = await invoke("get_identity");
    currentIdentity = data.identity && typeof data.identity === "object" ? data.identity : {};
    if (el("#id-name")) el("#id-name").value = String(currentIdentity.name || "");
    if (el("#id-preset")) el("#id-preset").value = String(currentIdentity.avatar_preset || "nova");
    if (el("#id-theme")) el("#id-theme").value = String(currentIdentity.theme_mode || "system");
    if (el("#id-voice")) el("#id-voice").value = String(currentIdentity.voice_name || "");
    identityThemeMode = currentIdentity.theme_mode || null;
    applyTheme();
    updatePresetPreview();
  } catch (e) {
    const status = el("#id-status");
    if (status) status.textContent = `Identité indisponible : ${e}`;
  }
}

async function saveIdentity() {
  const status = el("#id-status");
  if (!currentIdentity) {
    if (status) status.textContent = "Charge d'abord l'identité (Actualiser le centre).";
    return;
  }
  const body = {
    name: el("#id-name").value.trim() || String(currentIdentity.name || "Axonys"),
    avatar_preset: el("#id-preset").value,
    avatar_artifact_id: currentIdentity.avatar_artifact_id || null,
    avatar_variants:
      currentIdentity.avatar_variants && typeof currentIdentity.avatar_variants === "object"
        ? currentIdentity.avatar_variants
        : {},
    theme_mode: el("#id-theme").value,
    voice_name: el("#id-voice").value.trim() || null,
    voice_rate: typeof currentIdentity.voice_rate === "number" ? currentIdentity.voice_rate : 1.0,
  };
  try {
    await invoke("put_identity", { body });
    if (status) status.textContent = "Identité enregistrée ✓ — synchronisée avec Android.";
    await loadIdentity();
  } catch (e) {
    if (status) status.textContent = `Enregistrement refusé : ${e}`;
  }
}

function showCentreTab(name) {
  const order = ["apercu", "identite", "usage"];
  document.querySelectorAll(".centre-tab").forEach((btn) => {
    btn.setAttribute("aria-pressed", btn.dataset.centreTab === name ? "true" : "false");
  });
  document.querySelectorAll("#page-centre > section").forEach((sec, i) => {
    sec.hidden = order[i] !== name;
  });
}

async function refreshCentre() {
  if (!isConnected) return;
  try {
    const r = await invoke("get_readiness");
    renderCentreRows("#centre-status", [
      ["État", r.status],
      ["Agent de fond", r.background_enabled ? "actif" : "inactif"],
      ["Mode shadow", r.shadow_mode ? "activé (observation sans envoi)" : "désactivé"],
      ["Envoi réel", r.delivery_enabled ? "activé" : "coupé (kill-switch)"],
      ["Raisonnement proactif", r.proactive_reasoning_enabled ? "activé" : "inactif"],
      ["Prochaine fenêtre proactive", r.next_proactive_window_at],
      ["Worker", r.worker],
      ["Dispatcher", r.dispatcher],
    ]);
  } catch (e) {
    renderCentreRows("#centre-status", [["État", `indisponible : ${e}`]]);
  }
  await refreshUsageAttention();
  await loadIdentity();
  await loadChatWorkspaces();
  updateAgentStatusLine();
}

// ---------- Réglages + activité ----------
let approvalRulesState = {};

function renderApprovalRules() {
  const box = el("#approval-rules");
  if (!box) return;
  box.replaceChildren();
  const keys = Object.keys(approvalRulesState).sort();
  if (keys.length === 0) {
    box.append(divWithText("hint", "Aucune règle : tout suit le régime par défaut (demande selon le niveau d'autonomie)."));
  }
  const valueLabel = (v) => (v === "mute" ? "Silencier" : v === "block" ? "Bloquer" : "Autoriser");
  for (const key of keys) {
    const row = document.createElement("div");
    row.className = "approval-row";
    const lab = document.createElement("span");
    lab.textContent = proposalTypeLabel(key);
    const sel = document.createElement("select");
    for (const v of ["allow", "mute", "block"]) {
      const o = document.createElement("option");
      o.value = v;
      o.textContent = valueLabel(v);
      sel.append(o);
    }
    sel.value = approvalRulesState[key] || "allow";
    sel.addEventListener("change", () => {
      approvalRulesState[key] = sel.value;
    });
    const del = document.createElement("button");
    del.type = "button";
    del.textContent = "Retirer";
    del.addEventListener("click", () => {
      delete approvalRulesState[key];
      renderApprovalRules();
    });
    row.append(lab, sel, del);
    box.append(row);
  }
  const newType = el("#approval-new-type");
  if (newType) {
    const current = newType.value;
    newType.replaceChildren();
    for (const t of Object.keys(PROPOSAL_TYPE_LABELS)) {
      if (approvalRulesState[t]) continue;
      const o = document.createElement("option");
      o.value = t;
      o.textContent = proposalTypeLabel(t);
      newType.append(o);
    }
    if (current && !approvalRulesState[current]) newType.value = current;
  }
}

async function saveSettings() {
  const statusEl = el("#set-status");
  if (statusEl) statusEl.textContent = "Enregistrement…";
  const body = {
    enabled: el("#set-enabled").checked,
    discrete_mode: el("#set-discrete").checked,
    notif_style: el("#set-style").value,
    autonomy_level: el("#set-autonomy").value,
  };
  const quietStart = el("#set-quiet-start").value;
  const quietEnd = el("#set-quiet-end").value;
  const briefing = el("#set-briefing").value;
  if (quietStart) body.quiet_hours_start = quietStart;
  if (quietEnd) body.quiet_hours_end = quietEnd;
  if (briefing) body.briefing_time = briefing;
  const dailyRaw = el("#set-daily-limit").value.trim();
  body.daily_notification_limit = el("#set-daily-unlimited").checked ? -1 : Number(dailyRaw);
  body.scenarios = ["morning_briefing", "task_due", "calendar_prep"].filter(
    (name) => el(`#set-sc-${name}`)?.checked,
  );
  const timezone = el("#set-timezone")?.value.trim();
  if (timezone) body.timezone = timezone;
  body.autonomy_levels = {
    email: Number(el("#set-lvl-email")?.value ?? 1),
    calendar: Number(el("#set-lvl-calendar")?.value ?? 1),
    tasks: Number(el("#set-lvl-tasks")?.value ?? 1),
    day_planning: Number(el("#set-lvl-day_planning")?.value ?? 1),
  };
  body.autonomy_by_domain = {
    tasks: el("#set-dom-tasks")?.value || "consultative",
    day_planning: el("#set-dom-day_planning")?.value || "consultative",
  };
  body.approval_rules = { ...approvalRulesState };
  try {
    await invoke("patch_settings", { body });
    if (statusEl) statusEl.textContent = "Enregistré ✓ — visible aussi sur Android avec le même compte.";
    await refreshSettingsActivity();
  } catch (e) {
    if (statusEl) statusEl.textContent = `Enregistrement refusé : ${e}`;
  }
}

async function refreshSettingsActivity() {
  if (!isConnected) return;
  try {
    const data = await invoke("get_settings");
    const s = data.settings && typeof data.settings === "object" ? data.settings : {};
    const lines = [
      ["Agent proactif activé", s.enabled],
      ["Fuseau horaire", s.timezone],
      ["Heures silencieuses", `${s.quiet_hours_start ?? "?"} → ${s.quiet_hours_end ?? "?"}`],
      ["Briefing quotidien", s.briefing_time],
      ["Mode discret", s.discrete_mode],
      ["Niveau d'autonomie", s.autonomy_level],
    ].filter(([, v]) => v !== undefined && v !== null && v !== "");
    el("#settings-out").textContent = lines.map(([k, v]) => `${k} : ${v}`).join("\n") || "Réglages vides.";
    // Formulaire synchronisé : les valeurs serveur remplissent les champs.
    const setTime = (id, v) => { const n = el(id); if (n && typeof v === "string" && v) n.value = v.slice(0, 5); };
    setTime("#set-quiet-start", s.quiet_hours_start);
    setTime("#set-quiet-end", s.quiet_hours_end);
    setTime("#set-briefing", s.briefing_time);
    if (el("#set-enabled")) el("#set-enabled").checked = Boolean(s.enabled);
    if (el("#set-discrete")) el("#set-discrete").checked = Boolean(s.discrete_mode);
    if (el("#set-daily-limit") && s.daily_notification_limit !== undefined && s.daily_notification_limit !== null) {
      const unlimited = Number(s.daily_notification_limit) < 0;
      el("#set-daily-unlimited").checked = unlimited;
      el("#set-daily-limit").disabled = unlimited;
      el("#set-daily-limit").value = String(Math.max(0, Math.min(50, Number(s.daily_notification_limit))));
      updateDailyLimitLabel();
    }
    if (el("#set-style") && s.notif_style) el("#set-style").value = String(s.notif_style);
    if (el("#set-autonomy") && s.autonomy_level) el("#set-autonomy").value = String(s.autonomy_level);
    const scenarios = Array.isArray(s.scenarios) ? s.scenarios : [];
    for (const name of ["morning_briefing", "task_due", "calendar_prep"]) {
      const box = el(`#set-sc-${name}`);
      if (box) box.checked = scenarios.includes(name);
    }
    if (el("#set-timezone") && s.timezone) el("#set-timezone").value = String(s.timezone);
    const levels = s.autonomy_levels && typeof s.autonomy_levels === "object" ? s.autonomy_levels : {};
    for (const domain of ["email", "calendar", "tasks", "day_planning"]) {
      const sel = el(`#set-lvl-${domain}`);
      if (sel) sel.value = String(levels[domain] ?? 1);
    }
    const byDomain = s.autonomy_by_domain && typeof s.autonomy_by_domain === "object" ? s.autonomy_by_domain : {};
    if (el("#set-dom-tasks")) el("#set-dom-tasks").value = String(byDomain.tasks || "consultative");
    if (el("#set-dom-day_planning")) el("#set-dom-day_planning").value = String(byDomain.day_planning || "consultative");
    approvalRulesState = { ...(s.approval_rules && typeof s.approval_rules === "object" ? s.approval_rules : {}) };
    renderApprovalRules();
  } catch (e) {
    el("#settings-out").textContent = `Réglages indisponibles : ${e}`;
  }
  try {
    const activity = await invoke("get_activity", { limit: 10 });
    const jobs = Array.isArray(activity.jobs) ? activity.jobs : [];
    const container = el("#activity-list");
    container.replaceChildren();
    container.append(divWithText("card-title", "Activité récente de l'agent"));
    if (jobs.length === 0) container.append(divWithText("", "Aucune activité récente."));
    for (const j of jobs.slice(0, 8)) {
      const meta = [j.type, j.status, j.updated_at].filter(Boolean).join(" · ");
      container.append(divWithText("", String(meta)));
    }
  } catch (e) {
    el("#activity-list").replaceChildren(divWithText("", `Activité indisponible : ${e}`));
  }
}

function updateDailyLimitLabel() {
  const input = el("#set-daily-limit");
  const unlimited = el("#set-daily-unlimited");
  const label = el("#set-daily-limit-value");
  if (!input || !unlimited || !label) return;
  input.disabled = unlimited.checked;
  label.textContent = unlimited.checked ? "Illimitée" : input.value;
}

// Thème clair/sombre (tokens Android, choix persistant, défaut système).
let identityThemeMode = null;
const LIGHT_THEME_FAMILY = ["light", "green", "rose"];

function applyTheme(forceMode) {
  let stored = null;
  try {
    stored = localStorage.getItem("axonys_desktop_theme");
  } catch {}
  const fromIdentity =
    identityThemeMode && identityThemeMode !== "system" ? identityThemeMode : null;
  const theme =
    forceMode ||
    fromIdentity ||
    (stored === "light" || stored === "dark"
      ? stored
      : window.matchMedia && window.matchMedia("(prefers-color-scheme: light)").matches
        ? "light"
        : "dark");
  document.documentElement.dataset.theme = theme;
  const btn = el("#theme-toggle");
  if (btn) btn.textContent = LIGHT_THEME_FAMILY.includes(theme) ? "☾ Sombre" : "☀ Clair";
}

function toggleTheme() {
  const current = document.documentElement.dataset.theme || "dark";
  const next = LIGHT_THEME_FAMILY.includes(current) ? "dark" : "light";
  identityThemeMode = null;
  try {
    localStorage.setItem("axonys_desktop_theme", next);
  } catch {}
  applyTheme(next);
}

applyTheme();

// ---------- Navigation par sections (polish 3.5) ----------
function showPage(name) {
  const validPages = new Set(["home", "chat", "decisions", "code", "settings", "centre"]);
  if (!validPages.has(name)) name = "home";
  const pageContext = {
    home: ["Axonys", "Accueil"],
    chat: ["Espace de travail", "Discussion"],
    decisions: ["Agent", "Décisions"],
    code: ["Espace de travail", "Code"],
    settings: ["Agent", "Réglages"],
    centre: ["Agent", "Centre de contrôle"],
  }[name];
  const parent = el("#page-breadcrumb-parent");
  const current = el("#page-breadcrumb-current");
  if (parent) parent.textContent = pageContext[0];
  if (current) current.textContent = pageContext[1];
  document.querySelectorAll(".nav-btn").forEach((btn) => {
    btn.classList.toggle("active", btn.dataset.page === name);
  });
  document.querySelectorAll(".page").forEach((page) => {
    page.hidden = page.id !== `page-${name}`;
  });
  updateContextBar();
  if (name === "chat") requestAnimationFrame(updateChatJumpButton);
  try { localStorage.setItem("axonys_desktop_last_page", name); } catch {}
}

async function pickWorkspaceFolder() {
  try {
    const selected = await invoke("plugin:dialog|open", {
      options: { directory: true, multiple: false, title: "Choisir un workspace" },
    });
    if (typeof selected === "string" && selected) {
      await openWorkspace(selected);
    }
  } catch (e) {
    el("#ws-current").textContent =
      `Sélecteur de dossier indisponible (${e}).`;
    el("#ws-panel").hidden = false;
  }
}

// Diff coloré (+ vert / − rouge) : le texte serveur est toujours rendu
// en textContent par ligne, jamais en HTML.
function appendColoredDiff(container, text) {
  for (const line of String(text).split("\n")) {
    const span = document.createElement("span");
    span.className = "diff-line";
    if (line.startsWith("@@")) span.classList.add("diff-hunk");
    else if (line.startsWith("+") && !line.startsWith("+++")) span.classList.add("diff-add");
    else if (line.startsWith("-") && !line.startsWith("---")) span.classList.add("diff-del");
    span.textContent = line === "" ? " " : line;
    container.append(span);
  }
}

// ---------- Onglet Code (phase 3) ----------
let currentWs = null; // {path, trusted, mode, sandbox, confirm, bash_rules}
let currentGitBranch = "";
let contextRunState = "Au repos";

function updateContextBar() {
  const workspace = el("#context-workspace");
  const branch = el("#context-branch");
  const model = el("#context-model");
  const run = el("#context-run");
  if (workspace) workspace.textContent = currentWs ? currentWs.path : "Aucun workspace";
  if (branch) branch.textContent = `Branche ${currentGitBranch || "—"}`;
  const buildModel = el("#build-model")?.value.trim();
  const selectedModel = contextRunState === "Build en cours" ? buildModel : currentModel;
  if (model) model.textContent = `Modèle ${selectedModel || "Auto"}`;
  if (run) {
    run.textContent = contextRunState;
    run.classList.toggle("context-running", contextRunState !== "Au repos");
  }
}
const execHistory = [];
let execHistIdx = -1;

function isMarkdownFile(rel) {
  return /\.(md|markdown)$/i.test(rel || "");
}

function isImageFile(rel) {
  return /\.(png|jpe?g|gif|webp)$/i.test(rel || "");
}

let previewOpen = false;

function syncEditorVisibility() {
  const wrap = el("#ws-editor-wrap");
  const box = el("#ws-preview");
  const previewable = isMarkdownFile(currentFileRel) || isImageFile(currentFileRel);
  if (wrap) wrap.hidden = previewOpen && previewable;
  if (box) box.hidden = !previewOpen;
  const btn = el("#ws-preview-toggle");
  if (btn) btn.textContent = previewOpen ? "Éditeur" : "Aperçu";
  const empty = el("#editor-empty");
  if (empty) empty.hidden = !!currentFileRel;
}

async function renderPreview() {
  const box = el("#ws-preview");
  if (!box || !currentFileRel) return;
  box.replaceChildren();
  if (isMarkdownFile(currentFileRel)) {
    const inner = document.createElement("div");
    box.append(inner);
    renderMarkdownInto(inner, el("#ws-editor").value);
  } else if (isImageFile(currentFileRel)) {
    try {
      const data = await invoke("ws_read_image", { path: currentWs.path, rel: currentFileRel });
      const img = document.createElement("img");
      img.className = "preview-img";
      img.src = `data:${data.mime};base64,${data.data_base64}`;
      img.alt = currentFileRel;
      box.append(img);
    } catch (e) {
      box.textContent = `Aperçu image impossible : ${e}`;
    }
  } else {
    box.textContent = "Aperçu disponible pour les fichiers .md et les images (png/jpg/gif/webp).";
  }
}

function detectLanguage(path) {
  if (!path) return null;
  const ext = path.split(".").pop()?.toLowerCase();
  const map = {
    rs: "rust",
    js: "javascript",
    ts: "typescript",
    jsx: "javascript",
    tsx: "typescript",
    py: "python",
    sh: "bash",
    json: "json",
    toml: "toml",
    yaml: "yaml",
    yml: "yaml",
    md: "markdown",
    md: "markdown",
  };
  return map[ext] || null;
}

function findInEditor(step) {
  const editor = el("#ws-editor");
  const query = el("#find-input")?.value || "";
  const countEl = el("#find-count");
  if (!editor || !query) {
    if (countEl) countEl.textContent = "";
    return;
  }
  const text = editor.value;
  const from = step > 0 ? editor.selectionEnd : Math.max(0, editor.selectionStart - 1);
  let idx = step > 0 ? text.indexOf(query, from) : text.lastIndexOf(query, from);
  if (idx < 0) idx = step > 0 ? text.indexOf(query) : text.lastIndexOf(query);
  if (idx < 0) {
    if (countEl) countEl.textContent = "aucun résultat";
    return;
  }
  editor.focus();
  editor.setSelectionRange(idx, idx + query.length);
  const before = text.slice(0, idx).split("\n").length;
  editor.scrollTop = Math.max(0, (before - 3) * 19);
  const total = text.split(query).length - 1;
  if (countEl) countEl.textContent = `${total} résultat(s)`;
}

function gotoEditorLine(n) {
  const editor = el("#ws-editor");
  if (!editor) return;
  const lines = editor.value.split("\n");
  const target = Math.min(Math.max(1, Number(n) || 1), lines.length);
  let offset = 0;
  for (let i = 0; i < target - 1; i++) offset += lines[i].length + 1;
  editor.focus();
  editor.setSelectionRange(offset, offset + lines[target - 1].length);
  editor.scrollTop = Math.max(0, (target - 3) * 19);
}

async function confirmCreateEntry() {
  const name = el("#ws-new-name")?.value.trim() || "";
  if (!name || !currentWs) return;
  try {
    await invoke("ws_create", { path: currentWs.path, rel: name, isDir: newEntryIsDir });
    el("#ws-new-name").value = "";
    el("#ws-new-form").hidden = true;
    await renderTree();
    if (!newEntryIsDir) await readWsFile(name);
    if (newEntryIsDir) await refreshAudit();
  } catch (e) {
    el("#ws-file-title").textContent = `Création refusée : ${e}`;
  }
}

let newEntryIsDir = false;

function toggleNewEntryForm(isDir) {
  newEntryIsDir = isDir;
  const form = el("#ws-new-form");
  const input = el("#ws-new-name");
  if (!form || !input) return;
  const willShow = form.hidden || newEntryIsDir !== isDir;
  form.hidden = !willShow;
  if (currentWs && currentWs.trusted) {
    input.placeholder = isDir ? "nouveau-dossier (relatif au workspace)" : "nouveau-fichier.rs (relatif au workspace)";
  }
  if (willShow) input.focus();
}

function updateEditorGutter() {
  const editor = el("#ws-editor");
  const gutter = el("#editor-gutter");
  if (!editor || !gutter) return;
  const count = Math.min(editor.value.split("\n").length, 2000);
  gutter.textContent = Array.from({ length: count }, (_, i) => i + 1).join("\n");
  const hl = el("#editor-highlight");
  if (hl) {
    hl.innerHTML =
      editor.value.length <= 300000 ? highlightCode(editor.value, detectLanguage(currentFileRel)) + "\n" : "";
    hl.scrollTop = editor.scrollTop;
    hl.scrollLeft = editor.scrollLeft;
  }
}
let currentRel = "";
let currentFileRel = null;
let preparedWrite = null; // {token, rel, content}
let gitStatusByRel = {};
let openTabs = []; // {rel, content, modified}

// Persistance des onglets par workspace (F-2 de l'audit onglet Code) :
// rouvrir le dossier restaure les fichiers ouverts, y compris les
// modifications non encore appliquées (contenu borné, débouncé).
let persistTabsTimer = null;
function persistCodeTabs() {
  if (!currentWs || !currentWs.trusted) return;
  clearTimeout(persistTabsTimer);
  persistTabsTimer = setTimeout(() => {
    try {
      const tabs = openTabs.slice(0, 12).map((t) => ({
        rel: t.rel,
        content: String(t.content || "").slice(0, 262144),
        modified: !!t.modified,
      }));
      localStorage.setItem(
        `axonys_code_tabs:${currentWs.path}`,
        JSON.stringify({ tabs, active: activeTabIndex, currentFileRel }),
      );
    } catch {}
  }, 600);
}

async function restoreCodeTabs() {
  if (!currentWs || !currentWs.trusted) return;
  let saved = null;
  try {
    saved = JSON.parse(localStorage.getItem(`axonys_code_tabs:${currentWs.path}`) || "null");
  } catch {}
  if (!saved || !Array.isArray(saved.tabs) || saved.tabs.length === 0) return;
  openTabs = [];
  for (const t of saved.tabs.slice(0, 12)) {
    if (!t || !t.rel) continue;
    if (t.modified && typeof t.content === "string") {
      openTabs.push({ rel: t.rel, content: t.content, modified: true });
    } else {
      try {
        const data = await invoke("ws_read_file", { path: currentWs.path, rel: t.rel });
        openTabs.push({ rel: t.rel, content: String(data.text || ""), modified: false });
      } catch {}
    }
  }
  if (openTabs.length === 0) return;
  activeTabIndex = Math.min(
    Math.max(0, Number.isInteger(saved.active) ? saved.active : openTabs.length - 1),
    openTabs.length - 1,
  );
  const tab = openTabs[activeTabIndex];
  currentFileRel = tab.rel;
  el("#ws-editor").value = tab.content;
  el("#ws-tabs").hidden = false;
  el("#ws-file-title").textContent = `Fichier : ${tab.rel}${tab.modified ? " ● modifié — Ctrl+S pour préparer le diff" : ""}`;
  updateEditorGutter();
  syncEditorVisibility();
  renderTabs();
}
let activeTabIndex = -1;
let workspaceRestoreAttempted = false;

async function restoreLastWorkspace(workspaces) {
  if (workspaceRestoreAttempted) return;
  workspaceRestoreAttempted = true;
  let savedPath = "";
  try { savedPath = localStorage.getItem("axonys_desktop_last_workspace") || ""; } catch {}
  if (!savedPath) return;
  if (!workspaces.some((workspace) => workspace.path === savedPath)) {
    try { localStorage.removeItem("axonys_desktop_last_workspace"); } catch {}
    return;
  }
  await openWorkspace(savedPath, { persist: false });
  if (!currentWs?.trusted) {
    try { localStorage.removeItem("axonys_desktop_last_workspace"); } catch {}
  }
}

async function refreshWorkspaceList() {
  const container = el("#ws-list");
  try {
    const data = await invoke("ws_list_workspaces");
    const list = Array.isArray(data.workspaces) ? data.workspaces : [];
    await restoreLastWorkspace(list);
    container.replaceChildren();
    if (list.length === 0) {
      container.append(divWithText("", "Aucun workspace de confiance pour l'instant."));
      return;
    }
    for (const w of list) {
      if (currentWs && w.path === currentWs.path) continue;
      const btn = document.createElement("button");
      btn.type = "button";
      btn.title = `${w.path} — ${w.mode}/${w.sandbox}/${w.confirm}`;
      btn.textContent = w.path;
      btn.addEventListener("click", () => openWorkspace(w.path));
      container.append(btn);
    }
  } catch (e) {
    emptyText(container, `Workspaces indisponibles : ${e}`);
  }
}

function renderWsModeWarning() {
  const warn = el("#ws-mode-warn");
  if (currentWs && currentWs.mode === "build" && currentWs.confirm === "never") {
    warn.textContent = "⚠ Mode Build + « tout exécuter » : les commandes locales de ce workspace s'exécuteront sans confirmation. L'audit local journalise chaque action ; Annuler reste disponible pendant l'exécution.";
  } else {
    warn.textContent = "";
  }
}

async function openWorkspace(path, { persist = true } = {}) {
  if (!path || !path.trim()) return;
  let ws;
  try {
    ws = await invoke("ws_open", { path: path.trim() });
  } catch (e) {
    el("#ws-current").textContent = `Ouverture impossible : ${e}`;
    el("#ws-panel").hidden = true;
    return;
  }
  const prevWsPath = currentWs?.path || "";
  currentWs = ws;
  resetCodeJournalForWorkspace(prevWsPath, ws.path);
  currentGitBranch = "";
  updateContextBar();
  if (persist) {
    try {
      if (ws.trusted) localStorage.setItem("axonys_desktop_last_workspace", ws.path);
      else localStorage.removeItem("axonys_desktop_last_workspace");
    } catch {}
  }
  currentRel = "";
  currentFileRel = null;
  preparedWrite = null;
  el("#ws-apply").disabled = true;
  el("#ws-diff").textContent = "";
  el("#ws-editor").value = "";
  el("#ws-file-title").textContent = "Sélectionne un fichier dans l'explorateur à gauche";
  el("#ws-panel").hidden = false;
  el("#ws-current").textContent = `Workspace : ${ws.path}${ws.trusted ? "" : " (pas encore de confiance)"}`;
  el("#ws-trust-row").hidden = ws.trusted;
  el("#ws-mode").value = ws.mode;
  el("#ws-sandbox").value = ws.sandbox;
  el("#ws-confirm").value = ws.confirm;
  // Tant que le dossier n'est pas de confiance, les réglages d'exécution
  // sont inertes (pas de commandes possibles) — l'UI le dit au lieu
  // d'échouer au clic.
  for (const id of ["ws-mode", "ws-sandbox", "ws-confirm", "ws-mode-save", "ws-rules-save"]) {
    const ctl = el(`#${id}`);
    if (ctl) ctl.disabled = !ws.trusted;
  }
  el("#ws-rules").value = (ws.bash_rules || []).map((r) => `${r.action}: ${r.pattern}`).join("\n");
  renderWsModeWarning();
  await restoreCodeTabs();
  await listWsFiles("");
}

async function trustCurrentWorkspace() {
  if (!currentWs) return;
  try {
    await invoke("ws_trust", { path: currentWs.path });
  } catch (e) {
    el("#ws-current").textContent = `Confiance refusée : ${e}`;
    return;
  }
  try { localStorage.setItem("axonys_desktop_last_workspace", currentWs.path); } catch {}
  await refreshWorkspaceList();
  await openWorkspace(currentWs.path);
}

async function saveWsMode() {
  if (!currentWs) return;
  try {
    await invoke("ws_set_mode", {
      path: currentWs.path,
      mode: el("#ws-mode").value,
      sandbox: el("#ws-sandbox").value,
      confirmLevel: el("#ws-confirm").value,
    });
    await openWorkspace(currentWs.path);
  } catch (e) {
    el("#ws-current").textContent = `Réglages refusés : ${e}`;
  }
}

async function saveWsRules() {
  if (!currentWs) return;
  const rules = [];
  for (const line of el("#ws-rules").value.split("\n")) {
    const trimmed = line.trim();
    if (!trimmed) continue;
    const idx = trimmed.indexOf(":");
    if (idx < 0) continue;
    rules.push({ action: trimmed.slice(0, idx).trim(), pattern: trimmed.slice(idx + 1).trim() });
  }
  try {
    await invoke("ws_set_bash_rules", { path: currentWs.path, rules });
    el("#ws-current").textContent = "Règles enregistrées.";
  } catch (e) {
    el("#ws-current").textContent = `Règles refusées : ${e}`;
  }
}

function fileIcon(name, isDir) {
  if (isDir) return icon("folder", 15);
  const ext = name.split(".").pop()?.toLowerCase();
  const icons = {
    rs: "file-code", js: "file-code", ts: "file-code", jsx: "file-code", tsx: "file-code",
    py: "file-code", sh: "terminal", json: "file-json", toml: "file-text", yaml: "file-text",
    yml: "file-text", md: "file-text", html: "file-code", css: "file-code", scss: "file-code",
    vue: "file-code", svelte: "file-code", xml: "file-code", yaml: "file-text",
    dockerfile: "file-code", dockerignore: "file-text", gitignore: "file-text",
    env: "file-text", lock: "file-text", log: "file-text", txt: "file-text",
  };
  return icon(ext && icons[ext] ? icons[ext] : "file", 15);
}

async function buildTreeNode(entry, depth) {
  const wrap = document.createElement("div");
  const row = document.createElement("div");
  row.className = "tree-row";
  row.style.paddingLeft = `${depth * 18}px`;
  const children = document.createElement("div");
  children.hidden = true;
  let toggle = null;
  let loaded = false;
  if (entry.is_dir) {
    toggle = document.createElement("button");
    toggle.type = "button";
    toggle.className = "tree-toggle";
    toggle.textContent = "▶";
    toggle.addEventListener("click", async () => {
      if (!loaded) {
        loaded = true;
        try {
          const data = await invoke("ws_list_files", { path: currentWs.path, rel: entry.rel });
          const kids = Array.isArray(data.entries) ? data.entries : [];
          if (kids.length === 0) children.append(divWithText("hint", "(vide)"));
          for (const child of kids) children.append(await buildTreeNode(child, depth + 1));
          if (data.truncated) children.append(divWithText("hint", "…(tronqué à 200 entrées)"));
        } catch (e) {
          children.append(divWithText("", `Erreur : ${e}`));
        }
      }
      children.hidden = !children.hidden;
      toggle.textContent = children.hidden ? "▶" : "▼";
    });
    row.append(toggle);
  } else {
    const spacer = document.createElement("span");
    spacer.className = "tree-toggle";
    spacer.textContent = " ";
    row.append(spacer);
  }
  const nameBtn = document.createElement("button");
  nameBtn.type = "button";
  nameBtn.className = "tree-name";
  const nameIcon = document.createElement("span");
  nameIcon.className = "icon-inline";
  nameIcon.innerHTML = fileIcon(entry.name, entry.is_dir);
  const nameLabel = document.createElement("span");
  nameLabel.textContent = entry.name;
  nameBtn.append(nameIcon, nameLabel);
  const gitCode = gitStatusByRel[entry.rel];
  if (gitCode) {
    const badge = document.createElement("span");
    badge.className = "chip git-badge-chip";
    badge.textContent = gitCode.includes("M")
      ? "Modifié"
      : gitCode.includes("A")
        ? "Ajouté"
        : gitCode.includes("D")
          ? "Supprimé"
          : gitCode.includes("?")
            ? "Non suivi"
            : gitCode;
    nameBtn.append(badge);
  }
  nameBtn.addEventListener("click", async () => {
    document.querySelectorAll(".tree-name.selected").forEach((n) => n.classList.remove("selected"));
    nameBtn.classList.add("selected");
    if (entry.is_dir && toggle) toggle.click();
    else if (!entry.is_dir) await readWsFile(entry.rel);
  });
  const renameBtn = document.createElement("button");
  renameBtn.type = "button";
  renameBtn.className = "tree-delete tree-rename";
  renameBtn.textContent = "✎";
  renameBtn.title = `Renommer ${entry.rel}`;
  renameBtn.setAttribute("aria-label", `Renommer ${entry.rel}`);
  renameBtn.addEventListener("click", (e) => {
    e.stopPropagation();
    const input = document.createElement("input");
    input.type = "text";
    input.className = "tree-rename-input";
    input.value = entry.name;
    nameBtn.hidden = true;
    renameBtn.hidden = true;
    deleteBtn.hidden = true;
    row.append(input);
    input.focus();
    input.select();
    let done = false;
    const cancel = () => {
      if (done) return;
      done = true;
      void renderTree();
    };
    input.addEventListener("keydown", async (ev) => {
      if (ev.key === "Escape") {
        cancel();
        return;
      }
      if (ev.key !== "Enter") return;
      const newName = input.value.trim();
      if (!newName || newName.includes("/") || newName.includes("\\") || newName === "..") {
        cancel();
        return;
      }
      done = true;
      const parent = entry.rel.includes("/") ? entry.rel.split("/").slice(0, -1).join("/") : "";
      const newRel = parent ? `${parent}/${newName}` : newName;
      try {
        await invoke("ws_rename", { path: currentWs.path, rel: entry.rel, newRel });
        for (const tab of openTabs) {
          if (tab.rel === entry.rel) tab.rel = newRel;
          else if (entry.is_dir && tab.rel.startsWith(`${entry.rel}/`)) {
            tab.rel = newRel + tab.rel.slice(entry.rel.length);
          }
        }
        if (currentFileRel === entry.rel) currentFileRel = newRel;
        renderTabs();
        await renderTree();
        await refreshAudit();
      } catch (err) {
        const cur = el("#ws-current");
        if (cur) cur.textContent = `Renommage refusé (${entry.rel}) : ${err}`;
        await renderTree();
      }
    });
    input.addEventListener("blur", () => {
      if (!done) setTimeout(cancel, 150);
    });
  });
  const deleteBtn = document.createElement("button");
  deleteBtn.type = "button";
  deleteBtn.className = "tree-delete";
  deleteBtn.textContent = "×";
  deleteBtn.title = `Supprimer ${entry.rel} (deux clics : confirmation)`;
  deleteBtn.setAttribute("aria-label", `Supprimer ${entry.rel}`);
  deleteBtn.addEventListener("click", async (e) => {
    e.stopPropagation();
    if (!deleteBtn.dataset.armed) {
      deleteBtn.dataset.armed = "1";
      deleteBtn.textContent = "?";
      deleteBtn.classList.add("armed");
      setTimeout(() => {
        deleteBtn.dataset.armed = "";
        deleteBtn.textContent = "×";
        deleteBtn.classList.remove("armed");
      }, 2500);
      return;
    }
    try {
      await invoke("ws_delete", { path: currentWs.path, rel: entry.rel });
      const prefix = entry.is_dir ? `${entry.rel}/` : entry.rel;
      openTabs = openTabs.filter((t) => t.rel !== entry.rel && !t.rel.startsWith(prefix));
      activeTabIndex = Math.min(activeTabIndex, openTabs.length - 1);
      if (currentFileRel === entry.rel || (entry.is_dir && currentFileRel?.startsWith(prefix))) {
        currentFileRel = null;
        el("#ws-editor").value = "";
        el("#ws-file-title").textContent = "Sélectionne un fichier dans l'explorateur à gauche";
      }
      renderTabs();
      await renderTree();
      await refreshAudit();
    } catch (err) {
      const cur = el("#ws-current");
      if (cur) cur.textContent = `Suppression refusée (${entry.rel}) : ${err}`;
    }
  });
  row.append(nameBtn, renameBtn, deleteBtn);
  wrap.append(row, children);
  return wrap;
}

async function renderTree() {
  const container = el("#ws-files");
  if (!container || !currentWs) return;
  container.replaceChildren();
  if (!currentWs.trusted) {
    container.append(divWithText("", "Marque d'abord ce dossier de confiance pour explorer ses fichiers."));
    return;
  }
  // Barre de recherche
  const searchBox = document.createElement("input");
  searchBox.type = "text";
  searchBox.placeholder = "🔍 Filtrer les fichiers…";
  searchBox.className = "tree-search";
  searchBox.addEventListener("input", (e) => {
    const filter = e.target.value.toLowerCase();
    container.querySelectorAll(".tree-name").forEach((btn) => {
      const match = btn.textContent.toLowerCase().includes(filter);
      btn.closest(".tree-row")?.style.setProperty("display", match ? "flex" : "none");
    });
  });
  searchBox.addEventListener("keydown", (e) => {
    if (e.key === "Escape") {
      searchBox.value = "";
      searchBox.dispatchEvent(new Event("input", { bubbles: true }));
      el("#ws-editor")?.focus();
    } else if (e.key === "Enter") {
      e.preventDefault();
      el("#ws-editor")?.focus();
    }
  });
  container.append(searchBox);
  if (!currentWs.trusted) {
    container.append(divWithText("", "Marque d'abord ce dossier de confiance pour explorer ses fichiers."));
    return;
  }
  let entries = [];
  try {
    const data = await invoke("ws_list_files", { path: currentWs.path, rel: "" });
    entries = Array.isArray(data.entries) ? data.entries : [];
    if (data.truncated) container.append(divWithText("hint", "…(racine tronquée à 200 entrées)"));
  } catch (e) {
    container.append(divWithText("", `Exploration refusée : ${e}`));
    return;
  }
  if (entries.length === 0) container.append(divWithText("", "(dossier vide)"));
  gitStatusByRel = {};
  try {
    const git = await invoke("git_status", { path: currentWs.path });
    for (const line of String(git.text || "").split("\n")) {
      if (!line || line.startsWith("## ")) continue;
      const rel = line.slice(3).trim().split(" -> ").pop();
      if (rel) gitStatusByRel[rel] = line.slice(0, 2).trim();
    }
    const branchLine = String(git.text || "").split("\n").find((l) => l.startsWith("## "));
    if (branchLine) {
      currentGitBranch = branchLine.replace("## ", "").split(" ")[0];
      updateContextBar();
      const badge = document.createElement("span");
      badge.className = "git-badge";
      badge.textContent = `🌿 ${currentGitBranch}`;
      const anchor = container.children[1] || null;
      container.insertBefore(badge, anchor);
    }
  } catch {}
  for (const entry of entries) container.append(await buildTreeNode(entry, 0));
}

async function runWsGrep() {
  const input = el("#ws-grep-input");
  const box = el("#ws-grep-results");
  const query = input?.value.trim() || "";
  if (!box) return;
  box.replaceChildren();
  box.hidden = false;
  if (!currentWs || !currentWs.trusted) {
    box.append(divWithText("hint", "Ouvre un workspace de confiance pour chercher."));
    return;
  }
  if (!query) {
    box.hidden = true;
    return;
  }
  box.append(divWithText("hint", "Recherche…"));
  try {
    const data = await invoke("ws_grep", { path: currentWs.path, query, rel: "" });
    box.replaceChildren();
    const results = Array.isArray(data.results) ? data.results : [];
    if (results.length === 0) {
      box.append(divWithText("hint", `Aucun résultat pour « ${query} » (${data.scanned || 0} fichiers scannés).`));
      return;
    }
    const head = divWithText(
      "hint",
      `${results.length} résultat(s) — ${data.scanned || 0} fichiers scannés${data.truncated ? " (plafond atteint, résultats tronqués)" : ""}`,
    );
    box.append(head);
    for (const r of results) {
      const btn = document.createElement("button");
      btn.type = "button";
      btn.className = "grep-result";
      btn.textContent = `${r.rel}:${r.line}  ${r.text}`;
      btn.title = `${r.rel}:${r.line}`;
      btn.addEventListener("click", async () => {
        await readWsFile(r.rel);
        gotoEditorLine(r.line);
      });
      box.append(btn);
    }
  } catch (e) {
    box.replaceChildren(divWithText("", `Recherche refusée : ${e}`));
  }
}

// Compat des anciens appels : le rendu racine suffit (l'arbre est dépliable).
async function listWsFiles(_rel) {
  await renderTree();
}

function showContextPanel(title) {
  const panel = el("#context-panel");
  const body = el("#context-body");
  if (!panel || !body) return null;
  panel.hidden = false;
  const titleEl = el("#context-title");
  if (titleEl) titleEl.textContent = title;
  body.replaceChildren();
  return body;
}

function contextRow(k, v) {
  const row = document.createElement("div");
  row.className = "context-row";
  const keyEl = document.createElement("span");
  keyEl.className = "k";
  keyEl.textContent = k;
  const valEl = document.createElement("span");
  valEl.textContent = String(v);
  row.append(keyEl, valEl);
  return row;
}

function renderContextFile(rel, sizeBytes) {
  const body = showContextPanel(rel.split("/").pop() || rel);
  if (!body) return;
  const tab = openTabs[activeTabIndex];
  body.append(
    contextRow("Chemin", rel),
    contextRow("Taille", sizeBytes ? `${Math.round(sizeBytes / 102.4) / 10} Ko` : "—"),
    contextRow("Lignes", String(el("#ws-editor").value.split("\n").length)),
    contextRow("Modifié (onglet)", tab && tab.modified ? "oui" : "non"),
    contextRow("Type", isMarkdownFile(rel) ? "Markdown" : isImageFile(rel) ? "Image" : "Texte"),
  );
  if (isMarkdownFile(rel) || isImageFile(rel)) {
    const btn = document.createElement("button");
    btn.type = "button";
    btn.textContent = "Ouvrir l'aperçu";
    btn.addEventListener("click", () => {
      previewOpen = true;
      syncEditorVisibility();
      void renderPreview();
    });
    body.append(btn);
  }
}

function renderContextDiff(rel, diffText) {
  const body = showContextPanel(`Diff — ${rel}`);
  if (!body) return;
  const box = document.createElement("div");
  box.className = "context-diff";
  appendColoredDiff(box, diffText || "");
  body.append(box);
}

function renderContextGit(statusText) {
  const body = showContextPanel("Git — statut");
  if (!body) return;
  const lines = String(statusText || "").split("\n").filter(Boolean);
  if (!lines.length) {
    body.append(divWithText("hint", "Aucun changement."));
    return;
  }
  for (const line of lines.slice(0, 60)) {
    const code = line.slice(0, 2).trim();
    const rel = line.slice(3).trim().split(" -> ").pop();
    const label = code.includes("M")
      ? "Modifié"
      : code.includes("A")
        ? "Ajouté"
        : code.includes("D")
          ? "Supprimé"
          : code.includes("?")
            ? "Non suivi"
            : code || "—";
    const row = document.createElement("button");
    row.type = "button";
    row.className = "context-row";
    const a = document.createElement("span");
    a.textContent = rel || line;
    const b = document.createElement("span");
    b.className = "chip";
    b.textContent = label;
    row.append(a, b);
    row.addEventListener("click", () => {
      if (rel && !rel.startsWith("##")) void readWsFile(rel);
    });
    body.append(row);
  }
}

async function readWsFile(rel) {
  if (!currentWs) return;
  if (isImageFile(rel)) {
    const existingIdx = openTabs.findIndex((t) => t.rel === rel);
    if (existingIdx >= 0) activeTabIndex = existingIdx;
    else {
      openTabs.push({ rel, content: "", modified: false });
      activeTabIndex = openTabs.length - 1;
    }
    renderTabs();
    el("#ws-editor").value = "";
    updateEditorGutter();
    currentFileRel = rel;
    preparedWrite = null;
    el("#ws-apply").disabled = true;
    el("#ws-diff").textContent = "";
    el("#ws-file-title").textContent = `Fichier : ${rel} (image)`;
    renderContextFile(rel, 0);
    el("#ws-tabs").hidden = false;
    previewOpen = true;
    syncEditorVisibility();
    await renderPreview();
    return;
  }
  try {
    const data = await invoke("ws_read_file", { path: currentWs.path, rel });
    const existingTab = openTabs.findIndex(t => t.rel === rel);
    if (existingTab >= 0) {
      openTabs[existingTab].content = data.text;
      activeTabIndex = existingTab;
    } else {
      openTabs.push({ rel, content: data.text, modified: false });
      activeTabIndex = openTabs.length - 1;
    }
    renderTabs();
    el("#ws-editor").value = data.text;
    updateEditorGutter();
    currentFileRel = rel;
    syncEditorVisibility();
    if (previewOpen) void renderPreview();
    preparedWrite = null;
    el("#ws-apply").disabled = true;
    el("#ws-diff").textContent = data.truncated ? "(aperçu tronqué à 256 Ko)" : "";
    el("#ws-file-title").textContent = `Fichier : ${rel}`;
    renderContextFile(rel, data.size);
    el("#ws-tabs").hidden = false;
  } catch (e) {
    el("#ws-file-title").textContent = `Lecture refusée (${rel}) : ${e}`;
  }
}

function renderTabs() {
  const tabsList = el("#tabs-list");
  const tabsBar = el("#ws-tabs");
  if (!tabsList || !tabsBar) return;
  if (openTabs.length === 0) {
    tabsBar.hidden = true;
    persistCodeTabs();
    return;
  }
  tabsBar.hidden = false;
  tabsList.replaceChildren();
  openTabs.forEach((tab, idx) => {
    const tabEl = document.createElement("button");
    tabEl.type = "button";
    tabEl.className = `tab${idx === activeTabIndex ? " active" : ""}${tab.modified ? " tab-modified" : ""}`;
    const tabLabel = document.createElement("span");
    tabLabel.textContent = tab.rel;
    const tabClose = document.createElement("span");
    tabClose.className = "tab-close";
    tabClose.setAttribute("role", "button");
    tabClose.setAttribute("aria-label", "Fermer");
    tabClose.textContent = "×";
    tabEl.append(tabLabel, tabClose);
    tabEl.addEventListener("click", (e) => {
      if (e.target.classList.contains("tab-close")) {
        e.stopPropagation();
        closeTab(idx);
      } else {
        activateTab(idx);
      }
    });
    el("#tabs-list").append(tabEl);
  });
  persistCodeTabs();
}

function activateTab(idx) {
  if (idx < 0 || idx >= openTabs.length) return;
  activeTabIndex = idx;
  const tab = openTabs[idx];
  el("#ws-editor").value = tab.content;
  updateEditorGutter();
  currentFileRel = tab.rel;
  renderTabs();
  el("#ws-file-title").textContent = `Fichier : ${tab.rel}`;
  syncEditorVisibility();
  if (previewOpen) void renderPreview();
  preparedWrite = null;
  el("#ws-apply").disabled = true;
  el("#ws-diff").textContent = "";
}

function closeTab(idx) {
  if (idx < 0 || idx >= openTabs.length) return;
  openTabs.splice(idx, 1);
  if (activeTabIndex >= idx) activeTabIndex = Math.max(0, activeTabIndex - 1);
  if (openTabs.length === 0) {
    activeTabIndex = -1;
    el("#ws-editor").value = "";
    updateEditorGutter();
    el("#ws-tabs").hidden = true;
    el("#ws-file-title").textContent = "Sélectionne un fichier dans l'explorateur à gauche";
    el("#ws-apply").disabled = true;
    el("#ws-diff").textContent = "";
    currentFileRel = null;
    preparedWrite = null;
  } else {
    if (activeTabIndex >= openTabs.length) activeTabIndex = openTabs.length - 1;
    const tab = openTabs[activeTabIndex];
    el("#ws-editor").value = tab.content;
    updateEditorGutter();
    currentFileRel = tab.rel;
    renderTabs();
    el("#ws-file-title").textContent = `Fichier : ${tab.rel}`;
    preparedWrite = null;
    el("#ws-apply").disabled = true;
    el("#ws-diff").textContent = "";
  }
}

function saveCurrentTab() {
  if (activeTabIndex < 0 || activeTabIndex >= openTabs.length) return;
  const content = el("#ws-editor").value;
  if (openTabs[activeTabIndex].content !== content) {
    openTabs[activeTabIndex].content = content;
    openTabs[activeTabIndex].modified = true;
    renderTabs();
  }
}

// Hook: sauvegarde automatique avant écriture/appliquer
const originalPrepareWrite = prepareWrite;
async function prepareWriteWithAutosave() {
  saveCurrentTab();
  return originalPrepareWrite();
}

const originalApplyWrite = applyWrite;
async function applyWriteWithAutosave() {
  saveCurrentTab();
  return originalApplyWrite();
}

function autoSaveTab() {
  if (activeTabIndex >= 0 && activeTabIndex < openTabs.length) {
    const content = el("#ws-editor").value;
    if (openTabs[activeTabIndex].content !== content) {
      openTabs[activeTabIndex].content = content;
      openTabs[activeTabIndex].modified = true;
      renderTabs();
    }
  }
}

// Auto-save toutes les 30s
setInterval(autoSaveTab, 30000);

let diffMode = "unified"; // "unified" | "side-by-side"
let lastDiffText = "";
let lastOldText = "";

async function prepareWrite() {
  if (!currentWs || !currentFileRel) {
    el("#ws-diff").textContent = "Sélectionne d'abord un fichier.";
    return;
  }
  const content = el("#ws-editor").value;
  try {
    const data = await invoke("ws_prepare_write", {
      path: currentWs.path,
      rel: currentFileRel,
      content,
    });
    preparedWrite = { token: data.token, rel: currentFileRel, content };
    lastDiffText = data.diff || "";
    lastOldText = data.old_text || "";
    renderDiff(data.diff || "");
    renderContextDiff(currentFileRel, data.diff || "");
    el("#ws-apply").disabled = false;
    el("#ws-apply-selected").hidden = false;
  } catch (e) {
    el("#ws-diff").textContent = `Préparation refusée : ${e}`;
    el("#ws-apply").disabled = true;
  }
}

function renderDiff(diffText) {
  const container = el("#ws-diff");
  if (!container) return;
  container.replaceChildren();
  if (!diffText || diffText === "(aucun changement)") {
    container.textContent = diffText || "(aucun changement)";
    return;
  }
  if (diffMode === "side-by-side") {
    renderSideBySideDiff(container, diffText);
  } else if (preparedWrite) {
    renderHunksWithCheckboxes(container, diffText);
  } else {
    appendColoredDiff(container, diffText);
  }
}

function renderHunksWithCheckboxes(container, diffText) {
  const lines = String(diffText || "").split("\n");
  const hunks = [];
  let current = null;
  for (const line of lines) {
    if (line.startsWith("@@")) {
      current = { header: line, lines: [] };
      hunks.push(current);
    } else if (current) {
      current.lines.push(line);
    }
  }
  if (hunks.length === 0) {
    appendColoredDiff(container, diffText);
    return;
  }
  hunks.forEach((hunk, idx) => {
    const box = document.createElement("div");
    box.className = "hunk-box";
    const label = document.createElement("label");
    label.className = "hunk-head";
    const checkbox = document.createElement("input");
    checkbox.type = "checkbox";
    checkbox.checked = true;
    checkbox.dataset.hunk = String(idx);
    const span = document.createElement("span");
    span.textContent = hunk.header;
    label.append(checkbox, span);
    const body = document.createElement("div");
    appendColoredDiff(body, hunk.lines.join("\n"));
    box.append(label, body);
    container.append(box);
  });
}

// Reconstruit le contenu depuis l'ancien texte en n'appliquant que les
// hunks sélectionnés (pur — testé par harnais).
function applySelectedHunks(oldText, diffText, selectedIndexes) {
  const selected = new Set(selectedIndexes || []);
  const out = [];
  let hunkIdx = -1;
  let include = false;
  let inHunk = false;
  for (const line of String(diffText || "").split("\n")) {
    if (line.startsWith("@@")) {
      hunkIdx += 1;
      include = selected.has(hunkIdx);
      inHunk = true;
      continue;
    }
    if (!inHunk) continue;
    if (line.startsWith("\\")) continue;
    if (line.startsWith("-") && !line.startsWith("---")) {
      if (!include) out.push(line.slice(1));
    } else if (line.startsWith("+") && !line.startsWith("+++")) {
      if (include) out.push(line.slice(1));
    } else if (line.startsWith(" ")) {
      out.push(line.slice(1));
    } else {
      out.push(line);
    }
  }
  let result = out.join("\n");
  const old = String(oldText || "");
  if (old.endsWith("\n") && result !== "" && !result.endsWith("\n")) result += "\n";
  return result;
}

async function applySelectedWrite() {
  if (!currentWs || !preparedWrite) return;
  const selected = [...document.querySelectorAll("#ws-diff input[data-hunk]:checked")].map((i) =>
    Number(i.dataset.hunk),
  );
  const selectedContent = applySelectedHunks(lastOldText, lastDiffText, selected);
  try {
    const token = await invoke("ws_write_token", {
      oldText: lastOldText,
      content: selectedContent,
      rel: preparedWrite.rel,
    });
    await invoke("ws_apply_write", {
      path: currentWs.path,
      rel: preparedWrite.rel,
      content: selectedContent,
      token,
    });
    el("#ws-editor").value = selectedContent;
    updateEditorGutter();
    if (activeTabIndex >= 0 && openTabs[activeTabIndex]) {
      openTabs[activeTabIndex].content = selectedContent;
      openTabs[activeTabIndex].modified = false;
      renderTabs();
    }
    el("#ws-diff").append(document.createTextNode(`\n[sélection appliquée : hunks ${selected.join(", ")}]`));
    el("#ws-apply").disabled = true;
    el("#ws-apply-selected").hidden = true;
    preparedWrite = null;
    await refreshAudit();
  } catch (e) {
    el("#ws-diff").append(document.createTextNode(`\nApplication refusée : ${e}`));
  }
}

function renderSideBySideDiff(container, diffText) {
  const lines = diffText.split("\n");
  const rows = [];
  let pendingDel = [];
  let pendingAdd = [];
  const flushChanges = () => {
    const max = Math.max(pendingDel.length, pendingAdd.length);
    for (let i = 0; i < max; i++) {
      rows.push({ left: pendingDel[i] || null, right: pendingAdd[i] || null });
    }
    pendingDel = [];
    pendingAdd = [];
  };
  for (const line of lines) {
    if (line.startsWith("---") || line.startsWith("+++")) {
      continue;
    } else if (line.startsWith("@@")) {
      flushChanges();
      rows.push({
        left: { type: "hunk", text: line },
        right: { type: "hunk", text: line },
      });
    } else if (line.startsWith("-")) {
      if (pendingAdd.length) flushChanges();
      pendingDel.push({ type: "del", text: line.slice(1) });
    } else if (line.startsWith("+")) {
      pendingAdd.push({ type: "add", text: line.slice(1) });
    } else {
      flushChanges();
      const text = line.startsWith(" ") ? line.slice(1) : line;
      rows.push({ left: { type: "ctx", text }, right: { type: "ctx", text } });
    }
  }
  flushChanges();

  const wrapper = document.createElement("div");
  wrapper.className = "diff-side-by-side";
  const leftCol = document.createElement("div");
  leftCol.className = "diff-column diff-left";
  const rightCol = document.createElement("div");
  rightCol.className = "diff-column diff-right";
  for (const row of rows) {
    const mk = (cell) => {
      const d = document.createElement("div");
      d.className = `diff-line ${cell ? cell.type : "empty"}`;
      d.textContent = cell ? cell.text || " " : " ";
      return d;
    };
    leftCol.append(mk(row.left));
    rightCol.append(mk(row.right));
  }
  wrapper.append(leftCol, rightCol);
  container.replaceChildren(wrapper);
}

async function applyWrite() {
  if (!currentWs || !preparedWrite) return;
  try {
    await invoke("ws_apply_write", {
      path: currentWs.path,
      rel: preparedWrite.rel,
      content: preparedWrite.content,
      token: preparedWrite.token,
    });
    el("#ws-diff").append(document.createTextNode("\n[modification appliquée]"));
    el("#ws-apply").disabled = true;
    el("#ws-apply-selected").hidden = true;
    preparedWrite = null;
    await refreshAudit();
  } catch (e) {
    el("#ws-diff").append(document.createTextNode(`\nApplication refusée : ${e}`));
  }
}

async function runGit(kind) {
  if (!currentWs) return;
  const out = el("#git-out");
  const gitDetails = el("#git-details");
  if (gitDetails) gitDetails.open = true;
  out.textContent = "Git en cours…";
  try {
    const data = kind === "status"
      ? await invoke("git_status", { path: currentWs.path })
      : await invoke("git_diff", { path: currentWs.path });
    if (kind === "status") {
      out.textContent = data.text;
      renderContextGit(data.text);
    } else {
      out.replaceChildren(document.createTextNode(`${data.stat}\n`));
      appendColoredDiff(out, data.diff);
    }
  } catch (e) {
    out.textContent = `Git refusé : ${e}`;
  }
}

let ptyTerm = null;
let ptyId = null;

function fitPty() {
  if (!ptyTerm) return;
  const box = el("#pty-terminal");
  if (!box || box.clientWidth === 0) return;
  const cols = Math.max(40, Math.floor(box.clientWidth / 8));
  const rows = Math.max(10, Math.floor(box.clientHeight / 16));
  if (ptyTerm.cols !== cols || ptyTerm.rows !== rows) {
    try {
      ptyTerm.resize(cols, rows);
    } catch {}
    if (ptyId) invoke("pty_resize", { id: ptyId, cols, rows }).catch(() => {});
  }
}

async function startPty() {
  const status = el("#pty-status");
  if (!currentWs || !currentWs.trusted) {
    if (status) status.textContent = "Ouvre d'abord un workspace de confiance.";
    return;
  }
  if (typeof Terminal === "undefined") {
    if (status) status.textContent = "Bibliothèque terminal indisponible (xterm.js non chargée).";
    return;
  }
  if (!ptyTerm) {
    ptyTerm = new Terminal({
      fontSize: 13,
      fontFamily: "ui-monospace, Menlo, monospace",
      convertEol: true,
      theme: { background: "#101012", foreground: "#ededed", cursor: "#ededed" },
    });
    ptyTerm.open(el("#pty-terminal"));
    ptyTerm.onData((data) => {
      if (ptyId) invoke("pty_write", { id: ptyId, data }).catch(() => {});
    });
    new ResizeObserver(() => fitPty()).observe(el("#pty-terminal"));
  }
  if (ptyId) return;
  el("#code-bottom")?.classList.remove("pty-collapsed");
  const onData = new Channel();
  onData.onmessage = (text) => {
    ptyTerm?.write(text);
  };
  try {
    ptyId = await invoke("pty_spawn", { path: currentWs.path, channel: onData });
    el("#pty-start").disabled = true;
    el("#pty-stop").disabled = false;
    if (status) status.textContent = "Terminal actif — tape tes commandes.";
    fitPty();
    ptyTerm.focus();
  } catch (e) {
    if (status) status.textContent = `Terminal impossible : ${e}`;
  }
}

async function stopPty() {
  if (ptyId) {
    await invoke("pty_close", { id: ptyId }).catch(() => {});
    ptyId = null;
  }
  el("#pty-start").disabled = false;
  el("#pty-stop").disabled = true;
  el("#code-bottom")?.classList.add("pty-collapsed");
  const status = el("#pty-status");
  if (status) status.textContent = "Terminal arrêté.";
}

async function runExec() {
  if (!currentWs) return;
  const command = el("#exec-cmd").value.trim();
  if (!command) return;
  if (execHistory[execHistory.length - 1] !== command) execHistory.push(command);
  execHistIdx = execHistory.length;
  const out = el("#exec-out");
  out.textContent = "";
  el("#exec-run").disabled = true;
  const onLine = new Channel();
  onLine.onmessage = (line) => { out.textContent += line + "\n"; out.scrollTop = out.scrollHeight; };
  try {
    // validated=true : ce clic est le geste de validation de l'utilisateur
    // (la règle Rust reste l'autorité : un refus deny/readonly l'emporte).
    const r = await invoke("exec_one_shot", {
      command,
      path: currentWs.path,
      cwdRel: el("#exec-cwd").value.trim(),
      timeoutSecs: Number(el("#exec-timeout").value) || 120,
      validated: true,
      channel: onLine,
    });
    const note = r.cancelled ? "annulée" : r.timed_out ? "timeout" : `exit=${r.exit_code ?? "?"}`;
    out.textContent += `[${note}]`;
  } catch (e) {
    out.textContent += `[refusé] ${e}`;
  }
  el("#exec-run").disabled = false;
  await refreshAudit();
}

async function refreshAudit() {
  try {
    const data = await invoke("ws_audit_tail", { limit: 30 });
    const lines = Array.isArray(data.lines) ? data.lines : [];
    const rendered = lines.map((line) => {
      try {
        const ev = JSON.parse(line);
        const time = new Date(ev.ts * 1000).toLocaleTimeString();
        return `${time}  ${ev.action}  ${ev.result}  ${ev.detail || ""}`;
      } catch {
        return line;
      }
    });
    el("#audit-out").textContent = rendered.join("\n") || "(journal vide)";
  } catch (e) {
    el("#audit-out").textContent = `Journal indisponible : ${e}`;
  }
}

// ---------- Agent de code : Plan (4a) & Build (4b) ----------
const BUILD_TOOLS = [
  {
    name: "spawn_subagents",
    description: "Lance jusqu'à 4 sous-agents de LECTURE en parallèle (listes et lectures de fichiers uniquement, aucune écriture ni exécution). À utiliser pour explorer plusieurs zones indépendantes d'un coup. tasks = [{label, prompt}].",
    parameters: {
      type: "object",
      properties: {
        tasks: {
          type: "array",
          items: {
            type: "object",
            properties: { label: { type: "string" }, prompt: { type: "string" } },
          },
        },
      },
      required: ["tasks"],
    },
  },
  {
    name: "update_plan",
    description: "Enregistre/met à jour ton plan de travail visible par l'utilisateur. Appelle-le en premier avec 3 à 8 étapes courtes, puis remets-le à jour avec les statuts (done/en_cours/a_faire) au fur et à mesure.",
    parameters: {
      type: "object",
      properties: {
        steps: {
          type: "array",
          items: {
            type: "object",
            properties: { text: { type: "string" }, status: { type: "string" } },
          },
        },
      },
      required: ["steps"],
    },
  },
  {
    name: "ws_list_files",
    description: "Liste les entrées d'un dossier du workspace (relatif, \"\" ou omis = racine).",
    parameters: { type: "object", properties: { rel: { type: "string" } } },
  },
  {
    name: "ws_read_file",
    description: "Lit un fichier texte du workspace (chemin relatif). Un fichier .env exige une confirmation.",
    parameters: { type: "object", properties: { rel: { type: "string" } }, required: ["rel"] },
  },
  {
    name: "ws_grep",
    description: "Cherche une sous-chaîne littérale dans les fichiers texte du workspace (relatif, \"\" = racine). Renvoie fichier:ligne pour chaque occurrence (plafond 120). Lecture seule.",
    parameters: {
      type: "object",
      properties: { query: { type: "string" }, rel: { type: "string" } },
      required: ["query"],
    },
  },
  {
    name: "ws_write_file",
    description: "Crée ou remplace un fichier texte du workspace. La relecture avec diff et la confirmation dépendent des réglages du workspace.",
    parameters: {
      type: "object",
      properties: { rel: { type: "string" }, content: { type: "string" } },
      required: ["rel", "content"],
    },
  },
  {
    name: "exec_command",
    description: "Exécute une commande shell one-shot dans le workspace. La sortie est streamée dans le panneau ; la confirmation dépend des réglages.",
    parameters: {
      type: "object",
      properties: {
        command: { type: "string" },
        cwd_rel: { type: "string" },
        timeout_secs: { type: "integer" },
      },
      required: ["command"],
    },
  },
];

let buildAbort = false;
let buildWritesMade = false;
let confirmResolver = null;

function renderBuildTodo(steps) {
  const box = el("#build-todo");
  const listEl = el("#build-todo-list");
  if (!box || !listEl) return;
  const normalized = (Array.isArray(steps) ? steps : []).map((s) => {
    if (typeof s === "string") return { text: s, status: "a_faire" };
    return {
      text: String(s?.text || s?.title || ""),
      status: String(s?.status || "a_faire"),
    };
  }).filter((s) => s.text);
  if (normalized.length === 0) {
    box.hidden = true;
    return;
  }
  box.hidden = false;
  listEl.replaceChildren();
  let currentMarked = false;
  for (const step of normalized) {
    const li = document.createElement("li");
    let icon = "☐";
    if (step.status === "done" || step.status === "terminé" || step.status === "complete") {
      icon = "☑";
      li.className = "todo-done";
    } else if (!currentMarked) {
      icon = "▶";
      li.className = "todo-current";
      currentMarked = true;
    }
    li.textContent = `${icon} ${step.text}`;
    listEl.append(li);
  }
  const doneCount = normalized.filter(
    (s) => s.status === "done" || s.status === "terminé" || s.status === "complete",
  ).length;
  const bar = el("#todo-progress-bar");
  if (bar) bar.style.width = `${normalized.length ? Math.round((doneCount / normalized.length) * 100) : 0}%`;
  const progressLabel = el("#todo-progress-label");
  if (progressLabel) progressLabel.textContent = `${doneCount}/${normalized.length}`;
}

function renderBuildRuns() {
  const container = el("#build-runs");
  if (!container) return;
  let runs = [];
  try {
    runs = JSON.parse(localStorage.getItem("axonys_build_runs") || "[]");
  } catch {
    runs = [];
  }
  container.textContent = runs.length
    ? "Runs récents : " + runs.map((r) => `${new Date(r.ts).toLocaleTimeString()} — ${String(r.task || "").slice(0, 60)}`).join(" · ")
    : "";
}

function recordBuildRun(task) {
  try {
    const runs = JSON.parse(localStorage.getItem("axonys_build_runs") || "[]");
    runs.unshift({ ts: Date.now(), task: String(task).slice(0, 120) });
    localStorage.setItem("axonys_build_runs", JSON.stringify(runs.slice(0, 5)));
  } catch {}
  renderBuildRuns();
}

// Borne le contexte envoyé au relais : au-delà de 36 messages, on
// retire les tours d'outils les plus anciens (assistant + résultats
// suivants, par tour complet pour garder un fil valide pour le
// modèle) et on tronque les gros résultats anciens. Fonction pure.
function compactMessages(messages, max = 36) {
  let msgs = Array.isArray(messages) ? messages.slice() : [];
  if (msgs.length <= max) return msgs;
  const head = msgs.slice(0, 2); // system + user initial
  let rest = msgs.slice(2);
  while (head.length + rest.length > max) {
    const firstAssistant = rest.findIndex((m) => m.role === "assistant");
    if (firstAssistant < 0) break;
    const nextAssistant = rest.findIndex((m, i) => i > firstAssistant && m.role === "assistant");
    if (nextAssistant < 0) break;
    rest = rest.slice(nextAssistant);
  }
  const out = head.concat(rest);
  return out.map((m, i) => {
    if (m.role === "tool" && i < out.length - 6 && typeof m.content === "string" && m.content.length > 2000) {
      return { ...m, content: m.content.slice(0, 2000) + "…[tronqué]" };
    }
    return m;
  });
}

// Markdown sûr (sous-ensemble) : construction DOM uniquement, jamais
// d'innerHTML sur du contenu serveur/modèle ; liens https uniquement.
function parseInlineInto(parent, text) {
  let rest = String(text);
  const pushText = (t) => {
    if (t) parent.append(document.createTextNode(t));
  };
  while (rest.length) {
    let idx = -1;
    let kind = null;
    for (const [tok, k] of [["**", "bold"], ["*", "italic"], ["`", "code"], ["[", "link"]]) {
      const p = rest.indexOf(tok);
      if (p >= 0 && (idx < 0 || p < idx)) {
        idx = p;
        kind = k;
      }
    }
    if (idx < 0) {
      pushText(rest);
      break;
    }
    if (idx > 0) {
      pushText(rest.slice(0, idx));
      rest = rest.slice(idx);
      continue;
    }
    if (kind === "bold") {
      const end = rest.indexOf("**", 2);
      if (end < 0) { pushText(rest); break; }
      const elStrong = document.createElement("strong");
      parseInlineInto(elStrong, rest.slice(2, end));
      parent.append(elStrong);
      rest = rest.slice(end + 2);
    } else if (kind === "italic") {
      const end = rest.indexOf("*", 1);
      if (end < 0) { pushText(rest); break; }
      const elEm = document.createElement("em");
      parseInlineInto(elEm, rest.slice(1, end));
      parent.append(elEm);
      rest = rest.slice(end + 1);
    } else if (kind === "code") {
      const end = rest.indexOf("`", 1);
      if (end < 0) { pushText(rest); break; }
      const elCode = document.createElement("code");
      elCode.className = "md-inline-code";
      elCode.textContent = rest.slice(1, end);
      parent.append(elCode);
      rest = rest.slice(end + 1);
    } else if (kind === "link") {
      const close = rest.indexOf("](");
      const end = close >= 0 ? rest.indexOf(")", close + 2) : -1;
      if (end < 0) { pushText(rest); break; }
      const url = rest.slice(close + 2, end);
      const label = rest.slice(1, close);
      if (/^https:\/\//i.test(url)) {
        const anchor = document.createElement("a");
        anchor.className = "md-link";
        anchor.href = url;
        anchor.target = "_blank";
        anchor.rel = "noopener noreferrer";
        parseInlineInto(anchor, label);
        parent.append(anchor);
      } else {
        pushText(label);
      }
      rest = rest.slice(end + 1);
    }
  }
}

// Coloration syntaxique légère (audit 30) — surlignage par mots-clés
function highlightCode(code, lang) {
  const escaped = code
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;");
  if (!lang || !["rust", "javascript", "typescript", "python", "bash", "json", "toml", "yaml"].includes(lang)) {
    return escaped;
  }
  const patterns = {
    rust: [
      [new RegExp("\\b(fn|let|mut|struct|enum|impl|trait|use|mod|pub|async|await|match|if|else|for|while|loop|return|const|static|ref|move|Box|Rc|Arc|Vec|Option|Result|String|Vec|HashMap|HashSet|Option|Result)\\b", "g"), '<span class="kw">$&</span>'],
      [new RegExp('"(?:[^"\\\\]|\\\\.)*"', "g"), '<span class="str">$&</span>'],
      [new RegExp("'(?:[^'\\\\]|\\\\.)*'", "g"), '<span class="chr">$&</span>'],
      [new RegExp("\\/\\/.*$", "g"), '<span class="cmt">$&</span>'],
      [/\b\d+(?:\.\d+)?(?:[uifz][8-9]?|usize|isize)?\b/g, '<span class="num">$&</span>'],
    ],
    javascript: [
      [/\b(const|let|var|function|async|await|return|if|else|for|while|switch|case|default|class|extends|import|export|from|try|catch|finally|throw|new|this|super|async|await|yield|of|in|instanceof|typeof|void|delete|default)\b/g, '<span class="kw">$&</span>'],
      [/("|')((?:\\.|[^\\])*)\1/g, '<span class="str">$&</span>'],
      [new RegExp("\/\/.*$", "g"), '<span class="cmt">$&</span>'],
      [/\/\*[\s\S]*?\*\//g, '<span class="cmt">$&</span>'],
      [/\b\d+(?:\.\d+)?\b/g, '<span class="num">$&</span>'],
    ],
    python: [
      [/\b(def|class|import|from|as|if|elif|else|for|while|try|except|finally|with|lambda|return|yield|raise|assert|global|nonlocal|pass|break|continue|in|is|not|and|or|True|False|None)\b/g, '<span class="kw">$&</span>'],
      [/("|')((?:\\.|[^\\])*)\1/g, '<span class="str">$&</span>'],
      [new RegExp("#.*$", "g"), '<span class="cmt">$&</span>'],
      [/\b\d+(?:\.\d+)?\b/g, '<span class="num">$&</span>'],
    ],
    bash: [
      [/\b(cd|ls|cat|grep|sed|awk|find|git|cargo|npm|pip|python|python3|rustc|cargo|make|cmake|docker|kubectl|ssh|scp|rsync|tar|gzip|chmod|chown|sudo|systemctl|journalctl)\b/g, '<span class="kw">$&</span>'],
      [/("|')((?:\\.|[^\\])*)\1/g, '<span class="str">$&</span>'],
      [new RegExp("#.*$", "g"), '<span class="cmt">$&</span>'],
    ],
    json: [
      [/\"([^"\\]|\\.)*"\s*:/g, '<span class="key">$&</span>'],
      [/:"((?:\\.|[^"\\])*)"/g, ':<span class="str">$&</span>'],
      [/\b(true|false|null)\b/g, '<span class="kw">$&</span>'],
      [/\b\d+(?:\.\d+)?\b/g, '<span class="num">$&</span>'],
    ],
  };
  const rules = patterns[lang] || [];
  let highlighted = escaped;
  // Les balises insérées sont protégées par des sentinelles le temps des
  // passes suivantes (sinon la règle « chaînes » recolore class="kw"…).
  rules.forEach(([regex, repl], idx) => {
    const open = `\u0001${idx}o\u0002`;
    const close = `\u0001${idx}c\u0002`;
    const aliased = repl
      .replace(/<span class="([^"]+)">/g, `${open}$1\u0003`)
      .replace("</span>", close);
    highlighted = highlighted.replace(regex, aliased);
  });
  highlighted = highlighted
    .replace(/\u0001\d+o\u0002([a-z]+)\u0003/g, '<span class="$1">')
    .replace(/\u0001\d+c\u0002/g, "</span>");
  return highlighted;
}

function renderMarkdownInto(container, text) {
  container.replaceChildren();
  const lines = String(text || "").split("\n");
  let paragraph = [];
  let listEl = null;
  const flushParagraph = () => {
    if (paragraph.length) {
      const p = document.createElement("p");
      p.className = "md-p";
      parseInlineInto(p, paragraph.join(" "));
      container.append(p);
      paragraph = [];
    }
  };
  const closeList = () => { listEl = null; };
  let i = 0;
  while (i < lines.length) {
    const line = lines[i];
    if (line.trim().startsWith("```")) {
      flushParagraph();
      closeList();
      const lang = line.trim().slice(3).trim();
      const codeLines = [];
      i += 1;
      while (i < lines.length && !lines[i].trim().startsWith("```")) {
        codeLines.push(lines[i]);
        i += 1;
      }
      if (i < lines.length) i += 1;
      const block = document.createElement("div");
      block.className = "md-codeblock";
      const head = document.createElement("div");
      head.className = "md-codehead";
      const langEl = document.createElement("span");
      langEl.textContent = lang || "code";
      const copyBtn = document.createElement("button");
      copyBtn.type = "button";
      copyBtn.className = "md-copy";
      copyBtn.textContent = "Copier";
      const codeText = codeLines.join("\n");
      copyBtn.addEventListener("click", () => {
        try {
          navigator.clipboard?.writeText(codeText);
          copyBtn.textContent = "Copié ✓";
          setTimeout(() => { copyBtn.textContent = "Copier"; }, 1500);
        } catch {}
      });
      head.append(langEl, copyBtn);
      const pre = document.createElement("pre");
      pre.className = "md-pre";
      pre.innerHTML = highlightCode(codeText, lang);
      block.append(head, pre);
      container.append(block);
      continue;
    }
    const heading = line.match(/^(#{1,3})\s+(.*)$/);
    if (heading) {
      flushParagraph();
      closeList();
      const h = document.createElement("div");
      h.className = `md-h${heading[1].length}`;
      parseInlineInto(h, heading[2]);
      container.append(h);
      i += 1;
      continue;
    }
    const ul = line.match(/^\s*[-*]\s+(.*)$/);
    const ol = line.match(/^\s*\d+\.\s+(.*)$/);
    if (ul || ol) {
      flushParagraph();
      const want = ul ? "ul" : "ol";
      if (!listEl || listEl.tagName.toLowerCase() !== want) {
        listEl = document.createElement(want);
        listEl.className = "md-list";
        container.append(listEl);
      }
      const li = document.createElement("li");
      parseInlineInto(li, (ul || ol)[1]);
      listEl.append(li);
      i += 1;
      continue;
    }
    if (!line.trim()) {
      flushParagraph();
      closeList();
      i += 1;
      continue;
    }
    paragraph.push(line.trim());
    i += 1;
  }
  flushParagraph();
}


// Icônes inline (tracés type Lucide, MIT). Nécessaires à fileIcon(),
// aux états vides et aux lignes d'outils — leur absence cassait l'arbre.
const ICONS = {
  folder: '<path d="M20 20a2 2 0 0 0 2-2V8a2 2 0 0 0-2-2h-7.9a2 2 0 0 1-1.69-.9L9.6 3.9A2 2 0 0 0 7.93 3H4a2 2 0 0 0-2 2v13c0 1.1.9 2 2 2Z"/>',
  file: '<path d="M15 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V7Z"/><path d="M14 2v4a2 2 0 0 0 2 2h4"/>',
  "file-code": '<path d="M15 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V7Z"/><path d="M14 2v4a2 2 0 0 0 2 2h4"/><path d="m10 13-2 2 2 2"/><path d="m14 17 2-2-2-2"/>',
  "file-text": '<path d="M15 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V7Z"/><path d="M14 2v4a2 2 0 0 0 2 2h4"/><path d="M16 13H8"/><path d="M16 17H8"/>',
  "file-json": '<path d="M15 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V7Z"/><path d="M14 2v4a2 2 0 0 0 2 2h4"/><path d="M10 9H8a1 1 0 0 0-1 1v1a2 2 0 0 1-2 2 2 2 0 0 0 2 2v1a1 1 0 0 0 1 1h2"/><path d="M14 9h2a1 1 0 0 1 1 1v1a2 2 0 0 0 2 2 2 2 0 0 0-2 2v1a1 1 0 0 1-1 1h-2"/>',
  terminal: '<path d="m4 17 6-6-6-6"/><path d="M12 19h8"/>',
  list: '<path d="M8 6h13"/><path d="M8 12h13"/><path d="M8 18h13"/><path d="M3 6h.01"/><path d="M3 12h.01"/><path d="M3 18h.01"/>',
  chat: '<path d="M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z"/>',
};

function icon(name, size = 16) {
  const inner = ICONS[name] || ICONS.file || "";
  return `<svg viewBox="0 0 24 24" width="${size}" height="${size}" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${inner}</svg>`;
}

// Surface de l'agent : le journal Build (onglet Code) ou la conversation
// (Discussion) — même boucle, même garde Rust, deux rendus.
let agentSurface = "build";
let chatAutoFollow = true;

function updateChatJumpButton() {
  const list = el("#chat-list");
  const button = el("#chat-jump-bottom");
  if (!list || !button) return;
  const distanceFromBottom = list.scrollHeight - list.scrollTop - list.clientHeight;
  button.hidden = distanceFromBottom <= 100;
}

function scrollFeedToBottom(feed, force = false) {
  if (!feed) return;
  if (feed.id === "chat-list") {
    if (force) chatAutoFollow = true;
    if (chatAutoFollow) feed.scrollTop = feed.scrollHeight;
    updateChatJumpButton();
    return;
  }
  feed.scrollTop = feed.scrollHeight;
}

function buildFeed() {
  if (agentSurface === "chat") return el("#chat-list");
  if (agentSurface === "code") return el("#code-agent-feed");
  return el("#build-out");
}

function buildLog(text) {
  const feed = buildFeed();
  if (!feed) return;
  const line = document.createElement("div");
  line.className = "build-line";
  line.textContent = text;
  feed.append(line);
  scrollFeedToBottom(feed);
}

function buildAssistant(text) {
  const feed = buildFeed();
  const bubble = document.createElement("div");
  bubble.className = "bubble bubble-assistant build-assistant";
  renderMarkdownInto(bubble, text);
  if (!feed) return bubble;
  const row = document.createElement("div");
  row.className = "assistant-row";
  const avatar = document.createElement("img");
  avatar.className = "assistant-avatar identity-avatar";
  avatar.src = identityAvatarSrc();
  avatar.alt = "";
  row.append(avatar, bubble);
  feed.append(row);
  scrollFeedToBottom(feed);
  return bubble;
}

function startThinkingIndicator(container, label = "Réflexion") {
  if (!container) return { update() {}, clear() {} };
  const startedAt = Date.now();
  const indicator = document.createElement("span");
  indicator.className = "thinking-indicator";
  indicator.setAttribute("role", "status");
  container.append(indicator);
  let currentLabel = label;
  const render = () => {
    const seconds = Math.floor((Date.now() - startedAt) / 1000);
    indicator.textContent = `${currentLabel}… ${seconds} s`;
  };
  render();
  const timer = setInterval(render, 1000);
  return {
    update(nextLabel) {
      currentLabel = nextLabel || "Réflexion";
      render();
    },
    clear() {
      clearInterval(timer);
      indicator.remove();
    },
  };
}

function toolHumanLabel(call) {
  const a = parseToolArgs(call.arguments);
  switch (call.name) {
    case "exec_command":
      return `Exécute : ${String(a.command || "").slice(0, 120)}`;
    case "ws_write_file":
      return `Écrit ${a.rel || ""}`;
    case "ws_read_file":
      return `Lit ${a.rel || ""}`;
    case "ws_list_files":
      return `Liste ${a.rel || "(racine)"}`;
    case "ws_grep":
      return `Cherche « ${String(a.query || "").slice(0, 60)} »`;
    case "update_plan":
      return `Plan — ${Array.isArray(a.steps) ? a.steps.length : 0} étapes`;
    case "spawn_subagents":
      return `${Array.isArray(a.tasks) ? a.tasks.length : 0} sous-agents de lecture`;
    default:
      return call.name;
  }
}

function buildToolRow(call) {
  const feed = buildFeed();
  const row = document.createElement("div");
  row.className = "build-tool";
  const ic = document.createElement("span");
  ic.className = "tool-icon";
  const iconName =
    call.name === "exec_command" ? "terminal"
    : call.name === "ws_write_file" ? "file"
    : call.name === "update_plan" ? "list"
    : "folder";
  ic.innerHTML = icon(iconName, 15);
  const label = document.createElement("span");
  label.className = "tool-label";
  label.textContent = toolHumanLabel(call);
  const status = document.createElement("span");
  status.className = "tool-status";
  status.textContent = "…";
  const retry = document.createElement("button");
  retry.type = "button";
  retry.className = "tool-retry";
  retry.textContent = "Réessayer";
  retry.hidden = true;
  retry.setAttribute("aria-label", `Réessayer ${toolHumanLabel(call)}`);
  const details = document.createElement("details");
  details.className = "tool-detail";
  const summary = document.createElement("summary");
  summary.textContent = "Sortie";
  const detailActions = document.createElement("div");
  detailActions.className = "tool-detail-actions";
  const copy = document.createElement("button");
  copy.type = "button";
  copy.textContent = "Copier";
  copy.hidden = true;
  const output = document.createElement("pre");
  output.className = "tool-detail-output";
  output.textContent = "En attente du résultat…";
  detailActions.append(copy);
  details.append(summary, detailActions, output);
  row.append(ic, label, status, retry, details);
  feed?.append(row);
  scrollFeedToBottom(feed);
  return { status, retry, call, details, output, copy };
}

async function finishToolRow(toolRow, result) {
  if (!toolRow) return;
  const { status, retry, call, details, output, copy } = toolRow;
  const text = String(result || "");
  const ok = !text.startsWith("Erreur") && !text.startsWith("Refusé") && !/^\[exit=(?!0\b)/.test(text);
  const safeToRetry = ["ws_list_files", "ws_read_file"].includes(call.name);
  status.textContent = ok ? "✓" : "✗";
  status.title = ok ? "Terminé" : text.slice(0, 1000);
  status.setAttribute("aria-label", ok ? "Outil terminé" : `Échec : ${text.slice(0, 240)}`);
  const row = status.parentElement;
  row?.classList.toggle("tool-done", ok);
  row?.classList.toggle("tool-error", !ok);
  output.textContent = text.length > 20000
    ? `${text.slice(0, 20000)}\n… sortie tronquée …`
    : text || "(aucune sortie)";
  copy.hidden = !text;
  copy.onclick = async () => {
    try {
      await navigator.clipboard.writeText(text);
      copy.textContent = "Copié";
      setTimeout(() => { copy.textContent = "Copier"; }, 1400);
    } catch {
      copy.textContent = "Copie impossible";
    }
  };
  details.hidden = !text;
  retry.hidden = ok || !safeToRetry;
  retry.onclick = async () => {
    retry.disabled = true;
    status.textContent = "…";
    row?.classList.remove("tool-error", "tool-done");
    output.textContent = "Relance en cours…";
    details.open = false;
    details.hidden = true;
    let retried;
    try { retried = await dispatchTool(call); }
    catch (error) { retried = `Erreur d’outil : ${error}`; }
    await finishToolRow(toolRow, retried);
    retry.disabled = false;
  };
}

// Confirmation EN LIGNE dans le flux courant (patron mastodonte) :
// la carte s'insère dans la conversation/journal là où l'action se
// joue, avec Autoriser/Refuser — pas de modale détachée.
function askConfirm(text) {
  return new Promise((resolve) => {
    let settled = false;
    const feed = buildFeed();
    const card = document.createElement("div");
    card.className = "confirm-box";
    const p = document.createElement("p");
    p.textContent = text;
    card.append(p);
    const row = document.createElement("div");
    row.className = "row";
    const yes = document.createElement("button");
    yes.type = "button";
    yes.className = "primary";
    yes.textContent = "Autoriser";
    const no = document.createElement("button");
    no.type = "button";
    no.textContent = "Refuser";
    const done = (value) => {
      if (settled) return;
      settled = true;
      card.remove();
      confirmResolver = null;
      resolve(value);
    };
    yes.addEventListener("click", () => done(true));
    no.addEventListener("click", () => done(false));
    confirmResolver = done;
    row.append(yes, no);
    card.append(row);
    feed?.append(card);
    scrollFeedToBottom(feed);
    yes.focus();
  });
}

function settleConfirm(answer) {
  const resolve = confirmResolver;
  confirmResolver = null;
  if (resolve) resolve(answer);
}

function parseToolArgs(raw) {
  if (typeof raw !== "string" || !raw.trim()) return {};
  try {
    const parsed = JSON.parse(raw);
    return parsed && typeof parsed === "object" ? parsed : {};
  } catch {
    return {};
  }
}

// Exécution gatée partagée (outil exec_command + vérification auto) :
// tentative non validée d'abord ; si Rust exige une confirmation, la
// modale décide ; les règles deny/readonly refusent dans tous les cas.
async function execViaTool(command, cwdRel, timeoutSecs) {
  const collected = [];
  const feed = buildFeed();

  const wrapper = document.createElement("div");
  wrapper.className = "build-terminal-wrapper";

  const header = document.createElement("div");
  header.className = "term-header";
  const title = document.createElement("span");
  title.className = "term-title";
  title.textContent = `$ ${command}`;
  const resultBadge = document.createElement("span");
  resultBadge.className = "term-result-badge";
  resultBadge.textContent = "En cours";
  resultBadge.setAttribute("role", "status");
  const toggle = document.createElement("button");
  toggle.type = "button";
  toggle.className = "term-toggle";
  toggle.setAttribute("aria-label", "Replier/Déplier");
  toggle.textContent = "▼";
  header.append(title, resultBadge, toggle);

  const block = document.createElement("pre");
  block.className = "build-terminal";
  block.textContent = `$ ${command}\n`;

  wrapper.append(header, block);
  feed?.append(wrapper);
  if (feed) scrollFeedToBottom(feed);

  const toggleBtn = header.querySelector(".term-toggle");
  let collapsed = false;
  header.addEventListener("click", (e) => {
    if (e.target.closest(".term-toggle")) {
      const collapsedNew = !block.hidden;
      block.hidden = collapsedNew;
      toggle.textContent = block.hidden ? "▶" : "▼";
    }
  });

  const runOnce = async (validatedFlag) => {
    return invoke("code_tool_exec", {
      command: String(command || ""),
      path: currentWs.path,
      cwdRel: String(cwdRel || ""),
      timeoutSecs: Number(timeoutSecs) || 120,
      validated: validatedFlag,
      channel: onLine,
    });
  };
  let r = await runOnce(false);
  if (r.status === "needs_confirmation") {
    if (!(await askConfirm(`Exécuter : ${command}\n(${r.reason || "confirmation requise"})`))) {
      resultBadge.textContent = "Refusé";
      resultBadge.classList.add("term-result-error");
      return { status: "refused", exitCode: null, output: "Refusé par l'utilisateur." };
    }
    r = await runOnce(true);
  }
  const output = collected.join("\n").slice(0, 8000);
  if (r.status === "done") {
    resultBadge.textContent = r.cancelled
      ? `Annulé · exit ${r.exit_code ?? "?"}`
      : r.timed_out
        ? `Timeout · exit ${r.exit_code ?? "?"}`
        : `Exit ${r.exit_code ?? "?"}`;
    resultBadge.classList.toggle("term-result-error", Boolean(r.cancelled || r.timed_out || r.exit_code !== 0));
    resultBadge.classList.toggle("term-result-ok", !r.cancelled && !r.timed_out && r.exit_code === 0);
    return {
      status: "done",
      exitCode: r.exit_code ?? null,
      output: `[exit=${r.exit_code ?? "?"}${r.cancelled ? " annulée" : ""}${r.timed_out ? " timeout" : ""}]\n${output}`,
    };
  }
  resultBadge.textContent = `Erreur · exit ${r.exit_code ?? "?"}`;
  resultBadge.classList.add("term-result-error");
  return { status: "error", exitCode: r.exit_code ?? null, output: `Erreur : ${r.error || r.status}\n${output}` };
}

const SUBAGENT_READ_TOOLS = BUILD_TOOLS.filter(
  (t) => t.name === "ws_list_files" || t.name === "ws_read_file" || t.name === "ws_grep",
);

function isSubagentTool(name) {
  return name === "ws_list_files" || name === "ws_read_file" || name === "ws_grep";
}

// Un sous-agent : boucle de lecture courte et bornée (4 tours), outils
// de lecture seuls — un .env y est refusé net plutôt que confirmé à
// l'écran (pas de modale pendant un run parallèle).
async function runSubagent(task, idx) {
  const label = String(task.label || `Sous-agent ${idx + 1}`);
  const prompt = String(task.prompt || "");
  buildLog(`🤖 ${label} démarre`);
  let messages = [
    {
      role: "system",
      content:
        `Tu es un sous-agent de lecture d'Axonys Desktop. Workspace : ${currentWs.path}. ` +
        "Tu peux seulement lister et lire des fichiers. Réponds par une synthèse factuelle et courte, avec les chemins précis. Aucune écriture, aucune exécution.",
    },
    { role: "user", content: prompt },
  ];
  let answer = "";
  for (let turn = 0; turn < 4 && !buildAbort; turn++) {
    let resp;
    try {
      resp = await invoke("code_relay_turn", {
        messages,
        tools: SUBAGENT_READ_TOOLS,
        threadId: "main",
        maxTokens: 768,
        model: el("#build-model")?.value.trim() || null,
      });
    } catch (e) {
      return `## ${label}\nErreur relais : ${e}`;
    }
    const msg = resp.message || {};
    if (msg.content) answer = String(msg.content);
    const calls = Array.isArray(msg.tool_calls) ? msg.tool_calls : [];
    messages.push({
      role: "assistant",
      content: msg.content ?? null,
      tool_calls: calls.map((c) => ({ id: c.id, name: c.name, arguments: c.arguments })),
    });
    if (calls.length === 0) break;
    for (const call of calls) {
      let result;
      try {
        if (!isSubagentTool(call.name)) {
          result = "Outil refusé pour un sous-agent (lecture seule).";
        } else if (call.name === "ws_list_files") {
          const a = parseToolArgs(call.arguments);
          const d = await invoke("ws_list_files", { path: currentWs.path, rel: String(a.rel || "") });
          result = (d.entries || []).map((e) => e.rel).join("\n") || "(vide)";
        } else {
          const a = parseToolArgs(call.arguments);
          const r = await invoke("code_tool_read", { path: currentWs.path, rel: String(a.rel || ""), validated: false });
          result =
            r.status === "done"
              ? String(r.text || "")
              : r.status === "needs_confirmation"
                ? "Refusé : fichier sensible (.env), lecture non autorisée en sous-agent."
                : `Erreur : ${r.error || r.status}`;
        }
      } catch (e) {
        result = `Erreur d'outil : ${e}`;
      }
      messages.push({ role: "tool", tool_call_id: call.id, content: String(result).slice(0, 6000) });
    }
  }
  buildLog(`🤖 ${label} terminé`);
  return `## ${label}\n${answer || "(aucune synthèse produite)"}`;
}

async function dispatchTool(call) {
  const args = parseToolArgs(call.arguments);
  const wsPath = currentWs.path;
  if (call.name === "spawn_subagents") {
    const tasks = (Array.isArray(args.tasks) ? args.tasks : [])
      .map((t, i) =>
        typeof t === "string"
          ? { label: `Sous-agent ${i + 1}`, prompt: t }
          : { label: String(t.label || `Sous-agent ${i + 1}`), prompt: String(t.prompt || "") },
      )
      .filter((t) => t.prompt)
      .slice(0, 4);
    if (tasks.length === 0) return "Aucune tâche de sous-agent valide.";
    const results = await Promise.all(tasks.map((t, i) => runSubagent(t, i)));
    return results.join("\n\n");
  }
  if (call.name === "update_plan") {
    renderBuildTodo(args.steps);
    const count = Array.isArray(args.steps) ? args.steps.length : 0;
    return `Plan enregistré (${count} étapes).`;
  }
  if (call.name === "ws_list_files") {
    const data = await invoke("ws_list_files", { path: wsPath, rel: String(args.rel || "") });
    const entries = (data.entries || []).map((e) => `${e.is_dir ? "📁" : "📄"} ${e.rel}`);
    return entries.join("\n") || "(vide)";
  }
  if (call.name === "ws_grep") {
    const data = await invoke("ws_grep", {
      path: wsPath,
      query: String(args.query || ""),
      rel: String(args.rel || ""),
    });
    const lines = (data.results || []).map((r) => `${r.rel}:${r.line}: ${r.text}`);
    return lines.join("\n") || "(aucun résultat)";
  }
  if (call.name === "ws_read_file") {
    const rel = String(args.rel || "");
    let r = await invoke("code_tool_read", { path: wsPath, rel, validated: false });
    if (r.status === "needs_confirmation") {
      if (!(await askConfirm(`Lire le fichier sensible ${rel} ?`))) return "Refusé par l'utilisateur.";
      r = await invoke("code_tool_read", { path: wsPath, rel, validated: true });
    }
    return r.status === "done" ? String(r.text || "") : `Erreur : ${r.error || r.status}`;
  }
  if (call.name === "ws_write_file") {
    const rel = String(args.rel || "");
    const content = String(args.content ?? "");
    let r = await invoke("code_tool_write", { path: wsPath, rel, content, validated: false, token: null });
    if (r.status === "needs_confirmation") {
      buildLog(`Diff — ${rel} :`);
      appendColoredDiff(buildFeed(), r.diff || "");
      if (!(await askConfirm(`Écrire ${rel} ? Le diff est ci-dessus.`))) return "Refusé par l'utilisateur.";
      r = await invoke("code_tool_write", { path: wsPath, rel, content, validated: true, token: r.token });
    }
    if (r.status === "done") buildWritesMade = true;
    return r.status === "done" ? `Écrit : ${rel}` : `Erreur : ${r.error || r.status}`;
  }
  if (call.name === "exec_command") {
    const r = await execViaTool(args.command, args.cwd_rel, args.timeout_secs);
    return r.output;
  }
  return `Outil inconnu : ${call.name}`;
}

let agentModeChat = "build";
let chatRunActive = false;
let chatStreamActive = false;
let activeChatRequestId = null;
let chatCancelRequested = false;
const queuedChatPrompts = [];

async function runPlan(taskOverride, surface = "build") {
  agentSurface = surface;
  if (!currentWs || !currentWs.trusted) {
    buildLog("Ouvre d'abord un workspace de confiance.");
    agentSurface = "build";
    return;
  }
  const task = String(taskOverride ?? el("#build-task")?.value ?? "").trim();
  if (!task) {
    agentSurface = "build";
    return;
  }
  buildLog(`— Plan demandé : ${task}`);
  const context = `Workspace : ${currentWs.path}. Mode/sandbox : ${currentWs.mode}/${currentWs.sandbox}. ` +
    `Fichier ouvert : ${currentFileRel || "(aucun)"}. Propose un plan d'action et les commandes exactes ; n'exécute rien.`;
  const bubble = buildAssistant("");
  const thinking = startThinkingIndicator(bubble);
  let planText = "";
  const onChunk = new Channel();
  onChunk.onmessage = (raw) => {
    let event;
    try { event = JSON.parse(raw); } catch { event = { event: "chunk", text: raw }; }
    if (event.event === "tool_use") {
      thinking.update(event.name === "search_eye" ? "Recherche web" : "Outil en cours");
      return;
    }
    if (event.event === "tool_done") {
      thinking.update("Réflexion");
      return;
    }
    if (event.event === "started" || event.event === "done") return;
    thinking.clear();
    planText += event.text || "";
    renderMarkdownInto(bubble, planText);
    const feed = buildFeed();
    scrollFeedToBottom(feed);
  };
  try {
    await invoke("chat_send", { prompt: `${context}\n\nTâche : ${task}`, threadId: chatThreadId, continuesMessageId: null, model: currentModel || null, channel: onChunk });
  } catch (e) {
    buildLog(`[plan impossible] ${e}`);
  } finally {
    thinking.clear();
  }
  buildLog("\n— (Plan : recopie/valide toi-même les commandes proposées dans le terminal ci-dessous.)");
  agentSurface = "build";
}

// Vérification automatique post-écritures : diff git + commande de test
// détectée selon le projet (cargo / npm / pytest). Respecte la même
// grille (deny/ask via execViaTool) ; un échec est renvoyé à l'agent
// pour correction dans la limite des tours restants.
async function runVerification() {
  try {
    const git = await invoke("git_diff", { path: currentWs.path });
    buildLog(`— Vérification : changements\n${String(git.stat || "").slice(0, 1500)}`);
    const tree = await invoke("ws_list_files", { path: currentWs.path, rel: "" });
    const names = (tree.entries || []).map((e) => e.name);
    let cmd = null;
    if (names.includes("Cargo.toml")) {
      cmd = "cargo test";
    } else if (names.includes("package.json")) {
      try {
        const pkg = await invoke("code_tool_read", { path: currentWs.path, rel: "package.json", validated: true });
        const parsed = JSON.parse(pkg.text || "{}");
        if (parsed.scripts && parsed.scripts.test) cmd = "npm test";
      } catch {}
    } else if (names.some((n) => ["pytest.ini", "pyproject.toml", "setup.cfg"].includes(n))) {
      cmd = navigator.platform.toLowerCase().includes("win") ? "python -m pytest -q" : "python3 -m pytest -q";
    }
    if (!cmd) {
      buildLog("— Vérification : aucune commande de test détectée pour ce projet.");
      return { ran: false, passed: true, output: "" };
    }
    buildLog(`— Vérification automatique : ${cmd}`);
    const r = await execViaTool(cmd, "", 300);
    if (r.status === "refused") {
      buildLog("— Vérification refusée à l'écran : on continue sans.");
      return { ran: false, passed: true, output: "" };
    }
    const passed = r.status === "done" && r.exitCode === 0;
    buildLog(passed ? `— Vérification OK (${cmd}).` : `— Vérification en échec (${cmd}).`);
    return { ran: true, passed, cmd, output: r.output || "" };
  } catch (e) {
    buildLog(`— Vérification impossible : ${e}`);
    return { ran: false, passed: true, output: "" };
  }
}

async function runBuildAgent(taskOverride, surface = "build") {
  agentSurface = surface;
  if (!currentWs || !currentWs.trusted) {
    buildLog("Ouvre d'abord un workspace de confiance.");
    agentSurface = "build";
    return;
  }
  const task = String(taskOverride ?? el("#build-task")?.value ?? "").trim();
  if (!task) {
    agentSurface = "build";
    return;
  }
  buildAbort = false;
  buildWritesMade = false;
  contextRunState = "Build en cours";
  updateContextBar();
  { const br = el("#build-run"); if (br) br.disabled = true; }
  buildLog(`— Build lancé : ${task}`);
  try {
    await invoke("code_run_begin", { path: currentWs.path });
  } catch (e) {
    buildLog(`[checkpoint init impossible] ${e}`);
  }
  // Contexte injecté d'office (arborescence + git) : l'agent n'a pas à
  // le découvrir en aveugle — moins d'allers-retours, moins de tokens.
  let contextExtra = "";
  try {
    const tree = await invoke("ws_list_files", { path: currentWs.path, rel: "" });
    const names = (tree.entries || []).map((e) => e.rel).slice(0, 60).join("\n");
    const git = await invoke("git_status", { path: currentWs.path });
    const editorEl = el("#ws-editor");
    const selection = editorEl && editorEl.selectionStart !== editorEl.selectionEnd
      ? editorEl.value.slice(editorEl.selectionStart, editorEl.selectionEnd).slice(0, 2000)
      : "";
    const modifiedTabs = openTabs.filter((t) => t.modified).map((t) => t.rel);
    contextExtra = `\n\nArborescence racine :\n${names || "(vide)"}\n\nÉtat git :\n${String(git.text || "").slice(0, 1500)}\n\nFichier courant (éditeur) : ${currentFileRel || "(aucun — demande à l'utilisateur ou explores l'arborescence)"}` +
      (selection ? `\n\nSélection éditeur :\n${selection}` : "") +
      (modifiedTabs.length ? `\n\nOnglets modifiés non appliqués : ${modifiedTabs.join(", ")}` : "");
    buildLog("Contexte injecté : arborescence racine + état git.");
  } catch {
    contextExtra = "";
  }
  let messages = [
    {
      role: "system",
      content:
        `Tu es l'agent de code d'Axonys Desktop. Workspace : ${currentWs.path} (mode ${currentWs.mode}, sandbox ${currentWs.sandbox}). ` +
        "Utilise les outils pour agir : lis avant d'écrire, commandes courtes et vérifiables, relis les erreurs et corrige. " +
        `Commence par appeler update_plan avec 3 à 8 étapes courtes, puis avance étape par étape en remettant le plan à jour (statuts done/en_cours/a_faire). Pour explorer plusieurs zones indépendantes, lance spawn_subagents (lectures en parallèle) plutôt que de lire séquentiellement. Termine par un résumé clair des changements, sans appel d'outil.${contextExtra}`,
    },
    { role: "user", content: task },
  ];
  let lastSig = "";
  let repeats = 0;
  let verifyRounds = 0;
  for (let turn = 0; turn < 12 && !buildAbort; turn++) {
    const thinking = startThinkingIndicator(buildFeed(), `Tour ${turn + 1}/12 — Réflexion`);
    messages = compactMessages(messages);
    let resp;
    try {
      resp = await invoke("code_relay_turn", {
        messages,
        tools: BUILD_TOOLS,
        threadId: "main",
        maxTokens: 1024,
        model: el("#build-model")?.value.trim() || null,
      });
    } catch (e) {
      thinking.clear();
      buildLog(`[relais modèle impossible] ${e}`);
      buildLog("Si le relais est désactivé côté serveur, l'opérateur doit activer AGENT_CODE_RELAY_ENABLED=true puis redémarrer le backend.");
      break;
    }
    const msg = resp.message || {};
    if (msg.content) buildAssistant(msg.content);
    const calls = Array.isArray(msg.tool_calls) ? msg.tool_calls : [];
    messages.push({
      role: "assistant",
      content: msg.content ?? null,
      tool_calls: calls.map((c) => ({ id: c.id, name: c.name, arguments: c.arguments })),
    });
    if (calls.length === 0) {
      thinking.clear();
      // Vérification automatique après écritures : échec => l'agent
      // reçoit la sortie et corrige (max 2 rounds), succès => fin.
      if (buildWritesMade && verifyRounds < 2 && !buildAbort) {
        verifyRounds += 1;
        const verification = await runVerification();
        if (verification.ran && !verification.passed) {
          messages.push({
            role: "user",
            content: `La vérification automatique a échoué (${verification.cmd}) :\n${String(verification.output).slice(0, 4000)}\nCorrige le problème puis termine.`,
          });
          buildLog("— L'agent reçoit l'échec de vérification et continue.");
          continue;
        }
      }
      break;
    }
    thinking.update(`Tour ${turn + 1}/12 — outils en cours`);
    // Anti-boucle en pré-scan du tour (avant toute exécution).
    let doom = false;
    for (const call of calls) {
      const sig = `${call.name}|${call.arguments}`;
      repeats = sig === lastSig ? repeats + 1 : 0;
      lastSig = sig;
      if (repeats >= 3) doom = true;
    }
    if (doom) {
      buildLog("⚠ Boucle détectée : la même action se répète.");
      if (!(await askConfirm("Boucle détectée (même action répétée). Continuer quand même ?"))) {
        buildLog("Arrêté par l'utilisateur (anti-boucle).");
        thinking.clear();
        buildAbort = true;
        break;
      }
      repeats = 0;
    }
    const rowStatuses = calls.map((call) => buildToolRow(call));
    // Lectures parallèles (sans effet de bord), écritures/exécutions séquentielles.
    const results = new Array(calls.length).fill("");
    const safeDispatch = async (call) => {
      try {
        return await dispatchTool(call);
      } catch (e) {
        return `Erreur d'outil : ${e}`;
      }
    };
    const readIndexes = calls
      .map((c, i) => ({ c, i }))
      .filter(({ c }) => c.name === "ws_list_files" || c.name === "ws_read_file" || c.name === "ws_grep")
      .map(({ i }) => i);
    await Promise.all(readIndexes.map(async (i) => { results[i] = await safeDispatch(calls[i]); }));
    for (let i = 0; i < calls.length && !buildAbort; i++) {
      if (readIndexes.includes(i)) continue;
      results[i] = await safeDispatch(calls[i]);
    }
    await Promise.all(calls.map((call, i) => finishToolRow(rowStatuses[i], results[i])));
    thinking.clear();
    if (buildAbort) break;
    calls.forEach((call, i) => {
      messages.push({ role: "tool", tool_call_id: call.id, content: String(results[i]).slice(0, 8000) });
    });
  }
  const verification = await runVerification();
  if (verification.ran) {
    const card = document.createElement("div");
    card.className = `card verification-card ${verification.passed ? "passed" : "failed"}`;
    const title = divWithText("card-title", "Vérification automatique");
    const meta = divWithText("card-meta", verification.cmd || "Commande de vérification");
    const body = divWithText("card-body", verification.passed
      ? "✓ Tests réussis"
      : "✗ Échec — l'agent a reçu la sortie pour correction");
    const outputDetails = document.createElement("details");
    const outputSummary = document.createElement("summary");
    outputSummary.textContent = "Sortie de la vérification";
    const output = document.createElement("pre");
    output.className = "verification-output";
    output.textContent = String(verification.output || "(aucune sortie)").slice(0, 20000);
    outputDetails.append(outputSummary, output);
    card.append(title, meta, body, outputDetails);
    if (!verification.passed) {
      const restore = document.createElement("button");
      restore.type = "button";
      restore.className = "verification-restore";
      restore.textContent = "Restaurer le checkpoint";
      restore.addEventListener("click", async () => {
        restore.disabled = true;
        const restored = await restoreCheckpoint();
        restore.textContent = restored ? "Checkpoint restauré" : "Restauration impossible";
        restore.disabled = restored;
      });
      card.append(restore);
    }
    const feed = buildFeed();
    feed?.append(card);
    scrollFeedToBottom(feed);
  }

  buildLog(buildAbort ? "— Build arrêté." : "— Build terminé.");
  try {
    localStorage.setItem("axonys_last_build_log", el("#build-out").textContent.slice(-20000));
  } catch {}
  recordBuildRun(task);
  agentSurface = "build";
  contextRunState = "Au repos";
  updateContextBar();
  { const br = el("#build-run"); if (br) br.disabled = false; }
  await refreshAudit();
  await listWsFiles(currentRel);
}

async function restoreCheckpoint() {
  if (!currentWs) return false;
  try {
    const r = await invoke("code_checkpoint_restore", { path: currentWs.path });
    buildLog(`Checkpoint restauré (${r.restored} fichiers).`);
    await listWsFiles(currentRel);
    await refreshAudit();
    return true;
  } catch (e) {
    buildLog(`Restauration impossible : ${e}`);
    return false;
  }
}

// ---------- Distant téléphone -> PC (phase 5) ----------
const DEVICE_ID_KEY = "axonys_desktop_device_id";
const handledOrders = new Set();
let pendingOrderCount = 0;
let pairingTimer = null;

function updateOrdersBadge() {
  const badge = el("#nav-orders-badge");
  if (!badge) return;
  badge.hidden = pendingOrderCount === 0;
  badge.textContent = String(pendingOrderCount);
}

function storedDeviceId() {
  try {
    return localStorage.getItem(DEVICE_ID_KEY) || "";
  } catch {
    return "";
  }
}

function storeDeviceId(id) {
  try {
    if (id) localStorage.setItem(DEVICE_ID_KEY, id);
    else localStorage.removeItem(DEVICE_ID_KEY);
  } catch {}
}

async function startPairing() {
  const info = el("#pair-info");
  info.textContent = "Appairage en cours…";
  const platform = String(navigator.userAgentData?.platform || navigator.platform || "desktop").slice(0, 30);
  let started;
  try {
    started = await invoke("orders_pairing_start", {
      name: `Axonys Desktop (${platform})`,
      platform,
    });
  } catch (e) {
    info.textContent =
      `Appairage impossible : ${e} (les ordres desktop doivent être activés côté serveur : AGENT_DESKTOP_ORDERS_ENABLED=true)`;
    return;
  }
  info.textContent =
    `Code à saisir dans l'app Android (Réglages → PC distant) : ${started.code} — expire à ${new Date(started.expires_at).toLocaleTimeString()}`;
  if (pairingTimer) clearInterval(pairingTimer);
  pairingTimer = setInterval(async () => {
    try {
      const st = await invoke("orders_pairing_status", { pairingId: started.pairing_id });
      if (st.status === "paired") {
        clearInterval(pairingTimer);
        pairingTimer = null;
        storeDeviceId(st.device_id);
        info.textContent = `Appairé ✓ (${st.name || "cet appareil"}) — les ordres du téléphone arriveront ici.`;
        await refreshDevices();
        pollOrdersNow();
      } else if (st.status === "expired" || st.status === "cancelled") {
        clearInterval(pairingTimer);
        pairingTimer = null;
        info.textContent = "Code expiré : relance l'appairage.";
      }
    } catch {
      // Sonde silencieuse : l'intervalle réessaiera.
    }
  }, 3000);
}

async function refreshDevices() {
  if (!isConnected) return;
  const container = el("#device-list");
  try {
    const data = await invoke("orders_devices_list");
    const list = Array.isArray(data.devices) ? data.devices : [];
    container.replaceChildren();
    if (list.length === 0) {
      container.append(divWithText("", "Aucun appareil appairé pour l'instant."));
      return;
    }
    for (const d of list) {
      const card = divWithText("card", "");
      card.append(divWithText("card-title", String(d.name || "Appareil")));
      const meta = [d.platform, d.status, d.last_seen_at ? `vu ${d.last_seen_at}` : ""]
        .filter(Boolean)
        .join(" · ");
      card.append(divWithText("card-meta", meta));
      if (d.status === "active") {
        const btn = document.createElement("button");
        btn.type = "button";
        btn.textContent = "Révoquer";
        btn.addEventListener("click", async () => {
          btn.disabled = true;
          try {
            await invoke("orders_device_revoke", { deviceId: String(d.id) });
            if (storedDeviceId() === String(d.id)) storeDeviceId("");
            await refreshDevices();
          } catch (e) {
            btn.disabled = false;
            btn.textContent = `Échec : ${e}`;
          }
        });
        card.append(btn);
      }
      container.append(card);
    }
  } catch (e) {
    emptyText(container, `Appareils indisponibles : ${e}`);
  }
}

async function refreshRules() {
  const container = el("#rule-list");
  try {
    const data = await invoke("orders_rules_list");
    const rules = Array.isArray(data.rules) ? data.rules : [];
    container.replaceChildren();
    if (rules.length === 0) {
      container.append(divWithText("", "Aucune règle : chaque ordre distant demandera confirmation à l'écran."));
      return;
    }
    for (const rule of rules) {
      const card = divWithText("card", "");
      card.append(divWithText("card-title", `« ${rule.prefix} »`));
      card.append(divWithText("card-meta",
        `${rule.workspace} · jusqu'au ${new Date(rule.expires_at * 1000).toLocaleString()}`));
      const btn = document.createElement("button");
      btn.type = "button";
      btn.textContent = "Supprimer la règle";
      btn.addEventListener("click", async () => {
        btn.disabled = true;
        try {
          await invoke("orders_rules_delete", { id: String(rule.id) });
          await refreshRules();
        } catch (e) {
          btn.disabled = false;
          btn.textContent = `Échec : ${e}`;
        }
      });
      card.append(btn);
      container.append(card);
    }
  } catch (e) {
    emptyText(container, `Règles indisponibles : ${e}`);
  }
}

async function addRule() {
  const info = el("#orders-info");
  if (!currentWs || !currentWs.trusted) {
    info.textContent = "Ouvre d'abord un workspace de confiance ci-dessous, puis ajoute la règle.";
    return;
  }
  const prefix = el("#rule-prefix").value.trim();
  if (!prefix) {
    info.textContent = "Indique un préfixe de commande (ex. git status).";
    return;
  }
  try {
    await invoke("orders_rules_add", {
      workspace: currentWs.path,
      prefix,
      ttlHours: Number(el("#rule-ttl").value) || 24,
    });
    el("#rule-prefix").value = "";
    info.textContent = "Règle enregistrée.";
    await refreshRules();
  } catch (e) {
    info.textContent = `Règle refusée : ${e}`;
  }
}

async function handleOrder(order) {
  const orderId = String(order.id || "");
  if (!orderId || handledOrders.has(orderId)) return;
  handledOrders.add(orderId);
  const info = el("#orders-info");
  buildLog(`📱 Ordre distant : ${order.workspace_path} — ${order.command}`);
  let ws = null;
  try {
    ws = await invoke("ws_open", { path: String(order.workspace_path || "") });
  } catch {
    ws = null;
  }
  if (!ws || !ws.trusted) {
    buildLog("Workspace non marqué de confiance sur ce PC : ordre refusé et signalé au téléphone.");
    await invoke("orders_report", { orderId, status: "denied", exitCode: null, output: null }).catch(() => {});
    return;
  }
  let approved = false;
  try {
    const match = await invoke("orders_rule_matches", {
      path: String(order.workspace_path),
      command: String(order.command || ""),
    });
    approved = Boolean(match.matched);
    if (approved) buildLog("Ordre couvert par une règle locale : exécution sans confirmation.");
  } catch {}
  if (!approved) {
    pendingOrderCount += 1;
    updateOrdersBadge();
    agentSurface = "build";
    showPage("code");
    approved = await askConfirm(
      `📱 Ordre distant depuis ton téléphone\nWorkspace : ${order.workspace_path}\nCommande : ${order.command}\nExécuter sur ce PC ?`,
    );
    pendingOrderCount = Math.max(0, pendingOrderCount - 1);
    updateOrdersBadge();
  }
  if (!approved) {
    buildLog("Ordre distant refusé à l'écran.");
    await invoke("orders_report", { orderId, status: "denied", exitCode: null, output: null }).catch(() => {});
    info.textContent = "Ordre distant refusé.";
    return;
  }
  try {
    await invoke("orders_report", { orderId, status: "running", exitCode: null, output: null });
  } catch (e) {
    buildLog(`Impossible de signaler le début d'exécution (${e}) : ordre non exécuté (anti-rejeu).`);
    handledOrders.delete(orderId);
    return;
  }
  const collected = [];
  const onLine = new Channel();
  onLine.onmessage = (line) => {
    collected.push(line);
    const out = el("#exec-out");
    out.textContent += line + "\n";
    out.scrollTop = out.scrollHeight;
  };
  let execResult = null;
  let execError = "";
  try {
    execResult = await invoke("exec_one_shot", {
      command: String(order.command || ""),
      path: String(order.workspace_path),
      cwdRel: "",
      timeoutSecs: 120,
      validated: true,
      channel: onLine,
    });
  } catch (e) {
    execError = String(e);
  }
  const status = execError
    ? "failed"
    : execResult && execResult.cancelled
      ? "cancelled"
      : execResult && execResult.exit_code === 0
        ? "completed"
        : "failed";
  const output = (collected.join("\n") + (execError ? `\n${execError}` : "")).slice(0, 60000);
  try {
    await invoke("orders_report", {
      orderId,
      status,
      exitCode: execResult ? execResult.exit_code ?? null : null,
      output,
    });
    buildLog(`Ordre distant terminé : ${status}.`);
    info.textContent = `Dernier ordre distant : ${status} (${order.command})`;
  } catch (e) {
    buildLog(`Exécuté mais résultat non remonté (${e}) : le téléphone peut réessayer avec une nouvelle clé.`);
  }
  await refreshAudit();
}

async function pollOrdersNow() {
  if (!isConnected) return;
  const deviceId = storedDeviceId();
  if (!deviceId) return;
  try {
    const data = await invoke("orders_poll", { deviceId });
    const orders = Array.isArray(data.orders) ? data.orders : [];
    for (const order of orders) {
      await handleOrder(order);
    }
  } catch (e) {
    el("#orders-info").textContent = `Vérification des ordres impossible : ${e}`;
  }
}

// ---------- Sonde + chat (phase 1) ----------
async function probe() {
  el("#probe-out").textContent = "Sonde en cours…";
  try {
    const r = await invoke("probe_machine");
    const bg = r.background_enabled === undefined ? "inconnu" : r.background_enabled ? "actif" : "inactif";
    el("#probe-out").textContent =
      `Machine joignable : statut=${r.status ?? "?"} · agent de fond ${bg} · ${r.time ?? ""}`;
  } catch (e) {
    el("#probe-out").textContent = `Machine injoignable : ${e}`;
  }
}

// Fils de discussion synchronisés (même compte, même serveur que
// l'Android : /threads + /history legacy authentifiés côté Rust).
let chatThreadId = (() => {
  try {
    const v = localStorage.getItem("axonys_chat_thread");
    return v && /^[A-Za-z0-9._-]{1,120}$/.test(v) ? v : "main";
  } catch {
    return "main";
  }
})();
let lastResumableMessageId = null;

function persistThread() {
  try {
    localStorage.setItem("axonys_chat_thread", chatThreadId);
  } catch {}
}

function chatEmptyNode() {
  const d = document.createElement("div");
  d.id = "chat-empty";
  d.className = "chat-empty";
  const img = document.createElement("img");
  img.src = "assets/logo.png";
  img.alt = "";
  const p = document.createElement("p");
  const assistantName = (typeof currentIdentity !== "undefined" && currentIdentity && currentIdentity.name) || "Axonys";
  p.textContent = `Discute avec ${assistantName} : ton briefing, tes tâches, tes décisions — ou une question sur ton code.`;
  d.append(img, p);
  const chips = document.createElement("div");
  chips.className = "row wrap";
  chips.style.justifyContent = "center";
  for (const suggestion of [
    "Qu'est-ce que je peux faire pour toi ?",
    "Montre-moi mes priorités",
    "Quelles sont mes veilles actives ?",
    "Aide-moi à planifier ma semaine",
  ]) {
    const chip = document.createElement("button");
    chip.type = "button";
    chip.className = "quick-task";
    chip.textContent = suggestion;
    chip.addEventListener("click", () => {
      const input = el("#chat-input");
      if (!input || input.disabled) return;
      input.value = suggestion;
      sendChat();
    });
    chips.append(chip);
  }
  d.append(chips);
  return d;
}

async function switchThread(id) {
  chatThreadId = id;
  lastResumableMessageId = null;
  persistThread();
  showPage("chat");
  await loadChatThreads();
  el("#chat-list").replaceChildren();
  el("#chat-list").append(chatEmptyNode());
  await loadChatHistory();
}

function renderSidebarThreads(values) {
  const box = el("#sidebar-threads-list");
  if (!box) return;
  box.replaceChildren();
  for (const t of values) {
    const btn = document.createElement("button");
    btn.type = "button";
    btn.className = `thread-item${t === chatThreadId ? " active" : ""}`;
    btn.textContent = t === "main" ? "Discussion principale" : t;
    btn.title = t;
    btn.addEventListener("click", () => { void switchThread(t); });
    box.append(btn);
  }
}

async function loadChatWorkspaces() {
  const sel = el("#chat-ws");
  if (!sel) return;
  try {
    const data = await invoke("ws_list_workspaces");
    const list = Array.isArray(data.workspaces) ? data.workspaces : [];
    sel.replaceChildren();
    const placeholder = document.createElement("option");
    placeholder.value = "";
    placeholder.textContent = list.length ? "Choisir un workspace…" : "Aucun workspace de confiance";
    sel.append(placeholder);
    for (const w of list) {
      const option = document.createElement("option");
      option.value = w.path;
      option.textContent = `${w.path} (${w.mode}/${w.sandbox})`;
      sel.append(option);
    }
    if (currentWs && currentWs.trusted) sel.value = currentWs.path;
  } catch {
    sel.replaceChildren();
  }
  updateAgentStatusLine();
}

async function loadChatThreads() {
  const sel = el("#chat-threads");
  if (!sel) return;
  try {
    const data = await invoke("chat_threads");
    const list = Array.isArray(data.threads) ? data.threads : [];
    sel.replaceChildren();
    const values = list.includes(chatThreadId) ? list : ["main", ...list];
    for (const t of values) {
      const option = document.createElement("option");
      option.value = t;
      option.textContent = t === "main" ? "Discussion principale" : t;
      sel.append(option);
    }
    sel.value = chatThreadId;
    const headerTitle = el("#chat-header-title");
    if (headerTitle) headerTitle.textContent = chatThreadId === "main" ? "Discussion principale" : chatThreadId;
    try {
      localStorage.setItem("axonys_threads_cache", JSON.stringify(values));
    } catch {}
    renderSidebarThreads(values);
  } catch {
    sel.replaceChildren();
    const option = document.createElement("option");
    option.value = chatThreadId;
    option.textContent = chatThreadId;
    sel.append(option);
  }
}

async function loadChatHistory() {
  const list = el("#chat-list");
  if (!list || !isConnected) return;
  lastResumableMessageId = null;
  try {
    const data = await invoke("chat_history", { threadId: chatThreadId });
    const history = Array.isArray(data.history) ? data.history : [];
    chatAutoFollow = true;
    lastResumableMessageId = null;
    list.replaceChildren();
    if (history.length === 0) {
      list.append(chatEmptyNode());
      updateChatJumpButton();
      return;
    }
    for (const msg of history.slice(-120)) {
      if (!msg.text) continue;
      chatBubble(msg.isUser ? "user" : "assistant", String(msg.text), msg);
      if (!msg.isUser && ["interrupted", "truncated"].includes(msg.completionStatus) && Number.isInteger(msg.id)) {
        lastResumableMessageId = Number(msg.id);
      }
    }
    scrollFeedToBottom(list, true);
  } catch {
    // Garde l'état courant : l'envoi reste possible, l'historique se
    // rechargera au prochain changement de fil/connexion.
  }
}

// ---------- Capsule unifiée (audit 9/11/15) ----------
let currentModel = "";

function updateModePill() {
  const mode = agentModeChat || "build";
  const pill = el("#pill-mode");
  if (pill) {
    pill.textContent = mode === "plan" ? "Plan" : "Build";
    pill.className = `pill mode-${mode}`;
  }
  // Segments Plan/Build synchronisés : Centre de contrôle et panneau du Code.
  for (const [planId, buildId] of [
    ["#agent-mode-plan", "#agent-mode-build"],
    ["#code-mode-plan", "#code-mode-build"],
  ]) {
    el(planId)?.setAttribute("aria-pressed", String(mode === "plan"));
    el(buildId)?.setAttribute("aria-pressed", String(mode === "build"));
  }
  updateAgentStatusLine();
}

function updateAgentStatusLine() {
  const ws = currentWs && currentWs.trusted ? currentWs.path : "aucun workspace de confiance";
  const text = `Agent : ${ws} · mode ${agentModeChat || "build"} · modèle ${currentModel || "Auto"}`;
  const line = el("#agent-status-line");
  if (line) line.textContent = text;
  const codeLine = el("#code-agent-status");
  if (codeLine) {
    codeLine.textContent = currentWs && currentWs.trusted
      ? `${currentWs.path.split("/").pop() || currentWs.path} · ${agentModeChat || "build"} · ${currentModel || "Auto"}`
      : "Ouvre un workspace de confiance pour discuter avec l'agent.";
  }
}

function updateWsPill() {
  const wsName =
    currentWs && currentWs.trusted ? currentWs.path.split("/").pop() || currentWs.path : null;
  const pill = el("#pill-ws");
  if (pill) pill.textContent = wsName || "Aucun workspace";
  const sub = el("#chat-header-sub");
  if (sub) sub.textContent = wsName ? `Workspace : ${wsName}` : "Axonys";
  updateAgentStatusLine();
}

function setModelFromUI() {
  const sel = el("#chat-model");
  if (sel) currentModel = sel.value || "";
  const codeSel = el("#code-model");
  if (codeSel) codeSel.value = currentModel;
  const chip = el("#chat-header-model");
  if (chip) chip.textContent = currentModel || "Auto";
  updateAgentStatusLine();
  updateContextBar();
}

function setAgentUIState(running) {
  contextRunState = running ? "Chat en cours" : "Au repos";
  updateContextBar();
  const sendBtn = el("#chat-send");
  const stopBtn = el("#chat-stop");
  const input = el("#chat-input");
  const threads = el("#chat-threads");
  const newThread = el("#chat-new");
  if (sendBtn) sendBtn.hidden = running;
  if (stopBtn) stopBtn.hidden = !running;
  if (input) {
    input.disabled = !isConnected;
    input.placeholder = running
      ? "Écris le prochain message puis Entrée pour le mettre en file…"
      : "Écris à Axonys… (Entrée pour envoyer, Maj+Entrée = nouvelle ligne)";
  }
  if (threads) threads.disabled = running;
  if (newThread) newThread.disabled = running;
}

// Présence (codes Android : avatar d'état + point de présence).
function setPresence(kind) {
  const dot = el("#presence-dot");
  if (dot) dot.className = `presence-dot ${kind}`;
  // Le logo officiel reste fixe : l'état passe par le point, pas l'image.
}

function setThinking(active) {
  const wrap = el("#brand-avatar-wrap");
  if (wrap) wrap.classList.toggle("thinking", active);
}

function addChatMessageMeta(bubble, meta = {}) {
  if (!bubble || bubble.querySelector(".chat-message-meta")) return;
  const footer = document.createElement("div");
  footer.className = "chat-message-meta";
  const timestamp = meta.timestamp ? new Date(meta.timestamp) : new Date();
  const time = document.createElement("time");
  if (!Number.isNaN(timestamp.getTime())) {
    time.dateTime = timestamp.toISOString();
    time.textContent = timestamp.toLocaleTimeString("fr-FR", { hour: "2-digit", minute: "2-digit" });
  }
  footer.append(time);
  if (bubble.classList.contains("bubble-assistant")) {
    const copy = document.createElement("button");
    copy.type = "button";
    copy.textContent = "Copier";
    copy.addEventListener("click", async () => {
      const text = bubble.querySelector(".chat-message-content")?.innerText || "";
      try {
        await navigator.clipboard.writeText(text);
        copy.textContent = "Copié";
        setTimeout(() => { copy.textContent = "Copier"; }, 1400);
      } catch {
        copy.textContent = "Copie impossible";
      }
    });
    footer.append(copy);
    if (["interrupted", "truncated"].includes(meta.completionStatus) && Number.isInteger(meta.id)) {
      const resume = document.createElement("button");
      resume.type = "button";
      resume.textContent = "Continuer";
      resume.addEventListener("click", () => sendChat({ continuesMessageId: Number(meta.id) }));
      footer.append(resume);
    }
  }
  bubble.append(footer);
}

function chatBubble(kind, text, meta = null) {
  const list = el("#chat-list");
  el("#chat-empty")?.remove();
  const bubble = document.createElement("div");
  bubble.className = `bubble bubble-${kind}`;
  const content = document.createElement("div");
  content.className = "chat-message-content";
  if (kind === "assistant") renderMarkdownInto(content, text);
  else content.textContent = text;
  bubble.append(content);
  list.append(bubble);
  if (kind !== "system" && meta) addChatMessageMeta(bubble, meta);
  scrollFeedToBottom(list, kind === "user");
  return bubble;
}

// Persistance du journal agent par workspace (F-2 de l'audit) : le
// texte du panneau Code survit aux changements de workspace et aux
// redémarrages (borné, restauré sous forme de lignes simples).
const CODE_FEED_HINT =
  "Discute avec l'agent sur ce dossier : explique, planifie, ou demande un changement — il agit dans le workspace, avec ta validation selon les règles.";
let persistJournalTimer = null;

function saveCodeJournalFor(wsPath) {
  const feed = el("#code-agent-feed");
  if (!feed || !wsPath) return;
  try {
    const text = feed.textContent || "";
    if (text.trim() && text.trim() !== CODE_FEED_HINT) {
      localStorage.setItem(`axonys_code_journal:${wsPath}`, text.slice(-30000));
    }
  } catch {}
}

function persistCodeJournalDebounced() {
  if (!currentWs || !currentWs.trusted) return;
  clearTimeout(persistJournalTimer);
  persistJournalTimer = setTimeout(() => saveCodeJournalFor(currentWs.path), 800);
}

function resetCodeJournalForWorkspace(prevWsPath, newWsPath) {
  if (prevWsPath && prevWsPath !== newWsPath) saveCodeJournalFor(prevWsPath);
  const feed = el("#code-agent-feed");
  if (!feed || prevWsPath === newWsPath) return;
  feed.replaceChildren(divWithText("hint", CODE_FEED_HINT));
  try {
    const saved = localStorage.getItem(`axonys_code_journal:${newWsPath}`) || "";
    if (saved.trim()) {
      const restored = document.createElement("div");
      restored.className = "build-line code-journal-restored";
      restored.textContent = saved;
      feed.append(restored);
    }
  } catch {}
}

let codeAgentBusy = false;

function codeAgentUserBubble(text) {
  const feed = el("#code-agent-feed");
  if (!feed) return;
  const bubble = document.createElement("div");
  bubble.className = "bubble bubble-user build-user";
  bubble.textContent = text;
  feed.append(bubble);
  scrollFeedToBottom(feed);
}

const codeQueuedPrompts = [];

async function sendCodeAgent() {
  const input = el("#code-agent-input");
  if (!input) return;
  const prompt = input.value.trim();
  if (!prompt) return;
  const feed = el("#code-agent-feed");
  if (!currentWs || !currentWs.trusted) {
    if (feed) {
      const line = document.createElement("div");
      line.className = "build-line";
      line.textContent = "Ouvre d'abord un dossier de confiance (bouton « Ouvrir un dossier… » en haut de la page Code), puis réessaie.";
      feed.append(line);
      scrollFeedToBottom(feed);
    }
    return;
  }
  input.value = "";
  if (codeAgentBusy) {
    codeQueuedPrompts.push(prompt);
    if (feed) {
      const line = document.createElement("div");
      line.className = "build-line";
      line.textContent = `⧗ En file : ${prompt.slice(0, 100)}`;
      feed.append(line);
      scrollFeedToBottom(feed);
    }
    return;
  }
  await runCodeAgentPrompt(prompt);
}

async function runCodeAgentPrompt(prompt) {
  const input = el("#code-agent-input");
  codeAgentUserBubble(prompt);
  codeAgentBusy = true;
  const sendBtn = el("#code-agent-send");
  const stopBtn = el("#code-agent-stop");
  if (sendBtn) sendBtn.disabled = true;
  if (stopBtn) stopBtn.hidden = false;
  try {
    if (agentModeChat === "plan") await runPlan(prompt, "code");
    else await runBuildAgent(prompt, "code");
  } catch (e) {
    buildLog(`Erreur agent : ${e}`);
  } finally {
    codeAgentBusy = false;
    if (sendBtn) sendBtn.disabled = false;
    if (stopBtn) stopBtn.hidden = true;
    const next = codeQueuedPrompts.shift();
    if (next) {
      void runCodeAgentPrompt(next);
    } else {
      input?.focus();
    }
  }
}

async function sendChat(options = {}) {
  const input = el("#chat-input");
  const continuation = Number.isInteger(options.continuesMessageId);
  const prompt = continuation
    ? "Continue ta réponse interrompue sans répéter les parties déjà écrites."
    : input.value.trim();
  if (!prompt) return;
  if (chatRunActive) {
    if (continuation) {
      chatBubble("system", "La réponse en cours doit finir avant de pouvoir la continuer.");
      return;
    }
    queuedChatPrompts.push(prompt);
    input.value = "";
    chatBubble("system", `Message ajouté à la file (${queuedChatPrompts.length} en attente).`);
    return;
  }
  // Commandes slash locales (audit 17).
  if (prompt.startsWith("/")) {
    input.value = "";
    await handleSlashCommand(prompt);
    drainQueuedChatPrompts();
    return;
  }
  if (!continuation && currentWs && currentWs.trusted) {
    chatRunActive = true;
    chatBubble("user", prompt);
    input.value = "";
    setAgentUIState(true);
    try {
      if (agentModeChat === "plan") await runPlan(prompt, "chat");
      else await runBuildAgent(prompt, "chat");
    } finally {
      chatRunActive = false;
      setAgentUIState(false);
      input.focus();
      drainQueuedChatPrompts();
    }
    return;
  }
  chatRunActive = true;
  chatBubble("user", prompt);
  const assistant = chatBubble("assistant", "");
  input.value = "";
  setAgentUIState(true);
  const thinking = startThinkingIndicator(assistant);
  const onChunk = new Channel();
  let streamText = "";
  let completionStatus = "interrupted";
  let messageId = continuation ? options.continuesMessageId : null;
  chatStreamActive = true;
  activeChatRequestId = null;
  chatCancelRequested = false;
  onChunk.onmessage = (chunk) => {
    let event;
    try { event = JSON.parse(chunk); } catch { event = { event: "chunk", text: chunk }; }
    if (event.event === "started") {
      activeChatRequestId = typeof event.request_id === "string" ? event.request_id : null;
      if (chatCancelRequested && activeChatRequestId) void cancelActiveChatRequest();
      return;
    }
    if (event.event === "tool_use") {
      const labels = {
        search_eye: "Recherche web",
        search_deep_eye: "Recherche web approfondie",
        listen_web: "Lecture d’une page web",
        read_youtube_video: "Lecture YouTube",
      };
      thinking.update(labels[event.name] || `Outil : ${event.name || "en cours"}`);
      return;
    }
    if (event.event === "tool_done") {
      thinking.update("Réflexion");
      return;
    }
    if (event.event === "done") {
      completionStatus = event.status || "interrupted";
      if (Number.isInteger(event.message_id)) messageId = event.message_id;
      return;
    }
    if (event.event === "error") {
      thinking.clear();
      streamText += event.text || "[erreur serveur]";
      const content = assistant.querySelector(".chat-message-content");
      if (content) renderMarkdownInto(content, streamText);
      scrollFeedToBottom(el("#chat-list"));
      return;
    }
    thinking.clear();
    streamText += event.text || "";
    const content = assistant.querySelector(".chat-message-content");
    if (content) renderMarkdownInto(content, streamText);
    const list = el("#chat-list");
    scrollFeedToBottom(list);
  };
  try {
    setModelFromUI();
    await invoke("chat_send", {
      prompt,
      threadId: chatThreadId,
      continuesMessageId: continuation ? options.continuesMessageId : null,
      model: currentModel || null,
      channel: onChunk,
    });
    if (!streamText) {
      const content = assistant.querySelector(".chat-message-content");
      if (content) content.textContent = "(pas de réponse)";
    }
  } catch (e) {
    thinking.clear();
    const content = assistant.querySelector(".chat-message-content");
    if (content) content.textContent = `${streamText}${streamText ? "\n" : ""}[erreur] ${e}`;
  } finally {
    thinking.clear();
    addChatMessageMeta(assistant, { id: messageId, completionStatus });
    lastResumableMessageId = ["interrupted", "truncated"].includes(completionStatus) && Number.isInteger(messageId)
      ? Number(messageId)
      : null;
    chatStreamActive = false;
    activeChatRequestId = null;
    chatCancelRequested = false;
    chatRunActive = false;
    setAgentUIState(false);
    input.focus();
    drainQueuedChatPrompts();
  }
}

function drainQueuedChatPrompts() {
  if (chatRunActive || queuedChatPrompts.length === 0 || !isConnected) return;
  const next = queuedChatPrompts.shift();
  el("#chat-input").value = next;
  void sendChat();
}

async function handleSlashCommand(raw) {
  const parts = raw.trim().split(/\s+/);
  const cmd = parts[0].toLowerCase();
  const args = parts.slice(1).join(" ");
  switch (cmd) {
    case "/clear":
      el("#chat-list").replaceChildren(chatEmptyNode());
      break;
    case "/plan":
      agentModeChat = "plan";
      updateModePill();
      chatBubble("system", "Mode **Plan** activé : l'assistant propose un plan, tu valides.");
      break;
    case "/build":
      agentModeChat = "build";
      updateModePill();
      chatBubble("system", "Mode **Build** activé : l'agent agit (outils, diffs, terminaux).");
      break;
    case "/model":
      if (args) {
        currentModel = args.trim();
        el("#chat-model").value = currentModel;
        chatBubble("system", `Modèle forcé : ${currentModel}`);
      } else {
        currentModel = "";
        el("#chat-model").value = "";
        chatBubble("system", "Modèle remis sur Auto (routage serveur).");
      }
      break;
    case "/open":
      if (args) {
        await openWorkspace(args);
      } else {
        pickWorkspaceFolder();
      }
      break;
    case "/resume":
      if (Number.isInteger(lastResumableMessageId)) {
        await sendChat({ continuesMessageId: lastResumableMessageId });
      } else {
        chatBubble("system", "Aucune réponse interrompue à reprendre dans ce fil.");
      }
      break;
    case "/help":
      chatBubble("system", `Commandes disponibles :\n/clear — vider la vue\n/plan — mode Plan (propose)\n/build — mode Build (agit)\n/model [nom] — forcer un modèle (ex: deepseek/deepseek-chat)\n/open [chemin] — ouvrir un workspace\n/resume — continuer la dernière réponse interrompue\n/help — cette aide`);
      break;
    default:
      chatBubble("system", `Commande inconnue : ${cmd} — tape /help`);
  }
}

async function stopChat() {
  buildAbort = true;
  settleConfirm(false);
  invoke("exec_cancel").catch(() => {});
  if (chatStreamActive) {
    if (activeChatRequestId) void cancelActiveChatRequest();
    else chatCancelRequested = true;
  }
  if (!chatRunActive) setAgentUIState(false);
}

async function cancelActiveChatRequest() {
  const requestId = activeChatRequestId;
  if (!requestId) {
    chatCancelRequested = true;
    return;
  }
  try {
    const result = await invoke("chat_cancel", { requestId });
    if (result.cancelled) chatBubble("system", "Arrêt de la réponse demandé…");
  } catch (error) {
    chatBubble("system", `Arrêt impossible : ${error}`);
  }
}

// ---------- Palette de commandes Ctrl+K (audit 5) ----------
let paletteItems = [];
let paletteFiltered = [];
let paletteSelected = 0;

function paletteActions() {
  const items = [
    { label: "Accueil", hint: "Page", run: () => showPage("home") },
    { label: "Discussion", hint: "Page", run: () => showPage("chat") },
    { label: "Décisions", hint: "Page", run: () => showPage("decisions") },
    { label: "Code", hint: "Page", run: () => showPage("code") },
    { label: "Réglages", hint: "Page", run: () => showPage("settings") },
    { label: "Centre de contrôle", hint: "Page", run: () => showPage("centre") },
    { label: "Nouvelle discussion", hint: "Action", run: () => { showPage("chat"); el("#chat-new")?.click(); } },
    { label: "Choisir un dossier workspace", hint: "Action", run: () => { showPage("code"); pickWorkspaceFolder(); } },
    { label: "Basculer thème clair/sombre", hint: "Action", run: () => toggleTheme() },
    { label: "Actualiser tout", hint: "Action", run: () => refreshAll() },
  ];
  try {
    const threads = JSON.parse(localStorage.getItem("axonys_threads_cache") || "[]");
    for (const t of threads) {
      if (t === chatThreadId) continue;
      items.push({
        label: `Fil : ${t === "main" ? "Discussion principale" : t}`,
        hint: "Discussion",
        run: () => switchThread(t),
      });
    }
  } catch {}
  return items;
}

function renderPalette(query) {
  const list = el("#palette-list");
  if (!list) return;
  const q = normalizeSearchText(query || "");
  paletteFiltered = paletteItems.filter(
    (it) => !q || normalizeSearchText(`${it.label} ${it.hint}`).includes(q),
  );
  if (paletteSelected >= paletteFiltered.length) paletteSelected = Math.max(0, paletteFiltered.length - 1);
  list.replaceChildren();
  if (paletteFiltered.length === 0) {
    list.append(divWithText("hint", "Aucun résultat."));
    return;
  }
  paletteFiltered.forEach((item, idx) => {
    const btn = document.createElement("button");
    btn.type = "button";
    btn.className = `palette-item${idx === paletteSelected ? " selected" : ""}`;
    const lab = document.createElement("span");
    lab.textContent = item.label;
    const hint = document.createElement("span");
    hint.className = "hint";
    hint.textContent = item.hint;
    btn.append(lab, hint);
    btn.addEventListener("click", () => {
      closePalette();
      item.run();
    });
    list.append(btn);
  });
}

function openPalette() {
  paletteItems = paletteActions();
  paletteSelected = 0;
  const overlay = el("#palette");
  const input = el("#palette-input");
  if (!overlay || !input) return;
  overlay.hidden = false;
  input.value = "";
  renderPalette("");
  input.focus();
}

function closePalette() {
  const overlay = el("#palette");
  if (overlay) overlay.hidden = true;
}

// ---------- Démarrage ----------
window.addEventListener("DOMContentLoaded", () => {
  let savedPage = "home";
  try { savedPage = localStorage.getItem("axonys_desktop_last_page") || "home"; } catch {}
  showPage(savedPage);
  el("#login-btn").addEventListener("click", login);
  el("#logout-btn").addEventListener("click", logout);
  el("#probe-btn").addEventListener("click", probe);
  el("#notif-refresh").addEventListener("click", () => refreshNotifications(true));
  el("#proposals-refresh").addEventListener("click", refreshProposals);
  el("#resp-refresh").addEventListener("click", refreshResponsibilities);
  el("#settings-refresh").addEventListener("click", refreshSettingsActivity);
  el("#chat-list").addEventListener("scroll", () => {
    const list = el("#chat-list");
    const distanceFromBottom = list.scrollHeight - list.scrollTop - list.clientHeight;
    chatAutoFollow = distanceFromBottom <= 100;
    updateChatJumpButton();
  }, { passive: true });
  el("#chat-jump-bottom").addEventListener("click", () => {
    const list = el("#chat-list");
    chatAutoFollow = true;
    list.scrollTo({
      top: list.scrollHeight,
      behavior: window.matchMedia("(prefers-reduced-motion: reduce)").matches ? "auto" : "smooth",
    });
    updateChatJumpButton();
  });
  document.querySelectorAll(".nav-btn").forEach((btn) => {
    btn.addEventListener("click", () => showPage(btn.dataset.page));
  });
  el("#ws-pick-btn").addEventListener("click", pickWorkspaceFolder);
  el("#ws-trust-btn").addEventListener("click", trustCurrentWorkspace);
  el("#ws-mode-save").addEventListener("click", saveWsMode);
  el("#ws-rules-save").addEventListener("click", saveWsRules);
  el("#ws-untrust-btn").addEventListener("click", async () => {
    if (!currentWs) return;
    const untrustedPath = currentWs.path;
    try {
      await invoke("ws_untrust", { path: currentWs.path });
      try {
        if (localStorage.getItem("axonys_desktop_last_workspace") === untrustedPath) {
          localStorage.removeItem("axonys_desktop_last_workspace");
        }
      } catch {}
      el("#ws-panel").hidden = true;
      currentWs = null;
      currentGitBranch = "";
      updateContextBar();
      await refreshWorkspaceList();
    } catch (e) {
      el("#ws-current").textContent = `Retrait refusé : ${e}`;
    }
  });
  // Raccourcis sections (Ctrl/Cmd+1..4) + thème + réglages synchronisés.
  document.addEventListener("keydown", (e) => {
    if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === "k") {
      e.preventDefault();
      openPalette();
      return;
    }
    if (e.key === "Escape") {
      const pal = el("#palette");
      if (pal && !pal.hidden) {
        closePalette();
        return;
      }
      const findbar = el("#editor-findbar");
      if (findbar && !findbar.hidden) {
        findbar.hidden = true;
        el("#ws-editor")?.focus();
        return;
      }
      stopChat();
      return;
    }
    if ((e.ctrlKey || e.metaKey) && (e.key === "f" || e.key === "g")) {
      const codePage = el("#page-code");
      if (codePage && !codePage.hidden) {
        e.preventDefault();
        const bar = el("#editor-findbar");
        if (bar) bar.hidden = false;
        if (e.key === "f") {
          el("#find-input")?.focus();
          el("#find-input")?.select();
        } else {
          el("#goto-line")?.focus();
          el("#goto-line")?.select();
        }
        return;
      }
    }
    if ((e.ctrlKey || e.metaKey) && ["1", "2", "3", "4", "5", "6"].includes(e.key)) {
      e.preventDefault();
      showPage(["home", "chat", "decisions", "code", "settings", "centre"][Number(e.key) - 1]);
    }
  });
  el("#theme-toggle").addEventListener("click", toggleTheme);
  el("#build-model")?.addEventListener("input", updateContextBar);
  el("#home-goto-decisions")?.addEventListener("click", () => showPage("decisions"));
  el("#decisions-search")?.addEventListener("input", () => renderProposalsList());
  document.querySelectorAll(".filter-chip").forEach((chip) => {
    chip.addEventListener("click", () => {
      decisionsFilter = chip.dataset.filter || "all";
      document.querySelectorAll(".filter-chip").forEach((c) =>
        c.setAttribute("aria-pressed", c === chip ? "true" : "false"),
      );
      renderProposalsList();
    });
  });
  el("#set-save").addEventListener("click", saveSettings);
  document.querySelectorAll(".centre-tab").forEach((btn) => {
    btn.addEventListener("click", () => showCentreTab(btn.dataset.centreTab));
  });
  el("#id-preset")?.addEventListener("change", updatePresetPreview);
  el("#tile-decisions")?.addEventListener("click", () => showPage("decisions"));
  el("#tile-notifs")?.addEventListener("click", () => el("#notif-list")?.scrollIntoView({ behavior: "smooth" }));
  el("#tile-suivis")?.addEventListener("click", () => el("#resp-list")?.scrollIntoView({ behavior: "smooth" }));
  el("#chat-attach")?.addEventListener("click", async () => {
    try {
      const selected = await invoke("plugin:dialog|open", {
        options: { multiple: false, title: "Joindre un fichier" },
      });
      if (typeof selected !== "string" || !selected) return;
      const input = el("#chat-input");
      let mention = selected;
      if (currentWs && currentWs.trusted && selected.startsWith(currentWs.path + "/")) {
        mention = selected.slice(currentWs.path.length + 1);
      }
      input.value = `${input.value}${input.value && !input.value.endsWith(" ") ? " " : ""}@${mention} `;
      input.focus();
    } catch (e) {
      chatBubble("system", `Pièce jointe impossible : ${e}`);
    }
  });
  el("#palette-input")?.addEventListener("input", (e) => {
    paletteSelected = 0;
    renderPalette(e.target.value);
  });
  el("#palette-input")?.addEventListener("keydown", (e) => {
    if (e.key === "ArrowDown") {
      e.preventDefault();
      paletteSelected = Math.min(paletteSelected + 1, paletteFiltered.length - 1);
      renderPalette(el("#palette-input").value);
    } else if (e.key === "ArrowUp") {
      e.preventDefault();
      paletteSelected = Math.max(paletteSelected - 1, 0);
      renderPalette(el("#palette-input").value);
    } else if (e.key === "Enter") {
      e.preventDefault();
      const item = paletteFiltered[paletteSelected];
      closePalette();
      if (item) item.run();
    } else if (e.key === "Escape") {
      closePalette();
    }
  });
  el("#palette")?.addEventListener("click", (e) => {
    if (e.target === el("#palette")) closePalette();
  });
  showCentreTab("apercu");
  el("#centre-refresh").addEventListener("click", refreshCentre);
  el("#usage-refresh").addEventListener("click", refreshUsageAttention);
  el("#id-save").addEventListener("click", saveIdentity);
  el("#approval-add").addEventListener("click", () => {
    const type = el("#approval-new-type")?.value;
    const value = el("#approval-new-value")?.value || "mute";
    if (type) {
      approvalRulesState[type] = value;
      renderApprovalRules();
    }
  });
  el("#chat-threads")?.addEventListener("change", (e) => { void switchThread(e.target.value); });
  el("#chat-new").addEventListener("click", async () => {
    chatThreadId = `t-${Date.now().toString(36)}`;
    lastResumableMessageId = null;
    persistThread();
    await loadChatThreads();
    el("#chat-list").replaceChildren();
    el("#chat-list").append(chatEmptyNode());
  });
  el("#chat-stop").addEventListener("click", stopChat);
  el("#chat-model").addEventListener("change", setModelFromUI);
  el("#code-model")?.addEventListener("change", (e) => {
    currentModel = e.target.value || "";
    const chatSel = el("#chat-model");
    if (chatSel) chatSel.value = currentModel;
    setModelFromUI();
  });
  el("#code-mode-plan")?.addEventListener("click", () => {
    agentModeChat = "plan";
    updateModePill();
  });
  el("#code-mode-build")?.addEventListener("click", () => {
    agentModeChat = "build";
    updateModePill();
  });
  el("#code-agent-send")?.addEventListener("click", () => void sendCodeAgent());
  el("#code-agent-stop")?.addEventListener("click", () => {
    buildAbort = true;
    settleConfirm(false);
    invoke("exec_cancel").catch(() => {});
  });
  document.querySelectorAll(".code-chip").forEach((chip) => {
    chip.addEventListener("click", () => {
      const input = el("#code-agent-input");
      if (!input) return;
      input.value = chip.dataset.prompt || "";
      void sendCodeAgent();
    });
  });
  el("#code-attach-file")?.addEventListener("click", () => {
    const input = el("#code-agent-input");
    if (!input) return;
    const token = currentFileRel ? `@${currentFileRel}` : "@fichier-courant";
    input.value = input.value.trim() ? `${input.value.trim()} ${token}` : token;
    input.focus();
  });
  document.querySelectorAll(".code-task-chip").forEach((chip) => {
    chip.addEventListener("click", () => {
      const cmd = el("#exec-cmd");
      const details = el("#oneshot-details");
      if (details) details.open = true;
      if (cmd) {
        cmd.value = chip.dataset.cmd || "";
        cmd.focus();
      }
      void runExec();
    });
  });
  const codeFeedEl = el("#code-agent-feed");
  if (codeFeedEl && typeof MutationObserver !== "undefined") {
    new MutationObserver(() => persistCodeJournalDebounced()).observe(codeFeedEl, {
      childList: true,
      subtree: true,
    });
  }
  el("#code-agent-input")?.addEventListener("keydown", (e) => {
    if (e.key === "Enter" && !e.shiftKey) {
      e.preventDefault();
      void sendCodeAgent();
    }
  });
  el("#chat-ws")?.addEventListener("change", async (e) => {
    if (e.target.value) await openWorkspace(e.target.value);
    else await pickWorkspaceFolder();
  });
  el("#chat-ws-pick")?.addEventListener("click", async () => {
    await pickWorkspaceFolder();
    await loadChatWorkspaces();
  });
  el("#agent-mode-plan")?.addEventListener("click", () => {
    agentModeChat = "plan";
    el("#agent-mode-plan")?.setAttribute("aria-pressed", "true");
    el("#agent-mode-build")?.setAttribute("aria-pressed", "false");
    updateModePill();
  });
  el("#agent-mode-build")?.addEventListener("click", () => {
    agentModeChat = "build";
    el("#agent-mode-plan")?.setAttribute("aria-pressed", "false");
    el("#agent-mode-build")?.setAttribute("aria-pressed", "true");
    updateModePill();
  });
  el("#context-close")?.addEventListener("click", () => {
    const panel = el("#context-panel");
    if (panel) panel.hidden = true;
  });
  el("#ws-prepare").addEventListener("click", prepareWriteWithAutosave);
  el("#ws-apply").addEventListener("click", applyWriteWithAutosave);
  el("#ws-diff-toggle").addEventListener("click", () => {
    diffMode = diffMode === "unified" ? "side-by-side" : "unified";
    el("#ws-diff-toggle").textContent = diffMode === "unified" ? "⇌ Diff" : "☰ Diff";
    const current = el("#ws-diff").textContent;
    if (current && current !== "(aucun changement)") renderDiff(current);
  });
  el("#ws-apply-selected")?.addEventListener("click", applySelectedWrite);
  el("#ws-preview-toggle").addEventListener("click", async () => {
    previewOpen = !previewOpen;
    syncEditorVisibility();
    if (previewOpen) await renderPreview();
  });
  el("#tab-new").addEventListener("click", async () => {
    openTabs.push({ rel: "nouveau-fichier.txt", content: "", modified: false });
    activeTabIndex = openTabs.length - 1;
    renderTabs();
    el("#ws-editor").value = "";
    updateEditorGutter();
    currentFileRel = "nouveau-fichier.txt";
    preparedWrite = null;
    el("#ws-apply").disabled = true;
    el("#ws-diff").textContent = "";
    el("#ws-file-title").textContent = "Fichier : nouveau-fichier.txt";
    el("#ws-tabs").hidden = false;
    el("#ws-editor").focus();
  });
  el("#ws-grep-btn")?.addEventListener("click", () => void runWsGrep());
  el("#ws-grep-input")?.addEventListener("keydown", (e) => {
    if (e.key === "Enter") {
      e.preventDefault();
      void runWsGrep();
    } else if (e.key === "Escape") {
      const box = el("#ws-grep-results");
      if (box) box.hidden = true;
      e.target.blur();
    }
  });
  el("#git-add-btn")?.addEventListener("click", async () => {
    const cmd = el("#exec-cmd");
    const details = el("#oneshot-details");
    if (details) details.open = true;
    if (cmd) cmd.value = "git add -A";
    await runExec();
    await runGit("status");
    await renderTree();
  });
  el("#git-commit-btn")?.addEventListener("click", () => {
    const cmd = el("#exec-cmd");
    const details = el("#oneshot-details");
    if (details) details.open = true;
    if (!cmd) return;
    cmd.value = 'git commit -m ""';
    cmd.focus();
    cmd.setSelectionRange(cmd.value.length - 1, cmd.value.length - 1);
  });
  el("#git-status-btn").addEventListener("click", () => runGit("status"));
  el("#git-diff-btn").addEventListener("click", () => runGit("diff"));
  el("#pair-start-btn").addEventListener("click", startPairing);
  el("#devices-refresh").addEventListener("click", refreshDevices);
  el("#rule-add-btn").addEventListener("click", addRule);
  el("#orders-refresh").addEventListener("click", pollOrdersNow);
  el("#plan-btn")?.addEventListener("click", runPlan);
  el("#build-run")?.addEventListener("click", runBuildAgent);
  el("#build-stop")?.addEventListener("click", () => {
    buildAbort = true;
    settleConfirm(false);
    invoke("exec_cancel").catch(() => {});
  });
  el("#checkpoint-restore")?.addEventListener("click", restoreCheckpoint);
  el("#exec-run").addEventListener("click", runExec);
  el("#pty-start").addEventListener("click", startPty);
  el("#pty-stop").addEventListener("click", stopPty);
  el("#ws-new-file").addEventListener("click", () => toggleNewEntryForm(false));
  el("#ws-new-dir").addEventListener("click", () => toggleNewEntryForm(true));
  el("#ws-new-confirm").addEventListener("click", confirmCreateEntry);
  el("#ws-new-name").addEventListener("keydown", (e) => {
    if (e.key === "Enter") void confirmCreateEntry();
  });
  el("#find-prev").addEventListener("click", () => findInEditor(-1));
  el("#find-next").addEventListener("click", () => findInEditor(1));
  el("#find-input").addEventListener("input", () => findInEditor(1));
  el("#find-close").addEventListener("click", () => {
    el("#editor-findbar").hidden = true;
    el("#ws-editor")?.focus();
  });
  el("#find-replace").addEventListener("click", () => {
    const editor = el("#ws-editor");
    const query = el("#find-input")?.value || "";
    const replacement = el("#replace-input")?.value || "";
    if (!editor || !query) return;
    const idx = editor.value.indexOf(query);
    if (idx < 0) {
      const c = el("#find-count");
      if (c) c.textContent = "aucun résultat";
      return;
    }
    editor.setRangeText(replacement, idx, idx + query.length, "end");
    updateEditorGutter();
    autoSaveTab();
  });
  el("#find-replace-all").addEventListener("click", () => {
    const editor = el("#ws-editor");
    const query = el("#find-input")?.value || "";
    const replacement = el("#replace-input")?.value || "";
    if (!editor || !query) return;
    const count = editor.value.split(query).length - 1;
    if (count > 0) {
      editor.value = editor.value.split(query).join(replacement);
      editor.setSelectionRange(0, 0);
      updateEditorGutter();
      autoSaveTab();
    }
    const c = el("#find-count");
    if (c) c.textContent = count > 0 ? `${count} remplacement(s)` : "aucun résultat";
  });
  el("#goto-btn").addEventListener("click", () => gotoEditorLine(el("#goto-line")?.value));
  el("#goto-line").addEventListener("keydown", (e) => {
    if (e.key === "Enter") gotoEditorLine(e.target.value);
  });
  el("#exec-cancel").addEventListener("click", () => invoke("exec_cancel").catch(() => {}));
  el("#audit-refresh").addEventListener("click", refreshAudit);
  el("#chat-send").addEventListener("click", sendChat);
  el("#chat-input").addEventListener("keydown", (e) => {
    if (e.key === "Enter" && !e.shiftKey) {
      e.preventDefault();
      sendChat();
    }
  });
  // Polling proactif : uniquement les notifications (30 s). La première
  // charge amorce l'ensemble vu sans déclencher de notification OS
  // (pas de rafale à la réouverture après plusieurs jours éteint).
  setInterval(() => { if (isConnected) refreshNotifications(true); }, 30000);
  // Ordres distants : interrogation sortante toutes les 15 s (aucun
  // port entrant sur le PC ; voir pollOrdersNow).
  setInterval(() => { if (isConnected) pollOrdersNow(); }, 15000);
  // Éditeur : numéros de ligne synchronisés + Tab = indentation.
  const editorEl = el("#ws-editor");
  editorEl.addEventListener("input", () => {
    updateEditorGutter();
    autoSaveTab();
    const tab = openTabs[activeTabIndex];
    if (tab) {
      el("#ws-file-title").textContent = `Fichier : ${tab.rel}${tab.modified ? " ● modifié — Ctrl+S pour préparer le diff" : ""}`;
    }
    if (previewOpen && isMarkdownFile(currentFileRel)) void renderPreview();
  });
  editorEl.addEventListener("scroll", () => {
    const gutter = el("#editor-gutter");
    if (gutter) gutter.scrollTop = editorEl.scrollTop;
    const hl = el("#editor-highlight");
    if (hl) {
      hl.scrollTop = editorEl.scrollTop;
      hl.scrollLeft = editorEl.scrollLeft;
    }
  });
  editorEl.addEventListener("keydown", (e) => {
    if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === "s") {
      e.preventDefault();
      void prepareWriteWithAutosave();
      return;
    }
    if (e.key === "Tab") {
      e.preventDefault();
      editorEl.setRangeText("  ", editorEl.selectionStart, editorEl.selectionEnd, "end");
      updateEditorGutter();
      const start = editorEl.selectionEnd;
      editorEl.setSelectionRange(start, start);
    }
  });
  editorEl.addEventListener("blur", () => {
    // Coloration syntaxique légère au blur
    const lang = detectLanguage(currentFileRel);
    if (lang) {
      const highlighted = highlightCode(editorEl.value, lang);
      // Note: On ne peut pas facilement mettre du HTML dans un textarea
      // On garde le texte brut, la coloration se fait dans les blocs de code du journal Build
    }
  });
  // Terminal : historique des commandes au clavier (↑/↓).
  el("#exec-cmd").addEventListener("keydown", (e) => {
    if (e.key === "ArrowUp" && execHistIdx > 0) {
      execHistIdx -= 1;
      el("#exec-cmd").value = execHistory[execHistIdx] || "";
      e.preventDefault();
    } else if (e.key === "ArrowDown" && execHistIdx >= 0 && execHistIdx < execHistory.length - 1) {
      execHistIdx += 1;
      el("#exec-cmd").value = execHistory[execHistIdx] || "";
      e.preventDefault();
    }
  });
  // Chips de tâches rapides (Plan/Build).
  document.querySelectorAll(".quick-task").forEach((chip) => {
    chip.addEventListener("click", () => {
      const taskInput = el("#build-task");
      if (!taskInput) return;
      taskInput.value = chip.dataset.task || "";
      taskInput.focus();
    });
  });
  // Restauration du dernier journal Build (confort, borné à 20 Ko).
  try {
    const saved = localStorage.getItem("axonys_last_build_log");
    if (saved) {
      const bo = el("#build-out");
      if (bo) bo.textContent = saved;
    }
  } catch {}
  renderBuildRuns();
  refreshAll();
  probe();
});
