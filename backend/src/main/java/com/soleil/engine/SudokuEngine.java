package com.soleil.engine;

import java.util.*;

/**
 * Core Sudoku Engine supporting:
 * - Guaranteed unique-solution puzzle generation (or deterministic daily seed)
 * - Fast bitmask-based solving and solution counting (up to limit)
 * - Human-style logical step solver for smart pedagogical hints:
 *   1. Naked Single (Singleton nu)
 *   2. Hidden Single in Row/Col/Box (Singleton caché)
 *   3. Naked Pair elimination + fallback direct cell deduction
 * - Difficulty grading & board conflict analysis
 */
public final class SudokuEngine {

    public static final int SIZE = 9;
    private static final int ALL_MASK = 0x3FE; // bits 1..9 set (1111111110 in binary)

    public enum Difficulty {
        FACILE(44, "Facile", 100),
        MOYEN(34, "Moyen", 250),
        DIFFICILE(27, "Difficile", 500),
        SOLAIRE(23, "Solaire", 1000);

        public final int clues;
        public final String label;
        public final int baseScore;

        Difficulty(int clues, String label, int baseScore) {
            this.clues = clues;
            this.label = label;
            this.baseScore = baseScore;
        }

        public static Difficulty fromString(String value) {
            if (value == null) return MOYEN;
            return switch (value.trim().toUpperCase(Locale.ROOT)) {
                case "FACILE", "EASY", "1" -> FACILE;
                case "MOYEN", "MEDIUM", "2" -> MOYEN;
                case "DIFFICILE", "HARD", "3" -> DIFFICILE;
                case "SOLAIRE", "EXPERT", "SOLAR", "4" -> SOLAIRE;
                default -> MOYEN;
            };
        }
    }

    public record GeneratedPuzzle(
            int[][] puzzle,
            int[][] solution,
            Difficulty difficulty,
            int clueCount,
            long seed
    ) {}

    public record HintResult(
            int row,
            int col,
            int value,
            String technique,
            String explanation
    ) {}

    public record ConflictCell(int row, int col, String reason) {}

    /**
     * Generates a puzzle with a guaranteed unique solution using the provided seed.
     */
    public GeneratedPuzzle generate(Difficulty difficulty, long seed) {
        Random rng = new Random(seed);
        int[][] full = new int[SIZE][SIZE];
        fillDiagonalBoxes(full, rng);
        solveInternal(full, rng, true);

        int[][] solution = copyGrid(full);
        int[][] puzzle = copyGrid(full);

        // Create rotational symmetric pairs or shuffled cell indices for digging holes
        List<int[]> positions = new ArrayList<>(81);
        for (int r = 0; r < SIZE; r++) {
            for (int c = 0; c < SIZE; c++) {
                positions.add(new int[]{r, c});
            }
        }
        Collections.shuffle(positions, rng);

        int targetClues = difficulty.clues;
        int currentClues = 81;

        for (int[] pos : positions) {
            if (currentClues <= targetClues) {
                break;
            }
            int r = pos[0];
            int c = pos[1];
            if (puzzle[r][c] == 0) continue;

            int backup = puzzle[r][c];
            puzzle[r][c] = 0;

            if (countSolutions(puzzle, 2) != 1) {
                // Must keep clue to preserve unique solution
                puzzle[r][c] = backup;
            } else {
                currentClues--;
            }
        }

        return new GeneratedPuzzle(puzzle, solution, difficulty, currentClues, seed);
    }

    /**
     * Generates a deterministic daily puzzle based on an ISO date string (e.g., "2026-12-12").
     */
    public GeneratedPuzzle generateDaily(String isoDate, Difficulty difficulty) {
        long seed = 0x534F4C45494CL; // "SOLEIL"
        for (int i = 0; i < isoDate.length(); i++) {
            seed = seed * 31 + isoDate.charAt(i);
        }
        seed ^= difficulty.ordinal() * 0x9E3779B97F4A7C15L;
        return generate(difficulty, seed);
    }

    /**
     * Solves a 9x9 grid and returns the solved copy, or empty if unsolvable.
     */
    public Optional<int[][]> solve(int[][] board) {
        if (!isBoardConsistent(board)) {
            return Optional.empty();
        }
        int[][] copy = copyGrid(board);
        if (solveBitmask(copy)) {
            return Optional.of(copy);
        }
        return Optional.empty();
    }

