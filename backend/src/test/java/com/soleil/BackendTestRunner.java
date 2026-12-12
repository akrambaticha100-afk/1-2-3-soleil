package com.soleil;

import com.soleil.api.SoleilHttpServer;
import com.soleil.engine.SudokuEngine;
import com.soleil.engine.SudokuEngine.Difficulty;
import com.soleil.engine.SudokuEngine.GeneratedPuzzle;
import com.soleil.engine.SudokuEngine.HintResult;
import com.soleil.util.JsonCodec;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

/**
 * Self-contained unit & HTTP integration test suite for the Java 25 Backend.
 * Exits with code 0 when all assertions pass, non-zero otherwise.
 */
public final class BackendTestRunner {

    private static int passed = 0;
    private static int failed = 0;

    public static void main(String[] args) throws Exception {
        System.out.println("Running 1-2-3-Soleil Java 25 Backend Test Suite...\n");

        testUniqueGenerationAcrossDifficulties();
        testDailyDeterministicPuzzle();
        testSmartHintsAndConflictDetection();
        testJsonCodecRoundTrip();
        testHttpEndpointsAndSoleilPenalty();

        System.out.printf("%nResults: %d passed, %d failed.%n", passed, failed);
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static void testUniqueGenerationAcrossDifficulties() {
        SudokuEngine engine = new SudokuEngine();
        for (Difficulty diff : Difficulty.values()) {
            GeneratedPuzzle gp = engine.generate(diff, 42L + diff.ordinal());
            assertTrue("Solution is solved for " + diff, engine.isSolved(gp.solution()));
            int solCount = engine.countSolutions(gp.puzzle(), 2);
            assertEquals("Unique solution guaranteed for " + diff, 1, solCount);
        }
    }

    private static void testDailyDeterministicPuzzle() {
        SudokuEngine engine = new SudokuEngine();
        GeneratedPuzzle d1 = engine.generateDaily("2026-12-12", Difficulty.MOYEN);
        GeneratedPuzzle d2 = engine.generateDaily("2026-12-12", Difficulty.MOYEN);
        for (int r = 0; r < 9; r++) {
            for (int c = 0; c < 9; c++) {
                if (d1.puzzle()[r][c] != d2.puzzle()[r][c]) {
                    fail("Daily puzzle mismatch at " + r + "," + c);
                    return;
                }
            }
        }
        pass("Daily deterministic seed yields identical puzzle for same ISO date");
    }

    private static void testSmartHintsAndConflictDetection() {
        SudokuEngine engine = new SudokuEngine();
        GeneratedPuzzle gp = engine.generate(Difficulty.FACILE, 12345L);
        Optional<HintResult> hint = engine.getSmartHint(gp.puzzle(), gp.solution());
        assertTrue("Smart hint returned for generated puzzle", hint.isPresent());
        HintResult h = hint.get();
        assertEquals("Hint matches true solution cell", gp.solution()[h.row()][h.col()], h.value());

        // Inject deliberate duplicate conflict
        int[][] bad = SudokuEngine.copyGrid(gp.solution());
        bad[0][0] = bad[0][1];
        assertTrue("Conflict detector catches duplicate in row", !engine.findConflicts(bad).isEmpty());
    }

    private static void testJsonCodecRoundTrip() {
        int[][] sample = new int[9][9];
        sample[4][4] = 7;
        String json = JsonCodec.stringify(Map.of("title", "1, 2, 3, Soleil !", "board", sample, "ok", true));
        Map<String, Object> parsed = JsonCodec.parseObject(json);
        assertEquals("JSON string round-trip", "1, 2, 3, Soleil !", parsed.get("title"));
        int[][] restored = JsonCodec.toGrid9x9(parsed.get("board"));
        assertEquals("JSON 9x9 grid round-trip", 7, restored[4][4]);
    }

    private static void testHttpEndpointsAndSoleilPenalty() throws Exception {
        Path tmpLeaderboard = Files.createTempFile("soleil-lb-", ".json");
        Files.deleteIfExists(tmpLeaderboard);

        SoleilHttpServer server = new SoleilHttpServer(0, tmpLeaderboard, null);
        server.start();
        int port = server.getPort();
        HttpClient client = HttpClient.newHttpClient();

        try {
            // 1. Health endpoint
            HttpResponse<String> health = client.send(
                    HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/health")).GET().build(),
                    HttpResponse.BodyHandlers.ofString()
            );
            assertEquals("GET /api/health returns 200", 200, health.statusCode());
            Map<String, Object> healthJson = JsonCodec.parseObject(health.body());
            assertEquals("Health status is UP", "UP", healthJson.get("status"));

            // 2. Create SOLEIL game
            HttpResponse<String> created = client.send(
                    HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/games"))
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString("{\"mode\":\"SOLEIL\",\"difficulty\":\"FACILE\"}"))
                            .build(),
                    HttpResponse.BodyHandlers.ofString()
            );
            assertEquals("POST /api/games returns 201", 201, created.statusCode());
            Map<String, Object> game = JsonCodec.parseObject(created.body());
            String gameId = String.valueOf(game.get("id"));

            // 3. Request smart hint
            HttpResponse<String> hintResp = client.send(
                    HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/games/" + gameId + "/hint"))
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString("{}"))
                            .build(),
                    HttpResponse.BodyHandlers.ofString()
            );
            assertEquals("POST /api/games/{id}/hint returns 200", 200, hintResp.statusCode());
            Map<String, Object> hintData = JsonCodec.parseObject(hintResp.body());
            int hr = ((Number) hintData.get("row")).intValue();
            int hc = ((Number) hintData.get("col")).intValue();
            int hv = ((Number) hintData.get("value")).intValue();

            // 4. Play valid move while Guardian is NOT watching
            String moveBody = String.format("{\"row\":%d,\"col\":%d,\"value\":%d,\"guardianWatching\":false,\"elapsedSeconds\":12}", hr, hc, hv);
            HttpResponse<String> moveResp = client.send(
                    HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/games/" + gameId + "/move"))
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(moveBody))
                            .build(),
                    HttpResponse.BodyHandlers.ofString()
            );
            assertEquals("POST /move returns 200", 200, moveResp.statusCode());
            Map<String, Object> moveJson = JsonCodec.parseObject(moveResp.body());
            assertEquals("Move marked correct", Boolean.TRUE, moveJson.get("correct"));

