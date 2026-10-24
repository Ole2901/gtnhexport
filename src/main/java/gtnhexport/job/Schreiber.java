package gtnhexport.job;

import java.io.BufferedOutputStream;
import java.io.BufferedWriter;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.function.Supplier;
import java.util.stream.Stream;
import java.util.zip.GZIPOutputStream;

/**
 * Schreib-Thread: nimmt fertige Zeilen aus einer begrenzten Warteschlange, komprimiert und schreibt sie. Der
 * Server-Thread berührt die Platte nie, er legt nur in die Schlange ({@link #anbieten}, ohne zu warten).
 * <p>
 * Geschrieben wird in einen Arbeitsordner {@code .arbeit-<lauf>}. Erst wenn alles geschlossen ist, kommen
 * {@code meta.json} und zuletzt {@code fertig.json} dazu, dann wird der Ordner in einem Schritt umbenannt. Ein Ordner
 * ohne {@code fertig.json} ist nie ein gültiger Export. Bei Abbruch oder Fehler wird der Arbeitsordner gelöscht.
 */
public final class Schreiber implements Runnable {

    public enum Zustand {
        LAEUFT,
        FERTIG,
        ABGEBROCHEN,
        FEHLER
    }

    /** Eintrag in der Schlange: eine Zeile, Datei schließen oder Abschluss. */
    static final class Eintrag {

        final String datei;
        final String zeile;
        final Supplier<String> meta;

        private Eintrag(String datei, String zeile, Supplier<String> meta) {
            this.datei = datei;
            this.zeile = zeile;
            this.meta = meta;
        }
    }

    /** Zählt geschriebene Bytes (komprimiert, also so groß wie die Datei). */
    private static final class Zaehler extends FilterOutputStream {

        long bytes;

        Zaehler(OutputStream out) {
            super(out);
        }

        @Override
        public void write(int b) throws IOException {
            out.write(b);
            bytes++;
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            out.write(b, off, len);
            bytes += len;
        }
    }

    private static final class Datei {

        final Writer writer;
        final Zaehler zaehler;
        final MessageDigest sha;
        long zeilen;

        Datei(Writer writer, Zaehler zaehler, MessageDigest sha) {
            this.writer = writer;
            this.zaehler = zaehler;
            this.sha = sha;
        }
    }

    private final ArrayBlockingQueue<Eintrag> schlange;
    private final Path arbeit;
    private final Path ziel;
    private final Map<String, Datei> offen = new LinkedHashMap<>();
    private final Map<String, String> fertigeDateien = new LinkedHashMap<>();

    /** Nur für Tests: Wartezeit je Zeile und künstlicher Fehler nach so vielen Zeilen (0 = aus). */
    private volatile long testVerzoegerungNanos;
    private volatile long testFehlerNachZeilen;

    private volatile Zustand zustand = Zustand.LAEUFT;
    private volatile Throwable fehler;
    private volatile boolean abbruch;
    private volatile long bytesGesamt;
    private volatile long zeilenGesamt;
    private volatile Thread thread;

    /**
     * @param arbeit Arbeitsordner, darf noch nicht existieren
     * @param ziel   endgültiger Ordner, darf noch nicht existieren
     */
    public Schreiber(Path arbeit, Path ziel, int schlangenGroesse) {
        this.arbeit = arbeit;
        this.ziel = ziel;
        this.schlange = new ArrayBlockingQueue<>(schlangenGroesse);
    }

    /** Nur für Selbsttest und JUnit: langsames Schreiben und künstlicher Fehler. Vor {@link #starten} setzen. */
    public void testModus(long verzoegerungNanosJeZeile, long fehlerNachZeilen) {
        testVerzoegerungNanos = verzoegerungNanosJeZeile;
        testFehlerNachZeilen = fehlerNachZeilen;
    }

