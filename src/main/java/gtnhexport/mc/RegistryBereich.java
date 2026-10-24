package gtnhexport.mc;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.item.Item;

import gtnhexport.job.Ausgabe;
import gtnhexport.job.Bereich;
import gtnhexport.job.Json;

/**
 * Alle registrierten Items mit numerischer ID des Servers. Die Welt speichert Items als Zahl, die Zuordnung steht in
 * {@code level.dat}; diese Datei dient dem Importer zur Gegenprobe.
 */
public final class RegistryBereich implements Bereich {

    private List<Item> items;
    private int i;

    @Override
    public String datei() {
        return "registry";
    }

    @Override
    public String name() {
        return "registry";
    }

    @Override
    public boolean schritt(Ausgabe aus) {
        if (items == null) {
            items = new ArrayList<>();
            for (Object o : Item.itemRegistry) items.add((Item) o);
        }
        if (i >= items.size()) return false;
        Item it = items.get(i++);
        aus.zeile(
            datei(),
            Json.objekt()
                .feld("id", Item.itemRegistry.getNameForObject(it))
                .feld("num", Item.getIdFromItem(it))
                .feld(
                    "klasse",
                    it.getClass()
                        .getName())
                .feld("subtypes", it.getHasSubtypes())
                .feld("maxStack", it.getItemStackLimit())
                .fertig());
        return i < items.size();
    }
}
