package gtnhexport.gt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/** Feldauflösung für GT 5.09.51 (GTNH 2.8.4) und 5.09.54 (GTNH 2.9.0) und das Chancen-Format im Export. */
class GtVersionenTest {

    /** Wie GTRecipe in GT 5.09.51: nur mChances. */
    public static class Rezept51 {

        public int[] mChances;
    }

    /** Wie GTRecipe in GT 5.09.54: mOutputChances und die neuen Felder. */
    public static class Rezept54 {

        public int[] mInputChances, mOutputChances, mFluidInputChances, mFluidOutputChances;
    }

    @Test
    void ausgangsChancenInBeidenVersionen() throws Exception {
        assertEquals(
            "mChances",
            GtZugriff.einsVon(Rezept51.class, "mOutputChances", "mChances")
                .getName());
        assertEquals(
            "mOutputChances",
            GtZugriff.einsVon(Rezept54.class, "mOutputChances", "mChances")
                .getName());
        assertThrows(NoSuchFieldException.class, () -> GtZugriff.einsVon(Object.class, "mOutputChances", "mChances"));
    }

    @Test
    void neueFelderFehlenIn51OhneFehler() {
        assertNull(GtZugriff.oderNull(Rezept51.class, "mInputChances"));
        assertEquals(
            "mFluidOutputChances",
            GtZugriff.oderNull(Rezept54.class, "mFluidOutputChances")
                .getName());
    }

    @Test
    void chanceNurWennNichtSicher() {
        String s = "{\"id\":\"a\",\"m\":0,\"n\":1}";
        assertEquals(s, GtRezepteBereich.mitChance(s, null, 0));
        assertEquals(s, GtRezepteBereich.mitChance(s, new int[] { 10000 }, 0));
        assertEquals(s, GtRezepteBereich.mitChance(s, new int[] { 5000 }, 1));
        assertEquals(
            "{\"id\":\"a\",\"m\":0,\"n\":1,\"chance\":2500}",
            GtRezepteBereich.mitChance(s, new int[] { 2500 }, 0));
        assertEquals("null", GtRezepteBereich.mitChance("null", new int[] { 2500 }, 0));
    }
}
