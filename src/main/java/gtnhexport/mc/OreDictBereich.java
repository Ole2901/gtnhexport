package gtnhexport.mc;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.item.ItemStack;
import net.minecraftforge.oredict.OreDictionary;

import gtnhexport.job.Ausgabe;
import gtnhexport.job.Bereich;
import gtnhexport.job.Json;

/** Das Ore Dictionary: je Name eine Zeile mit allen Items. */
public final class OreDictBereich implements Bereich {

    private final Stapel stapel;
    private String[] namen;
    private int i;

    public OreDictBereich(Stapel stapel) {
        this.stapel = stapel;
    }

    @Override
    public String datei() {
        return "oredict";
    }

    @Override
    public String name() {
        return "oredict";
    }

    @Override
    public boolean schritt(Ausgabe aus) {
        if (namen == null) namen = OreDictionary.getOreNames()
            .clone();
        if (i >= namen.length) return false;
        String name = namen[i++];
        if (name == null) return i < namen.length;
        List<String> items = new ArrayList<>();
        for (ItemStack s : OreDictionary.getOres(name)) items.add(stapel.json(s));
        aus.zeile(
            datei(),
            Json.objekt()
                .feld("name", name)
                .roh("items", Json.liste(items))
                .fertig());
        return i < namen.length;
    }
}