    public void starten() throws IOException {
        if (Files.exists(arbeit) || Files.exists(ziel))
            throw new IOException("Ordner existiert schon: " + arbeit + " / " + ziel);
        Files.createDirectories(arbeit);
        Thread t = new Thread(this, "gtnhexport-schreiber");
        t.setDaemon(true);
        thread = t;
        t.start();
    }

    /** Legt eine Zeile in die Schlange, ohne zu warten. {@code false}, wenn die Schlange voll ist. */
    public boolean anbieten(String datei, String zeile) {
        return schlange.offer(new Eintrag(datei, zeile, null));
    }

    /** Schließt eine Datei (sie bekommt Zeilenzahl und SHA-256). {@code false}, wenn die Schlange voll ist. */
    public boolean schliessen(String datei) {
        return schlange.offer(new Eintrag(datei, null, null));
    }

    /**
     * Abschluss: schließt alle Dateien, schreibt {@code meta.json} aus {@code meta} (läuft im Schreib-Thread, darf also
     * Dateien lesen und hashen), dann {@code fertig.json}, dann Umbenennen. {@code false}, wenn die Schlange voll ist.
     */
    public boolean abschliessen(Supplier<String> meta) {
        return schlange.offer(new Eintrag(null, null, meta));
    }

    /** Bricht ab: Schlange wird verworfen, Arbeitsordner gelöscht. Wirkt sofort, auch bei voller Schlange. */
    public void abbrechen() {
        abbruch = true;
        Thread t = thread;
        if (t != null) t.interrupt();
    }

    public int frei() {
        return schlange.remainingCapacity();
    }

    public int belegt() {
        return schlange.size();
    }

    public Zustand zustand() {
        return zustand;
    }

    public Throwable fehler() {
        return fehler;
    }

    public long bytesGesamt() {
        return bytesGesamt;
    }

    public long zeilenGesamt() {
        return zeilenGesamt;
    }

    public Path ziel() {
        return ziel;
    }

    /** Wartet auf das Ende des Threads (nur für Tests und Herunterfahren). */
    public void warten(long millis) throws InterruptedException {
        Thread t = thread;
        if (t != null) t.join(millis);
    }

    @Override
    public void run() {
        try {
            while (true) {
                if (abbruch) {
                    aufraeumen(Zustand.ABGEBROCHEN);
                    return;
                }
                Eintrag e;
                try {
                    e = schlange.take();
                } catch (InterruptedException ie) {
                    continue; // abbruch wird oben geprüft
                }
                if (abbruch) {
                    aufraeumen(Zustand.ABGEBROCHEN);
                    return;
                }
                if (e.meta != null) {
                    abschluss(e.meta);
                    zustand = Zustand.FERTIG;
                    return;
                } else if (e.zeile == null) {
                    schliesse(e.datei);
                } else {
                    schreibe(e.datei, e.zeile);
                }
            }
        } catch (Throwable t) {
            fehler = t;
            aufraeumen(Zustand.FEHLER);
        }
    }

    private void schreibe(String datei, String zeile) throws IOException, NoSuchAlgorithmException {
        Datei d = offen.get(datei);
        if (d == null) {
            if (fertigeDateien.containsKey(datei)) throw new IOException("Datei schon geschlossen: " + datei);
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            Zaehler z = new Zaehler(
                new DigestOutputStream(
                    new BufferedOutputStream(Files.newOutputStream(arbeit.resolve(datei + ".jsonl.gz")), 1 << 16),
                    sha));
            Writer w = new BufferedWriter(
                new OutputStreamWriter(new GZIPOutputStream(z, 1 << 16), StandardCharsets.UTF_8),
                1 << 16);
            d = new Datei(w, z, sha);
            offen.put(datei, d);
        }
        d.writer.write(zeile);
        d.writer.write('\n');
        d.zeilen++;
        zeilenGesamt++;
        bytesGesamt = summeBytes();
        long verz = testVerzoegerungNanos;
        if (verz > 0) {
            long ende = System.nanoTime() + verz;
            while (System.nanoTime() < ende) Thread.yield();
        }
        long fehlerNach = testFehlerNachZeilen;
        if (fehlerNach > 0 && zeilenGesamt >= fehlerNach)
            throw new IOException("Testfehler nach " + zeilenGesamt + " Zeilen");
    }

