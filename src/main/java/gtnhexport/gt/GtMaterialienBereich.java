package gtnhexport.gt;

import java.util.ArrayList;
import java.util.List;

import gtnhexport.job.Ausgabe;
import gtnhexport.job.Bereich;
import gtnhexport.job.Json;

/** Alle GT-Materialien mit Zusammensetzung, Nebenprodukten, Blast-Temperatur und EBF-Pflicht. */
public final class GtMaterialienBereich implements Bereich {

    private final GtZugriff gt;
    private Object[] alle;
    private int i;

    public GtMaterialienBereich(GtZugriff gt) {
        this.gt = gt;
    }

    @Override
    public String datei() {
        return "materials";
    }

    @Override
    public String name() {
        return "gt:materialien";
    }

    @Override
    public boolean schritt(Ausgabe aus) throws Exception {
        if (alle == null) alle = gt.materialien.toArray();
        if (i >= alle.length) return false;
        Object m = alle[i++];
        List<String> zus = new ArrayList<>();
        Object liste = gt.matListe.get(m);
        if (liste instanceof List) {
            for (Object ms : (List<?>) liste) {
                Object mat = gt.msMaterial.get(ms);
                zus.add(
                    Json.objekt()
                        .feld("mat", mat == null ? null : String.valueOf(gt.matName.get(mat)))
                        .feld("n", gt.msMenge.getLong(ms))
                        .fertig());
            }
        }
        List<String> neben = new ArrayList<>();
        Object nl = gt.matNeben.get(m);
        if (nl instanceof List) for (Object x : (List<?>) nl) neben.add(String.valueOf(gt.matName.get(x)));
        aus.zeile(
            datei(),
            Json.objekt()
                .feld("name", String.valueOf(gt.matName.get(m)))
                .feld("anzeige", String.valueOf(gt.matAnzeige.get(m)))
                .feld("id", gt.matId.getInt(m))
                .feld("blastTemp", ((Number) gt.matBlast.get(m)).intValue())
                .feld("blastPflicht", gt.matBlastPflicht.getBoolean(m))
                .feld("schmelzpunkt", gt.matSchmelz.getInt(m))
                .feld("verarbeitungEU", ((Number) gt.matVerarbeitungEU.invoke(m)).intValue())
                .roh("zusammensetzung", Json.liste(zus))
                .texte("nebenprodukte", neben)
                .fertig());
        return i < alle.length;
    }
}
