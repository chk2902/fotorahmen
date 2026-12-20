package de.fotorahmen;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.security.MessageDigest;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Holt fotorahmen-&lt;Nummer&gt;.apk aus dem Update-Ordner. Die Signatur prueft Android beim Installieren. */
final class Update {
    private static final Pattern NAME = Pattern.compile("fotorahmen-(\\d{1,8})\\.apk");
    private static final int VERSUCHE = 3;

    private Update() { }

    static void pruefen(Context c, Config cfg, Drive drive) throws Exception {
        // Ohne Geraeteverwalter-Rechte kaeme eine Rueckfrage auf den Bildschirm: dann lieber gar nicht.
        if (cfg.updateOrdner.isEmpty() || !Verwalter.istBesitzer(c)) return;
        Drive.Datei beste = null;
        int version = BuildConfig.VERSION_CODE;
        for (Drive.Datei d : drive.liste(cfg.updateOrdner, false)) {
            Matcher m = NAME.matcher(d.name);
            if (m.matches() && Integer.parseInt(m.group(1)) > version) {
                version = Integer.parseInt(m.group(1));
                beste = d;
            }
        }
        SharedPreferences p = App.werte(c);
        p.edit().putLong("updateGeprueft", System.currentTimeMillis()).apply();
        if (beste == null) return;

        // Eine kaputte Datei soll nicht jede Nacht neu geladen werden.
        String zaehler = "versuche_" + version + "_" + beste.md5;
        int bisher = p.getInt(zaehler, 0);
        if (bisher >= VERSUCHE) return;

        File apk = new File(c.getCacheDir(), "update.apk");
        try {
            drive.laden(beste, apk);
            if (!md5(apk).equalsIgnoreCase(beste.md5)) throw new IOException("Update unvollständig geladen");
            p.edit().putInt(zaehler, bisher + 1).commit();
            PackageInfo info = c.getPackageManager().getPackageArchiveInfo(apk.getPath(), 0);
            if (info == null || !c.getPackageName().equals(info.packageName) || info.versionCode != version) {
                throw new IOException("Update-Datei passt nicht zu ihrem Namen: " + beste.name);
            }
            Log.i(App.TAG, "Installiere Version " + version);
            installieren(c, apk);
        } finally {
            apk.delete();
        }
    }

    private static void installieren(Context c, File apk) throws IOException {
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        sp.setAppPackageName(c.getPackageName());
        int id = pi.createSession(sp);
        try (PackageInstaller.Session s = pi.openSession(id)) {
            try (InputStream ein = new FileInputStream(apk); OutputStream aus = s.openWrite("app", 0, apk.length())) {
                Dateien.kopieren(ein, aus);
                s.fsync(aus);
            }
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            s.commit(PendingIntent.getBroadcast(c, 3, new Intent(c, InstallReceiver.class), flags).getIntentSender());
        } catch (IOException | RuntimeException e) {
            pi.abandonSession(id);
            throw e;
        }
    }

    private static String md5(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("MD5");
        try (InputStream ein = new FileInputStream(f)) {
            byte[] b = new byte[65536];
            for (int n; (n = ein.read(b)) > 0; ) md.update(b, 0, n);
        }
        return String.format("%032x", new BigInteger(1, md.digest()));
    }
}
