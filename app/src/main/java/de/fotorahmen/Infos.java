package de.fotorahmen;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reine Hilfen fuer die Info-Zeile unter dem Foto (ohne Android, damit testbar). */
final class Infos {
    private static final Pattern DATUM = Pattern.compile("(\\d{4})(?:[:\\-](\\d{1,2})(?:[:\\-](\\d{1,2}))?)?");

    private Infos() { }

    /**
     * Formatiert ein Rohdatum je nach vorhandener Genauigkeit:
     * EXIF "2026:11:08 ..." / ISO "2026-11-08" / "2016-07" / "2013" ->
     * "08.11.2026" / "07.2016" / "2013". Tag/Monat "00" gelten als unbekannt.
     */
    static String datum(String roh) {
        if (roh == null) return "";
        Matcher m = DATUM.matcher(roh);
        if (!m.lookingAt()) return "";
        String y = m.group(1), mo = m.group(2), d = m.group(3);
        if (mo == null || mo.equals("0") || mo.equals("00")) return y;              // nur Jahr
        if (d == null || d.equals("0") || d.equals("00")) return zwei(mo) + "." + y; // Jahr + Monat
        return zwei(d) + "." + zwei(mo) + "." + y;                                   // volles Datum
    }

    private static String zwei(String s) { return s.length() < 2 ? "0" + s : s; }

    /** Eine Zeile aus Datum und Ort; leere Teile fallen weg. */
    static String zeile(String datumRoh, String ort) {
        String d = datum(datumRoh);
        String o = ort == null ? "" : ort.trim();
        if (d.isEmpty()) return o;
        if (o.isEmpty()) return d;
        return d + "   ·   " + o;
    }
}
