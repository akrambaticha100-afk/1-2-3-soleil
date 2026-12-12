package com.soleil;

import com.soleil.api.SoleilHttpServer;

import java.nio.file.Path;

/**
 * Application entry point for the 1-2-3-Soleil Java 25 Backend Server.
 */
public final class SoleilServerMain {

    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "8080"));
        String dataPathStr = System.getenv().getOrDefault("SOLEIL_DATA_FILE", "data/leaderboard.json");
        String staticDirStr = System.getenv().getOrDefault("SOLEIL_STATIC_DIR", "../frontend/dist");

        for (int i = 0; i < args.length; i++) {
            if ("--port".equals(args[i]) && i + 1 < args.length) {
                port = Integer.parseInt(args[++i]);
            } else if ("--static".equals(args[i]) && i + 1 < args.length) {
                staticDirStr = args[++i];
            } else if ("--data".equals(args[i]) && i + 1 < args.length) {
                dataPathStr = args[++i];
            }
        }

        Path dataFile = Path.of(dataPathStr).toAbsolutePath().normalize();
        Path staticDir = Path.of(staticDirStr).toAbsolutePath().normalize();

        SoleilHttpServer server = new SoleilHttpServer(port, dataFile, staticDir);
        server.start();

        System.out.printf("""
                ============================================================
                  1, 2, 3, SOLEIL ! — Atelier Sudoku Backend (Java %s)
                  API & SSE Live Arena listening on http://localhost:%d
                  Health check : http://localhost:%d/api/health
                ============================================================
                """, Runtime.version(), server.getPort(), server.getPort());

        Runtime.getRuntime().addShutdownHook(new Thread(server::stop));
    }
}
