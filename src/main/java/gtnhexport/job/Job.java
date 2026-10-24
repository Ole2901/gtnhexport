package gtnhexport.job;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Ein Exportlauf. Läuft auf dem Server-Thread über {@link #tick()}: so viele kleine Schritte, wie das Zeitbudget je
 * Tick erlaubt, und nie mehr, als in die Schlange des {@link Schreiber}s passt. Ohne Minecraft-Klassen, damit es sich
 * mit JUnit testen lässt.
 */
public final class Job implements Ausgabe {

    public enum Zustand {
        LAEUFT,
        SCHREIBT_AB,
        FERTIG,
        ABGEBROCHEN,
        FEHLER
    }

    /** Einstellungen eines Laufs (aus der Konfig). */
    public static final class Grenzen {

        public long budgetNanos = 10_000_000L;
        /** Schritte mit mehr Rechenzeit werden gezählt und protokolliert. */
        public long schrittGrenzeNanos = 50_000_000L;
        /** Ein einzelner Schritt mit mehr Rechenzeit bricht sofort ab. */
        public long schrittHartNanos = 1_000_000_000L;
        /** Mehr lange Schritte als diese brechen ab. */
        public int maxLangeSchritte = 300;
        public long maxDauerNanos = 30L * 60 * 1_000_000_000L;
        public long maxBytes = 500L * 1024 * 1024;
        /** 0 = alles, sonst höchstens so viele Schritte je Bereich (Probelauf). */
        public int probeLimit;
        /** So viele freie Plätze muss die Schlange vor einem Schritt haben. */
        public int reserve = 256;
        /** Ab so vielen Fehlern in einem Bereich wird er beendet. */
        public int maxFehlerJeBereich = 1000;
    }

    private static final String NICHT_UNTERSTUETZT = "nicht_unterstuetzt";

    private final List<Bereich> bereiche;
    private final Schreiber schreiber;
    private final Grenzen grenzen;
    private final String modus;
    private final Function<String, String> metaQuelle;
    private final Uhr uhr;

    private final ArrayDeque<String[]> wartend = new ArrayDeque<>();
    private final Map<String, Integer> letzterBereichJeDatei = new HashMap<>();
    private final long[] zeilen;
    private final long[] schritte;
    private final long[] fehler;
    private final long[] maxSchritt;
    private final String[] status;
    private final boolean[] begonnen;
    private final Map<String, Long> nichtUnterstuetzt = new TreeMap<>();
    private final long start;

    private int index;
    private boolean nichtUnterstuetztGeschlossen;
    private volatile Zustand zustand = Zustand.LAEUFT;
    private volatile String grund;
    private long maxTick;
    private long ticks;
    private long pausenSchlangeVoll;
    private long langsamOhneRechenzeit;
    private final List<String> langeSchritte = new ArrayList<>();
    private final long[] maxSchrittCpu;

    /** Zeitquelle, für Tests austauschbar. */
    public interface Uhr {

        /** Wanduhr: für das Tick-Budget und die Gesamtdauer. */
        long nanos();

        /**
         * Rechenzeit des aktuellen Threads: für die Grenze je Schritt. GC- und Safepoint-Pausen zählen hier nicht mit,
         * sonst würde eine zufällige Pause der Speicherbereinigung den ganzen Export abbrechen.
         */
        default long cpuNanos() {
            return nanos();
        }
    }

    /**
     * @param metaQuelle bekommt den Bericht des Laufs (JSON) und liefert den Inhalt von {@code meta.json}. Läuft im
     *                   Schreib-Thread, darf also Dateien lesen.
     */
    public Job(List<Bereich> bereiche, Schreiber schreiber, Grenzen grenzen, String modus,
        Function<String, String> metaQuelle, Uhr uhr) {
        this.bereiche = new ArrayList<>(bereiche);
        this.schreiber = schreiber;
        this.grenzen = grenzen;
        this.modus = modus;
        this.metaQuelle = metaQuelle;
        this.uhr = uhr;
        int n = bereiche.size();
        zeilen = new long[n];
        schritte = new long[n];
        fehler = new long[n];
        maxSchritt = new long[n];
        maxSchrittCpu = new long[n];
        status = new String[n];
        begonnen = new boolean[n];
        for (int i = 0; i < n; i++) letzterBereichJeDatei.put(
            bereiche.get(i)
                .datei(),
            i);
        start = uhr.nanos();
    }

    public Zustand zustand() {
        return zustand;
    }

    public String grund() {
        return grund;
    }

    public long maxTickNanos() {
        return maxTick;
    }

    /** Schritte über der weichen Grenze (Rechenzeit), mit Ort und Dauer. */
    public List<String> langeSchritte() {
        return langeSchritte;
    }

    /** Wie oft ein Tick wegen voller Schlange früher aufgehört hat. */
    public long pausenSchlangeVoll() {
        return pausenSchlangeVoll;
    }

    /** Ein Server-Tick. */
    public void tick() {
        if (zustand == Zustand.SCHREIBT_AB) {
            Schreiber.Zustand s = schreiber.zustand();
            if (s == Schreiber.Zustand.FERTIG) zustand = Zustand.FERTIG;
            else if (s == Schreiber.Zustand.FEHLER) beenden(Zustand.FEHLER, "Schreibfehler: " + schreiber.fehler());
            else if (uhr.nanos() - start > grenzen.maxDauerNanos) {
                // auch der Abschluss ist begrenzt: hängt der Schreib-Thread, wird er abgebrochen
                schreiber.abbrechen();
                beenden(Zustand.FEHLER, "Abschluss dauert zu lange, Schreib-Thread abgebrochen");
            }
            return;
        }
        if (zustand != Zustand.LAEUFT) return;
        long t0 = uhr.nanos();
        ticks++;
        try {
            arbeiten(t0);
        } finally {
            long dt = uhr.nanos() - t0;
            if (dt > maxTick) maxTick = dt;
        }
    }

    private void arbeiten(long t0) {
        if (schreiber.zustand() == Schreiber.Zustand.FEHLER) {
            beenden(Zustand.FEHLER, "Schreibfehler: " + schreiber.fehler());
            return;
        }
        if (t0 - start > grenzen.maxDauerNanos) {
            abbrechen("Gesamtdauer überschritten");
            return;
        }
        if (schreiber.bytesGesamt() > grenzen.maxBytes) {
            abbrechen("Größe überschritten: " + schreiber.bytesGesamt() + " Bytes");
            return;
        }
        while (uhr.nanos() - t0 < grenzen.budgetNanos) {
            if (!leeren() || schreiber.frei() < grenzen.reserve) {
                pausenSchlangeVoll++;
                return;
            }
            if (index >= bereiche.size()) {
                abschliessen();
                return;
            }
            Bereich b = bereiche.get(index);
            if (!begonnen[index]) {
                begonnen[index] = true;
                String warum = b.uebersprungen();
                if (warum != null) {
                    status[index] = "übersprungen: " + warum;
                    bereichFertig();
                    continue;
                }
            }
            long s0 = uhr.nanos();
            long c0 = uhr.cpuNanos();
            boolean weiter;
            try {
                weiter = b.schritt(this);
            } catch (Exception | LinkageError e0) {
                Throwable e = e0 instanceof java.lang.reflect.InvocationTargetException && e0.getCause() != null
                    ? e0.getCause()
                    : e0;
                fehler[index]++;
                nichtUnterstuetzt(
                    b.name(),
                    "Fehler: " + e.getClass()
                        .getName(),
                    Json.objekt()
                        .feld("fehler", String.valueOf(e))
                        .fertig());
                weiter = fehler[index] < grenzen.maxFehlerJeBereich;
                if (!weiter) status[index] = "abgebrochen nach " + fehler[index] + " Fehlern";
            }
            long dt = uhr.nanos() - s0;
            long dc = uhr.cpuNanos() - c0;
            schritte[index]++;
            if (dt > maxSchritt[index]) maxSchritt[index] = dt;
            if (dc > maxSchrittCpu[index]) maxSchrittCpu[index] = dc;
            String wo = "Schritt " + schritte[index] + " in " + b.name();
            if (dc > grenzen.schrittHartNanos) {
                abbrechen(wo + " zu lang: " + dc / 1_000_000 + " ms Rechenzeit (" + dt / 1_000_000 + " ms Wanduhr)");
                return;
            }
            if (dc > grenzen.schrittGrenzeNanos) {
                langeSchritte.add(wo + ": " + dc / 1_000_000 + " ms");
                if (langeSchritte.size() > grenzen.maxLangeSchritte) {
                    abbrechen(
                        "zu viele lange Schritte (" + langeSchritte.size()
                            + "), zuletzt "
                            + langeSchritte.get(langeSchritte.size() - 1));
                    return;
                }
            } else if (dt > grenzen.schrittGrenzeNanos) langsamOhneRechenzeit++;
            if (weiter && grenzen.probeLimit > 0 && schritte[index] >= grenzen.probeLimit) {
                weiter = false;
                status[index] = "Probe: nach " + schritte[index] + " Schritten beendet";
            }
            if (!weiter) bereichFertig();
        }
    }

    private void bereichFertig() {
        if (status[index] == null) status[index] = "ok";
        String datei = bereiche.get(index)
            .datei();
        if (letzterBereichJeDatei.get(datei) == index) wartend.add(new String[] { datei, null });
        index++;
    }

    private void abschliessen() {
        if (!nichtUnterstuetztGeschlossen) {
            if (!schreiber.schliessen(NICHT_UNTERSTUETZT)) return;
            nichtUnterstuetztGeschlossen = true;
        }
        String bericht = bericht();
        Supplier<String> meta = () -> metaQuelle.apply(bericht);
        if (schreiber.abschliessen(meta)) zustand = Zustand.SCHREIBT_AB;
    }

    /** Schiebt Wartendes in die Schlange. {@code false}, wenn noch etwas wartet. */
    private boolean leeren() {
        while (!wartend.isEmpty()) {
            String[] w = wartend.peek();
            boolean ok = w[1] == null ? schreiber.schliessen(w[0]) : schreiber.anbieten(w[0], w[1]);
            if (!ok) return false;
            wartend.poll();
        }
        return true;
    }

    @Override
    public void zeile(String datei, String json) {
        if (index < zeilen.length) zeilen[index]++;
        wartend.add(new String[] { datei, json });
    }

    @Override
    public void nichtUnterstuetzt(String bereich, String klasse, String json) {
        nichtUnterstuetzt.merge(bereich + " | " + klasse, 1L, Long::sum);
        wartend.add(
            new String[] { NICHT_UNTERSTUETZT, Json.objekt()
                .feld("bereich", bereich)
                .feld("klasse", klasse)
                .roh("daten", json)
                .fertig() });
    }

    /**
     * Bricht den Lauf ab; der Schreib-Thread löscht den Arbeitsordner. Geht nur, solange gesammelt wird: Ist der
     * Abschluss schon in der Schlange, schreibt der Schreib-Thread ihn zu Ende.
     *
     * @return {@code false}, wenn nicht mehr abgebrochen werden kann
     */
    public boolean abbrechen(String warum) {
        if (zustand != Zustand.LAEUFT) return false;
        schreiber.abbrechen();
        beenden(Zustand.ABGEBROCHEN, warum);
        return true;
    }

    private void beenden(Zustand z, String warum) {
        zustand = z;
        grund = warum;
        wartend.clear();
    }

    /** Kurzer Stand für {@code /gtnhexport status}. */
    public String status() {
        String bereich = index < bereiche.size() ? bereiche.get(index)
            .name() : "Abschluss";
        long sek = (uhr.nanos() - start) / 1_000_000_000L;
        return String.format(
            "%s, %s (%d/%d), %d s, %d Zeilen geschrieben, Schlange %d belegt, längster Tick %d ms%s",
            zustand,
            bereich,
            Math.min(index + 1, bereiche.size()),
            bereiche.size(),
            sek,
            schreiber.zeilenGesamt(),
            schreiber.belegt(),
            maxTick / 1_000_000,
            grund == null ? "" : ", " + grund);
    }

    /** Bericht als JSON: je Bereich Zeilen, Schritte, Fehler, längster Schritt und Status. */
    public String bericht() {
        List<String> liste = new ArrayList<>();
        for (int i = 0; i < bereiche.size(); i++) {
            Bereich b = bereiche.get(i);
            liste.add(
                Json.objekt()
                    .feld("name", b.name())
                    .feld("datei", b.datei())
                    .feld("zeilen", zeilen[i])
                    .feld("schritte", schritte[i])
                    .feld("fehler", fehler[i])
                    .feld("maxSchrittMs", maxSchritt[i] / 1e6)
                    .feld("maxSchrittCpuMs", maxSchrittCpu[i] / 1e6)
                    .feld("status", status[i] == null ? "offen" : status[i])
                    .fertig());
        }
        return Json.objekt()
            .feld("modus", modus)
            .feld("dauerSek", (uhr.nanos() - start) / 1e9)
            .feld("ticks", ticks)
            .feld("tickBudgetMs", grenzen.budgetNanos / 1e6)
            .feld("maxTickMs", maxTick / 1e6)
            .feld("pausenSchlangeVoll", pausenSchlangeVoll)
            .feld("langsamOhneRechenzeit", langsamOhneRechenzeit)
            .texte("langeSchritte", langeSchritte)
            .roh("bereiche", Json.liste(liste))
            .zaehler("nichtUnterstuetzt", nichtUnterstuetzt)
            .fertig();
    }
}
