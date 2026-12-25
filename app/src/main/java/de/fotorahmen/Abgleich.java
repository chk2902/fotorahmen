package de.fotorahmen;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Haelt den lokalen Fotospeicher gleich mit dem Drive-Ordner. Ohne Internet laufen die Fotos einfach weiter. */
final class Abgleich {
    static final int KANTE = 2000;
    private static final long MIN_FREI = 500L * 1024 * 1024;

    private Abgleich() { }

    static File ordner(Context c) {
        File f = new File(c.getFilesDir(), "fotos");
        f.mkdirs();
        return f;
    }

    /** Dateinamen beginnen mit dem Aufnahmejahr, als Grundlage fuer eine spaetere Jahresauswahl. */
    static List<String> bestand(Context c) {
        String[] n = ordner(c).list((d, name) -> name.endsWith(".jpg"));
        return Arrays.asList(n == null ? new String[0] : n);
    }

    /** @return Hinweis auf einzelne unlesbare Fotos, sonst leer. Die werden erst beim naechsten Abgleich wieder versucht. */
    static String ausfuehren(Context c, Config cfg, Drive drive, Runnable geaendert) throws Exception {
        File ziel = ordner(c);
        Map<String, Drive.Datei> soll = sollKarte(drive, cfg);
        // Ein leerer Ordner ist fast immer eine entzogene Freigabe: dann nichts loeschen.
        if (soll.isEmpty()) throw new IOException("Im Drive-Ordner sind keine Fotos sichtbar (Freigabe prüfen)");

        Set<String> da = new HashSet<>(bestand(c));
        boolean weg = false;
        for (String alt : da) if (!soll.containsKey(alt)) {
            weg |= new File(ziel, alt).delete();
            infoDatei(ziel, alt).delete();
        }
        if (weg) geaendert.run();

        int neu = 0, fehler = 0, inFolge = 0;
        Exception letzter = null;
        for (Map.Entry<String, Drive.Datei> e : soll.entrySet()) {
            if (da.contains(e.getKey())) continue;
            if (ziel.getUsableSpace() < MIN_FREI) throw new IOException("Speicher voll, " + bestand(c).size() + " Fotos geladen");
            File tmp = new File(ziel, "laden.tmp");
            try {
                holen(drive, e.getValue(), tmp);
                if (!tmp.renameTo(new File(ziel, e.getKey()))) throw new IOException("Umbenennen fehlgeschlagen");
                inFolge = 0;
                if (++neu <= 5 || neu % 20 == 0) geaendert.run();
            } catch (Exception ex) {
                Log.w(App.TAG, "Foto nicht geladen: " + e.getValue().id, ex);
                letzter = ex;
                fehler++;
                if (++inFolge >= 5) throw ex;
            } finally {
                tmp.delete();
            }
        }
        if (neu > 0) geaendert.run();
        Log.i(App.TAG, "Abgleich: " + soll.size() + " im Ordner, " + neu + " neu, " + fehler + " Fehler");
        return fehler == 0 ? "" : fehler + " Foto(s) nicht ladbar: " + letzter.getMessage();
    }

    private static File infoDatei(File ziel, String jpgName) {
        return new File(ziel, jpgName.replaceFirst("\\.jpg$", ".txt"));
    }

    /**
     * Anzeigedatum einer Datei: die Drive-appProperty "rdat" (Jahr/Monat/Tag-genau) hat Vorrang;
     * sonst das EXIF-Datum, wobei Jahre vor 2000 (z. B. 1980-Default einer Kamera ohne Uhr) als
     * kein Datum gelten.
     */
    static String effDatum(Drive.Datei d) {
        if (d.rdat != null && !d.rdat.isEmpty()) return d.rdat;
        String ex = d.datum == null ? "" : d.datum;
        if (ex.length() >= 4) {
            try {
                if (Integer.parseInt(ex.substring(0, 4)) < 2000) return "";
            } catch (NumberFormatException ignore) { }
        }
        return ex;
    }

    /** Soll-Liste (Dateiname -> Drive-Datei) aus dem Drive-Ordner samt Unterordnern. */
    private static Map<String, Drive.Datei> sollKarte(Drive drive, Config cfg) throws Exception {
        Map<String, Drive.Datei> soll = new HashMap<>();
        for (Drive.Datei d : drive.liste(cfg.ordner, true)) {
            if (!d.typ.startsWith("image/") || d.typ.contains("svg")) continue;
            String stand = d.md5.length() >= 8 ? d.md5.substring(0, 8) : "0";
            soll.put(d.jahr + "_" + d.id + "_" + stand + ".jpg", d);
        }
        return soll;
    }

