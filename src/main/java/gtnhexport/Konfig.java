package gtnhexport;

import java.io.File;

import net.minecraftforge.common.config.Configuration;

import gtnhexport.job.Job;

/** Einstellungen aus {@code config/gtnhexport.cfg}. */
public final class Konfig {

    public int budgetMs;
    public int schrittGrenzeMs;
    public int schrittHartMs;
    public int maxLangeSchritte;
    public int maxDauerMin;
    public int maxGroesseMB;
    public int schlange;
    public int probeLimit;

    public static Konfig lade(File datei) {
        Configuration c = new Configuration(datei);
        Konfig k = new Konfig();
        String g = "export";
        k.budgetMs = c.getInt("budgetMs", g, 10, 1, 40, "Zeitbudget je Server-Tick in ms (ein Tick hat 50 ms)");
        k.schrittGrenzeMs = c
            .getInt("schrittGrenzeMs", g, 50, 5, 1000, "Schritte mit mehr Rechenzeit werden gezählt und protokolliert");
        k.schrittHartMs = c.getInt(
            "schrittHartMs",
            g,
            1000,
            50,
            60000,
            "Ein einzelner Schritt mit mehr Rechenzeit bricht den Export sofort ab");
        k.maxLangeSchritte = c.getInt(
            "maxLangeSchritte",
            g,
            300,
            0,
            100000,
            "So viele Schritte über schrittGrenzeMs sind erlaubt, danach Abbruch");
        k.maxDauerMin = c.getInt("maxDauerMin", g, 60, 1, 600, "Höchstdauer eines Exports in Minuten");
        k.maxGroesseMB = c.getInt("maxGroesseMB", g, 1000, 1, 20000, "Höchstgröße eines Exports (komprimiert) in MB");
        k.schlange = c
            .getInt("schlange", g, 20000, 1000, 1000000, "Plätze in der Schlange zum Schreib-Thread (Zeilen)");
        k.probeLimit = c
            .getInt("probeLimit", g, 1000, 1, 1000000, "Schritte je Bereich beim Probelauf (/gtnhexport start probe)");
        if (c.hasChanged()) c.save();
        return k;
    }

    public Job.Grenzen grenzen(boolean probe) {
        Job.Grenzen g = new Job.Grenzen();
        g.budgetNanos = budgetMs * 1_000_000L;
        g.schrittGrenzeNanos = schrittGrenzeMs * 1_000_000L;
        g.schrittHartNanos = schrittHartMs * 1_000_000L;
        g.maxLangeSchritte = maxLangeSchritte;
        g.maxDauerNanos = maxDauerMin * 60L * 1_000_000_000L;
        g.maxBytes = maxGroesseMB * 1024L * 1024L;
        g.probeLimit = probe ? probeLimit : 0;
        return g;
    }
}
