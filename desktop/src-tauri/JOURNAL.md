
## 2026-12-22 — Progression visible de la recherche web desktop

- Diagnostic : `/chat/stream` émet `tool_use`/`tool_done`, mais `chat_send` Rust ne relayait à l’UI que les chunks et erreurs. La recherche pouvait donc durer sous l’étiquette générique « Réflexion… » sans montrer son activité.
- `desktop/src-tauri/src/lib.rs` : relaie sous forme d’événements JSON les chunks, outils, fin d’outil et erreur SSE.
- `desktop/src/main.js` : annonce « Recherche web », « Recherche web approfondie » ou « Lecture d’une page web », puis revient à « Réflexion » ; les erreurs SSE deviennent visibles dans la bulle.
- `PLAN.md` et l’audit visuel : item 15 et constat du comportement mis à jour. Release Tauri à reconstruire.
