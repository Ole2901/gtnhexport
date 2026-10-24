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
        ItemStack[] aus2 = (ItemStack[]) gt.mOutputs.get(r);
        int[] chancen = (int[]) gt.mChances.get(r);
        List<String> ausgaben = new ArrayList<>();
        if (aus2 != null) {
            for (int k = 0; k < aus2.length; k++) {
                String s = stapel.json(aus2[k]);
                int ch = chancen != null && k < chancen.length ? chancen[k] : 10000;
                ausgaben.add(
                    ch == 10000 || "null".equals(s) ? s : s.substring(0, s.length() - 1) + ",\"chance\":" + ch + "}");
            }
        }
        Json j = Json.objekt()
            .feld("map", mapName)
            .feld("amp", amperage)
            .roh("ein", stapel.liste((ItemStack[]) gt.mInputs.get(r)))
            .roh("aus", Json.liste(ausgaben))
            .roh("fein", stapel.fluide((FluidStack[]) gt.mFluidInputs.get(r)))
            .roh("faus", stapel.fluide((FluidStack[]) gt.mFluidOutputs.get(r)))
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
}
