package de.fotorahmen;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.util.Log;

public class InstallReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_SUCCESS) return;
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            // Ohne Geraeteverwalter-Rechte will Android eine Bestaetigung: diese anzeigen statt als Fehler zu melden.
            Intent frage = i.getParcelableExtra(Intent.EXTRA_INTENT);
            if (frage != null) {
                try {
                    c.startActivity(frage.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    return;
                } catch (Exception e) {
                    Log.w(App.TAG, "Update-Bestaetigung nicht moeglich", e);
                }
            }
        }
        String text = "Update fehlgeschlagen: " + i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) + " (" + status + ")";
        Log.e(App.TAG, text);
        App.fehler(c, text);
    }
}
