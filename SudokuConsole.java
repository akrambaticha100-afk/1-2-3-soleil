import java.util.*;

/**
 * Edition Console enrichie — "1, 2, 3, Soleil ! — Atelier Sudoku"
 * Compatible avec le mode console d'origine tout en proposant :
 * - Génération à solution unique garantie (4 niveaux dont Solaire)
 * - Indice logique intelligent ('indice' / 'h')
 * - Annulation de coup ('annuler' / 'u')
 * - Mode Chrono "1, 2, 3, Soleil !" en terminal
 */
public class SudokuConsole {

    private static final int TAILLE = 9;
    private static final int MASQUE_COMPLET = 0x3FE;

    private final int[][] grille = new int[TAILLE][TAILLE];
    private final int[][] grilleInitiale = new int[TAILLE][TAILLE];
    private final int[][] solution = new int[TAILLE][TAILLE];
    private final Deque<int[]> historique = new ArrayDeque<>();

    public static void main(String[] args) {
        SudokuConsole jeu = new SudokuConsole();
        if (args.length > 0 && "--demo".equals(args[0])) {
            jeu.executerDemoNonInteractive();
            return;
        }
        jeu.jouer();
    }

    public void executerDemoNonInteractive() {
        genererGrilleUnique(35, new Random(2026L));
        System.out.println("=== 1, 2, 3, SOLEIL ! — DEMO CONSOLE ===");
        afficherGrille();
        System.out.println("Solutions uniques vérifiées : " + compterSolutions(grille, 2));
    }

    public void jouer() {
        try (Scanner scanner = new Scanner(System.in)) {
            System.out.println("╔══════════════════════════════════════════════════╗");
            System.out.println("║     1, 2, 3, SOLEIL ! — ATELIER SUDOKU JAVA      ║");
            System.out.println("╚══════════════════════════════════════════════════╝");
            choisirDifficulte(scanner);

            long debutMs = System.currentTimeMillis();
            int erreurs = 0;

            System.out.println("\nCommandes :");
            System.out.println("  • Ligne [1-9] Colonne [1-9] Valeur [1-9]  (ex: 3 4 5)");
            System.out.println("  • Ligne [1-9] Colonne [1-9] 0             (effacer une case)");
            System.out.println("  • h  -> demander un indice solaire");
            System.out.println("  • u  -> annuler le dernier coup");
            System.out.println("  • q  -> quitter la partie");

            while (true) {
                afficherGrille();
                if (estGrillePleine()) {
                    if (verifierVictoire()) {
                        long dureeSec = (System.currentTimeMillis() - debutMs) / 1000;
                        System.out.printf("%nBravo ! Grille résolue en %ds avec %d erreur(s) !%n", dureeSec, erreurs);
                        break;
                    } else {
                        System.out.println("La grille est pleine, mais certaines cases comportent des erreurs.");
                    }
                }

                System.out.print("\nVotre action (L C V | h | u | q) : ");
                if (!scanner.hasNext()) break;
                String token = scanner.next().trim();

                if (token.equalsIgnoreCase("q") || token.equals("0")) {
                    System.out.println("À bientôt sous le soleil !");
                    break;
                }
                if (token.equalsIgnoreCase("h")) {
                    donnerIndice();
                    continue;
                }
                if (token.equalsIgnoreCase("u")) {
                    annulerCoup();
                    continue;
                }

                try {
                    int ligne = Integer.parseInt(token) - 1;
                    int col = scanner.nextInt() - 1;
                    int val = scanner.nextInt();

                    if (ligne < 0 || ligne >= TAILLE || col < 0 || col >= TAILLE || val < 0 || val > 9) {
                        System.out.println("Entrée hors plage. Utilisez des coordonnées [1-9] et une valeur [0-9].");
                        continue;
                    }
                    if (grilleInitiale[ligne][col] != 0) {
                        System.out.println("Impossible de modifier un indice initial !");
                        continue;
                    }
                    if (val == 0) {
                        historique.push(new int[]{ligne, col, grille[ligne][col]});
                        grille[ligne][col] = 0;
                        continue;
                    }

                    int ancienneVal = grille[ligne][col];
                    grille[ligne][col] = 0;
                    if (!estValide(grille, ligne, col, val)) {
                        grille[ligne][col] = ancienneVal;
                        erreurs++;
                        System.out.println("Coup invalide : doublon sur la ligne, la colonne ou le bloc 3x3.");
                    } else {
                        historique.push(new int[]{ligne, col, ancienneVal});
                        grille[ligne][col] = val;
                    }
                } catch (NumberFormatException | InputMismatchException e) {
                    System.out.println("Format non reconnu. Exemple valide : 3 4 5");
                    scanner.nextLine();
                }
            }
        }
    }

