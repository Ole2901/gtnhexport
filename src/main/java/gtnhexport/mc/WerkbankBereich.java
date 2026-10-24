package gtnhexport.mc;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.CraftingManager;
import net.minecraft.item.crafting.IRecipe;
import net.minecraft.item.crafting.ShapedRecipes;
import net.minecraft.item.crafting.ShapelessRecipes;
import net.minecraftforge.oredict.ShapedOreRecipe;
import net.minecraftforge.oredict.ShapelessOreRecipe;

import gtnhexport.job.Ausgabe;
import gtnhexport.job.Bereich;
import gtnhexport.job.Json;

/**
 * Alle Werkbank-Rezepte aus dem {@link CraftingManager}. Shaped und Shapeless, Vanilla und Ore (dazu gehören die
 * GT-Rezepte, die von den Ore-Rezepten erben). Andere Rezeptklassen kommen mit Klassenname und Ausgabe nach
 * {@code nicht_unterstuetzt}.
 */
public final class WerkbankBereich implements Bereich {

    /** AE2 (rv3): eigene Rezeptklassen, per Reflection, damit die Mod ohne AE2 läuft. {@code null}, wenn AE2 fehlt. */
    private static final Class<?> AE_SHAPED = klasse("appeng.recipes.game.ShapedRecipe");
    private static final Class<?> AE_SHAPELESS = klasse("appeng.recipes.game.ShapelessRecipe");

    private static final Field ORE_BREITE = feld("width");
    private static final Field ORE_HOEHE = feld("height");

    private final Stapel stapel;
    private List<IRecipe> rezepte;
    private int i;

    public WerkbankBereich(Stapel stapel) {
        this.stapel = stapel;
    }

    @Override
    public String datei() {
        return "crafting";
    }

    @Override
    public String name() {
        return "werkbank";
    }

    @Override
    @SuppressWarnings("unchecked")
    public boolean schritt(Ausgabe aus) throws Exception {
        if (rezepte == null) rezepte = new ArrayList<>(
            (List<IRecipe>) CraftingManager.getInstance()
                .getRecipeList());
        if (i >= rezepte.size()) return false;
        IRecipe r = rezepte.get(i++);
        ItemStack out = r.getRecipeOutput();
        String klasse = r.getClass()
            .getName();
        Json j = Json.objekt()
            .feld(
                "klasse",
                r.getClass()
                    .getSimpleName());
        if (r instanceof ShapedOreRecipe) {
            Object[] ein = ((ShapedOreRecipe) r).getInput();
            j.feld("typ", "shaped")
                .feld("b", ORE_BREITE.getInt(r))
                .feld("h", ORE_HOEHE.getInt(r))
                .roh("raster", eingaenge(ein));
        } else if (r instanceof ShapelessOreRecipe) {
            j.feld("typ", "shapeless")
                .roh(
                    "zutaten",
                    eingaenge(
                        ((ShapelessOreRecipe) r).getInput()
                            .toArray()));
        } else if (r instanceof ShapedRecipes) {
            ShapedRecipes s = (ShapedRecipes) r;
            j.feld("typ", "shaped")
                .feld("b", s.recipeWidth)
                .feld("h", s.recipeHeight)
                .roh("raster", eingaenge(s.recipeItems));
        } else if (r instanceof ShapelessRecipes) {
            j.feld("typ", "shapeless")
                .roh("zutaten", eingaenge(((ShapelessRecipes) r).recipeItems.toArray()));
        } else if (AE_SHAPED != null && AE_SHAPED.isInstance(r) || AE_SHAPELESS != null && AE_SHAPELESS.isInstance(r)) {
            try {
                if (AE_SHAPED.isInstance(r)) j.feld("typ", "shaped")
                    .feld("b", ((Number) aufruf(r, "getWidth")).intValue())
                    .feld("h", ((Number) aufruf(r, "getHeight")).intValue())
                    .feld("aktiv", Boolean.TRUE.equals(aufruf(r, "isEnabled")))
                    .roh("raster", aeEingaenge(((Object[]) aufruf(r, "getInput"))));
                else j.feld("typ", "shapeless")
                    .feld("aktiv", Boolean.TRUE.equals(aufruf(r, "isEnabled")))
                    .roh("zutaten", aeEingaenge(((List<?>) aufruf(r, "getInput")).toArray()));
            } catch (java.lang.reflect.InvocationTargetException e) {
                // AE2 wirft z. B. MissingIngredientError für abgeschaltete Funktionen: nicht abbildbar, kein Fehler
                aus.nichtUnterstuetzt(
                    name(),
                    klasse + " (" + e.getCause() + ")",
                    Json.objekt()
                        .roh("aus", stapel.json(out))
                        .fertig());
                return i < rezepte.size();
            }
        } else {
            aus.nichtUnterstuetzt(
                name(),
                klasse,
                Json.objekt()
                    .roh("aus", stapel.json(out))
                    .fertig());
            return i < rezepte.size();
        }
        j.roh("aus", stapel.json(out));
        aus.zeile(datei(), j.fertig());
        return i < rezepte.size();
    }

