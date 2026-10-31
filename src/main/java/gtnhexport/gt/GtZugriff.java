package gtnhexport.gt;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Zugriff auf GregTech per Reflection, damit die Mod ohne GT kompiliert und im Dev-Server ohne GT läuft. Alle Namen
 * an {@code gregtech-5.09.51.482.jar} (GTNH 2.8.4) und {@code GT5-Unofficial-5.09.54.265.jar} (GTNH 2.9.0) per
 * {@code javap} geprüft (Konzept „47 GTNH-MCP“, Geprüfte Grundlagen). Einziger Namensunterschied: die Chancen der
 * Item-Ausgänge heißen ab 5.09.54 {@code mOutputChances} statt {@code mChances}; dazu kommen dort Chancen für Item- und
 * Flüssigkeits-Ein-/Ausgänge und austauschbare Flüssigkeits-Eingänge ({@code mAltFluidInputs}).
 */
public final class GtZugriff {

    final Field rmName;
    final Method rmRezepte;
    final Method rmAmperage;
    final Map<String, Object> maps;

    final Field mInputs, mOutputs, mFluidInputs, mFluidOutputs, mChances, mDuration, mEUt, mSpecialValue, mSpecialItems,
        mEnabled, mHidden;

    /** Nur ab GT 5.09.54, sonst {@code null}: Chancen der Ein- und Flüssigkeits-Slots, Flüssigkeits-Alternativen. */
    final Field mInputChances, mFluidInputChances, mFluidOutputChances, mAltFluidInputs;

    final Object[] metaTileEntities;

    final Field matName, matAnzeige, matId, matBlast, matBlastPflicht, matSchmelz, matListe, matNeben, msMaterial,
        msMenge;
    final Method matVerarbeitungEU;
    final Collection<?> materialien;

    private final Map<Class<?>, Map<String, Object>> cache = new HashMap<>();

    private GtZugriff() throws ReflectiveOperationException {
        Class<?> rm = Class.forName("gregtech.api.recipe.RecipeMap");
        rmName = rm.getField("unlocalizedName");
        rmRezepte = rm.getMethod("getAllRecipes");
        rmAmperage = rm.getMethod("getAmperage");
        Map<?, ?> alle = (Map<?, ?>) rm.getField("ALL_RECIPE_MAPS")
            .get(null);
        maps = new LinkedHashMap<>();
        for (Map.Entry<?, ?> e : alle.entrySet()) maps.put(String.valueOf(e.getKey()), e.getValue());

        Class<?> r = Class.forName("gregtech.api.util.GTRecipe");
        mInputs = r.getField("mInputs");
        mOutputs = r.getField("mOutputs");
        mFluidInputs = r.getField("mFluidInputs");
        mFluidOutputs = r.getField("mFluidOutputs");
        mChances = einsVon(r, "mOutputChances", "mChances");
        mInputChances = oderNull(r, "mInputChances");
        mFluidInputChances = oderNull(r, "mFluidInputChances");
        mFluidOutputChances = oderNull(r, "mFluidOutputChances");
        mAltFluidInputs = oderNull(r, "mAltFluidInputs");
        mDuration = r.getField("mDuration");
        mEUt = r.getField("mEUt");
        mSpecialValue = r.getField("mSpecialValue");
        mSpecialItems = r.getField("mSpecialItems");
        mEnabled = r.getField("mEnabled");
        mHidden = r.getField("mHidden");

        metaTileEntities = (Object[]) Class.forName("gregtech.api.GregTechAPI")
            .getField("METATILEENTITIES")
            .get(null);

        Class<?> m = Class.forName("gregtech.api.enums.Materials");
        matName = m.getField("mName");
        matAnzeige = m.getField("mDefaultLocalName");
        matId = m.getField("mMetaItemSubID");
        matBlast = m.getField("mBlastFurnaceTemp");
        matBlastPflicht = m.getField("mBlastFurnaceRequired");
        matSchmelz = m.getField("mMeltingPoint");
        matListe = m.getField("mMaterialList");
        matNeben = m.getField("mOreByProducts");
        matVerarbeitungEU = m.getMethod("getProcessingMaterialTierEU");
        materialien = new ArrayList<>(
            (Collection<?>) m.getMethod("getAll")
                .invoke(null));
        Class<?> ms = Class.forName("gregtech.api.objects.MaterialStack");
        msMaterial = ms.getField("mMaterial");
        msMenge = ms.getField("mAmount");
    }

