package de.fotorahmen;

import android.content.Context;
import android.util.Log;

import org.json.JSONObject;

import java.io.File;

/** Einstellungen, die einrichten.ps1 per ADB ablegt. Danach liegen sie nur noch im privaten App-Speicher. */
final class Config {
    final String ordner, updateOrdner, frameoPaket, apiBasis;
    final String mail, schluessel, tokenUrl;
    final int ausMinute, nachlaufMin, sekunden;

    private Config(JSONObject j) throws Exception {
        ordner = j.getString("ordner");
        updateOrdner = j.optString("updateOrdner", "");
        frameoPaket = j.optString("frameoPaket", "net.frameo.frame");
        ausMinute = Zeitplan.minuten(j.optString("ausUm", "21:00"), 21 * 60);
        nachlaufMin = Math.max(5, j.optInt("nachlaufMinuten", 60));
        sekunden = Math.max(3, j.optInt("sekundenProBild", 20));
        JSONObject k = j.getJSONObject("dienstkonto");
        mail = k.getString("client_email");
        schluessel = k.getString("private_key");
        // Andere Server nur im Test-Build, nie auf dem Rahmen.
        tokenUrl = BuildConfig.DEBUG ? k.getString("token_uri") : "https://oauth2.googleapis.com/token";
        apiBasis = BuildConfig.DEBUG ? j.optString("apiBasis", Drive.API) : Drive.API;
    }

    static synchronized Config laden(Context c) {
        File privat = new File(c.getFilesDir(), "config.json");
        File extern = c.getExternalFilesDir(null);
        File neu = extern == null ? null : new File(extern, "config.json");
        if (neu != null && neu.isFile()) {
            try {
                String text = Dateien.lesen(neu);
                new Config(new JSONObject(text)); // erst pruefen, dann uebernehmen
                Dateien.schreiben(privat, text);
                App.werte(c).edit().remove("aufgegeben").remove("fehler").apply();
                if (!neu.delete()) Log.w(App.TAG, "config.json im Austauschordner nicht loeschbar");
            } catch (Exception e) {
                Log.e(App.TAG, "Neue config.json unbrauchbar", e);
                App.fehler(c, "Einrichtungsdatei unbrauchbar: " + e.getMessage());
            }
        }
        if (!privat.isFile()) return null;
        try {
            return new Config(new JSONObject(Dateien.lesen(privat)));
        } catch (Exception e) {
            Log.e(App.TAG, "config.json unlesbar", e);
            return null;
        }
    }
}
