package de.fotorahmen;

import android.util.Log;

import org.json.JSONObject;

import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;

/** Ermittelt aus GPS-Koordinaten einen Ortsnamen (OpenStreetMap/Nominatim). Es werden nur die Koordinaten gesendet. */
final class Ort {
    private Ort() { }

    static boolean hatGps(double lat, double lon) {
        return !Double.isNaN(lat) && !Double.isNaN(lon) && (lat != 0 || lon != 0);
    }

    /**
     * @return Ortsname wie "Überlingen" oder "Prag, Tschechien"; "" wenn die Anfrage gelang,
     *         aber kein Ort dazu bekannt ist (oder GPS fehlt); <b>null</b> bei einem Anfragefehler,
     *         damit der Aufrufer es spaeter erneut versuchen kann.
     */
    static String ermitteln(double lat, double lon) {
        if (!hatGps(lat, lon)) return "";
        HttpURLConnection c = null;
        try {
            String url = "https://nominatim.openstreetmap.org/reverse?format=jsonv2&zoom=12&accept-language=de"
                    + "&lat=" + String.format(Locale.US, "%.7f", lat) + "&lon=" + String.format(Locale.US, "%.7f", lon);
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(15_000);
            c.setReadTimeout(30_000);
            c.setRequestProperty("User-Agent", "Fotorahmen/1.0 (privater Bilderrahmen)");
            if (c.getResponseCode() != 200) return null;
            JSONObject o = new JSONObject(Dateien.text(c.getInputStream()));
            JSONObject a = o.optJSONObject("address");
            if (a == null) return o.optString("name", "");
            String ort = ersterNichtLeer(a, "city", "town", "village", "municipality", "hamlet", "suburb", "county");
            String land = a.optString("country", "");
            String code = a.optString("country_code", "");
            if (ort.isEmpty()) return land;
            if (!code.equalsIgnoreCase("de") && !land.isEmpty()) return ort + ", " + land;
            return ort;
        } catch (Exception e) {
            Log.i(App.TAG, "Ort nicht ermittelt: " + e.getMessage());
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String ersterNichtLeer(JSONObject a, String... schluessel) {
        for (String s : schluessel) {
            String v = a.optString(s, "");
            if (!v.isEmpty()) return v;
        }
        return "";
    }
}
