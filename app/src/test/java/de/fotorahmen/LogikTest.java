package de.fotorahmen;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.TimeZone;

public class LogikTest {
    private static final TimeZone Z = TimeZone.getTimeZone("Europe/Berlin");

    private static long t(int tag, int h, int m) {
        Calendar c = Calendar.getInstance(Z);
        c.clear();
        c.set(2026, Calendar.DECEMBER, tag, h, m, 0);
        return c.getTimeInMillis();
    }

    @Test public void jedesFotoEinmalProRundeUndNieDoppeltHintereinander() {
        for (int saat = 0; saat < 200; saat++) {
            Playlist p = new Playlist(new Random(saat));
            List<String> alle = Arrays.asList("a", "b", "c", "d", "e");
            p.aktualisieren(alle);
            String vorher = null;
            for (int runde = 0; runde < 6; runde++) {
                Set<String> gesehen = new HashSet<>();
                for (int i = 0; i < 5; i++) {
                    String f = p.weiter();
                    assertNotEquals(vorher, f);
                    vorher = f;
                    gesehen.add(f);
                }
                assertEquals(new HashSet<>(alle), gesehen);
            }
        }
    }

    @Test public void zurueckGehtAuchUeberDieRundengrenze() {
        Playlist p = new Playlist(new Random(1));
        p.aktualisieren(Arrays.asList("a", "b", "c"));
        List<String> folge = new ArrayList<>();
        for (int i = 0; i < 4; i++) folge.add(p.weiter());
        for (int i = 2; i >= 1; i--) assertEquals(folge.get(i), p.zurueck());
        assertEquals(folge.get(2), p.weiter());
    }

    @Test public void zurueckAmAnfangBleibtStehen() {
        Playlist p = new Playlist(new Random(1));
        assertNull(p.weiter());
        assertNull(p.zurueck());
        p.aktualisieren(Arrays.asList("a", "b"));
        String erstes = p.weiter();
        assertEquals(erstes, p.zurueck());
    }

    @Test public void neueUndGeloeschteFotos() {
        for (int saat = 0; saat < 200; saat++) {
            Playlist p = new Playlist(new Random(saat));
            p.aktualisieren(Arrays.asList("a", "b", "c", "d"));
            p.weiter();
            String jetzt = p.weiter();
            p.aktualisieren(Arrays.asList("a", "b", "c", "d", "x"));
            assertEquals(jetzt, p.aktuell());
            Set<String> rest = new HashSet<>();
            for (int i = 0; i < 3; i++) rest.add(p.weiter());
            assertTrue("neues Foto kommt noch in dieser Runde", rest.contains("x"));
            p.aktualisieren(Collections.singletonList("x"));
            for (int i = 0; i < 5; i++) assertEquals("x", p.weiter());
            p.aktualisieren(Collections.<String>emptyList());
            assertNull(p.weiter());
        }
    }

    @Test public void abschaltzeit() {
        int aus = 21 * 60;
        assertEquals(t(20, 21, 0), Zeitplan.ausNachEinschalten(t(20, 9, 0), Z, aus, 60));
        assertEquals(t(20, 21, 0), Zeitplan.ausNachEinschalten(t(20, 20, 59), Z, aus, 60));
        assertEquals(t(20, 22, 0), Zeitplan.ausNachEinschalten(t(20, 21, 0), Z, aus, 60));
        assertEquals(t(21, 0, 30), Zeitplan.ausNachEinschalten(t(20, 23, 30), Z, aus, 60));
        assertEquals(t(21, 4, 0), Zeitplan.ausNachEinschalten(t(21, 3, 0), Z, aus, 60));
        assertEquals(t(21, 21, 0), Zeitplan.ausNachEinschalten(t(21, 6, 0), Z, aus, 60));
        assertEquals(t(21, 21, 0), Zeitplan.naechste(t(20, 21, 0), Z, aus));
    }

    @Test public void nurNachtsSperren() {
        // Schutz gegen den Bug: ein ueberfaelliger AUS-Wecker (z. B. nach Zeitkorrektur)
        // darf tagsueber NICHT sperren, aber abends/nachts schon.
        int aus = 21 * 60;
        assertFalse(Zeitplan.istNacht(t(20, 9, 0), Z, aus));
        assertFalse(Zeitplan.istNacht(t(20, 12, 0), Z, aus));
        assertFalse(Zeitplan.istNacht(t(20, 20, 59), Z, aus));
        assertTrue(Zeitplan.istNacht(t(20, 21, 0), Z, aus));
        assertTrue(Zeitplan.istNacht(t(20, 23, 30), Z, aus));
        assertTrue(Zeitplan.istNacht(t(21, 2, 0), Z, aus));
        assertFalse(Zeitplan.istNacht(t(21, 6, 0), Z, aus));
    }

    @Test public void uhrzeitLesen() {
        assertEquals(1290, Zeitplan.minuten("21:30", 0));
        assertEquals(1260, Zeitplan.minuten("quatsch", 1260));
        assertEquals(1260, Zeitplan.minuten("25:00", 1260));
        assertTrue(Zeitplan.istNacht(60, 30));
        assertFalse(Zeitplan.istNacht(12 * 60, 30));
    }

    @Test public void datumAusExif() {
        assertEquals("08.11.2026", Infos.datum("2026:11:08 13:14:10"));
        assertEquals("08.11.2026", Infos.datum("2026-11-08T13:14:10.000Z"));
        assertEquals("", Infos.datum(""));
        assertEquals("", Infos.datum(null));
        assertEquals("", Infos.datum("keine zahl"));
    }

    @Test public void infoZeile() {
        assertEquals("10.06.2026   ·   Überlingen", Infos.zeile("2026:06:10 16:12:07", "Überlingen"));
        assertEquals("10.06.2026", Infos.zeile("2026:06:10 16:12:07", ""));
        assertEquals("10.06.2026", Infos.zeile("2026:06:10 16:12:07", null));
        assertEquals("Prag, Tschechien", Infos.zeile("", "Prag, Tschechien"));
        assertEquals("", Infos.zeile("", ""));
    }

    @Test public void datumGenauigkeit() {
        assertEquals("18.04.2014", Infos.datum("2014-04-18")); // voll aus Property
        assertEquals("07.2016", Infos.datum("2016-07"));       // Jahr + Monat
        assertEquals("2013", Infos.datum("2013"));             // nur Jahr
        assertEquals("08.11.2026", Infos.datum("2026:11:08 13:14:10")); // EXIF bleibt voll
        assertEquals("07.2016", Infos.datum("2016:07:00 00:00:00"));    // Tag 00 = unbekannt
    }

    @Test public void effDatumWaehltRichtig() {
        Drive.Datei d = new Drive.Datei();
        d.datum = "2013:12:25 18:24:46";
        assertEquals("2013:12:25 18:24:46", Abgleich.effDatum(d)); // echtes EXIF bleibt
        d.rdat = "2016-07";
        assertEquals("2016-07", Abgleich.effDatum(d));            // Property hat Vorrang
        Drive.Datei default1980 = new Drive.Datei();
        default1980.datum = "1980:01:01 00:00:11";
        assertEquals("", Abgleich.effDatum(default1980));         // 1980-Default = kein Datum
        assertEquals("", Abgleich.effDatum(new Drive.Datei()));   // nichts da
    }
}
