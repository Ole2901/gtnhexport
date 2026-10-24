package gtnhexport.job;

/** Wohin ein Bereich seine Zeilen gibt. Gepuffert im Job, geschrieben vom Schreib-Thread. */
public interface Ausgabe {

    /** Eine fertige JSON-Zeile (ohne Zeilenumbruch) in die Datei {@code datei}. */
    void zeile(String datei, String json);

    /** Vermerk für {@code nicht_unterstuetzt.jsonl}: was der Export nicht abbilden kann. */
    void nichtUnterstuetzt(String bereich, String klasse, String json);
}