    /**
     * Zieht je Foto die Info-Datei (Rohdatum + Ort) nach. Zwei Durchlaeufe ueber dieselbe Liste:
     * 1. schnell alle vorhandenen Begleitdateien korrigieren, deren Datum nicht mehr zum EXIF-Soll
     *    passt (ohne Geocoding, Ort bleibt) - laeuft in Sekunden durch, auch bei sehr grosser
     *    Bibliothek, und ist damit robust gegen Unterbrechungen;
     * 2. langsam die fehlenden Begleitdateien anlegen, Ort per gedrosseltem Reverse-Geocoding (~1/s).
     * Ein echter Anfragefehler laesst das Foto aus (naechster Abgleich versucht es erneut);
     * ein gelungener Abruf ohne Ort wird als Datei mit nur dem Datum festgehalten.
     */
    static void ortNachziehen(Context c, Config cfg, Drive drive, Runnable geaendert) throws Exception {
        File ziel = ordner(c);
        Map<String, Drive.Datei> soll = sollKarte(drive, cfg);

        // 1. Schnell: vorhandene Begleitdateien mit nicht mehr passendem Datum korrigieren.
        boolean geheilt = false;
        for (Map.Entry<String, Drive.Datei> e : soll.entrySet()) {
            File jpg = new File(ziel, e.getKey());
            File txt = infoDatei(ziel, e.getKey());
            if (!jpg.exists() || !txt.exists()) continue;
            Drive.Datei d = e.getValue();
            String sollDatum = effDatum(d);
            String[] alt = infoLesen(txt);
            boolean ortNeu = d.rort != null && !d.rort.isEmpty() && !d.rort.equals(alt[1]);
            if (alt[0].equals(sollDatum) && !ortNeu) continue;
            String ort = ortNeu ? d.rort : alt[1];
            try {
                Dateien.schreiben(txt, sollDatum + "\n" + ort);
                geheilt = true;
            } catch (IOException ex) {
                Log.w(App.TAG, "Info nicht aktualisiert: " + e.getKey(), ex);
            }
        }
        if (geheilt) geaendert.run();

        // 2. Langsam: fehlende Begleitdateien anlegen, Ort per gedrosseltem Reverse-Geocoding.
        boolean neu = false;
        for (Map.Entry<String, Drive.Datei> e : soll.entrySet()) {
            File jpg = new File(ziel, e.getKey());
            File txt = infoDatei(ziel, e.getKey());
            if (!jpg.exists() || txt.exists()) continue;
            Drive.Datei d = e.getValue();
            String ort;
            if (d.rort != null && !d.rort.isEmpty()) {
                ort = d.rort; // Ort-Text aus der Property: kein Geocoding noetig
            } else if (Ort.hatGps(d.lat, d.lon)) {
                String r = Ort.ermitteln(d.lat, d.lon);
                try { Thread.sleep(1100); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); break; }
                if (r == null) continue; // Anfrage fehlgeschlagen: beim naechsten Abgleich erneut versuchen
                ort = r;
            } else {
                ort = "";
            }
            try {
                Dateien.schreiben(txt, effDatum(d) + "\n" + ort);
                neu = true;
            } catch (IOException ex) {
                Log.w(App.TAG, "Info nicht gespeichert: " + e.getKey(), ex);
            }
        }
        if (neu) geaendert.run();
    }

    /** Anzeigezeile "Datum · Ort" fuer ein Foto, leer wenn (noch) keine Info da. */
    static String info(Context c, String jpgName) {
        File t = infoDatei(ordner(c), jpgName);
        if (!t.exists()) return "";
        String[] z = infoLesen(t);
        return Infos.zeile(z[0], z[1]);
    }

    /** Liest das Sidecar als [Rohdatum, Ort]; fehlende Teile sind leer. */
    private static String[] infoLesen(File txt) {
        try (FileInputStream ein = new FileInputStream(txt)) {
            String[] z = Dateien.text(ein).split("\n", -1);
            return new String[]{ z.length > 0 ? z[0] : "", z.length > 1 ? z[1] : "" };
        } catch (Exception e) {
            return new String[]{"", ""};
        }
    }

    private static void holen(Drive drive, Drive.Datei d, File tmp) throws Exception {
        try {
            drive.ladenVerkleinert(d, KANTE, tmp);
            if (lesbar(tmp)) return;
        } catch (IOException e) {
            Log.i(App.TAG, "Keine verkleinerte Fassung, nehme Original: " + e.getMessage());
        }
        drive.laden(d, tmp);
        Bitmap b = dekodieren(tmp, KANTE);
        if (b == null) throw new IOException("Format nicht lesbar: " + d.typ);
        b = drehen(b, tmp);
        try (FileOutputStream aus = new FileOutputStream(tmp)) { b.compress(Bitmap.CompressFormat.JPEG, 90, aus); }
        b.recycle();
    }

    private static boolean lesbar(File f) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        return o.outWidth > 0;
    }

    /** Laedt speicherschonend verkleinert, aber nie kleiner als die gewuenschte lange Kante. */
    static Bitmap dekodieren(File f, int kante) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        if (o.outWidth <= 0) return null;
        o.inSampleSize = 1;
        while (Math.max(o.outWidth, o.outHeight) / (o.inSampleSize * 2) >= kante) o.inSampleSize *= 2;
        o.inJustDecodeBounds = false;
        return BitmapFactory.decodeFile(f.getPath(), o);
    }

    private static Bitmap drehen(Bitmap b, File f) {
        int grad;
        try {
            switch (new ExifInterface(f.getPath()).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
                case ExifInterface.ORIENTATION_ROTATE_90: grad = 90; break;
                case ExifInterface.ORIENTATION_ROTATE_180: grad = 180; break;
                case ExifInterface.ORIENTATION_ROTATE_270: grad = 270; break;
                default: return b;
            }
        } catch (IOException e) {
            return b; // kein EXIF, z. B. PNG
        }
        Matrix m = new Matrix();
        m.postRotate(grad);
        return Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
    }
}
