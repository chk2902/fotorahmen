package de.fotorahmen;

import java.util.Calendar;
import java.util.TimeZone;

/** Reine Zeitrechnung, ohne Android, damit sie testbar ist. Uhrzeiten in Minuten seit Mitternacht. */
final class Zeitplan {
    static final int MORGEN = 6 * 60;
    static final long MINUTE = 60_000L;

    private Zeitplan() { }

    static int minuten(String hhmm, int ersatz) {
        try {
            String[] t = hhmm.trim().split(":");
            int h = Integer.parseInt(t[0]), m = Integer.parseInt(t[1]);
            return h >= 0 && h < 24 && m >= 0 && m < 60 ? h * 60 + m : ersatz;
        } catch (RuntimeException e) {
            return ersatz;
        }
    }

    static boolean istNacht(int minute, int aus) {
        return aus > MORGEN ? minute >= aus || minute < MORGEN : minute >= aus && minute < MORGEN;
    }

    /** Wie istNacht, aber fuer einen Zeitpunkt in Millisekunden. */
    static boolean istNacht(long jetzt, TimeZone zone, int aus) {
        Calendar c = Calendar.getInstance(zone);
        c.setTimeInMillis(jetzt);
        return istNacht(c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE), aus);
    }

    static long naechste(long jetzt, TimeZone zone, int minute) {
        Calendar c = Calendar.getInstance(zone);
        c.setTimeInMillis(jetzt);
        c.set(Calendar.HOUR_OF_DAY, minute / 60);
        c.set(Calendar.MINUTE, minute % 60);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        if (c.getTimeInMillis() <= jetzt) c.add(Calendar.DAY_OF_MONTH, 1);
        return c.getTimeInMillis();
    }

    /** Wann nach dem Einschalten ausgehen? Wer nachts selbst einschaltet, bekommt die Nachlaufzeit. */
    static long ausNachEinschalten(long jetzt, TimeZone zone, int aus, int nachlaufMin) {
        Calendar c = Calendar.getInstance(zone);
        c.setTimeInMillis(jetzt);
        int minute = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
        if (istNacht(minute, aus)) return jetzt + nachlaufMin * MINUTE;
        return naechste(jetzt, zone, aus);
    }
}
