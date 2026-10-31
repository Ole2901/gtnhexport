package gtnhexport.gt;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import gtnhexport.job.Ausgabe;
import gtnhexport.job.Bereich;
import gtnhexport.job.Json;
import gtnhexport.mc.Stapel;

/**
 * Alle Rezepte einer GT-RecipeMap (GT, GT++, Bartworks …). Die Dauer ist schon die von GTNHRates verkürzte (der Mixin
 * greift beim Eintragen). Eingänge mit Menge 0 werden nicht verbraucht (Circuits, Shapes, Molds).
 */
public final class GtRezepteBereich implements Bereich {

    private final GtZugriff gt;
    private final Stapel stapel;
    private final String mapKey;
    private Object map;
    private String mapName;
    private int amperage;
    private Object[] rezepte;
    private int i;

    public GtRezepteBereich(GtZugriff gt, Stapel stapel, String mapKey) {
        this.gt = gt;
        this.stapel = stapel;
        this.mapKey = mapKey;
    }

    @Override
    public String datei() {
        return "gtrecipes";
    }

    @Override
    public String name() {
        return "gt:" + mapKey;
    }

    @Override
    public boolean schritt(Ausgabe aus) throws Exception {
        if (rezepte == null) {
            map = gt.maps.get(mapKey);
            mapName = gt.mapName(map);
            amperage = ((Number) gt.rmAmperage.invoke(map)).intValue();
            rezepte = ((java.util.Collection<?>) gt.rmRezepte.invoke(map)).toArray();
        }
        if (i >= rezepte.length) return false;
        Object r = rezepte[i++];
        // Chancen (10000 = sicher) stehen als "chance" am Eintrag; bei Eingängen (ab GT 5.09.54) ist es die Chance,
        // dass der Eingang verbraucht wird. Bis 5.09.51 gibt es nur Chancen der Item-Ausgänge.
        ItemStack[] ein = (ItemStack[]) gt.mInputs.get(r);
        int[] einCh = chancen(gt.mInputChances, r);
        List<String> eingaben = new ArrayList<>();
        if (ein != null) for (int k = 0; k < ein.length; k++) eingaben.add(mitChance(stapel.json(ein[k]), einCh, k));
        ItemStack[] aus2 = (ItemStack[]) gt.mOutputs.get(r);
        int[] ausCh = chancen(gt.mChances, r);
        List<String> ausgaben = new ArrayList<>();
        if (aus2 != null) for (int k = 0; k < aus2.length; k++) ausgaben.add(mitChance(stapel.json(aus2[k]), ausCh, k));
        // Flüssigkeits-Eingänge: ab GT 5.09.54 kann ein Slot austauschbar sein (mAltFluidInputs, z. B. Wasser,
        // destilliertes Wasser oder Lubricant beim Cutting Machine). mFluidInputs hält dann die erste Alternative,
        // "alt" listet alle (die erste zuerst).
        FluidStack[] fein = (FluidStack[]) gt.mFluidInputs.get(r);
        int[] feinCh = chancen(gt.mFluidInputChances, r);
        FluidStack[][] alt = gt.mAltFluidInputs == null ? null : (FluidStack[][]) gt.mAltFluidInputs.get(r);
        List<String> feingaben = new ArrayList<>();
        if (fein != null) for (int k = 0; k < fein.length; k++) {
            String s = mitChance(stapel.fluid(fein[k]), feinCh, k);
            if (alt != null && k < alt.length && alt[k] != null && alt[k].length > 1 && !"null".equals(s))
                s = s.substring(0, s.length() - 1) + ",\"alt\":" + stapel.fluide(alt[k]) + "}";
            feingaben.add(s);
        }
        FluidStack[] faus = (FluidStack[]) gt.mFluidOutputs.get(r);
        int[] fausCh = chancen(gt.mFluidOutputChances, r);
        List<String> fausgaben = new ArrayList<>();
        if (faus != null)
            for (int k = 0; k < faus.length; k++) fausgaben.add(mitChance(stapel.fluid(faus[k]), fausCh, k));
        Json j = Json.objekt()
            .feld("map", mapName)
            .feld("amp", amperage)
            .roh("ein", Json.liste(eingaben))
            .roh("aus", Json.liste(ausgaben))
            .roh("fein", Json.liste(feingaben))
            .roh("faus", Json.liste(fausgaben))
            .feld("eut", gt.mEUt.getInt(r))
            .feld("dauer", gt.mDuration.getInt(r))
            .feld("special", gt.mSpecialValue.getInt(r))
            .feld("aktiv", gt.mEnabled.getBoolean(r))
            .feld("versteckt", gt.mHidden.getBoolean(r));
        Object si = gt.mSpecialItems.get(r);
        if (si instanceof ItemStack)
            j.roh("specialItems", Json.liste(java.util.Collections.singletonList(stapel.json((ItemStack) si))));
        else if (si instanceof ItemStack[]) j.roh("specialItems", stapel.liste((ItemStack[]) si));
        else if (si != null) j.feld(
            "specialItemsKlasse",
            si.getClass()
                .getName());
        aus.zeile(datei(), j.fertig());
        return i < rezepte.length;
    }

    /** Chancen-Array eines Rezepts; {@code null}, wenn das Feld in dieser GT-Version fehlt oder leer ist. */
    private static int[] chancen(java.lang.reflect.Field f, Object r) throws IllegalAccessException {
        return f == null ? null : (int[]) f.get(r);
    }

    /** Hängt {@code "chance"} an ein JSON-Objekt, wenn sie nicht 10000 (sicher) ist. */
    static String mitChance(String s, int[] chancen, int k) {
        int ch = chancen != null && k < chancen.length ? chancen[k] : 10000;
        return ch == 10000 || "null".equals(s) ? s : s.substring(0, s.length() - 1) + ",\"chance\":" + ch + "}";
    }
}
