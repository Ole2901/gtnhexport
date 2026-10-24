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