            // 5. Trigger 1-2-3 Soleil penalty when guardianWatching = true
            String caughtBody = String.format("{\"row\":%d,\"col\":%d,\"value\":%d,\"guardianWatching\":true,\"elapsedSeconds\":15}", hr, hc, hv);
            HttpResponse<String> caughtResp = client.send(
                    HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/games/" + gameId + "/move"))
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(caughtBody))
                            .build(),
                    HttpResponse.BodyHandlers.ofString()
            );
            Map<String, Object> caughtJson = JsonCodec.parseObject(caughtResp.body());
            assertEquals("Guardian catches player moving during SOLEIL", Boolean.TRUE, caughtJson.get("caughtBySoleil"));

            // 6. Create multiplayer room
            HttpResponse<String> roomResp = client.send(
                    HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/rooms"))
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString("{\"playerName\":\"Akram\",\"difficulty\":\"MOYEN\"}"))
                            .build(),
                    HttpResponse.BodyHandlers.ofString()
            );
            assertEquals("POST /api/rooms returns 200", 200, roomResp.statusCode());
            Map<String, Object> roomJson = JsonCodec.parseObject(roomResp.body());
            assertTrue("Room code starts with SOL-", String.valueOf(roomJson.get("code")).startsWith("SOL-"));
        } finally {
            server.stop();
            Files.deleteIfExists(tmpLeaderboard);
        }
    }

    private static void assertTrue(String label, boolean condition) {
        if (condition) {
            pass(label);
        } else {
            fail(label);
        }
    }

    private static void assertEquals(String label, Object expected, Object actual) {
        if ((expected == null && actual == null) || (expected != null && expected.equals(actual))) {
            pass(label);
        } else {
            fail(label + " (expected=" + expected + ", actual=" + actual + ")");
        }
    }

    private static void pass(String label) {
        passed++;
        System.out.println("  [PASS] " + label);
    }

    private static void fail(String label) {
        failed++;
        System.err.println("  [FAIL] " + label);
    }
}
