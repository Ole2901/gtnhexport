package gtnhexport.mc;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.FurnaceRecipes;

import gtnhexport.job.Ausgabe;
import gtnhexport.job.Bereich;
import gtnhexport.job.Json;

/** Ofenrezepte (Vanilla-Ofen und alles, was dort einträgt). */
public final class OfenBereich implements Bereich {

    private final Stapel stapel;
    private List<Map.Entry<ItemStack, ItemStack>> rezepte;
    private int i;

    public OfenBereich(Stapel stapel) {
        this.stapel = stapel;
    }

    @Override
    public String datei() {
        return "smelting";
    }

    @Override
    public String name() {
        return "ofen";
    }

    @Override
    @SuppressWarnings("unchecked")
    public boolean schritt(Ausgabe aus) {
        if (rezepte == null) rezepte = new ArrayList<>(
            ((Map<ItemStack, ItemStack>) FurnaceRecipes.smelting()
                .getSmeltingList()).entrySet());
        if (i >= rezepte.size()) return false;
        Map.Entry<ItemStack, ItemStack> e = rezepte.get(i++);
        aus.zeile(
            datei(),
            Json.objekt()
                .roh("ein", stapel.json(e.getKey()))
                .roh("aus", stapel.json(e.getValue()))
                .fertig());
        return i < rezepte.size();
    }
}
