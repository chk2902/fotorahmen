package de.fotorahmen;

import android.app.AlarmManager;
import android.app.Application;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;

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
    private View zurueckKnopf;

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
                String fotoHinweis = Abgleich.ausfuehren(this, k, drive, geaendert);
                werte(this).edit().putLong("abgleich", System.currentTimeMillis()).apply();
                fehler(this, updateFehler.isEmpty() ? fotoHinweis : updateFehler);
                ok = true;
                // Abgleich gilt jetzt als fertig; die langsame Ortssuche laeuft danach weiter.
                haupt.post(() -> { if (beobachter != null) beobachter.abgleichFertig(true); });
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

    // ---- Schwebender "Zurueck zum Rahmen"-Knopf ueber den System-Einstellungen ----
    // Der Rahmen hat keine Navigationsleiste; ohne diesen Knopf kommt man aus den
    // Android-Einstellungen nicht zurueck zur App. Braucht das Overlay-Recht
    // (SYSTEM_ALERT_WINDOW), das einrichten.ps1 per Root setzt.

    void zurueckKnopfZeigen() {
        if (zurueckKnopf != null) return;
        if (!Settings.canDrawOverlays(this)) { Log.w(TAG, "Kein Overlay-Recht fuer den Zurueck-Knopf"); return; }
        Button b = new Button(this);
        b.setText("\u2190  Zurück zum Rahmen");
        b.setAllCaps(false);
        b.setTextSize(18);
        b.setTextColor(0xFFFFFFFF);
        b.setBackgroundColor(0xFF1565C0);
        b.setPadding(dp(22), dp(14), dp(22), dp(14));
        b.setOnClickListener(v -> {
            zurueckKnopfWeg();
            startActivity(new Intent(this, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        });
        int typ = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE;
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                typ, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.END;
        lp.x = dp(16);
        lp.y = dp(16);
        try {
            ((WindowManager) getSystemService(WINDOW_SERVICE)).addView(b, lp);
            zurueckKnopf = b;
        } catch (RuntimeException e) {
            Log.w(TAG, "Zurueck-Knopf nicht moeglich", e);
        }
    }

    void zurueckKnopfWeg() {
        if (zurueckKnopf == null) return;
        try { ((WindowManager) getSystemService(WINDOW_SERVICE)).removeView(zurueckKnopf); }
        catch (RuntimeException ignored) { }
        zurueckKnopf = null;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
