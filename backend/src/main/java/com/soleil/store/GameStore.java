package com.soleil.store;

import com.soleil.engine.SudokuEngine;
import com.soleil.engine.SudokuEngine.Difficulty;
import com.soleil.engine.SudokuEngine.GeneratedPuzzle;
import com.soleil.util.JsonCodec;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Thread-safe game session, leaderboard, and multiplayer "1-2-3 Soleil" room store
 * with atomic JSON file persistence on disk.
 */
public final class GameStore {

    public enum GameMode {
        CLASSIQUE,
        SOLEIL,
        QUOTIDIEN
    }

    public static final class GameSession {
        public final String id;
        public final GameMode mode;
        public final Difficulty difficulty;
        public final int[][] initialGrid;
        public final int[][] currentGrid;
        public final int[][] solutionGrid;
        public final long seed;
        public final String createdAt;
        public int movesCount;
        public int mistakes;
        public int hintsUsed;
        public int soleilStrikes; // Caught moving while Guardian watches!
        public int score;
        public boolean completed;
        public long elapsedSeconds;

        public GameSession(
                String id,
                GameMode mode,
                GeneratedPuzzle generated
        ) {
            this.id = id;
            this.mode = mode;
            this.difficulty = generated.difficulty();
            this.initialGrid = SudokuEngine.copyGrid(generated.puzzle());
            this.currentGrid = SudokuEngine.copyGrid(generated.puzzle());
            this.solutionGrid = SudokuEngine.copyGrid(generated.solution());
            this.seed = generated.seed();
            this.createdAt = Instant.now().toString();
            this.score = generated.difficulty().baseScore;
        }

