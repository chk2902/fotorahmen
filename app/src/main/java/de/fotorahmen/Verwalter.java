package de.fotorahmen;

import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.util.Log;

/** Geraeteverwalter-Rechte (Device Owner): Kioskbetrieb, Bildschirm aus, Updates ohne Rueckfrage. */
final class Verwalter {
    private Verwalter() { }

    private static DevicePolicyManager dpm(Context c) {
        return (DevicePolicyManager) c.getSystemService(Context.DEVICE_POLICY_SERVICE);
    }

    private static ComponentName admin(Context c) { return new ComponentName(c, AdminReceiver.class); }

    static boolean istBesitzer(Context c) { return dpm(c) != null && dpm(c).isDeviceOwnerApp(c.getPackageName()); }

    static void einrichten(Context c, Config cfg) {
        if (!istBesitzer(c)) return;
        DevicePolicyManager d = dpm(c);
        ComponentName a = admin(c);
        schritt("Kiosk", () -> d.setLockTaskPackages(a, new String[]{c.getPackageName()}));
        if (Build.VERSION.SDK_INT >= 28) {
            // Ausschaltmenue beim langen Druck auf den Einschaltknopf erlauben
            schritt("Ausschaltmenue", () -> d.setLockTaskFeatures(a, DevicePolicyManager.LOCK_TASK_FEATURE_GLOBAL_ACTIONS));
        }
        schritt("Sperrbildschirm", () -> d.setKeyguardDisabled(a, true));
        schritt("Startbildschirm", () -> {
            IntentFilter f = new IntentFilter(Intent.ACTION_MAIN);
            f.addCategory(Intent.CATEGORY_HOME);
            f.addCategory(Intent.CATEGORY_DEFAULT);
            d.clearPackagePersistentPreferredActivities(a, c.getPackageName());
            d.addPersistentPreferredActivity(a, f, new ComponentName(c, MainActivity.class));
        });
        schritt("Frameo ausblenden", () -> d.setApplicationHidden(a, cfg.frameoPaket, true));
    }

    /** Alles zuruecknehmen, damit der Rahmen wieder wie vorher mit Frameo startet. */
    static void aufgeben(Context c, Config cfg) {
        if (!istBesitzer(c)) return;
        DevicePolicyManager d = dpm(c);
        ComponentName a = admin(c);
        if (cfg != null) schritt("Frameo einblenden", () -> d.setApplicationHidden(a, cfg.frameoPaket, false));
        schritt("Startbildschirm", () -> d.clearPackagePersistentPreferredActivities(a, c.getPackageName()));
        schritt("Sperrbildschirm", () -> d.setKeyguardDisabled(a, false));
        schritt("Rechte abgeben", () -> d.clearDeviceOwnerApp(c.getPackageName()));
    }

    static boolean bildschirmAus(Context c) {
        if (dpm(c) == null || !dpm(c).isAdminActive(admin(c))) return false;
        try {
            dpm(c).lockNow();
            return true;
        } catch (RuntimeException e) {
            Log.e(App.TAG, "Bildschirm aus fehlgeschlagen", e);
            return false;
        }
    }

    private static void schritt(String was, Runnable r) {
        try {
            r.run();
        } catch (RuntimeException e) {
            Log.w(App.TAG, "Einrichtung '" + was + "' nicht moeglich", e);
        }
    }
}
