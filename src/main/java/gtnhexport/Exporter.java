package gtnhexport;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.ModContainer;
import gtnhexport.gt.GtMaschinenBereich;
import gtnhexport.gt.GtMaterialienBereich;
import gtnhexport.gt.GtRezepteBereich;
import gtnhexport.gt.GtZugriff;
import gtnhexport.job.Bereich;
import gtnhexport.job.Job;
import gtnhexport.job.Json;
import gtnhexport.job.Schreiber;
import gtnhexport.mc.BloeckeBereich;
import gtnhexport.mc.KatalogBereich;
import gtnhexport.mc.OfenBereich;
import gtnhexport.mc.OreDictBereich;
import gtnhexport.mc.RegistryBereich;
import gtnhexport.mc.Stapel;
import gtnhexport.mc.WerkbankBereich;

/** Startet und treibt Exportläufe. Höchstens einer gleichzeitig. Nur vom Server-Thread benutzen. */
public final class Exporter {

    /** Zusatz für den Selbsttest: Schreiber verlangsamen, Fehler einbauen, eigene Bereiche anhängen. */
    public static final class Test {

        public long verzoegerungNanos;
        public long fehlerNachZeilen;
        public int schlange;
        public final List<Bereich> extraBereiche = new ArrayList<>();
    }

    /** Ein laufender oder beendeter Lauf. */
    public static final class Lauf {

        public final Job job;
        public final Schreiber schreiber;
        public final boolean probe;
        boolean gemeldet;
        long endeNanos;

        Lauf(Job job, Schreiber schreiber, boolean probe) {
            this.job = job;
            this.schreiber = schreiber;
            this.probe = probe;
        }
    }

    /** Wanduhr für das Budget, Thread-Rechenzeit für die Grenze je Schritt (ohne GC-Pausen). */
    private static final Job.Uhr UHR = new Job.Uhr() {

        private final java.lang.management.ThreadMXBean mx = java.lang.management.ManagementFactory.getThreadMXBean();
        private final boolean cpu = mx.isCurrentThreadCpuTimeSupported() && mx.isThreadCpuTimeEnabled();

        @Override
        public long nanos() {
            return System.nanoTime();
        }

        @Override
        public long cpuNanos() {
            return cpu ? mx.getCurrentThreadCpuTime() : System.nanoTime();
        }
    };

    private static Lauf aktiv;
    /** GT-Zugriff des laufenden Exports, um die Sprachdatei zurückzustellen. */
    private static GtZugriff gtAktiv;
    private static Lauf letzter;

    private Exporter() {}

    public static File ordner() {
        return new File("gtnhexport");
    }

    public static Lauf aktiv() {
        return aktiv;
    }

    public static Lauf letzter() {
        return letzter;
    }

    /** Startet einen Export. Wirft mit lesbarer Meldung, wenn schon einer läuft. */
    public static Lauf starten(boolean probe, Test test) throws IOException {
        if (aktiv != null) throw new IllegalStateException("Es läuft schon ein Export: " + aktiv.job.status());
        try {
            return vorbereiten(probe, test);
        } catch (IOException | RuntimeException | Error e) {
            langZurueck();
            throw e;
        }
    }

    private static Lauf vorbereiten(boolean probe, Test test) throws IOException {
        Files.createDirectories(ordner().toPath());
        Konfig k = GtnhExport.konfig;
        Stapel stapel = new Stapel();
        List<Bereich> bereiche = new ArrayList<>();
        bereiche.add(new RegistryBereich());
        bereiche.add(new BloeckeBereich());
        bereiche.add(new OreDictBereich(stapel));
        bereiche.add(new WerkbankBereich(stapel));
        bereiche.add(new OfenBereich(stapel));
        String gtStatus;
        if (!Loader.isModLoaded("gregtech")) {
            gtStatus = "nicht geladen";
        } else {
            GtZugriff gt;
            try {
                gt = GtZugriff.laden();
            } catch (ReflectiveOperationException | LinkageError e) {
                throw new IllegalStateException("GregTech-Schnittstelle nicht wie erwartet: " + e, e);
            }
            try {
                gt.langUmleiten(new File(ordner(), ".gt-lang-ersatz.cfg"));
            } catch (ReflectiveOperationException | LinkageError e) {
                throw new IllegalStateException("GT-Sprachdatei nicht umgeleitet: " + e, e);
            }
            gtAktiv = gt;
            for (String map : gt.mapNamen()) bereiche.add(new GtRezepteBereich(gt, stapel, map));
            bereiche.add(new GtMaschinenBereich(gt, stapel));
            bereiche.add(new GtMaterialienBereich(gt));
            gtStatus = "geladen";
        }
        if (test != null) bereiche.addAll(test.extraBereiche);
        bereiche.add(new KatalogBereich(stapel));

        String zeit = new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss").format(new Date());
        Path basis = ordner().toPath();
        Files.createDirectories(basis);
        Path arbeit = basis.resolve(".arbeit-" + zeit);
        Path ziel = basis.resolve(zeit + (probe ? "-probe" : ""));
        Schreiber s = new Schreiber(arbeit, ziel, test != null && test.schlange > 0 ? test.schlange : k.schlange);
        if (test != null) s.testModus(test.verzoegerungNanos, test.fehlerNachZeilen);
        String mods = modListe();
        String gtStatusFinal = gtStatus;
        String modus = probe ? "probe" : "voll";
        Job job = new Job(
            bereiche,
            s,
            k.grenzen(probe),
            modus,
            bericht -> meta(zeit, modus, gtStatusFinal, mods, bericht),
            UHR);
        s.starten();
        aktiv = new Lauf(job, s, probe);
        GtnhExport.LOG.info("Export gestartet ({}), {} Bereiche, Ziel {}", modus, bereiche.size(), ziel);
        return aktiv;
    }