    private java.lang.reflect.Field langFeld;
    private Object langOriginal;

    /**
     * Leitet GTs Sprachdatei für die Dauer des Exports auf eine kleine Ersatzdatei um. Sonst speichert GT bei jedem
     * Namen, für den ein Schlüssel fehlt, seine ganze {@code GregTech.lang} neu (2,8 MB, 90–140 ms auf dem
     * Server-Thread; {@code GTLanguageManager.markFileDirty}, gemessen im Probelauf 2026-10-24). Für en_US liefert GT
     * dabei denselben Text, weil es abweichende Einträge ohnehin auf den englischen Standard zurücksetzt.
     */
    public void langUmleiten(java.io.File ersatz) throws ReflectiveOperationException {
        Class<?> lm = Class.forName("gregtech.api.util.GTLanguageManager");
        synchronized (lm) {
            langFeld = lm.getField("sEnglishFile");
            langOriginal = langFeld.get(null);
            if (langOriginal == null) return;
            langFeld.set(null, new net.minecraftforge.common.config.Configuration(ersatz));
        }
    }

    /** Stellt GTs Sprachdatei wieder her. Darf mehrfach aufgerufen werden. */
    public void langZurueck() {
        if (langFeld == null || langOriginal == null) return;
        try {
            synchronized (langFeld.getDeclaringClass()) {
                langFeld.set(null, langOriginal);
            }
            langOriginal = null;
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("GT-Sprachdatei nicht zurückgestellt", e);
        }
    }

    /** Lädt den Zugriff. Wirft, wenn GT fehlt oder eine Schnittstelle anders heißt als geprüft. */
    public static GtZugriff laden() throws ReflectiveOperationException {
        return new GtZugriff();
    }

    /** Das erste vorhandene öffentliche Feld; wirft mit allen Namen, wenn keins da ist. */
    static Field einsVon(Class<?> k, String... namen) throws NoSuchFieldException {
        for (String n : namen) {
            Field f = oderNull(k, n);
            if (f != null) return f;
        }
        throw new NoSuchFieldException(k.getName() + "." + String.join("/", namen));
    }

    /** Öffentliches Feld oder {@code null}, wenn es in dieser GT-Version fehlt. */
    static Field oderNull(Class<?> k, String name) {
        try {
            return k.getField(name);
        } catch (NoSuchFieldException e) {
            return null;
        }
    }

    String mapName(Object map) throws IllegalAccessException {
        return String.valueOf(rmName.get(map));
    }

    /** Öffentliches Feld einer MetaTileEntity-Klasse, zwischengespeichert; {@code null}, wenn es keins gibt. */
    Object wert(Object obj, String feld) {
        Map<String, Object> c = cache.computeIfAbsent(obj.getClass(), k -> new HashMap<>());
        Object f = c.computeIfAbsent("F" + feld, k -> {
            try {
                return obj.getClass()
                    .getField(feld);
            } catch (NoSuchFieldException e) {
                return Boolean.FALSE;
            }
        });
        if (!(f instanceof Field)) return null;
        try {
            return ((Field) f).get(obj);
        } catch (IllegalAccessException e) {
            return null;
        }
    }

    /** Ruft eine öffentliche Methode ohne Argumente auf; {@code null}, wenn es sie nicht gibt. */
    Object aufruf(Object obj, String methode) throws ReflectiveOperationException {
        Map<String, Object> c = cache.computeIfAbsent(obj.getClass(), k -> new HashMap<>());
        Object m = c.computeIfAbsent("M" + methode, k -> {
            try {
                return obj.getClass()
                    .getMethod(methode);
            } catch (NoSuchMethodException e) {
                return Boolean.FALSE;
            }
        });
        if (!(m instanceof Method)) return null;
        return ((Method) m).invoke(obj);
    }

    /** Die RecipeMaps in fester Reihenfolge (nach Name), damit Läufe vergleichbar sind. */
    public List<String> mapNamen() {
        List<String> l = new ArrayList<>(maps.keySet());
        l.sort(String::compareTo);
        return l;
    }
}
