package gtnhexport.job;

/**
 * Ein Teil des Exports, der in eine eigene Datei schreibt (Werkbank, Ofen, eine GT-RecipeMap …). Der Job ruft
 * {@link #schritt} auf dem Server-Thread so lange auf, wie das Tick-Budget reicht. Ein Schritt soll klein sein (ein
 * Rezept, ein Item), weil der Job nur zwischen Schritten auf die Uhr schauen kann.
 */
public interface Bereich {

    /** Dateiname ohne Endung, z. B. {@code crafting}. Mehrere Bereiche dürfen in dieselbe Datei schreiben. */
    String datei();

    /** Name für Status und Protokoll, z. B. {@code gt:gt.recipe.macerator}. */
    String name();

    /**
     * Ein Arbeitsschritt.
     *
     * @return {@code false}, wenn der Bereich fertig ist
     */
    boolean schritt(Ausgabe aus) throws Exception;

    /** Warum der Bereich übersprungen wurde, oder {@code null}, wenn er läuft. Wird vor dem ersten Schritt gefragt. */
    default String uebersprungen() {
        return null;
    }
}
