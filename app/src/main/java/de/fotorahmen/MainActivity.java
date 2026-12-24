package de.fotorahmen;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.admin.DevicePolicyManager;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import java.io.File;
import java.text.DateFormat;
import java.util.Date;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity implements App.Beobachter {
    private static final long SERVICE_DRUCK = 5_000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService lader = Executors.newSingleThreadExecutor();
    private final Playlist playlist = new Playlist(new Random());
    private final Runnable takt = () -> blaettern(true);
    private final Runnable abgleich = () -> ((App) getApplication()).abgleichen(false);
    private App app;
    private ImageView vorn, hinten;
    private ImageButton pausePlay;
    private TextView hinweis, info;
    private View dunkel;
    private int auftrag;
    private boolean sichtbar, pausiert;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        app = (App) getApplication();
        FrameLayout wurzel = new FrameLayout(this);
        FrameLayout bildBereich = new FrameLayout(this);
        wurzel.addView(bildBereich, new FrameLayout.LayoutParams(-1, -1));

        hinten = bild(bildBereich);
        vorn = bild(bildBereich);

        // Info-Zeile unten (Aufnahmedatum · Ort) als Overlay ueber dem Bild. So aendert
        // Ein-/Ausblenden nie die Bildgroesse (sonst springt beim Umschalten das alte Bild).
        // Raender frei von den Eck-Knoepfen.
        info = new TextView(this);
        info.setTextColor(0xFFFFFFFF);
        info.setTextSize(26);
        info.setGravity(Gravity.CENTER);
        info.setMaxLines(1);
        info.setEllipsize(android.text.TextUtils.TruncateAt.END);
        info.setPadding(dp(240), dp(6), dp(240), dp(16));
        info.setShadowLayer(6f, 0f, 2f, 0xFF000000);
        info.setVisibility(View.GONE);
        wurzel.addView(info, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        hinweis = new TextView(this);
        hinweis.setTextColor(0xFFFFFFFF);
        hinweis.setTextSize(28);
        hinweis.setGravity(Gravity.CENTER);
        bildBereich.addView(hinweis, new FrameLayout.LayoutParams(-1, -1));

        GestureDetector gesten = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onFling(MotionEvent a, MotionEvent e, float vx, float vy) {
                if (Math.abs(vx) > Math.abs(vy)) blaettern(vx < 0);
                return true;
            }
        });
        wurzel.setOnTouchListener((v, e) -> gesten.onTouchEvent(e));

        knopf(wurzel, R.drawable.zurueck, "Zurück", Gravity.START, false);
        knopf(wurzel, R.drawable.weiter, "Weiter", Gravity.END, true);

        // Pause/Play links neben dem Weiter-Knopf.
        pausePlay = new ImageButton(this);
        pausePlay.setImageResource(R.drawable.pause);
        pausePlay.setScaleType(ImageView.ScaleType.FIT_CENTER);
        pausePlay.setBackgroundResource(R.drawable.knopf);
        pausePlay.setPadding(dp(22), dp(22), dp(22), dp(22));
        pausePlay.setContentDescription("Pause");
        pausePlay.setOnClickListener(v -> pauseUmschalten());
        FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(dp(96), dp(96), Gravity.BOTTOM | Gravity.END);
        pp.setMargins(0, 0, dp(136), dp(20));
        wurzel.addView(pausePlay, pp);

        // Unsichtbare Ecke oben links: 5 Sekunden halten oeffnet das Service-Menue.
        View ecke = new View(this);
        Runnable service = this::serviceMenue;
        ecke.setOnTouchListener((v, e) -> {
            if (e.getAction() == MotionEvent.ACTION_DOWN) handler.postDelayed(service, SERVICE_DRUCK);
            else if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) handler.removeCallbacks(service);
            return true;
        });
        wurzel.addView(ecke, new FrameLayout.LayoutParams(dp(90), dp(90), Gravity.TOP | Gravity.START));

        dunkel = new View(this);
        dunkel.setBackgroundColor(0xFF000000);
        dunkel.setVisibility(View.GONE);
        dunkel.setOnClickListener(v -> hell());
        wurzel.addView(dunkel, new FrameLayout.LayoutParams(-1, -1));

        setContentView(wurzel);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private ImageView bild(FrameLayout wurzel) {
        ImageView v = new ImageView(this);
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        wurzel.addView(v, new FrameLayout.LayoutParams(-1, -1));
        return v;
    }

    private void knopf(FrameLayout wurzel, int symbol, String text, int seite, boolean vor) {
        ImageButton k = new ImageButton(this);
        k.setImageResource(symbol);
        k.setScaleType(ImageView.ScaleType.FIT_CENTER);
        k.setBackgroundResource(R.drawable.knopf);
        k.setPadding(dp(20), dp(20), dp(20), dp(20));
        k.setContentDescription(text);
        k.setOnClickListener(v -> blaettern(vor));
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(dp(96), dp(96), Gravity.BOTTOM | seite);
        p.setMargins(dp(20), 0, dp(20), dp(20));
        wurzel.addView(k, p);
    }

    @Override protected void onStart() {
        super.onStart();
        sichtbar = true;
        app.beobachter = this;
        loslegen();
    }

    /** Auch beim erneuten Aufruf im Vordergrund, z. B. durch einrichten.ps1. */
    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (!sichtbar) return; // sonst uebernimmt gleich onStart
        loslegen();
        kiosk();
    }

    private void loslegen() {
        app.configLaden();
        app.weckerStellen();
        hell();
        fotosGeaendert();
        // Bei ausgeschaltetem Bildschirm gestartet: das erste Foto wurde nie fertig angezeigt.
        if (vorn.getDrawable() == null && playlist.aktuell() != null) zeigen(playlist.aktuell(), true, 0);
        takten();
        handler.removeCallbacks(abgleich);
        handler.postDelayed(abgleich, 3_000);
    }

    @Override protected void onResume() {
        super.onResume();
        app.rueckkehrAbbrechen();
        kiosk();
    }

    @Override protected void onStop() {
        sichtbar = false;
        handler.removeCallbacksAndMessages(null);
        super.onStop();
    }

    @Override protected void onDestroy() {
        if (app.beobachter == this) app.beobachter = null;
        lader.shutdown();
        super.onDestroy();
    }

    @Override public void onBackPressed() { /* absichtlich ohne Wirkung */ }

    @Override public void onWindowFocusChanged(boolean fokus) {
        super.onWindowFocusChanged(fokus);
        if (fokus) getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    private void kiosk() {
        if (!app.aktiv()) return;
        DevicePolicyManager d = (DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
        if (d == null || !d.isLockTaskPermitted(getPackageName())) return;
        try {
            startLockTask();
        } catch (RuntimeException e) {
            Log.w(App.TAG, "Kioskmodus nicht moeglich", e);
        }
    }

    private void kioskAus() {
        ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        if (am.getLockTaskModeState() != ActivityManager.LOCK_TASK_MODE_NONE) stopLockTask();
    }

    // ---- Fotos ----

    private void takten() {
        handler.removeCallbacks(takt);
        if (sichtbar && !pausiert) handler.postDelayed(takt, (app.cfg == null ? 20 : app.cfg.sekunden) * 1000L);
    }

    private void pauseUmschalten() {
        pausiert = !pausiert;
        pausePlay.setImageResource(pausiert ? R.drawable.play : R.drawable.pause);
        pausePlay.setContentDescription(pausiert ? "Weiter abspielen" : "Pause");
        if (pausiert) handler.removeCallbacks(takt);
        else blaettern(true); // beim Start gleich ein Bild weiter (mit Ueberblendung), Takt laeuft danach wieder
    }

    private void blaettern(boolean vor) {
        zeigen(vor ? playlist.weiter() : playlist.zurueck(), vor, 0);
    }

    private void zeigen(String name, boolean vor, int fehlversuche) {
        takten();
        if (name == null) { hinweisSetzen(); return; }
        int nr = ++auftrag;
        File f = new File(Abgleich.ordner(this), name);
        lader.execute(() -> {
            Bitmap b = null;
            try {
                b = Abgleich.dekodieren(f, Abgleich.KANTE);
            } catch (OutOfMemoryError e) {
                Log.e(App.TAG, "Zu wenig Speicher fuer " + name);
            }
            Bitmap bild = b;
            String zeile = Abgleich.info(this, name);
            handler.post(() -> {
                if (nr != auftrag || isDestroyed()) return;
                if (bild != null) {
                    Log.i(App.TAG, "Zeige " + name);
                    ueberblenden(bild);
                    setInfo(zeile);
                } else if (fehlversuche < 10) {
                    zeigen(vor ? playlist.weiter() : playlist.zurueck(), vor, fehlversuche + 1);
                }
            });
        });
    }

    private void ueberblenden(Bitmap b) {
        hinweis.setText("");
        ImageView neu = hinten, alt = vorn;
        neu.animate().cancel();
        alt.animate().cancel();
        neu.setImageBitmap(b);
        neu.setAlpha(0f);
        neu.animate().alpha(1f).setDuration(500).withEndAction(null);
        alt.animate().alpha(0f).setDuration(500).withEndAction(() -> alt.setImageDrawable(null));
        vorn = neu;
        hinten = alt;
    }

    private void setInfo(String s) {
        info.setText(s);
        info.setVisibility(s == null || s.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void hinweisSetzen() {
        if (playlist.anzahl() > 0) { hinweis.setText(""); return; }
        setInfo("");
        String fehler = App.werte(this).getString("fehler", "");
        if (app.cfg == null) hinweis.setText("Noch nicht eingerichtet\n\n" + fehler);
        else hinweis.setText(fehler.isEmpty() ? "Fotos werden geladen …" : "Noch keine Fotos da\n\n" + fehler);
    }

    @Override public void fotosGeaendert() {
        String vorher = playlist.aktuell();
        playlist.aktualisieren(Abgleich.bestand(this));
        if (playlist.anzahl() == 0) {
            vorn.setImageDrawable(null);
            hinweisSetzen();
        } else if (vorher == null || !vorher.equals(playlist.aktuell())) {
            blaettern(true);
        }
    }

    @Override public void abgleichFertig(boolean ok) {
        hinweisSetzen();
        handler.removeCallbacks(abgleich);
        if (sichtbar) handler.postDelayed(abgleich, ok ? 3_600_000L : 120_000L);
    }

    // ---- Ausschalten ohne Geraeteverwalter-Rechte: schwarz, danach schaltet Android selbst ab ----

    @Override public void abschalten() {
        helligkeit(0f);
        dunkel.setVisibility(View.VISIBLE);
        handler.removeCallbacks(takt);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void hell() {
        if (dunkel.getVisibility() != View.VISIBLE) return;
        helligkeit(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE);
        dunkel.setVisibility(View.GONE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        app.weckerStellen();
        takten();
    }

    private void helligkeit(float wert) {
        WindowManager.LayoutParams p = getWindow().getAttributes();
        p.screenBrightness = wert;
        getWindow().setAttributes(p);
    }

    // ---- Service-Menue fuer die Familie ----

    private void serviceMenue() {
        long zuletzt = App.werte(this).getLong("abgleich", 0);
        String fehler = App.werte(this).getString("fehler", "");
        TextView kopf = new TextView(this);
        kopf.setText("Version " + BuildConfig.VERSION_NAME + " · " + playlist.anzahl() + " Fotos"
                + "\nAbgleich: " + (zuletzt == 0 ? "noch nie" : DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(new Date(zuletzt)))
                + "\nGeräteverwalter: " + (Verwalter.istBesitzer(this) ? "ja" : "nein (keine OTA-Updates)")
                + (fehler.isEmpty() ? "" : "\nFehler: " + fehler));
        kopf.setTextSize(16);
        kopf.setPadding(dp(24), dp(20), dp(24), dp(8));
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setCustomTitle(kopf)
                .setItems(new String[]{"WLAN einstellen", "Foto-Datenbank aktualisieren", "Android-Einstellungen", "Zurück zu Frameo"}, (d, i) -> {
                    if (i == 0) einstellungen(Settings.ACTION_WIFI_SETTINGS);
                    else if (i == 1) app.abgleichen(true);
                    else if (i == 2) einstellungen(Settings.ACTION_SETTINGS);
                    else zurueckZuFrameo();
                })
                .setNegativeButton("Schließen", null)
                .show();
    }

    private void einstellungen(String aktion) {
        kioskAus();
        try {
            startActivity(new Intent(aktion));
            app.rueckkehrPlanen(); // ohne Navigationsleiste kommt man sonst aus manchen Einstellungs-Seiten nicht zurueck
        } catch (RuntimeException e) {
            Log.w(App.TAG, "Einstellungen nicht moeglich", e);
        }
    }

    private void zurueckZuFrameo() {
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setMessage("Frameo wieder einschalten und diese App stilllegen? Für eine neue Einrichtung ist danach wieder ein PC nötig.")
                .setPositiveButton("Ja", (d, i) -> {
                    App.werte(this).edit().putBoolean("aufgegeben", true).commit();
                    kioskAus();
                    Verwalter.aufgeben(this, app.cfg);
                    startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                })
                .setNegativeButton("Nein", null)
                .show();
    }
}
