package gtnhexport.gt;

import java.util.Arrays;

import net.minecraft.item.ItemStack;

import gtnhexport.job.Ausgabe;
import gtnhexport.job.Bereich;
import gtnhexport.job.Json;
import gtnhexport.mc.Stapel;

/**
 * Alle GT-MetaTileEntities (Maschinen, Kabel, Rohre, Hatches …) mit mID, Tier, Ein- und Ausgängen, RecipeMap und
 * Tooltip. Der Tooltip enthält zum Beispiel die Rohrkapazität („Fluid Capacity: … L/sec“).
 */
public final class GtMaschinenBereich implements Bereich {

    /** So viele leere Plätze im Array überspringt ein Schritt höchstens. */
    private static final int MAX_LEER_JE_SCHRITT = 512;

    private final GtZugriff gt;
    private final Stapel stapel;
    private int i;

    public GtMaschinenBereich(GtZugriff gt, Stapel stapel) {
        this.gt = gt;
        this.stapel = stapel;
    }

    @Override
    public String datei() {
        return "machines";
    }

    @Override
    public String name() {
        return "gt:maschinen";
    }

    @Override
    public boolean schritt(Ausgabe aus) throws Exception {
        Object[] alle = gt.metaTileEntities;
        int leer = 0;
        while (i < alle.length && alle[i] == null && leer < MAX_LEER_JE_SCHRITT) {
            i++;
            leer++;
        }
        if (i >= alle.length) return false;
        if (alle[i] == null) return true;
        int mid = i++;
        Object mte = alle[mid];
        Json j = Json.objekt()
            .feld("mid", mid)
            .feld(
                "klasse",
                mte.getClass()
                    .getName());
        try {
            j.feld("metaName", String.valueOf(gt.aufruf(mte, "getMetaName")));
        } catch (ReflectiveOperationException | LinkageError e) {
            j.feld("metaNameFehler", ursache(e));
        }
        try {
            Object s = mte.getClass()
                .getMethod("getStackForm", long.class)
                .invoke(mte, 1L);
            if (s instanceof ItemStack) j.roh("item", stapel.json((ItemStack) s));
        } catch (ReflectiveOperationException | LinkageError e) {
            j.feld("itemFehler", ursache(e));
        }
        Object tier = gt.wert(mte, "mTier");
        if (tier instanceof Number) j.feld("tier", ((Number) tier).intValue());
        Object ein = gt.wert(mte, "mInputSlotCount");
        if (ein instanceof Number) j.feld("eingaenge", ((Number) ein).intValue());
        Object ausg = gt.wert(mte, "mOutputItems");
        if (ausg instanceof Object[]) j.feld("ausgaenge", ((Object[]) ausg).length);
        try {
            Object map = gt.aufruf(mte, "getRecipeMap");
            if (map != null) j.feld("map", gt.mapName(map));
        } catch (ReflectiveOperationException | LinkageError e) {
            j.feld("mapFehler", ursache(e));
        }
        try {
            Object d = gt.aufruf(mte, "getDescription");
            if (d instanceof String[]) j.texte("tooltip", Arrays.asList((String[]) d));
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            j.feld("tooltipFehler", ursache(e));
        }
        // Für die Regenregel des Planungsbegleiters: BaseMetaTileEntity schadet Regen nur, wenn getEUCapacity()
        // (= maxEUStore()) > 0 und willExplodeInRain() (GT 5.09.51.482, BaseMetaTileEntity Z. 406–425; in 5.09.54.265
        // gleich, nur in handleRainExposure() ausgelagert).
        for (String[] f : new String[][] { { "isElectric", "elektrisch" }, { "maxEUStore", "euSpeicher" },
            { "willExplodeInRain", "explodiertImRegen" } }) {
            try {
                Object w = gt.aufruf(mte, f[0]);
                if (w instanceof Boolean) j.feld(f[1], (Boolean) w);
                else if (w instanceof Number) j.feld(f[1], ((Number) w).longValue());
                else j.feld(f[1] + "Fehler", "keine Methode " + f[0]);
            } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
                j.feld(f[1] + "Fehler", ursache(e));
            }
        }
        aus.zeile(datei(), j.fertig());
        return i < alle.length;
    }

    /** Bei Reflection die eigentliche Ursache statt der InvocationTargetException. */
    private static String ursache(Throwable e) {
        Throwable t = e instanceof java.lang.reflect.InvocationTargetException && e.getCause() != null ? e.getCause()
            : e;
        return String.valueOf(t);
    }
}
