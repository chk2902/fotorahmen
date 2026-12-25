package de.fotorahmen;

import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.security.KeyFactory;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Nur lesender Zugriff auf Google Drive mit einem Dienstkonto. */
final class Drive {
    static final String API = "https://www.googleapis.com/drive/v3";
    private static final String ORDNER = "application/vnd.google-apps.folder";
    private static final int B64 = Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING;

    static final class Datei {
        String id, name, typ, md5, vorschau, jahr, datum;
        String rdat = "", rort = ""; // aus Drive-appProperties: Anzeige-Datum (Jahr/Monat/Tag) und Ort-Text
        double lat = Double.NaN, lon = Double.NaN;
    }

    private final Config cfg;
    private String token;
    private long tokenBis;

    Drive(Config cfg) { this.cfg = cfg; }

    private String token() throws Exception {
        long jetzt = System.currentTimeMillis() / 1000;
        if (token != null && jetzt < tokenBis) return token;
        JSONObject kopf = new JSONObject().put("alg", "RS256").put("typ", "JWT");
        JSONObject inhalt = new JSONObject()
                .put("iss", cfg.mail)
                .put("scope", "https://www.googleapis.com/auth/drive.readonly")
                .put("aud", cfg.tokenUrl)
                .put("iat", jetzt - 30).put("exp", jetzt + 3000);
        String roh = b64(kopf.toString().getBytes("UTF-8")) + "." + b64(inhalt.toString().getBytes("UTF-8"));
        String pem = cfg.schluessel.replaceAll("-----[A-Z ]+-----", "").replaceAll("\\s", "");
        Signature s = Signature.getInstance("SHA256withRSA");
        s.initSign(KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(Base64.decode(pem, Base64.DEFAULT))));
        s.update(roh.getBytes("UTF-8"));
        String koerper = "grant_type=" + URLEncoder.encode("urn:ietf:params:oauth:grant-type:jwt-bearer", "UTF-8")
                + "&assertion=" + roh + "." + b64(s.sign());

        HttpURLConnection c = verbindung(cfg.tokenUrl, false);
        try {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            try (OutputStream aus = c.getOutputStream()) { aus.write(koerper.getBytes("UTF-8")); }
            pruefen(c, "Anmeldung");
            JSONObject antwort = new JSONObject(Dateien.text(c.getInputStream()));
            token = antwort.getString("access_token");
            tokenBis = jetzt + antwort.optLong("expires_in", 3600) - 300;
            return token;
        } finally {
            c.disconnect();
        }
    }

    private static String b64(byte[] b) { return Base64.encodeToString(b, B64); }

    private HttpURLConnection verbindung(String url, boolean mitToken) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(20_000);
        c.setReadTimeout(60_000);
        if (mitToken) c.setRequestProperty("Authorization", "Bearer " + token());
        return c;
    }

    private static void pruefen(HttpURLConnection c, String was) throws IOException {
        int code = c.getResponseCode();
        if (code != 200) throw new IOException(was + ": HTTP " + code);
    }

    /** Alle Dateien eines Ordners, auf Wunsch samt Unterordnern. */
    List<Datei> liste(String ordner, boolean rekursiv) throws Exception {
        List<Datei> alle = new ArrayList<>();
        Set<String> besucht = new HashSet<>();
        List<String> offen = new ArrayList<>();
        offen.add(ordner);
        while (!offen.isEmpty()) {
            String id = offen.remove(offen.size() - 1);
            if (!besucht.add(id)) continue;
            String seite = "";
            do {
                String url = cfg.apiBasis + "/files?pageSize=1000&supportsAllDrives=true&includeItemsFromAllDrives=true"
                        + "&fields=" + URLEncoder.encode("nextPageToken,files(id,name,mimeType,md5Checksum,createdTime,thumbnailLink,imageMediaMetadata(time,location),appProperties)", "UTF-8")
                        + "&q=" + URLEncoder.encode("'" + id.replace("'", "") + "' in parents and trashed=false", "UTF-8")
                        + (seite.isEmpty() ? "" : "&pageToken=" + URLEncoder.encode(seite, "UTF-8"));
                JSONObject antwort;
                HttpURLConnection c = verbindung(url, true);
                try {
                    pruefen(c, "Ordner lesen");
                    antwort = new JSONObject(Dateien.text(c.getInputStream()));
                } finally {
                    c.disconnect();
                }
                JSONArray a = antwort.optJSONArray("files");
                for (int i = 0; a != null && i < a.length(); i++) {
                    JSONObject o = a.getJSONObject(i);
                    if (ORDNER.equals(o.optString("mimeType"))) {
                        if (rekursiv) offen.add(o.getString("id"));
                        continue;
                    }
                    Datei d = new Datei();
                    d.id = o.getString("id");
                    d.name = o.optString("name");
                    d.typ = o.optString("mimeType");
                    d.md5 = o.optString("md5Checksum");
                    d.vorschau = o.optString("thumbnailLink");
                    JSONObject m = o.optJSONObject("imageMediaMetadata");
                    String exif = m == null ? "" : m.optString("time");
                    boolean hatExif = exif.matches("\\d{4}.*");
                    // Angezeigtes Datum ist das echte Aufnahmedatum aus EXIF; fehlt es, kein Datum.
                    d.datum = hatExif ? exif : "";
                    // Die Upload-Zeit (createdTime) dient nur zum Einsortieren nach Jahr, nie als Anzeige.
                    String sortier = hatExif ? exif : o.optString("createdTime");
                    d.jahr = sortier.matches("\\d{4}.*") ? sortier.substring(0, 4) : "0000";
                    JSONObject ort = m == null ? null : m.optJSONObject("location");
                    if (ort != null) {
                        d.lat = ort.optDouble("latitude", Double.NaN);
                        d.lon = ort.optDouble("longitude", Double.NaN);
                    }
                    JSONObject props = o.optJSONObject("appProperties");
                    if (props != null) {
                        d.rdat = props.optString("rdat", "");
                        d.rort = props.optString("rort", "");
                    }
                    alle.add(d);
                }
                seite = antwort.optString("nextPageToken");
            } while (!seite.isEmpty());
        }
        return alle;
    }

    /** Original laden. */
    void laden(Datei d, File ziel) throws Exception {
        holen(cfg.apiBasis + "/files/" + d.id + "?alt=media&supportsAllDrives=true", ziel);
    }

    /** Von Google verkleinerte Fassung: spart Platz, ist richtig gedreht und wandelt auch iPhone-HEIC um. */
    void ladenVerkleinert(Datei d, int kante, File ziel) throws Exception {
        if (d.vorschau.isEmpty()) throw new IOException("keine Vorschau");
        holen(d.vorschau.replaceFirst("=s\\d+$", "=s" + kante), ziel);
    }

    private void holen(String url, File ziel) throws Exception {
        // Das Zugriffstoken geht nur an Google.
        String host = new URL(url).getHost();
        boolean vertraut = host.endsWith(".googleapis.com") || host.endsWith(".googleusercontent.com")
                || host.endsWith(".google.com") || url.startsWith(cfg.apiBasis + "/");
        HttpURLConnection c = verbindung(url, vertraut);
        try {
            pruefen(c, "Laden");
            try (InputStream ein = c.getInputStream(); FileOutputStream aus = new FileOutputStream(ziel)) {
                Dateien.kopieren(ein, aus);
                aus.getFD().sync();
            }
        } finally {
            c.disconnect();
        }
    }
}