    /** Ein Server-Tick: treibt den laufenden Export. */
    public static void tick() {
        Lauf l = aktiv;
        if (l == null) return;
        l.job.tick();
        Job.Zustand z = l.job.zustand();
        if (z == Job.Zustand.LAEUFT) return;
        // Ab hier fragt der Export keinen Spielzustand mehr ab: GTs Sprachdatei sofort zurückstellen, nicht erst,
        // wenn der Schreib-Thread fertig ist (der könnte hängen)
        langZurueck();
        if (z == Job.Zustand.SCHREIBT_AB) return;
        Schreiber.Zustand sz = l.schreiber.zustand();
        if (sz == Schreiber.Zustand.LAEUFT) {
            // Schreib-Thread räumt noch auf; nach 60 s gilt der Lauf trotzdem als beendet, damit neue Exporte gehen
            if (l.endeNanos == 0) l.endeNanos = System.nanoTime();
            if (System.nanoTime() - l.endeNanos < 60_000_000_000L) return;
            GtnhExport.LOG.warn("Schreib-Thread hängt nach Ende des Exports, wird zurückgelassen");
        }
        aktiv = null;
        letzter = l;
        for (String lang : l.job.langeSchritte()) GtnhExport.LOG.info("Langer Schritt: {}", lang);
        if (z == Job.Zustand.FERTIG) GtnhExport.LOG.info(
            "Export fertig: {} ({} Zeilen, längster Tick {} ms)",
            l.schreiber.ziel(),
            l.schreiber.zeilenGesamt(),
            l.job.maxTickNanos() / 1_000_000);
        else GtnhExport.LOG.warn("Export beendet ohne Ergebnis: {} ({})", z, l.job.grund());
    }

    /** Bricht beim Herunterfahren ab, damit kein halber Ordner bleibt. */
    public static void herunterfahren() {
        Lauf l = aktiv;
        if (l == null) return;
        l.job.abbrechen("Server fährt herunter");
        try {
            l.schreiber.warten(10_000);
        } catch (InterruptedException e) {
            Thread.currentThread()
                .interrupt();
        }
        aktiv = null;
        letzter = l;
        langZurueck();
    }

    /** Stellt GTs Sprachdatei zurück und löscht die Ersatzdatei. */
    private static void langZurueck() {
        GtZugriff gt = gtAktiv;
        gtAktiv = null;
        if (gt == null) return;
        try {
            gt.langZurueck();
        } catch (RuntimeException e) {
            GtnhExport.LOG.error("GT-Sprachdatei nicht zurückgestellt", e);
        }
        try {
            Files.deleteIfExists(new File(ordner(), ".gt-lang-ersatz.cfg").toPath());
        } catch (IOException e) {
            GtnhExport.LOG.warn("Ersatz-Sprachdatei nicht gelöscht", e);
        }
    }

