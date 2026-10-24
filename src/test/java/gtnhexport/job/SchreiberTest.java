package gtnhexport.job;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SchreiberTest {

    @TempDir
    Path tmp;

    static List<String> zeilen(Path gz) throws IOException {
        List<String> l = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(
            new InputStreamReader(new GZIPInputStream(Files.newInputStream(gz)), StandardCharsets.UTF_8))) {
            for (String z; (z = r.readLine()) != null;) l.add(z);
        }
        return l;
    }

    static String sha(Path p) throws Exception {
        return Schreiber.hex(
            MessageDigest.getInstance("SHA-256")
                .digest(Files.readAllBytes(p)));
    }

    static void warteAufEnde(Schreiber s) throws InterruptedException {
        s.warten(10_000);
        assertFalse(s.zustand() == Schreiber.Zustand.LAEUFT, "Schreiber läuft noch");
    }

    @Test
    void schreibtUndBenenntErstAmEndeUm() throws Exception {
        Path arbeit = tmp.resolve(".arbeit-x"), ziel = tmp.resolve("x");
        Schreiber s = new Schreiber(arbeit, ziel, 100);
        s.starten();
        assertTrue(s.anbieten("a", "{\"i\":1}"));
        assertTrue(s.anbieten("b", "{\"i\":2}"));
        assertTrue(s.anbieten("a", "{\"i\":3}"));
        assertTrue(s.schliessen("a"));
        assertTrue(s.abschliessen(() -> "{\"meta\":true}"));
        warteAufEnde(s);
        assertEquals(Schreiber.Zustand.FERTIG, s.zustand());
        assertFalse(Files.exists(arbeit));
        assertEquals(java.util.Arrays.asList("{\"i\":1}", "{\"i\":3}"), zeilen(ziel.resolve("a.jsonl.gz")));
        assertEquals(java.util.Arrays.asList("{\"i\":2}"), zeilen(ziel.resolve("b.jsonl.gz")));
        assertEquals(
            "{\"meta\":true}",
            new String(Files.readAllBytes(ziel.resolve("meta.json")), StandardCharsets.UTF_8));
        String fertig = new String(Files.readAllBytes(ziel.resolve("fertig.json")), StandardCharsets.UTF_8);
        assertTrue(fertig.contains("\"a.jsonl.gz\":{\"zeilen\":2,"), fertig);
        assertTrue(fertig.contains("\"b.jsonl.gz\":{\"zeilen\":1,"), fertig);
        assertTrue(fertig.contains(sha(ziel.resolve("a.jsonl.gz"))), "SHA von a stimmt");
        assertTrue(fertig.contains(sha(ziel.resolve("meta.json"))), "SHA von meta stimmt");
    }

    @Test
    void leereDateiWirdAngelegt() throws Exception {
        Path ziel = tmp.resolve("x");
        Schreiber s = new Schreiber(tmp.resolve(".arbeit-x"), ziel, 10);
        s.starten();
        assertTrue(s.schliessen("leer"));
        assertTrue(s.abschliessen(() -> "{}"));
        warteAufEnde(s);
        assertEquals(java.util.Collections.<String>emptyList(), zeilen(ziel.resolve("leer.jsonl.gz")));
        assertTrue(
            new String(Files.readAllBytes(ziel.resolve("fertig.json")), StandardCharsets.UTF_8)
                .contains("\"leer.jsonl.gz\":{\"zeilen\":0,"));
    }

    @Test
    void abbruchLoeschtArbeitsordner() throws Exception {
        Path arbeit = tmp.resolve(".arbeit-x"), ziel = tmp.resolve("x");
        Schreiber s = new Schreiber(arbeit, ziel, 100);
        s.starten();
        for (int i = 0; i < 50; i++) s.anbieten("a", "{}");
        s.abbrechen();
        warteAufEnde(s);
        assertEquals(Schreiber.Zustand.ABGEBROCHEN, s.zustand());
        assertFalse(Files.exists(arbeit));
        assertFalse(Files.exists(ziel));
    }

    @Test
    void schreibfehlerLoeschtArbeitsordner() throws Exception {
        Path arbeit = tmp.resolve(".arbeit-x"), ziel = tmp.resolve("x");
        Schreiber s = new Schreiber(arbeit, ziel, 100);
        s.testModus(0, 5);
        s.starten();
        for (int i = 0; i < 10; i++) s.anbieten("a", "{}");
        s.abschliessen(() -> "{}");
        warteAufEnde(s);
        assertEquals(Schreiber.Zustand.FEHLER, s.zustand());
        assertTrue(
            String.valueOf(s.fehler())
                .contains("Testfehler"));
        assertFalse(Files.exists(arbeit));
        assertFalse(Files.exists(ziel));
    }

    @Test
    void anbietenWartetNieAuchWennDerSchreiberLangsamIst() throws Exception {
        Schreiber s = new Schreiber(tmp.resolve(".arbeit-x"), tmp.resolve("x"), 2);
        s.testModus(200_000_000L, 0); // 200 ms je Zeile
        s.starten();
        long t0 = System.nanoTime();
        int angenommen = 0;
        for (int i = 0; i < 10; i++) if (s.anbieten("a", "{}")) angenommen++;
        long dauerMs = (System.nanoTime() - t0) / 1_000_000;
        assertTrue(dauerMs < 100, "anbieten hat gewartet: " + dauerMs + " ms");
        assertTrue(angenommen <= 3, "Schlange war nicht begrenzt: " + angenommen);
        s.abbrechen();
        warteAufEnde(s);
    }

    @Test
    void vorhandenerOrdnerWirdNichtUeberschrieben() throws Exception {
        Files.createDirectories(tmp.resolve("x"));
        Schreiber s = new Schreiber(tmp.resolve(".arbeit-x"), tmp.resolve("x"), 10);
        assertThrows(IOException.class, s::starten);
    }

    @Test
    void jsonMaskiertSonderzeichen() {
        assertEquals(
            "{\"a\":\"x\\\"y\\\\z\\n\\u0001\"}",
            Json.objekt()
                .feld("a", "x\"y\\z\n\u0001")
                .fertig());
        assertEquals(
            "{\"n\":3,\"l\":[\"a\"],\"r\":[1,null]}",
            Json.objekt()
                .feld("n", 3)
                .texte("l", java.util.Arrays.asList("a"))
                .roh("r", Json.liste(java.util.Arrays.asList("1", null)))
                .fertig());
    }

    @Test
    void textlisteMitLeeremEintragBleibtGueltig() {
        assertEquals(
            "{\"t\":[\"a\",null,\"b\"],\"x\":1}",
            Json.objekt()
                .texte("t", java.util.Arrays.asList("a", null, "b"))
                .feld("x", 1)
                .fertig());
    }
}
