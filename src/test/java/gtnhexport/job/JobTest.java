package gtnhexport.job;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JobTest {

    @TempDir
    Path tmp;

    /** Uhr, die nur vorrückt, wenn ein Schritt es sagt. */
    static final class TestUhr implements Job.Uhr {

        long t;
        long cpu;

        @Override
        public long nanos() {
            return t;
        }

        @Override
        public long cpuNanos() {
            return cpu;
        }
    }

    /** Bereich mit {@code n} Schritten, je Schritt eine Zeile und {@code nanosJeSchritt} auf der Testuhr. */
    static final class Zaehlbereich implements Bereich {

        final String datei, name;
        final int n;
        final TestUhr uhr;
        final long nanosJeSchritt;
        int i;
        String grund;
        int wirftJeden;
        /** Schritt kostet nur Wanduhr, keine Rechenzeit (wie eine GC-Pause). */
        boolean nurWanduhr;

        Zaehlbereich(String datei, String name, int n, TestUhr uhr, long nanosJeSchritt) {
            this.datei = datei;
            this.name = name;
            this.n = n;
            this.uhr = uhr;
            this.nanosJeSchritt = nanosJeSchritt;
        }

        @Override
        public String datei() {
            return datei;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public String uebersprungen() {
            return grund;
        }

        @Override
        public boolean schritt(Ausgabe aus) {
            int k = i++;
            uhr.t += nanosJeSchritt;
            if (!nurWanduhr) uhr.cpu += nanosJeSchritt;
            if (wirftJeden > 0 && k % wirftJeden == 0) throw new IllegalStateException("kaputt " + k);
            aus.zeile(datei, "{\"k\":" + k + "}");
            return i < n;
        }
    }

    Schreiber schreiber(int schlange) throws Exception {
        Schreiber s = new Schreiber(tmp.resolve(".arbeit"), tmp.resolve("fertig"), schlange);
        s.starten();
        return s;
    }

    static Job.Grenzen grenzen() {
        Job.Grenzen g = new Job.Grenzen();
        g.budgetNanos = 10_000_000L;
        g.schrittGrenzeNanos = 50_000_000L;
        g.reserve = 4;
        return g;
    }

    /** Ticks, bis der Job fertig ist (mit Warten auf den Schreib-Thread). */
    static int laufen(Job job, Schreiber s, int maxTicks) throws InterruptedException {
        int ticks = 0;
        while ((job.zustand() == Job.Zustand.LAEUFT || job.zustand() == Job.Zustand.SCHREIBT_AB) && ticks < maxTicks) {
            job.tick();
            ticks++;
            Thread.sleep(1);
        }
        s.warten(10_000);
        return ticks;
    }

    @Test
    void haeltDasBudgetJeTickEin() throws Exception {
        TestUhr uhr = new TestUhr();
        Schreiber s = schreiber(10_000);
        Zaehlbereich b = new Zaehlbereich("a", "a", 100, uhr, 1_000_000L); // 1 ms je Schritt
        Job job = new Job(java.util.Arrays.asList(b), s, grenzen(), "test", x -> "{}", uhr);
        job.tick();
        assertTrue(b.i >= 9 && b.i <= 11, "Schritte im ersten Tick: " + b.i);
        laufen(job, s, 1000);
        assertEquals(Job.Zustand.FERTIG, job.zustand());
        assertTrue(job.maxTickNanos() <= 11_000_000L, "längster Tick " + job.maxTickNanos());
        assertEquals(
            100,
            SchreiberTest.zeilen(tmp.resolve("fertig/a.jsonl.gz"))
                .size());
    }

    @Test
    void zuLangerSchrittBrichtAbUndHinterlaesstNichts() throws Exception {
        TestUhr uhr = new TestUhr();
        Schreiber s = schreiber(100);
        Job job = new Job(
            java.util.Collections.<Bereich>singletonList(new Zaehlbereich("a", "a", 10, uhr, 1_200_000_000L)),
            s,
            grenzen(),
            "test",
            x -> "{}",
            uhr);
        laufen(job, s, 100);
        assertEquals(Job.Zustand.ABGEBROCHEN, job.zustand());
        assertTrue(
            job.grund()
                .contains("zu lang: 1200 ms Rechenzeit"),
            job.grund());
        assertFalse(Files.exists(tmp.resolve(".arbeit")));
        assertFalse(Files.exists(tmp.resolve("fertig")));
    }

    @Test
    void einzelneLangeSchritteWerdenGezaehltZuVieleBrechenAb() throws Exception {
        TestUhr uhr = new TestUhr();
        Schreiber s = schreiber(100);
        Job.Grenzen g = grenzen();
        g.maxLangeSchritte = 3;
        Job job = new Job(
            java.util.Collections.<Bereich>singletonList(new Zaehlbereich("a", "a", 3, uhr, 60_000_000L)),
            s,
            g,
            "test",
            bericht -> bericht,
            uhr);
        laufen(job, s, 100);
        assertEquals(Job.Zustand.FERTIG, job.zustand(), job.grund());
        assertEquals(
            3,
            job.langeSchritte()
                .size());
        Schreiber s2 = new Schreiber(tmp.resolve(".arbeit2"), tmp.resolve("fertig2"), 100);
        s2.starten();
        Job job2 = new Job(
            java.util.Collections.<Bereich>singletonList(new Zaehlbereich("a", "a", 10, uhr, 60_000_000L)),
            s2,
            g,
            "test",
            bericht -> bericht,
            uhr);
        laufen(job2, s2, 100);
        assertEquals(Job.Zustand.ABGEBROCHEN, job2.zustand());
        assertTrue(
            job2.grund()
                .contains("zu viele lange Schritte (4)"),
            job2.grund());
        assertFalse(Files.exists(tmp.resolve("fertig2")));
    }

    @Test
    void haengenderAbschlussWirdBegrenzt() throws Exception {
        TestUhr uhr = new TestUhr();
        Schreiber s = schreiber(100);
        Job.Grenzen g = grenzen();
        g.maxDauerNanos = 50_000_000L;
        java.util.concurrent.CountDownLatch halt = new java.util.concurrent.CountDownLatch(1);
        Job job = new Job(
            java.util.Collections.<Bereich>singletonList(new Zaehlbereich("a", "a", 2, uhr, 1_000L)),
            s,
            g,
            "test",
            bericht -> {
                try {
                    halt.await(); // Meta-Erzeugung im Schreib-Thread hängt
                } catch (InterruptedException e) {
                    Thread.currentThread()
                        .interrupt();
                }
                return "{}";
            },
            uhr);
        for (int i = 0; i < 20 && job.zustand() != Job.Zustand.SCHREIBT_AB; i++) job.tick();
        assertEquals(Job.Zustand.SCHREIBT_AB, job.zustand());
        uhr.t += 100_000_000L;
        job.tick();
        assertEquals(Job.Zustand.FEHLER, job.zustand());
        assertTrue(
            job.grund()
                .contains("Abschluss dauert zu lange"),
            job.grund());
        halt.countDown();
        s.warten(10_000);
        assertFalse(Files.exists(tmp.resolve("fertig")), "abgebrochener Abschluss darf keinen Export hinterlassen");
    }

    @Test
    void pausenOhneRechenzeitBrechenNichtAb() throws Exception {
        TestUhr uhr = new TestUhr();
        Schreiber s = schreiber(100);
        Zaehlbereich b = new Zaehlbereich("a", "a", 5, uhr, 60_000_000L);
        b.nurWanduhr = true;
        Job job = new Job(
            java.util.Collections.<Bereich>singletonList(b),
            s,
            grenzen(),
            "test",
            bericht -> bericht,
            uhr);
        laufen(job, s, 100);
        assertEquals(Job.Zustand.FERTIG, job.zustand(), job.grund());
        assertTrue(
            new String(Files.readAllBytes(tmp.resolve("fertig/meta.json")), StandardCharsets.UTF_8)
                .contains("\"langsamOhneRechenzeit\":5"));
    }

    @Test
    void volleSchlangePausiertStattZuWarten() throws Exception {
        TestUhr uhr = new TestUhr();
        Schreiber s = new Schreiber(tmp.resolve(".arbeit"), tmp.resolve("fertig"), 8);
        s.testModus(2_000_000L, 0); // 2 ms je Zeile
        s.starten();
        Job.Grenzen g = grenzen();
        g.reserve = 2;
        Job job = new Job(
            java.util.Collections.<Bereich>singletonList(new Zaehlbereich("a", "a", 200, uhr, 1_000L)),
            s,
            g,
            "test",
            x -> "{}",
            uhr);
        laufen(job, s, 100_000);
        assertEquals(Job.Zustand.FERTIG, job.zustand());
        assertTrue(job.pausenSchlangeVoll() > 0, "nie pausiert");
        assertEquals(
            200,
            SchreiberTest.zeilen(tmp.resolve("fertig/a.jsonl.gz"))
                .size());
    }

    @Test
    void probelaufBegrenztJeBereichUndMeldetUebersprungenes() throws Exception {
        TestUhr uhr = new TestUhr();
        Schreiber s = schreiber(1000);
        Job.Grenzen g = grenzen();
        g.probeLimit = 10;
        Zaehlbereich a = new Zaehlbereich("a", "a", 100, uhr, 1_000L);
        Zaehlbereich b = new Zaehlbereich("b", "b", 100, uhr, 1_000L);
        b.grund = "gregtech nicht geladen";
        Job job = new Job(Arrays.asList(a, b), s, g, "probe", bericht -> bericht, uhr);
        laufen(job, s, 1000);
        assertEquals(Job.Zustand.FERTIG, job.zustand());
        assertEquals(
            10,
            SchreiberTest.zeilen(tmp.resolve("fertig/a.jsonl.gz"))
                .size());
        assertEquals(
            0,
            SchreiberTest.zeilen(tmp.resolve("fertig/b.jsonl.gz"))
                .size());
        String meta = new String(Files.readAllBytes(tmp.resolve("fertig/meta.json")), StandardCharsets.UTF_8);
        assertTrue(meta.contains("Probe: nach 10 Schritten beendet"), meta);
        assertTrue(meta.contains("übersprungen: gregtech nicht geladen"), meta);
    }

    @Test
    void fehlerInSchrittenWerdenProtokolliertUndDerBereichLaeuftWeiter() throws Exception {
        TestUhr uhr = new TestUhr();
        Schreiber s = schreiber(1000);
        Zaehlbereich a = new Zaehlbereich("a", "a", 30, uhr, 1_000L);
        a.wirftJeden = 3;
        Job job = new Job(java.util.Arrays.asList(a), s, grenzen(), "test", bericht -> bericht, uhr);
        laufen(job, s, 1000);
        assertEquals(Job.Zustand.FERTIG, job.zustand());
        assertEquals(
            20,
            SchreiberTest.zeilen(tmp.resolve("fertig/a.jsonl.gz"))
                .size());
        List<String> nu = SchreiberTest.zeilen(tmp.resolve("fertig/nicht_unterstuetzt.jsonl.gz"));
        assertEquals(10, nu.size());
        assertTrue(
            nu.get(0)
                .contains("kaputt 0"),
            nu.get(0));
    }

    @Test
    void zuVieleFehlerBeendenDenBereich() throws Exception {
        TestUhr uhr = new TestUhr();
        Schreiber s = schreiber(10_000);
        Job.Grenzen g = grenzen();
        g.maxFehlerJeBereich = 5;
        Zaehlbereich a = new Zaehlbereich("a", "a", 1000, uhr, 1_000L);
        a.wirftJeden = 1;
        Job job = new Job(java.util.Arrays.asList(a), s, g, "test", bericht -> bericht, uhr);
        laufen(job, s, 1000);
        assertEquals(Job.Zustand.FERTIG, job.zustand());
        assertEquals(5, a.i);
        assertTrue(
            new String(Files.readAllBytes(tmp.resolve("fertig/meta.json")), StandardCharsets.UTF_8)
                .contains("abgebrochen nach 5 Fehlern"));
    }

    @Test
    void mehrereBereicheTeilenSichEineDatei() throws Exception {
        TestUhr uhr = new TestUhr();
        Schreiber s = schreiber(1000);
        List<Bereich> bereiche = new ArrayList<>();
        bereiche.add(new Zaehlbereich("gt", "gt:1", 5, uhr, 1_000L));
        bereiche.add(new Zaehlbereich("x", "x", 2, uhr, 1_000L));
        bereiche.add(new Zaehlbereich("gt", "gt:2", 7, uhr, 1_000L));
        Job job = new Job(bereiche, s, grenzen(), "test", x -> "{}", uhr);
        laufen(job, s, 1000);
        assertEquals(Job.Zustand.FERTIG, job.zustand(), String.valueOf(s.fehler()));
        assertEquals(
            12,
            SchreiberTest.zeilen(tmp.resolve("fertig/gt.jsonl.gz"))
                .size());
    }

    @Test
    void gesamtdauerUndAbbruch() throws Exception {
        TestUhr uhr = new TestUhr();
        Schreiber s = schreiber(1000);
        Job.Grenzen g = grenzen();
        g.maxDauerNanos = 5_000_000L;
        Job job = new Job(
            java.util.Collections.<Bereich>singletonList(new Zaehlbereich("a", "a", 1000, uhr, 1_000_000L)),
            s,
            g,
            "test",
            x -> "{}",
            uhr);
        laufen(job, s, 1000);
        assertEquals(Job.Zustand.ABGEBROCHEN, job.zustand());
        assertNotNull(job.grund());
        assertTrue(
            job.grund()
                .contains("Gesamtdauer"));
        assertFalse(job.abbrechen("noch mal"), "zweiter Abbruch darf nichts tun");
        assertFalse(Files.exists(tmp.resolve(".arbeit")));
    }
}
