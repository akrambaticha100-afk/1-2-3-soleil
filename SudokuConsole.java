import java.util.Random;
import java.util.Scanner;

public class SudokuConsole {

    private static final int TAILLE = 9;
    private int[][] grille = new int[TAILLE][TAILLE];
    private int[][] grilleInitiale = new int[TAILLE][TAILLE];

    public static void main(String[] args) {
        SudokuConsole jeu = new SudokuConsole();
        jeu.jouer();
    }

    public void jouer() {
        Scanner scanner = new Scanner(System.in);
        choisirDifficulte(scanner);

        System.out.println("\n Format de saisie : Ligne [1-9] Colonne [1-9] Valeur [1-9] (ex: 3 4 5)");
        System.out.println("Tapez '0' pour quitter.");

        while (true) {
            afficherGrille();
            if (estGrillePleine()) {
                if (verifierVictoire()) {
                    System.out.println(" Bravo ! Tu as résolu le Sudoku avec succès !");
                } else {
                    System.out.println(" La grille est pleine, mais il y a des erreurs.");
                }
                break;
            }

            System.out.print("\nVotre coup (Ligne Col Val) ou 0 : ");
            int premierInput = scanner.nextInt();
            if (premierInput == 0) break;

            int ligne = premierInput - 1;
            int col = scanner.nextInt() - 1;
            int val = scanner.nextInt();

            if (ligne >= 0 && ligne < TAILLE && col >= 0 && col < TAILLE && val >= 1 && val <= 9) {
                if (grilleInitiale[ligne][col] != 0) {
                    System.out.println(" Impossible de modifier une case initiale !");
                } else {
                    // Vérifier si le coup est valide selon les règles du Sudoku
                    int ancienneVal = grille[ligne][col];
                    grille[ligne][col] = 0; // On vide temporairement pour tester
                    if (!estValide(ligne, col, val)) {
                        grille[ligne][col] = ancienneVal; // On remet l'ancienne valeur
                        System.out.println(" Coup invalide ! Ce chiffre existe déjà sur la ligne, la colonne ou le bloc 3x3.");
                    } else {
                        grille[ligne][col] = val; // Validé !
                    }
                }
            } else {
                System.out.println(" Entrée invalide. Respectez les plages [1-9].");
            }
        }
        scanner.close();
    }

    private void choisirDifficulte(Scanner scanner) {
        System.out.println("=== CHOISISSEZ LA DIFFICULTE ===");
        System.out.println("1. Facile (45 chiffres)");
        System.out.println("2. Moyen (35 chiffres)");
        System.out.println("3. Difficile (25 chiffres)");
        System.out.print("Votre choix (1, 2 ou 3) : ");
        int choix = scanner.nextInt();

        int casesAConserver;
        switch (choix) {
            case 1: casesAConserver = 45; break;
            case 2: casesAConserver = 35; break;
            case 3: casesAConserver = 25; break;
            default:
                System.out.println("Choix invalide, niveau Moyen par défaut.");
                casesAConserver = 35;
        }

        genererGrille(casesAConserver);
    }

    // --- Génération et Backtracking ---

    private void genererGrille(int casesAConserver) {
        resoudreGrille();

        for (int i = 0; i < TAILLE; i++) {
            System.arraycopy(grille[i], 0, grilleInitiale[i], 0, TAILLE);
        }

        Random rand = new Random();
        int casesRetirees = 81 - casesAConserver;
        while (casesRetirees > 0) {
            int l = rand.nextInt(TAILLE);
            int c = rand.nextInt(TAILLE);
            if (grille[l][c] != 0) {
                grille[l][c] = 0;
                casesRetirees--;
            }
        }
        
        for (int i = 0; i < TAILLE; i++) {
            for (int j = 0; j < TAILLE; j++) {
                if (grille[i][j] != 0) {
                    grilleInitiale[i][j] = grille[i][j];
                } else {
                    grilleInitiale[i][j] = 0;
                }
            }
        }
    }

    private boolean resoudreGrille() {
        for (int ligne = 0; ligne < TAILLE; ligne++) {
            for (int col = 0; col < TAILLE; col++) {
                if (grille[ligne][col] == 0) {
                    int[] chiffresMelanges = obtenirChiffresMelanges();
                    for (int val : chiffresMelanges) {
                        if (estValide(ligne, col, val)) {
                            grille[ligne][col] = val;
                            if (resoudreGrille()) {
                                return true;
                            }
                            grille[ligne][col] = 0;
                        }
                    }
                    return false;
                }
            }
        }
        return true;
    }

    private boolean estValide(int ligne, int col, int val) {
        for (int i = 0; i < TAILLE; i++) {
            if (grille[ligne][i] == val || grille[i][col] == val) {
                return false;
            }
        }
        int debutLigne = (ligne / 3) * 3;
        int debutCol = (col / 3) * 3;
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                if (grille[debutLigne + i][debutCol + j] == val) {
                    return false;
                }
            }
        }
        return true;
    }

    private int[] obtenirChiffresMelanges() {
        int[] chiffres = {1, 2, 3, 4, 5, 6, 7, 8, 9};
        Random rand = new Random();
        for (int i = chiffres.length - 1; i > 0; i--) {
            int index = rand.nextInt(i + 1);
            int temp = chiffres[index];
            chiffres[index] = chiffres[i];
            chiffres[i] = temp;
        }
        return chiffres;
    }

    // --- Affichage avec repères ---

    private void afficherGrille() {
        System.out.println("\n    1 2 3   4 5 6   7 8 9");
        System.out.println("  -------------------------");
        for (int i = 0; i < TAILLE; i++) {
            if (i > 0 && i % 3 == 0) {
                System.out.println("  ------+-------+------");
            }
            System.out.print((i + 1) + " | ");
            for (int j = 0; j < TAILLE; j++) {
                if (j > 0 && j % 3 == 0) System.out.print("| ");
                if (grille[i][j] == 0) {
                    System.out.print(". ");
                } else {
                    System.out.print(grille[i][j] + " ");
                }
            }
            System.out.println("|");
        }
        System.out.println("  -------------------------");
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
                if (!estValide(i, j, val)) {
                    grille[i][j] = val;
                    return false;
                }
                grille[i][j] = val;
            }
        }
        return true;
    }
}