package de.fotorahmen;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reine Hilfen fuer die Info-Zeile unter dem Foto (ohne Android, damit testbar). */
final class Infos {
    private static final Pattern DATUM = Pattern.compile("(\\d{4})[:\\-](\\d{1,2})[:\\-](\\d{1,2})");

    private Infos() { }

    /** Macht aus dem EXIF-Rohdatum "2026:11:08 ..." oder ISO "2026-11-08T..." ein "08.11.2026". */
    static String datum(String roh) {
        if (roh == null) return "";
        Matcher m = DATUM.matcher(roh);
        if (!m.lookingAt()) return "";
        return zwei(m.group(3)) + "." + zwei(m.group(2)) + "." + m.group(1);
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
