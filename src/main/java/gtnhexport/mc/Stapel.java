package gtnhexport.mc;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.oredict.OreDictionary;

import gtnhexport.job.Json;

/**
 * Wandelt Items und Flüssigkeiten in JSON und merkt sich jedes Item für {@code items.jsonl}. Nur auf dem Server-Thread
 * benutzen.
 */
public final class Stapel {

    /** Höchstens so viele Items einer Liste ohne Ore-Name werden ausgeschrieben. */
    private static final int MAX_LISTE = 8;

    private final Map<String, String> namen = new HashMap<>();
    private final Map<String, Object[]> katalog = new LinkedHashMap<>();
    private final Map<Object, String> oreListen = new IdentityHashMap<>();

    /** Baut die Zuordnung Liste → Ore-Name. Forge gibt für denselben Namen immer dieselbe Liste heraus. */
    public Stapel() {
        for (String name : OreDictionary.getOreNames()) {
            if (name == null) continue;
            oreListen.put(OreDictionary.getOres(name), name);
        }
    }

    /** JSON eines Items oder {@code null}. */
    public String json(ItemStack s) {
        if (s == null || s.getItem() == null) return "null";
        String id = Item.itemRegistry.getNameForObject(s.getItem());
        int meta = s.getItemDamage();
        boolean beliebig = meta == OreDictionary.WILDCARD_VALUE;
        String nbt = s.hasTagCompound() ? s.getTagCompound()
            .toString() : null;
        Json j = Json.objekt()
            .feld("id", id == null ? "?" + Item.getIdFromItem(s.getItem()) : id)
            .feld("m", meta)
            .feld("n", s.stackSize)
            .feld("name", name(s, id, meta, nbt, beliebig));
        if (beliebig) j.feld("beliebig", true);
        if (nbt != null) j.feld("nbt", nbt);
        if (!beliebig && id != null) katalog.putIfAbsent(id + "@" + meta, new Object[] { s.getItem(), meta });
        return j.fertig();
    }

    /** Eingang eines Werkbank-Rezepts: Item, Ore-Liste oder leer. */
    public String eingang(Object o) {
        if (o == null) return "null";
        if (o instanceof ItemStack) return json((ItemStack) o);
        if (o instanceof List) {
            String ore = oreListen.get(o);
            if (ore != null) {
                Json j = Json.objekt()
                    .feld("ore", ore);
                if (ore.startsWith("craftingTool")) j.feld("werkzeug", true);
                return j.fertig();
            }
            List<String> teile = new ArrayList<>();
            for (Object x : (List<?>) o) {
                if (teile.size() >= MAX_LISTE) break;
                teile.add(x instanceof ItemStack ? json((ItemStack) x) : Json.text(String.valueOf(x)));
            }
            return Json.objekt()
                .roh("liste", Json.liste(teile))
                .feld("ohneOreName", true)
                .feld("anzahl", ((List<?>) o).size())
                .fertig();
        }
        if (o instanceof String) return Json.objekt()
            .feld("ore", (String) o)
            .fertig();
        return Json.objekt()
            .feld(
                "unbekannt",
                o.getClass()
                    .getName())
            .fertig();
    }

    public String fluid(FluidStack f) {
        if (f == null || f.getFluid() == null) return "null";
        String name;
        try {
            name = f.getLocalizedName();
        } catch (Throwable t) {
            name = null;
        }
        return Json.objekt()
            .feld(
                "fluid",
                f.getFluid()
                    .getName())
            .feld("n", f.amount)
            .feld("name", name)
            .fertig();
    }

    public String liste(ItemStack[] stacks) {
        if (stacks == null) return "[]";
        List<String> l = new ArrayList<>(stacks.length);
        for (ItemStack s : stacks) l.add(json(s));
        return Json.liste(l);
    }

    public String fluide(FluidStack[] fs) {
        if (fs == null) return "[]";
        List<String> l = new ArrayList<>(fs.length);
        for (FluidStack f : fs) l.add(fluid(f));
        return Json.liste(l);
    }

    /** Alle bisher gesehenen Items (Item und Meta), für {@code items.jsonl}. */
    public Collection<Object[]> katalog() {
        return katalog.values();
    }

    /** Anzeigename, zwischengespeichert. Wirft nie. */
    public String name(ItemStack s, String id, int meta, String nbt, boolean beliebig) {
        String key = id + "@" + meta + (nbt == null ? "" : "#" + nbt.hashCode());
        String n = namen.get(key);
        if (n != null || namen.containsKey(key)) return n;
        try {
            ItemStack fuer = s;
            if (beliebig) {
                fuer = s.copy();
                fuer.setItemDamage(0);
            }
            n = fuer.getDisplayName();
        } catch (Throwable t) {
            n = null;
        }
        namen.put(key, n);
        return n;
    }
}
