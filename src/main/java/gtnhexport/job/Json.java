package gtnhexport.job;

import java.util.Collection;
import java.util.Map;

/** Kleiner JSON-Baukasten für eine Zeile, ohne Abhängigkeiten. Reihenfolge der Felder bleibt erhalten. */
public final class Json {

    private final StringBuilder sb = new StringBuilder(128);
    private boolean erstes = true;

    private Json() {
        sb.append('{');
    }

    public static Json objekt() {
        return new Json();
    }

    public Json feld(String name, String wert) {
        if (wert == null) return this;
        schluessel(name);
        text(sb, wert);
        return this;
    }

    public Json feld(String name, long wert) {
        schluessel(name);
        sb.append(wert);
        return this;
    }

    public Json feld(String name, double wert) {
        schluessel(name);
        sb.append(wert);
        return this;
    }

    public Json feld(String name, boolean wert) {
        schluessel(name);
        sb.append(wert);
        return this;
    }

    /** Fertiges JSON (Objekt oder Liste) roh einsetzen. */
    public Json roh(String name, String json) {
        if (json == null) return this;
        schluessel(name);
        sb.append(json);
        return this;
    }

    public Json texte(String name, Collection<String> werte) {
        if (werte == null) return this;
        schluessel(name);
        sb.append('[');
        boolean e = true;
        for (String w : werte) {
            if (!e) sb.append(',');
            e = false;
            if (w == null) sb.append("null");
            else text(sb, w);
        }
        sb.append(']');
        return this;
    }

    public Json zahlen(String name, long[] werte) {
        if (werte == null) return this;
        schluessel(name);
        sb.append('[');
        for (int i = 0; i < werte.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(werte[i]);
        }
        sb.append(']');
        return this;
    }

    /** Map von Text auf Zahl, z. B. Zähler je Klasse. */
    public Json zaehler(String name, Map<String, ? extends Number> werte) {
        schluessel(name);
        sb.append('{');
        boolean e = true;
        for (Map.Entry<String, ? extends Number> x : werte.entrySet()) {
            if (!e) sb.append(',');
            e = false;
            text(sb, x.getKey());
            sb.append(':')
                .append(x.getValue());
        }
        sb.append('}');
        return this;
    }

    public String fertig() {
        return sb.toString() + "}";
    }

    @Override
    public String toString() {
        return fertig();
    }

    /** JSON-Liste aus fertigen JSON-Werten. */
    public static String liste(Collection<String> jsonWerte) {
        StringBuilder sb = new StringBuilder("[");
        boolean e = true;
        for (String w : jsonWerte) {
            if (!e) sb.append(',');
            e = false;
            sb.append(w == null ? "null" : w);
        }
        return sb.append(']')
            .toString();
    }

    public static String text(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 2);
        text(sb, s);
        return sb.toString();
    }

    private void schluessel(String name) {
        if (!erstes) sb.append(',');
        erstes = false;
        text(sb, name);
        sb.append(':');
    }

    static void text(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                default:
                    if (c < 0x20 || c == 0x2028 || c == 0x2029) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        sb.append('"');
    }
}