        public Map<String, Object> toPublicMap(boolean revealSolution) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", id);
            m.put("mode", mode.name());
            m.put("difficulty", difficulty.name());
            m.put("difficultyLabel", difficulty.label);
            m.put("initialGrid", initialGrid);
            m.put("currentGrid", currentGrid);
            if (revealSolution || completed) {
                m.put("solutionGrid", solutionGrid);
            }
            m.put("movesCount", movesCount);
            m.put("mistakes", mistakes);
            m.put("hintsUsed", hintsUsed);
            m.put("soleilStrikes", soleilStrikes);
            m.put("score", score);
            m.put("completed", completed);
            m.put("elapsedSeconds", elapsedSeconds);
            m.put("createdAt", createdAt);
            return m;
        }
    }

    public record LeaderboardEntry(
            String id,
            String playerName,
            String mode,
            String difficulty,
            int score,
            long elapsedSeconds,
            int mistakes,
            int soleilStrikes,
            String completedAt
    ) {
        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", id);
            m.put("playerName", playerName);
            m.put("mode", mode);
            m.put("difficulty", difficulty);
            m.put("score", score);
            m.put("elapsedSeconds", elapsedSeconds);
            m.put("mistakes", mistakes);
            m.put("soleilStrikes", soleilStrikes);
            m.put("completedAt", completedAt);
            return m;
        }
    }

    /**
     * Live Co-op / Competitive "1, 2, 3, Soleil !" Arena Room with Server-Sent Events (SSE) listeners.
     */
    public static final class SoleilRoom {
        public final String code;
        public final Difficulty difficulty;
        public final int[][] initialGrid;
        public final int[][] sharedGrid;
        public final int[][] solutionGrid;
        public final Map<String, PlayerState> players = new ConcurrentHashMap<>();
        public final List<SseSubscriber> subscribers = new CopyOnWriteArrayList<>();
        public volatile String guardianPhase = "COUNTING"; // COUNTING ("1... 2... 3..."), WARNING, WATCHING ("SOLEIL !")
        public volatile String chantText = "1... 2... 3...";
        public volatile long phaseEndsAtMs = System.currentTimeMillis() + 5000;
        public volatile boolean completed = false;
        public final long createdAtMs = System.currentTimeMillis();

        public SoleilRoom(String code, GeneratedPuzzle puzzle) {
            this.code = code;
            this.difficulty = puzzle.difficulty();
            this.initialGrid = SudokuEngine.copyGrid(puzzle.puzzle());
            this.sharedGrid = SudokuEngine.copyGrid(puzzle.puzzle());
            this.solutionGrid = SudokuEngine.copyGrid(puzzle.solution());
        }

        public Map<String, Object> toStateMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", code);
            m.put("difficulty", difficulty.name());
            m.put("initialGrid", initialGrid);
            m.put("sharedGrid", sharedGrid);
            m.put("guardianPhase", guardianPhase);
            m.put("chantText", chantText);
            m.put("phaseRemainingMs", Math.max(0L, phaseEndsAtMs - System.currentTimeMillis()));
            m.put("completed", completed);
            List<Map<String, Object>> playerList = players.values().stream()
                    .sorted(Comparator.comparingInt((PlayerState p) -> p.score).reversed())
                    .map(PlayerState::toMap)
                    .toList();
            m.put("players", playerList);
            return m;
        }
    }

    public static final class PlayerState {
        public final String playerName;
        public int score = 0;
        public int cellsSolved = 0;
        public int strikes = 0;
        public long frozenUntilMs = 0;
        public int cursorRow = 4;
        public int cursorCol = 4;

        public PlayerState(String playerName) {
            this.playerName = playerName;
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("playerName", playerName);
            m.put("score", score);
            m.put("cellsSolved", cellsSolved);
            m.put("strikes", strikes);
            m.put("frozenRemainingMs", Math.max(0L, frozenUntilMs - System.currentTimeMillis()));
            m.put("cursorRow", cursorRow);
            m.put("cursorCol", cursorCol);
            return m;
        }
    }

    @FunctionalInterface
    public interface SseSubscriber {
        boolean sendEvent(String eventName, String jsonData);
    }

    private final SudokuEngine engine;
    private final Path storagePath;
    private final Map<String, GameSession> sessions = new ConcurrentHashMap<>();
    private final Map<String, SoleilRoom> rooms = new ConcurrentHashMap<>();
    private final List<LeaderboardEntry> leaderboard = new CopyOnWriteArrayList<>();

    public GameStore(SudokuEngine engine, Path storagePath) {
        this.engine = engine;
        this.storagePath = storagePath;
        loadLeaderboardFromDisk();
    }

    public GameSession createSession(GameMode mode, Difficulty difficulty) {
        String id = UUID.randomUUID().toString().substring(0, 12);
        GeneratedPuzzle puzzle;
        if (mode == GameMode.QUOTIDIEN) {
            String today = LocalDate.now(ZoneOffset.UTC).toString();
            puzzle = engine.generateDaily(today, difficulty);
        } else {
            puzzle = engine.generate(difficulty, System.nanoTime() ^ UUID.randomUUID().getMostSignificantBits());
        }
        GameSession session = new GameSession(id, mode, puzzle);
        sessions.put(id, session);
        return session;
    }

    public Optional<GameSession> getSession(String id) {
        return Optional.ofNullable(sessions.get(id));
    }

    public synchronized Map<String, Object> applyMove(
            GameSession session,
            int row,
            int col,
            int value,
            boolean guardianWatching,
            long elapsedSeconds
    ) {
        if (session.completed) {
            throw new IllegalStateException("La partie est déjà terminée.");
        }
        if (row < 0 || row >= 9 || col < 0 || col >= 9 || value < 0 || value > 9) {
            throw new IllegalArgumentException("Coordonnées ou valeur hors limites [0-9].");
        }
        if (session.initialGrid[row][col] != 0) {
            throw new IllegalArgumentException("Impossible de modifier un indice initial gravé dans la pierre.");
        }

        session.elapsedSeconds = Math.max(session.elapsedSeconds, elapsedSeconds);
        Map<String, Object> result = new LinkedHashMap<>();

        // 1-2-3 Soleil Penalty Check!
        if (session.mode == GameMode.SOLEIL && guardianWatching) {
            session.soleilStrikes++;
            session.score = Math.max(0, session.score - 120);
            // Burn away one previously filled player cell as Sun Guardian penalty!
            int[] burned = burnRandomPlayerCell(session);
            result.put("caughtBySoleil", true);
            result.put("burnedCell", burned);
            result.put("message", "SOLEIL ! Le Gardien vous a vu bouger en plein midi !");
            result.put("session", session.toPublicMap(false));
            return result;
        }

        result.put("caughtBySoleil", false);

        if (value == 0) {
            session.currentGrid[row][col] = 0;
            session.movesCount++;
            result.put("valid", true);
            result.put("correct", true);
            result.put("session", session.toPublicMap(false));
            return result;
        }

        boolean matchesSolution = session.solutionGrid[row][col] == value;
        boolean ruleConsistent = engine.isValidPlacement(session.currentGrid, row, col, value);

        session.movesCount++;
        if (!matchesSolution) {
            session.mistakes++;
            session.score = Math.max(0, session.score - 45);
            session.currentGrid[row][col] = value; // Place it so player sees conflict or can undo
            result.put("valid", ruleConsistent);
            result.put("correct", false);
            result.put("message", ruleConsistent
                    ? "Ce chiffre ne mène pas à l'unique solution solaire."
                    : "Conflit direct sur la ligne, la colonne ou le cadran 3×3.");
        } else {
            boolean wasEmpty = session.currentGrid[row][col] != value;
            session.currentGrid[row][col] = value;
            if (wasEmpty) {
                int bonus = session.mode == GameMode.SOLEIL ? 35 : 20;
                session.score += bonus;
            }
            result.put("valid", true);
            result.put("correct", true);
        }

        if (Arrays.deepEquals(session.currentGrid, session.solutionGrid)) {
            session.completed = true;
            int timeBonus = (int) Math.max(0, 600 - session.elapsedSeconds) / 2;
            int cleanBonus = (session.mistakes == 0 && session.soleilStrikes == 0) ? 250 : 0;
            session.score += timeBonus + cleanBonus;
            result.put("victory", true);
        } else {
            result.put("victory", false);
        }

        result.put("conflicts", engine.findConflicts(session.currentGrid).stream().map(c -> Map.of(
                "row", c.row(),
                "col", c.col(),
                "reason", c.reason()
        )).toList());
        result.put("session", session.toPublicMap(false));
        return result;
    }

    private int[] burnRandomPlayerCell(GameSession session) {
        List<int[]> filledByPlayer = new ArrayList<>();
        for (int r = 0; r < 9; r++) {
            for (int c = 0; c < 9; c++) {
                if (session.initialGrid[r][c] == 0 && session.currentGrid[r][c] != 0) {
                    filledByPlayer.add(new int[]{r, c});
                }
            }
        }
        if (filledByPlayer.isEmpty()) return null;
        int[] target = filledByPlayer.get(new Random().nextInt(filledByPlayer.size()));
        session.currentGrid[target[0]][target[1]] = 0;
        return target;
    }

    public SoleilRoom createOrJoinRoom(String requestedCode, Difficulty difficulty, String playerName) {
        String code = (requestedCode == null || requestedCode.isBlank())
                ? generateRoomCode()
                : requestedCode.trim().toUpperCase(Locale.ROOT);

        SoleilRoom room = rooms.computeIfAbsent(code, k -> {
            GeneratedPuzzle p = engine.generate(difficulty, System.nanoTime() ^ k.hashCode());
            return new SoleilRoom(k, p);
        });
        String cleanName = sanitizeName(playerName);
        room.players.computeIfAbsent(cleanName, PlayerState::new);
        broadcastRoomState(room, "room_state");
        return room;
    }

    public Optional<SoleilRoom> getRoom(String code) {
        if (code == null) return Optional.empty();
        return Optional.ofNullable(rooms.get(code.trim().toUpperCase(Locale.ROOT)));
    }

    public synchronized Map<String, Object> applyRoomMove(
            SoleilRoom room,
            String playerName,
            int row,
            int col,
            int value
    ) {
        String cleanName = sanitizeName(playerName);
        PlayerState player = room.players.computeIfAbsent(cleanName, PlayerState::new);
        long now = System.currentTimeMillis();

        Map<String, Object> res = new LinkedHashMap<>();
        if (room.completed) {
            res.put("accepted", false);
            res.put("reason", "La grille de l'arène est déjà complétée !");
            return res;
        }
        if (now < player.frozenUntilMs) {
            res.put("accepted", false);
            res.put("frozen", true);
            res.put("reason", "Vous êtes pétrifié par le Soleil pendant encore "
                    + ((player.frozenUntilMs - now) / 1000 + 1) + "s !");
            return res;
        }

        player.cursorRow = row;
        player.cursorCol = col;

        // Check if Guardian is currently WATCHING ("SOLEIL !")
        if ("WATCHING".equals(room.guardianPhase)) {
            player.strikes++;
            player.score = Math.max(0, player.score - 100);
            player.frozenUntilMs = now + 4500; // 4.5s freeze penalty
            res.put("accepted", false);
            res.put("caughtBySoleil", true);
            res.put("reason", "SOLEIL ! Vous avez bougé sous le regard du Gardien (pétrifié 4.5s) !");
            broadcastRoomState(room, "player_caught");
            return res;
        }

        if (room.initialGrid[row][col] != 0) {
            res.put("accepted", false);
            res.put("reason", "Case initiale verrouillée.");
            return res;
        }

        if (value == 0) {
            room.sharedGrid[row][col] = 0;
            res.put("accepted", true);
            broadcastRoomState(room, "room_state");
            return res;
        }

        if (room.solutionGrid[row][col] == value) {
            if (room.sharedGrid[row][col] != value) {
                room.sharedGrid[row][col] = value;
                player.cellsSolved++;
                player.score += 50;
            }
            if (Arrays.deepEquals(room.sharedGrid, room.solutionGrid)) {
                room.completed = true;
                player.score += 150;
            }
            res.put("accepted", true);
            res.put("correct", true);
            broadcastRoomState(room, "room_state");
        } else {
            player.score = Math.max(0, player.score - 25);
            res.put("accepted", true);
            res.put("correct", false);
            res.put("reason", "Chiffre incorrect (-25 pts).");
            broadcastRoomState(room, "room_state");
        }
        return res;
    }

    /**
     * Advances the "1... 2... 3... SOLEIL !" state machine across all active arena rooms.
     */
    public void tickRooms() {
        long now = System.currentTimeMillis();
        Random rng = new Random();
        for (SoleilRoom room : rooms.values()) {
            if (room.completed) continue;
            if (now >= room.phaseEndsAtMs) {
                switch (room.guardianPhase) {
                    case "COUNTING" -> {
                        room.guardianPhase = "WARNING";
                        room.chantText = "1... 2... 3...";
                        room.phaseEndsAtMs = now + 1100 + rng.nextInt(700);
                    }
                    case "WARNING" -> {
                        room.guardianPhase = "WATCHING";
                        room.chantText = "SOLEIL !";
                        room.phaseEndsAtMs = now + 2200 + rng.nextInt(1400);
                    }
                    default -> {
                        room.guardianPhase = "COUNTING";
                        room.chantText = "1... 2...";
                        room.phaseEndsAtMs = now + 3800 + rng.nextInt(2600);
                    }
                }
                broadcastRoomState(room, "guardian_phase");
            }
        }
    }

    public void broadcastRoomState(SoleilRoom room, String eventType) {
        String payload = JsonCodec.stringify(room.toStateMap());
        room.subscribers.removeIf(sub -> !sub.sendEvent(eventType, payload));
    }

    public LeaderboardEntry recordScore(
            String playerName,
            String mode,
            String difficulty,
            int score,
            long elapsedSeconds,
            int mistakes,
            int soleilStrikes
    ) {
        LeaderboardEntry entry = new LeaderboardEntry(
                UUID.randomUUID().toString().substring(0, 8),
                sanitizeName(playerName),
                mode == null ? "CLASSIQUE" : mode.toUpperCase(Locale.ROOT),
                Difficulty.fromString(difficulty).name(),
                Math.max(0, score),
                Math.max(0, elapsedSeconds),
                Math.max(0, mistakes),
                Math.max(0, soleilStrikes),
                Instant.now().toString()
        );
        leaderboard.add(entry);
        persistLeaderboardToDisk();
        return entry;
    }

    public List<Map<String, Object>> getTopLeaderboard(String modeFilter, int limit) {
        return leaderboard.stream()
                .filter(e -> modeFilter == null || modeFilter.isBlank() || "ALL".equalsIgnoreCase(modeFilter)
                        || e.mode().equalsIgnoreCase(modeFilter))
                .sorted(Comparator.comparingInt(LeaderboardEntry::score).reversed()
                        .thenComparingLong(LeaderboardEntry::elapsedSeconds))
                .limit(Math.max(1, Math.min(limit, 50)))
                .map(LeaderboardEntry::toMap)
                .toList();
    }

    public Map<String, Object> getGlobalStats() {
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("activeSessions", sessions.size());
        stats.put("activeRooms", rooms.size());
        stats.put("totalCompletedGames", leaderboard.size());
        int high = leaderboard.stream().mapToInt(LeaderboardEntry::score).max().orElse(0);
        stats.put("highestScore", high);
        return stats;
    }

    private String generateRoomCode() {
        String chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        Random r = new Random();
        StringBuilder sb = new StringBuilder("SOL-");
        for (int i = 0; i < 4; i++) {
            sb.append(chars.charAt(r.nextInt(chars.length())));
        }
        return sb.toString();
    }

    private String sanitizeName(String raw) {
        if (raw == null || raw.isBlank()) return "Voyageur Solaire";
        String trimmed = raw.trim();
        return trimmed.length() > 24 ? trimmed.substring(0, 24) : trimmed;
    }

    @SuppressWarnings("unchecked")
    private void loadLeaderboardFromDisk() {
        if (storagePath == null || !Files.exists(storagePath)) {
            seedInitialLeaderboard();
            return;
        }
        try {
            String raw = Files.readString(storagePath, StandardCharsets.UTF_8);
            Object parsed = JsonCodec.parse(raw);
            if (parsed instanceof List<?> items) {
                for (Object item : items) {
                    if (item instanceof Map<?, ?> m) {
                        Map<String, Object> map = (Map<String, Object>) m;
                        leaderboard.add(new LeaderboardEntry(
                                String.valueOf(map.getOrDefault("id", "seed")),
                                String.valueOf(map.getOrDefault("playerName", "Anonyme")),
                                String.valueOf(map.getOrDefault("mode", "SOLEIL")),
                                String.valueOf(map.getOrDefault("difficulty", "MOYEN")),
                                ((Number) map.getOrDefault("score", 500)).intValue(),
                                ((Number) map.getOrDefault("elapsedSeconds", 180)).longValue(),
                                ((Number) map.getOrDefault("mistakes", 0)).intValue(),
                                ((Number) map.getOrDefault("soleilStrikes", 0)).intValue(),
                                String.valueOf(map.getOrDefault("completedAt", Instant.now().toString()))
                        ));
                    }
                }
            }
        } catch (Exception ignored) {
            seedInitialLeaderboard();
        }
    }

    private void seedInitialLeaderboard() {
        leaderboard.add(new LeaderboardEntry("sol-01", "Camille d'Arles", "SOLEIL", "DIFFICILE", 1420, 195, 0, 0, "2026-12-10T14:20:00Z"));
        leaderboard.add(new LeaderboardEntry("sol-02", "Maître Cadran", "QUOTIDIEN", "SOLAIRE", 1680, 240, 0, 0, "2026-12-11T09:15:00Z"));
        leaderboard.add(new LeaderboardEntry("sol-03", "Léo Mistral", "SOLEIL", "MOYEN", 980, 142, 1, 0, "2026-12-11T18:40:00Z"));
        leaderboard.add(new LeaderboardEntry("sol-04", "Inès Héliodore", "CLASSIQUE", "FACILE", 710, 98, 0, 0, "2026-12-12T08:05:00Z"));
        persistLeaderboardToDisk();
    }

    private synchronized void persistLeaderboardToDisk() {
        if (storagePath == null) return;
        try {
            if (storagePath.getParent() != null) {
                Files.createDirectories(storagePath.getParent());
            }
            List<Map<String, Object>> serialized = leaderboard.stream().map(LeaderboardEntry::toMap).toList();
            Path tmp = storagePath.resolveSibling(storagePath.getFileName() + ".tmp");
            Files.writeString(tmp, JsonCodec.stringify(serialized), StandardCharsets.UTF_8);
            Files.move(tmp, storagePath, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ignored) {
        }
    }
}
