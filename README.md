# 1, 2, 3, Soleil ! — Atelier Sudoku & Arène Solaire

Application **Full-Stack** (Moteur **Java 25** à threads virtuels + Interface **React 19 & TypeScript**) qui fusionne l'exigence déductive du **Sudoku à solution unique** avec la mécanique de tension du jeu traditionnel **« 1, 2, 3, Soleil ! »**.

L'édition console historique (`SudokuConsole.java`) est également préservée et enrichie (génération à solution unique garantie, indices logiques, historique d'annulation et niveau *Solaire*).

---

## Fonctionnalités majeures

### Moteur & Backend Java 25 (`backend/`)
- **Génération à solution unique garantie** : solveur par masques binaires (*bitmask backtracking* + heuristique *Minimum Remaining Values*) vérifiant qu'aucune grille générée n'admet plus d'une solution, sur 4 paliers (`FACILE`, `MOYEN`, `DIFFICILE`, `SOLAIRE`).
- **Défi Quotidien déterministe** : graine cryptographique dérivée de la date UTC pour offrir la même grille quotidienne à tous les joueurs.
- **Solveur pédagogique humain (`/api/games/{id}/hint` & `/api/sudoku/hint`)** : explique la prochaine étape logique en français (*Singleton Nu*, *Singleton Caché Ligne/Colonne/Cadran*, *Élimination par Paire Nue*, détection d'erreur).
- **Arène Multijoueur Temps Réel via SSE (`/api/rooms/{code}/events`)** : synchronisation en direct par *Server-Sent Events* sur Virtual Threads Java 25. Le serveur orchestre le Gardien (`COUNTING` -> `WARNING` -> `WATCHING`). Tout joueur qui pose un chiffre pendant **SOLEIL !** voit son curseur pétrifié pendant 4,5 secondes.
- **Persistance atomique du Palmarès** : sauvegarde JSON transactionnelle sur disque sans dépendance lourde externe.

### Frontend React 19 + TypeScript (`frontend/`)
- **Identité visuelle « Atelier de Cadran Solaire & Faïence Provençale »** : typographie *Fraunces* & *Plus Jakarta Sans*, thème clair (*Chaux solaire*) et sombre (*Crépuscule d'indigo*) via CSS `color-scheme` + `light-dark()` sans flash au chargement.
- **4 espaces complets** :
  1. **Jouer** : modes *1, 2, 3, Soleil !*, *Classique* et *Quotidien*, notes au crayon, annuler/rétablir illimité, indices expliqués, synthèse sonore Web Audio.
  2. **Arène Direct** : création et connexion à des salons multijoueurs `SOL-XXXX` synchronisés par SSE.
  3. **Solveur & Analyse** : studio permettant de saisir n'importe quelle grille externe, vérifier l'unicité de sa solution ou demander une déduction pas à pas.
  4. **Palmarès** : classement filtrable par mode de jeu.
- **Résilience hors-ligne automatique** : si le serveur Java n'est pas lancé, l'interface bascule de façon transparente sur son moteur TypeScript embarqué.
- **Accessibilité soignée** : navigation spatiale 2D au clavier sur la grille `role="grid"` (*roving tabindex*), modales `<dialog>` natives et annonces `aria-live`.

---

## Architecture du dépôt

```text
1-2-3-soleil/
├── SudokuConsole.java               # Édition console interactive enrichie (rétrocompatible)
├── backend/
│   └── src/
│       ├── main/java/com/soleil/
│       │   ├── SoleilServerMain.java      # Point d'entrée serveur HTTP/SSE + SPA
│       │   ├── api/SoleilHttpServer.java  # Routes REST & flux Server-Sent Events
│       │   ├── engine/SudokuEngine.java   # Générateur unique, solveur bitmask & indices humains
│       │   ├── store/GameStore.java       # Sessions, salons multijoueurs & palmarès persisté
│       │   └── util/JsonCodec.java        # Parseur/sérialiseur JSON RFC 8259 zéro-dépendance
│       └── test/java/com/soleil/
│           └── BackendTestRunner.java     # Suite de 23 tests unitaires & d'intégration HTTP
├── frontend/
│   ├── index.html
│   ├── package.json
│   └── src/
│       ├── App.tsx                  # Espace de jeu principal, modales natives & réglages
│       ├── api.ts                   # Client REST + SSE avec bascule hors-ligne
│       ├── offlineEngine.ts         # Moteur Sudoku TypeScript autonome de secours
│       ├── sound.ts                 # Synthétiseur acoustique Web Audio sans fichiers externes
│       ├── styles.css               # Design system Cadran Solaire & tokens light-dark()
│       └── components/
│           ├── SudokuBoard.tsx      # Grille 9x9 accessible avec navigation spatiale clavier
│           ├── SunGuardianDial.tsx  # Cadran animé du Gardien « 1, 2, 3, Soleil ! »
│           ├── ArenaView.tsx        # Salon multijoueur temps réel (SSE)
│           ├── SolverStudioView.tsx # Studio d'analyse et de résolution sur mesure
│           └── LeaderboardView.tsx  # Tableau du palmarès solaire
├── scripts/
│   ├── start.ps1                    # Compilation, tests et lancement unifié (Windows PowerShell)
│   └── start.sh                     # Compilation, tests et lancement unifié (Linux / macOS)
├── Dockerfile                       # Build multi-stage Node 24 + Eclipse Temurin Java 25
├── docker-compose.yml               # Déploiement conteneurisé en une commande
└── .github/workflows/ci.yml         # Intégration continue GitHub Actions (Java 25 + React)
```

---

## Démarrage rapide

### Option 1 — Lancement Full-Stack en une commande (recommandé)

**Sous Windows (PowerShell) :**
```powershell
.\scripts\start.ps1
```

**Sous Linux / macOS :**
```bash
chmod +x scripts/start.sh
./scripts/start.sh
```
Le script compile le serveur Java 25, exécute les 23 tests automatisés, construit le bundle React s'il est absent, puis sert l'application complète (API + interface web) sur **`http://localhost:8080`**.

---

### Option 2 — Mode Développement (Hot-Reload Vite + API Java)

1. **Terminal 1 — Serveur API Java 25 (port 8080) :**
   ```bash
   mkdir -p backend/out/classes
   javac -encoding UTF-8 -d backend/out/classes $(find backend/src -name "*.java")
   java -cp backend/out/classes com.soleil.SoleilServerMain --port 8080
   ```
2. **Terminal 2 — Serveur Vite React (port 5173 avec proxy `/api` vers `8080`) :**
   ```bash
   cd frontend
   npm install
   npm run dev
   ```
   Ouvrez ensuite **`http://localhost:5173`**.

---

### Option 3 — Édition Console Java classique

```bash
javac -encoding UTF-8 SudokuConsole.java
java SudokuConsole
```

---

### Option 4 — Docker

```bash
docker compose up --build
```
Rendez-vous sur **`http://localhost:8080`**.

---

## Référence API REST & SSE

| Méthode | Route | Description |
| :--- | :--- | :--- |
| `GET` | `/api/health` | État du serveur, version Java, date du défi quotidien et statistiques globales |
| `POST` | `/api/games` | Crée une session (`SOLEIL`, `CLASSIQUE`, `QUOTIDIEN`) avec difficulté (`FACILE`, `MOYEN`, `DIFFICILE`, `SOLAIRE`) |
| `GET` | `/api/games/{id}` | Récupère l'état courant d'une partie |
| `POST` | `/api/games/{id}/move` | Joue un chiffre et vérifie la pénalité du Gardien `guardianWatching` |
| `POST` | `/api/games/{id}/hint` | Calcule le prochain indice pédagogique humain |
| `POST` | `/api/sudoku/solve` | Résout une grille 9×9 arbitraire et vérifie l'unicité de la solution |
| `POST` | `/api/sudoku/hint` | Donne la prochaine déduction logique sur une grille personnalisée |
| `GET` | `/api/leaderboard` | Liste les meilleurs scores (`?mode=SOLEIL&limit=20`) |
| `POST` | `/api/leaderboard` | Enregistre un score terminé sur disque |
| `POST` | `/api/rooms` | Crée ou rejoint un salon multijoueur `SOL-XXXX` |
| `POST` | `/api/rooms/{code}/move` | Pose un chiffre sur la grille partagée de l'arène |
| `GET` | `/api/rooms/{code}/events` | Flux temps réel **Server-Sent Events** (`room_state`, `guardian_phase`, `player_caught`) |