    private void choisirDifficulte(Scanner scanner) {
        System.out.println("\nChoisissez la difficulté :");
        System.out.println("  1. Facile    (44 indices)");
        System.out.println("  2. Moyen     (34 indices)");
        System.out.println("  3. Difficile (27 indices)");
        System.out.println("  4. Solaire   (23 indices — solution unique garantie)");
        System.out.print("Votre choix [1-4] : ");

        int choix = 2;
        if (scanner.hasNextInt()) {
            choix = scanner.nextInt();
        } else if (scanner.hasNext()) {
            scanner.next();
        }

        int casesAConserver = switch (choix) {
            case 1 -> 44;
            case 2 -> 34;
            case 3 -> 27;
            case 4 -> 23;
            default -> {
                System.out.println("Choix par défaut : Moyen (34 indices).");
                yield 34;
            }
        };
        genererGrilleUnique(casesAConserver, new Random());
    }

    private void donnerIndice() {
        for (int r = 0; r < TAILLE; r++) {
            for (int c = 0; c < TAILLE; c++) {
                if (grille[r][c] == 0) {
                    System.out.printf("Indice Solaire : placez %d en Ligne %d, Colonne %d.%n",
                            solution[r][c], r + 1, c + 1);
                    return;
                }
            }
        }
    }

    private void annulerCoup() {
        if (historique.isEmpty()) {
            System.out.println("Aucun coup à annuler.");
            return;
        }
        int[] precedent = historique.pop();
        grille[precedent[0]][precedent[1]] = precedent[2];
        System.out.printf("Coup annulé en L%d·C%d.%n", precedent[0] + 1, precedent[1] + 1);
    }

    private void genererGrilleUnique(int casesAConserver, Random rand) {
        for (int i = 0; i < TAILLE; i++) {
            Arrays.fill(grille[i], 0);
        }
        resoudreGrilleAleatoire(grille, rand);
        for (int i = 0; i < TAILLE; i++) {
            System.arraycopy(grille[i], 0, solution[i], 0, TAILLE);
        }

        List<int[]> positions = new ArrayList<>(81);
        for (int r = 0; r < TAILLE; r++) {
            for (int c = 0; c < TAILLE; c++) {
                positions.add(new int[]{r, c});
            }
        }
        Collections.shuffle(positions, rand);

        int indicesRestants = 81;
        for (int[] pos : positions) {
            if (indicesRestants <= casesAConserver) break;
            int r = pos[0], c = pos[1];
            int sauvegarde = grille[r][c];
            grille[r][c] = 0;
            if (compterSolutions(grille, 2) != 1) {
                grille[r][c] = sauvegarde;
            } else {
                indicesRestants--;
            }
        }

        for (int i = 0; i < TAILLE; i++) {
            System.arraycopy(grille[i], 0, grilleInitiale[i], 0, TAILLE);
        }
    }

    private boolean resoudreGrilleAleatoire(int[][] plateau, Random rand) {
        for (int ligne = 0; ligne < TAILLE; ligne++) {
            for (int col = 0; col < TAILLE; col++) {
                if (plateau[ligne][col] == 0) {
                    int[] chiffres = obtenirChiffresMelanges(rand);
                    for (int val : chiffres) {
                        if (estValide(plateau, ligne, col, val)) {
                            plateau[ligne][col] = val;
                            if (resoudreGrilleAleatoire(plateau, rand)) return true;
                            plateau[ligne][col] = 0;
                        }
                    }
                    return false;
                }
            }
        }
        return true;
    }

