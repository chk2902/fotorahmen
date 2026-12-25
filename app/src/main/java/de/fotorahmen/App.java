package de.fotorahmen;

import android.app.AlarmManager;
import android.app.Application;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;

import java.util.Date;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public class App extends Application {
    static final String TAG = "Fotorahmen";
    static final String AUS = "de.fotorahmen.AUS", WARTUNG = "de.fotorahmen.WARTUNG";
    private static final long STUNDE = 3_600_000L;

    interface Beobachter {
        void fotosGeaendert();
        void abgleichFertig(boolean ok);
        void abschalten();
    }

    private final Handler haupt = new Handler(Looper.getMainLooper());
    private final ExecutorService arbeiter = Executors.newSingleThreadExecutor();
    private final AtomicBoolean laeuft = new AtomicBoolean();
    volatile Config cfg;
    Beobachter beobachter;

    @Override public void onCreate() {
        super.onCreate();
        configLaden();
        registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) { weckerStellen(); }
        }, new IntentFilter(Intent.ACTION_SCREEN_ON));
        weckerStellen();
    }

    void configLaden() {
        cfg = Config.laden(this);
        if (aktiv()) Verwalter.einrichten(this, cfg);
    }

    /** Eingerichtet und nicht zugunsten von Frameo stillgelegt. */
    boolean aktiv() { return cfg != null && !werte(this).getBoolean("aufgegeben", false); }

    static SharedPreferences werte(Context c) { return c.getSharedPreferences("werte", MODE_PRIVATE); }

    static void fehler(Context c, String text) { werte(c).edit().putString("fehler", text == null ? "" : text).apply(); }

    /** Abschaltzeit ab jetzt (Einschalten, Start, Uhr gestellt) und naechtliche Wartung planen. */
    void weckerStellen() {
        wecker(AUS, 1, Zeitplan.ausNachEinschalten(System.currentTimeMillis(), TimeZone.getDefault(),
                cfg == null ? 21 * 60 : cfg.ausMinute, cfg == null ? 60 : cfg.nachlaufMin));
        wartungPlanen();
    }

    void wartungPlanen() {
        wecker(WARTUNG, 2, Zeitplan.naechste(System.currentTimeMillis(), TimeZone.getDefault(), 3 * 60));
    }

    private void wecker(String aktion, int nr, long wann) {
        PendingIntent pi = PendingIntent.getBroadcast(this, nr, new Intent(this, WeckerReceiver.class).setAction(aktion),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        AlarmManager am = (AlarmManager) getSystemService(ALARM_SERVICE);
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, wann, pi);
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, wann, pi);
        Log.i(TAG, aktion + " geplant: " + new Date(wann));
    }

    void abschalten() {
        int ausMin = cfg == null ? 21 * 60 : cfg.ausMinute;
        wecker(AUS, 1, Zeitplan.naechste(System.currentTimeMillis(), TimeZone.getDefault(), ausMin));
        if (!aktiv()) return;
        // Nur sperren, wenn jetzt wirklich Aus-Zeit ist. Schuetzt vor verspaeteten Weckern nach einer
        // Uhr- oder Zeitzonenkorrektur (TIME_SET): sonst feuert der ueberfaellige AUS-Wecker mitten am
        // Tag und sperrt den Bildschirm direkt nach dem Einschalten.
        if (!Zeitplan.istNacht(System.currentTimeMillis(), TimeZone.getDefault(), ausMin)) {
            Log.i(TAG, "AUS-Wecker ignoriert (keine Aus-Zeit)");
            return;
        }
        Log.i(TAG, "Automatisch ausschalten");
        if (!Verwalter.bildschirmAus(this) && beobachter != null) beobachter.abschalten();
    }

    /** Fotos abgleichen; Updates nachts, auf Wunsch oder wenn die letzte Pruefung lange her ist. */
    void abgleichen(boolean mitUpdate) {
        Config k = cfg;
        if (!aktiv() || !laeuft.compareAndSet(false, true)) return;
        PowerManager.WakeLock wl = ((PowerManager) getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "fotorahmen:abgleich");
        wl.acquire(2 * STUNDE);
        arbeiter.execute(() -> {
            Runnable geaendert = () -> haupt.post(() -> { if (beobachter != null) beobachter.fotosGeaendert(); });
            boolean ok = false, gemeldet = false;
            try {
                Drive drive = new Drive(k);
                String updateFehler = "";
                long geprueft = werte(this).getLong("updateGeprueft", 0);
                if (mitUpdate || Math.abs(System.currentTimeMillis() - geprueft) > 36 * STUNDE) {
                    try {
                        Update.pruefen(this, k, drive);
                    } catch (Exception e) {
                        Log.w(TAG, "Update-Pruefung fehlgeschlagen", e);
                        updateFehler = "Update: " + e.getMessage();
                    }
                }
                // Fehler beim Laden einzelner Fotos (z. B. eine unlesbare Datei) duerfen die
                // Info-Pflege (ortNachziehen) nicht verhindern - die laeuft gleich trotzdem.
                boolean ladenOk = true;
                String fotoHinweis;
                try {
                    fotoHinweis = Abgleich.ausfuehren(this, k, drive, geaendert);
                } catch (Exception e) {
                    Log.w(TAG, "Fotos laden unvollstaendig", e);
                    fotoHinweis = e.getMessage() == null ? e.toString() : e.getMessage();
                    ladenOk = false;
                }
                werte(this).edit().putLong("abgleich", System.currentTimeMillis()).apply();
                fehler(this, updateFehler.isEmpty() ? fotoHinweis : updateFehler);
                ok = true;
                // Abgleich gilt jetzt als fertig; die langsame Info-/Ortssuche laeuft danach weiter.
                final boolean fertigOk = ladenOk;
                haupt.post(() -> { if (beobachter != null) beobachter.abgleichFertig(fertigOk); });
                gemeldet = true;
                try {
                    Abgleich.ortNachziehen(this, k, drive, geaendert);
                } catch (Exception e) {
                    Log.i(TAG, "Ortssuche verschoben: " + e.getMessage());
                }
            } catch (Exception e) {
                Log.w(TAG, "Abgleich fehlgeschlagen", e);
                fehler(this, e.getMessage() == null ? e.toString() : e.getMessage());
            } finally {
                laeuft.set(false);
                if (wl.isHeld()) wl.release();
                if (!gemeldet) {
                    boolean fertig = ok;
                    haupt.post(() -> { if (beobachter != null) beobachter.abgleichFertig(fertig); });
                }
            }
        });
    }

    // ---- Automatische Rueckkehr aus den System-Einstellungen ----
    // Der Rahmen hat keine Navigationsleiste, und ueber der Einstellungen-App blendet Android
    // fremde Overlay-Knoepfe aus (Tapjacking-Schutz). Manche Einstellungs-Seiten (z. B. die
    // Startseite) haben auch keinen Zurueck-Pfeil. Damit man nie festhaengt, holt sich die App
    // nach kurzer Zeit von selbst wieder den Vordergrund. Der Start aus dem Hintergrund ist
    // erlaubt, weil die App Device Owner ist und das Recht SYSTEM_ALERT_WINDOW hat.
    private static final long RUECKKEHR_MS = 2 * 60_000L;

    private final Runnable zurueckHolen = () -> {
        try {
            startActivity(new Intent(this, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        } catch (RuntimeException e) {
            Log.w(TAG, "Rueckkehr nicht moeglich", e);
        }
    };

    void rueckkehrPlanen() {
        haupt.removeCallbacks(zurueckHolen);
        haupt.postDelayed(zurueckHolen, RUECKKEHR_MS);
    }

    void rueckkehrAbbrechen() {
        haupt.removeCallbacks(zurueckHolen);
    }
}
