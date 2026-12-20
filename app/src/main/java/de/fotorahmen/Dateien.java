package de.fotorahmen;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

final class Dateien {
    private Dateien() { }

    static void kopieren(InputStream ein, OutputStream aus) throws IOException {
        byte[] puffer = new byte[65536];
        for (int n; (n = ein.read(puffer)) > 0; ) aus.write(puffer, 0, n);
    }

    static String text(InputStream ein) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        kopieren(ein, b);
        return b.toString("UTF-8");
    }

    static String lesen(File f) throws IOException {
        try (InputStream ein = new FileInputStream(f)) { return text(ein); }
    }

    static void schreiben(File f, String text) throws IOException {
        File tmp = new File(f.getPath() + ".tmp");
        try (FileOutputStream aus = new FileOutputStream(tmp)) {
            aus.write(text.getBytes("UTF-8"));
            aus.getFD().sync();
        }
        if (!tmp.renameTo(f)) throw new IOException("Umbenennen fehlgeschlagen: " + f);
    }
}