    private String eingaenge(Object[] ein) {
        List<String> l = new ArrayList<>(ein.length);
        for (Object o : ein) l.add(stapel.eingang(o));
        return Json.liste(l);
    }

    /** Eingänge eines AE2-Rezepts: ItemStack, ItemStack[], Ore-Liste oder AE2-IIngredient. */
    private String aeEingaenge(Object[] ein) throws Exception {
        List<String> l = new ArrayList<>(ein.length);
        for (Object o : ein) l.add(aeTeil(o));
        return Json.liste(l);
    }

    private String aeTeil(Object o) throws Exception {
        if (o == null || o instanceof ItemStack || o instanceof List) return stapel.eingang(o);
        if (o instanceof ItemStack[]) return alternativen((ItemStack[]) o);
        java.lang.reflect.Method set = methode(o.getClass(), "getItemStackSet");
        if (set == null) return Json.objekt()
            .feld(
                "unbekannt",
                o.getClass()
                    .getName())
            .fertig();
        if (Boolean.TRUE.equals(aufruf(o, "isAir"))) return "null";
        if ("oredictionary".equals(aufruf(o, "getNameSpace"))) return Json.objekt()
            .feld("ore", String.valueOf(aufruf(o, "getItemName")))
            .fertig();
        return alternativen((ItemStack[]) set.invoke(o));
    }

    private String alternativen(ItemStack[] s) {
        if (s == null || s.length == 0) return "null";
        if (s.length == 1) return stapel.json(s[0]);
        return stapel.eingang(java.util.Arrays.asList(s));
    }

    private static final java.util.Map<String, java.lang.reflect.Method> METHODEN = new java.util.HashMap<>();

    private static java.lang.reflect.Method methode(Class<?> k, String name) {
        String schl = k.getName() + "#" + name;
        if (METHODEN.containsKey(schl)) return METHODEN.get(schl);
        java.lang.reflect.Method m;
        try {
            m = k.getMethod(name);
        } catch (NoSuchMethodException e) {
            m = null;
        }
        METHODEN.put(schl, m);
        return m;
    }

    private static Object aufruf(Object o, String name) throws Exception {
        java.lang.reflect.Method m = methode(o.getClass(), name);
        if (m == null) throw new NoSuchMethodException(
            o.getClass()
                .getName() + "."
                + name);
        return m.invoke(o);
    }

    private static Class<?> klasse(String name) {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException | LinkageError e) {
            return null;
        }
    }

    private static Field feld(String name) {
        try {
            Field f = ShapedOreRecipe.class.getDeclaredField(name);
            f.setAccessible(true);
            return f;
        } catch (NoSuchFieldException e) {
            throw new IllegalStateException("ShapedOreRecipe." + name + " fehlt", e);
        }
    }
}