    /**
     * Counts solutions up to maxLimit (typically 2 to verify uniqueness).
     */
    public int countSolutions(int[][] board, int maxLimit) {
        if (!isBoardConsistent(board)) return 0;
        int[][] copy = copyGrid(board);
        int[] rowMask = new int[SIZE];
        int[] colMask = new int[SIZE];
        int[] boxMask = new int[SIZE];

        for (int r = 0; r < SIZE; r++) {
            for (int c = 0; c < SIZE; c++) {
                int v = copy[r][c];
                if (v != 0) {
                    int bit = 1 << v;
                    int b = boxIndex(r, c);
                    if ((rowMask[r] & bit) != 0 || (colMask[c] & bit) != 0 || (boxMask[b] & bit) != 0) {
                        return 0;
                    }
                    rowMask[r] |= bit;
                    colMask[c] |= bit;
                    boxMask[b] |= bit;
                }
            }
        }
        return countSolutionsDfs(copy, rowMask, colMask, boxMask, maxLimit);
    }

    /**
     * Checks if placing value (1..9) at (row, col) violates row, col, or box constraints.
     */
    public boolean isValidPlacement(int[][] board, int row, int col, int value) {
        if (row < 0 || row >= SIZE || col < 0 || col >= SIZE || value < 1 || value > 9) {
            return false;
        }
        for (int i = 0; i < SIZE; i++) {
            if (i != col && board[row][i] == value) return false;
            if (i != row && board[i][col] == value) return false;
        }
        int br = (row / 3) * 3;
        int bc = (col / 3) * 3;
        for (int r = br; r < br + 3; r++) {
            for (int c = bc; c < bc + 3; c++) {
                if ((r != row || c != col) && board[r][c] == value) return false;
            }
        }
        return true;
    }