    private long summeBytes() {
        long s = 0;
        for (Datei d : offen.values()) s += d.zaehler.bytes;
        return s + abgeschlosseneBytes;
    }

    private long abgeschlosseneBytes;

    private void schliesse(String datei) throws IOException {
        Datei d = offen.remove(datei);
        if (d == null) {
            // Bereich ohne Zeilen: leere Datei anlegen, damit fertig.json vollständig ist
            if (fertigeDateien.containsKey(datei)) return;
            try {
                schreibeLeer(datei);
            } catch (NoSuchAlgorithmException e) {
                throw new IOException(e);
            }
            return;
        }
        d.writer.close();
        abgeschlosseneBytes += d.zaehler.bytes;
        fertigeDateien.put(
            datei,
            "{\"zeilen\":" + d.zeilen
                + ",\"bytes\":"
                + d.zaehler.bytes
                + ",\"sha256\":\""
                + hex(d.sha.digest())
                + "\"}");
    }

    private void schreibeLeer(String datei) throws IOException, NoSuchAlgorithmException {
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        Zaehler z = new Zaehler(
            new DigestOutputStream(Files.newOutputStream(arbeit.resolve(datei + ".jsonl.gz")), sha));
        new GZIPOutputStream(z).close();
        abgeschlosseneBytes += z.bytes;
        fertigeDateien.put(datei, "{\"zeilen\":0,\"bytes\":" + z.bytes + ",\"sha256\":\"" + hex(sha.digest()) + "\"}");
    }

    private void abschluss(Supplier<String> meta) throws IOException {
        for (String datei : new ArrayList<>(offen.keySet())) schliesse(datei);
        byte[] metaBytes = meta.get()
            .getBytes(StandardCharsets.UTF_8);
        Files.write(arbeit.resolve("meta.json"), metaBytes);
        StringBuilder sb = new StringBuilder("{\"dateien\":{");
        boolean erstes = true;
        for (Map.Entry<String, String> e : fertigeDateien.entrySet()) {
            if (!erstes) sb.append(',');
            erstes = false;
            sb.append('"')
                .append(e.getKey())
                .append(".jsonl.gz\":")
                .append(e.getValue());
        }
        try {
            sb.append("},\"meta.json\":{\"bytes\":")
                .append(metaBytes.length)
                .append(",\"sha256\":\"")
                .append(
                    hex(
                        MessageDigest.getInstance("SHA-256")
                            .digest(metaBytes)))
                .append("\"}}");
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
        if (abbruch) throw new IOException("abgebrochen vor fertig.json");
        Files.write(
            arbeit.resolve("fertig.json"),
            sb.toString()
                .getBytes(StandardCharsets.UTF_8));
        if (abbruch) throw new IOException("abgebrochen vor dem Umbenennen");
        Files.move(arbeit, ziel, StandardCopyOption.ATOMIC_MOVE);
    }

    private void aufraeumen(Zustand neu) {
        for (Datei d : offen.values()) {
            try {
                d.writer.close();
            } catch (IOException | RuntimeException ignoriert) {
                // Ordner wird ohnehin gelöscht
            }
        }
        offen.clear();
        schlange.clear();
        try {
            loeschen(arbeit);
        } catch (IOException e) {
            if (fehler == null) fehler = e;
        }
        zustand = neu;
    }

    static void loeschen(Path p) throws IOException {
        if (!Files.exists(p)) return;
        List<Path> alle = new ArrayList<>();
        try (Stream<Path> s = Files.walk(p)) {
            s.sorted(Comparator.reverseOrder())
                .forEach(alle::add);
        }
        for (Path x : alle) Files.deleteIfExists(x);
    }

    static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }
}
