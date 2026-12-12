package com.soleil.api;

import com.soleil.engine.SudokuEngine;
import com.soleil.engine.SudokuEngine.Difficulty;
import com.soleil.engine.SudokuEngine.HintResult;
import com.soleil.store.GameStore;
import com.soleil.store.GameStore.GameMode;
import com.soleil.store.GameStore.GameSession;
import com.soleil.store.GameStore.LeaderboardEntry;
import com.soleil.store.GameStore.SoleilRoom;
import com.soleil.util.JsonCodec;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;
import java.util.concurrent.*;

/**
 * High-concurrency Java 25 HTTP & SSE server using Virtual Threads.
 * Serves both the `/api/*` endpoints and static SPA assets (when built).
 */
public final class SoleilHttpServer {

    private final int port;
    private final SudokuEngine engine;
    private final GameStore store;
    private final Path staticRoot;
    private HttpServer server;
    private ScheduledExecutorService ticker;

    public SoleilHttpServer(int port, Path dataFile, Path staticRoot) {
        this.port = port;
        this.engine = new SudokuEngine();
        this.store = new GameStore(engine, dataFile);
        this.staticRoot = staticRoot;
    }

    public void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(port), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());

        server.createContext("/api/", this::handleApi);
        server.createContext("/", this::handleStatic);

        ticker = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "soleil-guardian-ticker");
            t.setDaemon(true);
            return t;
        });
        ticker.scheduleAtFixedRate(store::tickRooms, 300, 250, TimeUnit.MILLISECONDS);

        server.start();
    }

    public void stop() {
        if (ticker != null) ticker.shutdownNow();
        if (server != null) server.stop(0);
    }

    public int getPort() {
        return server != null ? server.getAddress().getPort() : port;
    }

    private void handleApi(HttpExchange ex) throws IOException {
        addCorsHeaders(ex);
        if ("OPTIONS".equalsIgnoreCase(ex.getRequestMethod())) {
            ex.sendResponseHeaders(204, -1);
            ex.close();
            return;
        }

        String method = ex.getRequestMethod().toUpperCase(Locale.ROOT);
        URI uri = ex.getRequestURI();
        String path = uri.getPath();
        Map<String, String> query = parseQuery(uri.getRawQuery());

        try {
            // GET /api/health
            if ("GET".equals(method) && "/api/health".equals(path)) {
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("status", "UP");
                payload.put("service", "1-2-3-Soleil Sudoku Atelier API");
                payload.put("javaVersion", Runtime.version().toString());
                payload.put("timestamp", Instant.now().toString());
                payload.put("dailyDate", LocalDate.now(ZoneOffset.UTC).toString());
                payload.put("stats", store.getGlobalStats());
                sendJson(ex, 200, payload);
                return;
            }

            // POST /api/games — Create new game session (CLASSIQUE, SOLEIL, QUOTIDIEN)
            if ("POST".equals(method) && "/api/games".equals(path)) {
                Map<String, Object> body = readJsonBody(ex);
                String modeStr = String.valueOf(body.getOrDefault("mode", "SOLEIL")).toUpperCase(Locale.ROOT);
                GameMode mode = switch (modeStr) {
                    case "CLASSIQUE", "CLASSIC" -> GameMode.CLASSIQUE;
                    case "QUOTIDIEN", "DAILY" -> GameMode.QUOTIDIEN;
                    default -> GameMode.SOLEIL;
                };
                Difficulty diff = Difficulty.fromString(String.valueOf(body.getOrDefault("difficulty", "MOYEN")));
                GameSession session = store.createSession(mode, diff);
                sendJson(ex, 201, session.toPublicMap(false));
                return;
            }

            // GET /api/games/{id}
            if ("GET".equals(method) && path.startsWith("/api/games/")) {
                String[] parts = path.split("/");
                if (parts.length == 4) {
                    String id = parts[3];
                    GameSession session = store.getSession(id).orElse(null);
                    if (session == null) {
                        sendError(ex, 404, "Session introuvable : " + id);
                        return;
                    }
                    sendJson(ex, 200, session.toPublicMap(false));
                    return;
                }
            }

            // POST /api/games/{id}/move
            if ("POST".equals(method) && path.matches("^/api/games/[^/]+/move$")) {
                String id = path.split("/")[3];
                GameSession session = store.getSession(id).orElse(null);
                if (session == null) {
                    sendError(ex, 404, "Session introuvable : " + id);
                    return;
                }
                Map<String, Object> body = readJsonBody(ex);
                int row = ((Number) body.get("row")).intValue();
                int col = ((Number) body.get("col")).intValue();
                int value = ((Number) body.get("value")).intValue();
                boolean guardianWatching = Boolean.TRUE.equals(body.get("guardianWatching"));
                long elapsed = body.get("elapsedSeconds") instanceof Number n ? n.longValue() : session.elapsedSeconds;

                Map<String, Object> res = store.applyMove(session, row, col, value, guardianWatching, elapsed);
                sendJson(ex, 200, res);
                return;
            }

            // POST /api/games/{id}/hint
            if ("POST".equals(method) && path.matches("^/api/games/[^/]+/hint$")) {
                String id = path.split("/")[3];
                GameSession session = store.getSession(id).orElse(null);
                if (session == null) {
                    sendError(ex, 404, "Session introuvable : " + id);
                    return;
                }
                Optional<HintResult> hintOpt = engine.getSmartHint(session.currentGrid, session.solutionGrid);
                if (hintOpt.isEmpty()) {
                    sendError(ex, 400, "Aucun indice disponible pour l'état actuel.");
                    return;
                }
                session.hintsUsed++;
                session.score = Math.max(0, session.score - 60);
                HintResult h = hintOpt.get();
                Map<String, Object> resp = new LinkedHashMap<>();
                resp.put("row", h.row());
                resp.put("col", h.col());
                resp.put("value", h.value());
                resp.put("technique", h.technique());
                resp.put("explanation", h.explanation());
                resp.put("score", session.score);
                resp.put("hintsUsed", session.hintsUsed);
                sendJson(ex, 200, resp);
                return;
            }

            // POST /api/sudoku/solve — Standalone custom board solver & uniqueness verifier
            if ("POST".equals(method) && "/api/sudoku/solve".equals(path)) {
                Map<String, Object> body = readJsonBody(ex);
                int[][] grid = JsonCodec.toGrid9x9(body.get("board"));
                var conflicts = engine.findConflicts(grid);
                if (!conflicts.isEmpty()) {
                    sendJson(ex, 200, Map.of(
                            "solvable", false,
                            "solutionCount", 0,
                            "conflicts", conflicts.stream().map(c -> Map.of(
                                    "row", c.row(), "col", c.col(), "reason", c.reason()
                            )).toList()
                    ));
                    return;
                }
                int count = engine.countSolutions(grid, 2);
                Optional<int[][]> solved = engine.solve(grid);
                Map<String, Object> resp = new LinkedHashMap<>();
                resp.put("solvable", solved.isPresent());
                resp.put("unique", count == 1);
                resp.put("solutionCount", count);
                solved.ifPresent(s -> resp.put("solution", s));
                sendJson(ex, 200, resp);
                return;
            }

            // POST /api/sudoku/hint — Standalone smart hint for any board
            if ("POST".equals(method) && "/api/sudoku/hint".equals(path)) {
                Map<String, Object> body = readJsonBody(ex);
                int[][] grid = JsonCodec.toGrid9x9(body.get("board"));
                Optional<HintResult> hint = engine.getSmartHint(grid, null);
                if (hint.isEmpty()) {
                    sendError(ex, 400, "Grille invalide ou déjà résolue.");
                    return;
                }
                HintResult h = hint.get();
                sendJson(ex, 200, Map.of(
                        "row", h.row(),
                        "col", h.col(),
                        "value", h.value(),
                        "technique", h.technique(),
                        "explanation", h.explanation()
                ));
                return;
            }

            // GET /api/leaderboard & POST /api/leaderboard
            if ("/api/leaderboard".equals(path)) {
                if ("GET".equals(method)) {
                    String mode = query.getOrDefault("mode", "ALL");
                    int limit = Integer.parseInt(query.getOrDefault("limit", "20"));
                    sendJson(ex, 200, Map.of("entries", store.getTopLeaderboard(mode, limit)));
                    return;
                }
                if ("POST".equals(method)) {
                    Map<String, Object> body = readJsonBody(ex);
                    LeaderboardEntry entry = store.recordScore(
                            String.valueOf(body.getOrDefault("playerName", "Voyageur Solaire")),
                            String.valueOf(body.getOrDefault("mode", "SOLEIL")),
                            String.valueOf(body.getOrDefault("difficulty", "MOYEN")),
                            body.get("score") instanceof Number n ? n.intValue() : 0,
                            body.get("elapsedSeconds") instanceof Number n ? n.longValue() : 0L,
                            body.get("mistakes") instanceof Number n ? n.intValue() : 0,
                            body.get("soleilStrikes") instanceof Number n ? n.intValue() : 0
                    );
                    sendJson(ex, 201, entry.toMap());
                    return;
                }
            }

            // POST /api/rooms — Create or join live multiplayer 1-2-3 Soleil arena room
            if ("POST".equals(method) && "/api/rooms".equals(path)) {
                Map<String, Object> body = readJsonBody(ex);
                String code = body.get("code") == null ? null : String.valueOf(body.get("code"));
                Difficulty diff = Difficulty.fromString(String.valueOf(body.getOrDefault("difficulty", "MOYEN")));
                String playerName = String.valueOf(body.getOrDefault("playerName", "Voyageur Solaire"));
                SoleilRoom room = store.createOrJoinRoom(code, diff, playerName);
                sendJson(ex, 200, room.toStateMap());
                return;
            }

            // GET /api/rooms/{code}
            if ("GET".equals(method) && path.matches("^/api/rooms/[^/]+$")) {
                String code = path.split("/")[3];
                SoleilRoom room = store.getRoom(code).orElse(null);
                if (room == null) {
                    sendError(ex, 404, "Arène introuvable : " + code);
                    return;
                }
                sendJson(ex, 200, room.toStateMap());
                return;
            }

            // POST /api/rooms/{code}/move
            if ("POST".equals(method) && path.matches("^/api/rooms/[^/]+/move$")) {
                String code = path.split("/")[3];
                SoleilRoom room = store.getRoom(code).orElse(null);
                if (room == null) {
                    sendError(ex, 404, "Arène introuvable : " + code);
                    return;
                }
                Map<String, Object> body = readJsonBody(ex);
                String playerName = String.valueOf(body.getOrDefault("playerName", "Voyageur Solaire"));
                int row = ((Number) body.get("row")).intValue();
                int col = ((Number) body.get("col")).intValue();
                int value = ((Number) body.get("value")).intValue();
                Map<String, Object> res = store.applyRoomMove(room, playerName, row, col, value);
                res.put("room", room.toStateMap());
                sendJson(ex, 200, res);
                return;
            }

            // GET /api/rooms/{code}/events — Live SSE stream for "1, 2, 3, Soleil !" Arena
            if ("GET".equals(method) && path.matches("^/api/rooms/[^/]+/events$")) {
                String code = path.split("/")[3];
                SoleilRoom room = store.getRoom(code).orElse(null);
                if (room == null) {
                    sendError(ex, 404, "Arène introuvable : " + code);
                    return;
                }
                handleSseStream(ex, room);
                return;
            }

            sendError(ex, 404, "Route API inconnue : " + method + " " + path);
        } catch (IllegalArgumentException | IllegalStateException e) {
            sendError(ex, 400, e.getMessage());
        } catch (Exception e) {
            sendError(ex, 500, "Erreur interne du serveur : " + e.getMessage());
        }
    }

    private void handleSseStream(HttpExchange ex, SoleilRoom room) throws IOException {
        ex.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
        ex.getResponseHeaders().set("Cache-Control", "no-cache");
        ex.getResponseHeaders().set("Connection", "keep-alive");
        ex.sendResponseHeaders(200, 0);

        OutputStream os = ex.getResponseBody();
        Object writeLock = new Object();

        GameStore.SseSubscriber sub = (eventName, jsonData) -> {
            synchronized (writeLock) {
                try {
                    String frame = "event: " + eventName + "\ndata: " + jsonData + "\n\n";
                    os.write(frame.getBytes(StandardCharsets.UTF_8));
                    os.flush();
                    return true;
                } catch (IOException e) {
                    return false;
                }
            }
        };

        room.subscribers.add(sub);
        // Immediately push initial state
        sub.sendEvent("room_state", JsonCodec.stringify(room.toStateMap()));

        // Keep virtual thread alive with periodic heartbeats until client disconnects
        try {
            while (!Thread.currentThread().isInterrupted()) {
                Thread.sleep(15_000);
                synchronized (writeLock) {
                    os.write(": heartbeat\n\n".getBytes(StandardCharsets.UTF_8));
                    os.flush();
                }
            }
        } catch (IOException | InterruptedException ignored) {
        } finally {
            room.subscribers.remove(sub);
            try {
                os.close();
            } catch (IOException ignored) {
            }
            ex.close();
        }
    }

    private void handleStatic(HttpExchange ex) throws IOException {
        if (staticRoot == null || !Files.isDirectory(staticRoot)) {
            sendJson(ex, 200, Map.of(
                    "service", "1-2-3-Soleil Java 25 API",
                    "message", "Backend operational. Use /api/health or launch the Vite frontend."
            ));
            return;
        }
        String reqPath = ex.getRequestURI().getPath();
        if (reqPath.equals("/") || reqPath.isBlank()) {
            reqPath = "/index.html";
        }
        Path candidate = staticRoot.resolve(reqPath.substring(1)).normalize();
        if (!candidate.startsWith(staticRoot) || !Files.isRegularFile(candidate)) {
            // SPA client-side routing fallback
            candidate = staticRoot.resolve("index.html");
        }
        if (!Files.isRegularFile(candidate)) {
            sendError(ex, 404, "Fichier introuvable");
            return;
        }
        String mime = guessContentType(candidate.getFileName().toString());
        byte[] bytes = Files.readAllBytes(candidate);
        ex.getResponseHeaders().set("Content-Type", mime);
        ex.sendResponseHeaders(200, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }

    private String guessContentType(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".html")) return "text/html; charset=utf-8";
        if (lower.endsWith(".css")) return "text/css; charset=utf-8";
        if (lower.endsWith(".js")) return "application/javascript; charset=utf-8";
        if (lower.endsWith(".svg")) return "image/svg+xml";
        if (lower.endsWith(".json")) return "application/json; charset=utf-8";
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".ico")) return "image/x-icon";
        return "application/octet-stream";
    }

    private void addCorsHeaders(HttpExchange ex) {
        ex.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        ex.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, PUT, DELETE, OPTIONS");
        ex.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type, Accept");
    }

    private Map<String, Object> readJsonBody(HttpExchange ex) throws IOException {
        String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        if (body.isBlank()) return Map.of();
        return JsonCodec.parseObject(body);
    }

    private Map<String, String> parseQuery(String rawQuery) {
        Map<String, String> map = new LinkedHashMap<>();
        if (rawQuery == null || rawQuery.isBlank()) return map;
        for (String pair : rawQuery.split("&")) {
            int idx = pair.indexOf('=');
            if (idx > 0) {
                String k = URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8);
                String v = URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8);
                map.put(k, v);
            }
        }
        return map;
    }

    private void sendJson(HttpExchange ex, int status, Object data) throws IOException {
        byte[] bytes = JsonCodec.stringify(data).getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }

    private void sendError(HttpExchange ex, int status, String message) throws IOException {
        sendJson(ex, status, Map.of("error", message, "status", status));
    }
}