    /** Löscht Arbeitsordner, die ein Absturz hinterlassen hat. Sie sind nie gültig. */
    public static void altlastenLoeschen() {
        Path basis = ordner().toPath();
        if (!Files.isDirectory(basis)) return;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(basis, ".arbeit-*")) {
            for (Path p : ds) {
                try (Stream<Path> w = Files.walk(p)) {
                    for (Path x : w.sorted(java.util.Comparator.reverseOrder())
                        .collect(Collectors.toList())) Files.deleteIfExists(x);
                }
                GtnhExport.LOG.info("Alten Arbeitsordner gelöscht: {}", p);
            }
        } catch (IOException e) {
            GtnhExport.LOG.warn("Alte Arbeitsordner nicht gelöscht", e);
        }
    }

    private static String modListe() {
        List<String> l = new ArrayList<>();
        for (ModContainer m : Loader.instance()
            .getActiveModList())
            l.add(
                Json.objekt()
                    .feld("id", m.getModId())
                    .feld("name", m.getName())
                    .feld("version", m.getVersion())
                    .fertig());
        return Json.liste(l);
    }

    /** Inhalt von meta.json. Läuft im Schreib-Thread: liest und hasht {@code config/} und {@code scripts/}. */
    static String meta(String zeit, String modus, String gtStatus, String mods, String bericht) {
        Json j = Json.objekt()
            .feld("format", 1)
            .feld("zeitpunkt", zeit)
            .feld("modus", modus)
            .feld("gregtech", gtStatus)
            .roh("mods", mods)
            .feld("modsHash", sha(mods.getBytes(StandardCharsets.UTF_8)))
            .roh("modDateien", dateiListe(new File("mods")))
            .roh("configDateien", dateiHashes(new File("config")))
            .feld("configHash", ordnerHash(new File("config")))
            .feld("scriptsHash", ordnerHash(new File("scripts")));
        File rates = new File("config/gtnhrates.cfg");
        if (rates.isFile()) {
            try {
                j.feld("gtnhratesCfg", new String(Files.readAllBytes(rates.toPath()), StandardCharsets.UTF_8));
            } catch (IOException e) {
                j.feld("gtnhratesCfgFehler", String.valueOf(e));
            }
        }
        return j.roh("bericht", bericht)
            .fertig();
    }

    /** Name und Größe aller Dateien eines Ordners (ohne Unterordner), nach Name sortiert, als JSON-Liste. */
    static String dateiListe(File ordner) {
        File[] dateien = ordner.listFiles(File::isFile);
        if (dateien == null) return "[]";
        java.util.Arrays.sort(dateien, java.util.Comparator.comparing(File::getName));
        List<String> l = new ArrayList<>();
        for (File f : dateien) l.add(
            Json.objekt()
                .feld("name", f.getName())
                .feld("bytes", f.length())
                .fertig());
        return Json.liste(l);
    }

    /** SHA-256 je Datei eines Ordners (relativer Pfad → Hash), damit sich Änderungen einzeln zeigen lassen. */
    static String dateiHashes(File ordner) {
        if (!ordner.isDirectory()) return "{}";
        StringBuilder sb = new StringBuilder("{");
        try {
            Path wurzel = ordner.toPath();
            List<Path> dateien;
            try (Stream<Path> s = Files.walk(wurzel)) {
                dateien = s.filter(Files::isRegularFile)
                    .sorted()
                    .collect(Collectors.toList());
            }
            boolean erstes = true;
            for (Path p : dateien) {
                if (!erstes) sb.append(',');
                erstes = false;
                sb.append(
                    Json.text(
                        wurzel.relativize(p)
                            .toString()
                            .replace('\\', '/')))
                    .append(':')
                    .append(Json.text(sha(Files.readAllBytes(p))));
            }
        } catch (IOException e) {
            return "{\"fehler\":" + Json.text(String.valueOf(e)) + "}";
        }
        return sb.append('}')
            .toString();
    }

    /**
     * SHA-256 über alle Dateien eines Ordners (relativer Pfad und Inhalt, sortiert); {@code null}, wenn es ihn nicht
     * gibt.
     */
    static String ordnerHash(File ordner) {
        if (!ordner.isDirectory()) return null;
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            Path wurzel = ordner.toPath();
            List<Path> dateien;
            try (Stream<Path> s = Files.walk(wurzel)) {
                dateien = s.filter(Files::isRegularFile)
                    .sorted()
                    .collect(Collectors.toList());
            }
            byte[] puffer = new byte[1 << 16];
            for (Path p : dateien) {
                md.update(
                    wurzel.relativize(p)
                        .toString()
                        .replace('\\', '/')
                        .getBytes(StandardCharsets.UTF_8));
                md.update((byte) 0);
                try (InputStream in = new DigestInputStream(Files.newInputStream(p), md)) {
                    while (in.read(puffer) >= 0) {
                        // DigestInputStream rechnet mit
                    }
                }
            }
            return hex(md.digest());
        } catch (Exception e) {
            return "Fehler: " + e;
        }
    }

    static String sha(byte[] b) {
        try {
            return hex(
                MessageDigest.getInstance("SHA-256")
                    .digest(b));
        } catch (Exception e) {
            return null;
        }
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }
}
