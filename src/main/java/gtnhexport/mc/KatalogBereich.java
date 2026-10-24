package gtnhexport.mc;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraftforge.oredict.OreDictionary;

import gtnhexport.job.Ausgabe;
import gtnhexport.job.Bereich;
import gtnhexport.job.Json;

/**
 * {@code items.jsonl}: jedes Item (mit Meta), das in einem Rezept, im Ore Dictionary oder bei GT vorkam, mit
 * Anzeigename und Ore-Namen. Läuft als letzter Bereich, weil er sammelt, was die anderen gesehen haben.
 */
public final class KatalogBereich implements Bereich {

    private final Stapel stapel;
    private List<Object[]> eintraege;
    private int i;

    public KatalogBereich(Stapel stapel) {
        this.stapel = stapel;
    }

    @Override
    public String datei() {
        return "items";
    }

    @Override
    public String name() {
        return "items";
    }

    @Override
    public boolean schritt(Ausgabe aus) {
        if (eintraege == null) eintraege = new ArrayList<>(stapel.katalog());
        if (i >= eintraege.size()) return false;
        Object[] e = eintraege.get(i++);
        Item it = (Item) e[0];
        int meta = (Integer) e[1];
        ItemStack s = new ItemStack(it, 1, meta);
        String id = Item.itemRegistry.getNameForObject(it);
        List<String> ores = new ArrayList<>();
        for (int oreId : OreDictionary.getOreIDs(s)) ores.add(OreDictionary.getOreName(oreId));
        aus.zeile(
            datei(),
            Json.objekt()
                .feld("id", id)
                .feld("num", Item.getIdFromItem(it))
                .feld("m", meta)
                .feld("name", stapel.name(s, id, meta, null, false))
                .texte("ore", ores)
                .fertig());
        return i < eintraege.size();
    }
}