    /**
     * Checks that all non-zero cells on the board have no duplicates in any row, col, or box.
     */
    public boolean isBoardConsistent(int[][] board) {
        if (board == null || board.length != SIZE) return false;
        for (int r = 0; r < SIZE; r++) {
            if (board[r] == null || board[r].length != SIZE) return false;
            for (int c = 0; c < SIZE; c++) {
                int v = board[r][c];
                if (v < 0 || v > 9) return false;
                if (v != 0 && !isValidPlacement(board, r, c, v)) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Finds all conflicting cells currently on the board.
     */
    public List<ConflictCell> findConflicts(int[][] board) {
        List<ConflictCell> conflicts = new ArrayList<>();
        for (int r = 0; r < SIZE; r++) {
            for (int c = 0; c < SIZE; c++) {
                int v = board[r][c];
                if (v == 0) continue;
                String reason = findConflictReason(board, r, c, v);
                if (reason != null) {
                    conflicts.add(new ConflictCell(r, c, reason));
                }
            }
        }
        return conflicts;
    }

    private String findConflictReason(int[][] board, int row, int col, int val) {
        for (int c = 0; c < SIZE; c++) {
            if (c != col && board[row][c] == val) {
                return "Doublon du chiffre " + val + " sur la ligne " + (row + 1);
            }
        }
        for (int r = 0; r < SIZE; r++) {
            if (r != row && board[r][col] == val) {
                return "Doublon du chiffre " + val + " sur la colonne " + (col + 1);
            }
        }
        int br = (row / 3) * 3;
        int bc = (col / 3) * 3;
        for (int r = br; r < br + 3; r++) {
            for (int c = bc; c < bc + 3; c++) {
                if ((r != row || c != col) && board[r][c] == val) {
                    return "Doublon du chiffre " + val + " dans le cadran 3x3";
                }
            }
        }
        return null;
    }

    /**
     * Computes candidate bitmasks (bits 1..9) for every empty cell.
     */
    public int[][] computeCandidateMasks(int[][] board) {
        int[][] masks = new int[SIZE][SIZE];
        for (int r = 0; r < SIZE; r++) {
            for (int c = 0; c < SIZE; c++) {
                if (board[r][c] != 0) {
                    masks[r][c] = 0;
                } else {
                    int m = ALL_MASK;
                    for (int i = 0; i < SIZE; i++) {
                        if (board[r][i] != 0) m &= ~(1 << board[r][i]);
                        if (board[i][c] != 0) m &= ~(1 << board[i][c]);
                    }
                    int br = (r / 3) * 3;
                    int bc = (c / 3) * 3;
                    for (int rr = br; rr < br + 3; rr++) {
                        for (int cc = bc; cc < bc + 3; cc++) {
                            if (board[rr][cc] != 0) m &= ~(1 << board[rr][cc]);
                        }
                    }
                    masks[r][c] = m;
                }
            }
        }
        return masks;
    }

    /**
     * Produces a human-friendly pedagogical hint for the next logical move.
     */
    public Optional<HintResult> getSmartHint(int[][] currentBoard, int[][] knownSolution) {
        // First check if the player placed an erroneous value compared to knownSolution
        if (knownSolution != null) {
            for (int r = 0; r < SIZE; r++) {
                for (int c = 0; c < SIZE; c++) {
                    int cur = currentBoard[r][c];
                    if (cur != 0 && cur != knownSolution[r][c]) {
                        return Optional.of(new HintResult(
                                r,
                                c,
                                knownSolution[r][c],
                                "Correction d'erreur",
                                String.format("La case L%d·C%d contient %d, ce qui bloque la résolution. La vraie valeur solaire est %d.",
                                        r + 1, c + 1, cur, knownSolution[r][c])
                        ));
                    }
                }
            }
        }

        int[][] masks = computeCandidateMasks(currentBoard);

        // 1. Naked Single (Singleton nu)
        for (int r = 0; r < SIZE; r++) {
            for (int c = 0; c < SIZE; c++) {
                if (currentBoard[r][c] == 0 && Integer.bitCount(masks[r][c]) == 1) {
                    int val = Integer.numberOfTrailingZeros(masks[r][c]);
                    if (knownSolution == null || knownSolution[r][c] == val) {
                        return Optional.of(new HintResult(
                                r, c, val,
                                "Singleton Nu",
                                String.format("À la case L%d·C%d, tous les chiffres sauf %d sont déjà présents dans sa ligne, sa colonne ou son cadran 3×3.",
                                        r + 1, c + 1, val)
                        ));
                    }
                }
            }
        }

        // 2. Hidden Single in Row (Singleton caché - Ligne)
        for (int r = 0; r < SIZE; r++) {
            for (int val = 1; val <= 9; val++) {
                int bit = 1 << val;
                int count = 0;
                int targetCol = -1;
                for (int c = 0; c < SIZE; c++) {
                    if ((masks[r][c] & bit) != 0) {
                        count++;
                        targetCol = c;
                    }
                }
                if (count == 1 && (knownSolution == null || knownSolution[r][targetCol] == val)) {
                    return Optional.of(new HintResult(
                            r, targetCol, val,
                            "Singleton Caché (Ligne)",
                            String.format("Sur la ligne %d, le chiffre %d ne peut aller qu'en colonne %d.",
                                    r + 1, val, targetCol + 1)
                    ));
                }
            }
        }

        // 3. Hidden Single in Column (Singleton caché - Colonne)
        for (int c = 0; c < SIZE; c++) {
            for (int val = 1; val <= 9; val++) {
                int bit = 1 << val;
                int count = 0;
                int targetRow = -1;
                for (int r = 0; r < SIZE; r++) {
                    if ((masks[r][c] & bit) != 0) {
                        count++;
                        targetRow = r;
                    }
                }
                if (count == 1 && (knownSolution == null || knownSolution[targetRow][c] == val)) {
                    return Optional.of(new HintResult(
                            targetRow, c, val,
                            "Singleton Caché (Colonne)",
                            String.format("Dans la colonne %d, seule la ligne %d peut accueillir le chiffre %d.",
                                    c + 1, targetRow + 1, val)
                    ));
                }
            }
        }

        // 4. Hidden Single in 3x3 Box (Singleton caché - Cadran)
        for (int box = 0; box < SIZE; box++) {
            int br = (box / 3) * 3;
            int bc = (box % 3) * 3;
            for (int val = 1; val <= 9; val++) {
                int bit = 1 << val;
                int count = 0;
                int tr = -1, tc = -1;
                for (int r = br; r < br + 3; r++) {
                    for (int c = bc; c < bc + 3; c++) {
                        if ((masks[r][c] & bit) != 0) {
                            count++;
                            tr = r;
                            tc = c;
                        }
                    }
                }
                if (count == 1 && (knownSolution == null || knownSolution[tr][tc] == val)) {
                    return Optional.of(new HintResult(
                            tr, tc, val,
                            "Singleton Caché (Cadran 3×3)",
                            String.format("Dans le cadran 3×3 (L%d-%d, C%d-%d), la case L%d·C%d est l'unique emplacement valide pour %d.",
                                    br + 1, br + 3, bc + 1, bc + 3, tr + 1, tc + 1, val)
                    ));
                }
            }
        }

        // 5. Naked Pairs elimination leading to a Single
        applyNakedPairsElimination(masks);
        for (int r = 0; r < SIZE; r++) {
            for (int c = 0; c < SIZE; c++) {
                if (currentBoard[r][c] == 0 && Integer.bitCount(masks[r][c]) == 1) {
                    int val = Integer.numberOfTrailingZeros(masks[r][c]);
                    if (knownSolution == null || knownSolution[r][c] == val) {
                        return Optional.of(new HintResult(
                                r, c, val,
                                "Élimination par Paire Nue",
                                String.format("Après élimination d'une paire de candidats verrouillés dans la même unité, L%d·C%d doit valoir %d.",
                                        r + 1, c + 1, val)
                        ));
                    }
                }
            }
        }

        // 6. Fallback: solve or use knownSolution on most constrained cell (minimum candidates)
        int[][] solved = knownSolution != null ? knownSolution : solve(currentBoard).orElse(null);
        if (solved == null) {
            return Optional.empty();
        }

        int bestR = -1, bestC = -1, minCand = 10;
        for (int r = 0; r < SIZE; r++) {
            for (int c = 0; c < SIZE; c++) {
                if (currentBoard[r][c] == 0) {
                    int cnt = Integer.bitCount(masks[r][c]);
                    if (cnt > 0 && cnt < minCand) {
                        minCand = cnt;
                        bestR = r;
                        bestC = c;
                    }
                }
            }
        }

        if (bestR != -1) {
            int val = solved[bestR][bestC];
            return Optional.of(new HintResult(
                    bestR, bestC, val,
                    "Rayon Solaire (Déduction Avancée)",
                    String.format("La case L%d·C%d ne possède que %d candidats possibles ; la chaîne de déduction mène à %d.",
                            bestR + 1, bestC + 1, minCand, val)
            ));
        }

        return Optional.empty();
    }

    private void applyNakedPairsElimination(int[][] masks) {
        // Row naked pairs
        for (int r = 0; r < SIZE; r++) {
            for (int c1 = 0; c1 < SIZE; c1++) {
                int m = masks[r][c1];
                if (Integer.bitCount(m) == 2) {
                    for (int c2 = c1 + 1; c2 < SIZE; c2++) {
                        if (masks[r][c2] == m) {
                            for (int c = 0; c < SIZE; c++) {
                                if (c != c1 && c != c2) masks[r][c] &= ~m;
                            }
                        }
                    }
                }
            }
        }
        // Col naked pairs
        for (int c = 0; c < SIZE; c++) {
            for (int r1 = 0; r1 < SIZE; r1++) {
                int m = masks[r1][c];
                if (Integer.bitCount(m) == 2) {
                    for (int r2 = r1 + 1; r2 < SIZE; r2++) {
                        if (masks[r2][c] == m) {
                            for (int r = 0; r < SIZE; r++) {
                                if (r != r1 && r != r2) masks[r][c] &= ~m;
                            }
                        }
                    }
                }
            }
        }
    }

    public boolean isSolved(int[][] board) {
        for (int r = 0; r < SIZE; r++) {
            for (int c = 0; c < SIZE; c++) {
                if (board[r][c] < 1 || board[r][c] > 9) return false;
            }
        }
        return isBoardConsistent(board);
    }

    public static int[][] copyGrid(int[][] src) {
        int[][] dst = new int[SIZE][SIZE];
        for (int i = 0; i < SIZE; i++) {
            System.arraycopy(src[i], 0, dst[i], 0, SIZE);
        }
        return dst;
    }

    private void fillDiagonalBoxes(int[][] grid, Random rng) {
        for (int boxStart = 0; boxStart < SIZE; boxStart += 3) {
            List<Integer> nums = new ArrayList<>(List.of(1, 2, 3, 4, 5, 6, 7, 8, 9));
            Collections.shuffle(nums, rng);
            int idx = 0;
            for (int r = 0; r < 3; r++) {
                for (int c = 0; c < 3; c++) {
                    grid[boxStart + r][boxStart + c] = nums.get(idx++);
                }
            }
        }
    }

    private boolean solveInternal(int[][] grid, Random rng, boolean randomize) {
        int bestR = -1, bestC = -1, bestMask = 0, minBits = 10;

        for (int r = 0; r < SIZE; r++) {
            for (int c = 0; c < SIZE; c++) {
                if (grid[r][c] == 0) {
                    int mask = availableMask(grid, r, c);
                    int bits = Integer.bitCount(mask);
                    if (bits == 0) return false;
                    if (bits < minBits) {
                        minBits = bits;
                        bestR = r;
                        bestC = c;
                        bestMask = mask;
                    }
                }
            }
        }
        if (bestR == -1) return true; // all filled

        int[] candidates = maskToDigits(bestMask);
        if (randomize && rng != null) {
            for (int i = candidates.length - 1; i > 0; i--) {
                int j = rng.nextInt(i + 1);
                int tmp = candidates[i];
                candidates[i] = candidates[j];
                candidates[j] = tmp;
            }
        }

        for (int val : candidates) {
            grid[bestR][bestC] = val;
            if (solveInternal(grid, rng, randomize)) {
                return true;
            }
            grid[bestR][bestC] = 0;
        }
        return false;
    }

    private boolean solveBitmask(int[][] grid) {
        return solveInternal(grid, null, false);
    }

    private int countSolutionsDfs(int[][] grid, int[] rowMask, int[] colMask, int[] boxMask, int maxLimit) {
        int bestR = -1, bestC = -1, bestAvail = 0, minCount = 10;

        for (int r = 0; r < SIZE; r++) {
            for (int c = 0; c < SIZE; c++) {
                if (grid[r][c] == 0) {
                    int used = rowMask[r] | colMask[c] | boxMask[boxIndex(r, c)];
                    int avail = ALL_MASK & ~used;
                    int cnt = Integer.bitCount(avail);
                    if (cnt == 0) return 0;
                    if (cnt < minCount) {
                        minCount = cnt;
                        bestR = r;
                        bestC = c;
                        bestAvail = avail;
                        if (cnt == 1) break;
                    }
                }
            }
            if (minCount == 1) break;
        }

        if (bestR == -1) {
            return 1; // Found valid completion
        }

        int total = 0;
        int b = boxIndex(bestR, bestC);
        int mask = bestAvail;
        while (mask != 0) {
            int bit = mask & -mask;
            int val = Integer.numberOfTrailingZeros(bit);
            mask ^= bit;

            grid[bestR][bestC] = val;
            rowMask[bestR] |= bit;
            colMask[bestC] |= bit;
            boxMask[b] |= bit;

            total += countSolutionsDfs(grid, rowMask, colMask, boxMask, maxLimit - total);

            grid[bestR][bestC] = 0;
            rowMask[bestR] &= ~bit;
            colMask[bestC] &= ~bit;
            boxMask[b] &= ~bit;

            if (total >= maxLimit) {
                return total;
            }
        }
        return total;
    }

    private int availableMask(int[][] grid, int row, int col) {
        int mask = ALL_MASK;
        for (int i = 0; i < SIZE; i++) {
            if (grid[row][i] != 0) mask &= ~(1 << grid[row][i]);
            if (grid[i][col] != 0) mask &= ~(1 << grid[i][col]);
        }
        int br = (row / 3) * 3;
        int bc = (col / 3) * 3;
        for (int r = br; r < br + 3; r++) {
            for (int c = bc; c < bc + 3; c++) {
                if (grid[r][c] != 0) mask &= ~(1 << grid[r][c]);
            }
        }
        return mask;
    }

    private int[] maskToDigits(int mask) {
        int[] res = new int[Integer.bitCount(mask)];
        int idx = 0;
        for (int v = 1; v <= 9; v++) {
            if ((mask & (1 << v)) != 0) {
                res[idx++] = v;
            }
        }
        return res;
    }

    private static int boxIndex(int r, int c) {
        return (r / 3) * 3 + (c / 3);
    }
}