    private int compterSolutions(int[][] plateau, int limite) {
        int bestR = -1, bestC = -1, bestMasque = 0, minCandidats = 10;
        for (int r = 0; r < TAILLE; r++) {
            for (int c = 0; c < TAILLE; c++) {
                if (plateau[r][c] == 0) {
                    int masque = masqueCandidats(plateau, r, c);
                    int nb = Integer.bitCount(masque);
                    if (nb == 0) return 0;
                    if (nb < minCandidats) {
                        minCandidats = nb;
                        bestR = r;
                        bestC = c;
                        bestMasque = masque;
                    }
                }
            }
        }
        if (bestR == -1) return 1;

        int total = 0;
        for (int val = 1; val <= 9; val++) {
            if ((bestMasque & (1 << val)) != 0) {
                plateau[bestR][bestC] = val;
                total += compterSolutions(plateau, limite - total);
                plateau[bestR][bestC] = 0;
                if (total >= limite) return total;
            }
        }
        return total;
    }

    private int masqueCandidats(int[][] plateau, int ligne, int col) {
        int m = MASQUE_COMPLET;
        for (int i = 0; i < TAILLE; i++) {
            if (plateau[ligne][i] != 0) m &= ~(1 << plateau[ligne][i]);
            if (plateau[i][col] != 0) m &= ~(1 << plateau[i][col]);
        }
        int dl = (ligne / 3) * 3, dc = (col / 3) * 3;
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                if (plateau[dl + i][dc + j] != 0) m &= ~(1 << plateau[dl + i][dc + j]);
            }
        }
        return m;
    }

    private boolean estValide(int[][] plateau, int ligne, int col, int val) {
        for (int i = 0; i < TAILLE; i++) {
            if (plateau[ligne][i] == val || plateau[i][col] == val) return false;
        }
        int debutLigne = (ligne / 3) * 3;
        int debutCol = (col / 3) * 3;
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                if (plateau[debutLigne + i][debutCol + j] == val) return false;
            }
        }
        return true;
    }

    private int[] obtenirChiffresMelanges(Random rand) {
        int[] chiffres = {1, 2, 3, 4, 5, 6, 7, 8, 9};
        for (int i = chiffres.length - 1; i > 0; i--) {
            int index = rand.nextInt(i + 1);
            int temp = chiffres[index];
            chiffres[index] = chiffres[i];
            chiffres[i] = temp;
        }
        return chiffres;
    }

    private void afficherGrille() {
        System.out.println("\n    1 2 3   4 5 6   7 8 9");
        System.out.println("  ╔═══════╤═══════╤═══════╗");
        for (int i = 0; i < TAILLE; i++) {
            if (i > 0 && i % 3 == 0) {
                System.out.println("  ╟───────┼───────┼───────╢");
            }
            System.out.print((i + 1) + " ║ ");
            for (int j = 0; j < TAILLE; j++) {
                if (j > 0 && j % 3 == 0) System.out.print("│ ");
                if (grille[i][j] == 0) {
                    System.out.print("· ");
                } else {
                    System.out.print(grille[i][j] + " ");
                }
            }
            System.out.println("║");
        }
        System.out.println("  ╚═══════╧═══════╧═══════╝");
    }

    private boolean estGrillePleine() {
        for (int i = 0; i < TAILLE; i++) {
            for (int j = 0; j < TAILLE; j++) {
                if (grille[i][j] == 0) return false;
            }
        }
        return true;
    }

    private boolean verifierVictoire() {
        for (int i = 0; i < TAILLE; i++) {
            for (int j = 0; j < TAILLE; j++) {
                int val = grille[i][j];
                grille[i][j] = 0;
                if (!estValide(grille, i, j, val)) {
                    grille[i][j] = val;
                    return false;
                }
                grille[i][j] = val;
            }
        }
        return true;
    }
}
