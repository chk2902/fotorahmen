package de.fotorahmen;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class WeckerReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        App app = (App) c.getApplicationContext();
        if (App.AUS.equals(i.getAction())) {
            app.abschalten();
        } else if (App.WARTUNG.equals(i.getAction())) {
            app.abgleichen(true);
            app.wartungPlanen();
        }
    }
}
