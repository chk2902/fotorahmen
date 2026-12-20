package de.fotorahmen;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** Zufallsreihenfolge ohne Wiederholung: Jedes Foto kommt einmal dran, bevor neu gemischt wird. */
final class Playlist {
    private final Random zufall;
    private final List<String> folge = new ArrayList<>();
    private final Set<String> bekannt = new HashSet<>();
    private int pos = -1;

    Playlist(Random zufall) { this.zufall = zufall; }

    int anzahl() { return bekannt.size(); }

    String aktuell() { return pos >= 0 && pos < folge.size() ? folge.get(pos) : null; }

    String weiter() {
        if (bekannt.isEmpty()) return null;
        if (pos + 1 >= folge.size()) neueRunde();
        return folge.get(++pos);
    }

    /** Am Anfang der Folge bleibt das aktuelle Foto stehen. */
    String zurueck() {
        if (pos > 0) pos--;
        return aktuell();
    }

    private void neueRunde() {
        List<String> runde = new ArrayList<>(bekannt);
        Collections.sort(runde);
        Collections.shuffle(runde, zufall);
        String letztes = folge.isEmpty() ? null : folge.get(folge.size() - 1);
        if (runde.size() > 1 && runde.get(0).equals(letztes)) {
            Collections.swap(runde, 0, 1 + zufall.nextInt(runde.size() - 1));
        }
        folge.addAll(runde);
        // Nur die letzte Runde fuer "zurueck" behalten.
        int zuViel = folge.size() - 2 * runde.size();
        if (zuViel > 0) {
            folge.subList(0, zuViel).clear();
            pos -= zuViel;
        }
    }

    /** Geloeschte Fotos entfernen, neue zufaellig unter die noch kommenden mischen. */
    void aktualisieren(Collection<String> bestand) {
        Set<String> neu = new HashSet<>(bestand);
        for (int i = folge.size() - 1; i >= 0; i--) {
            if (!neu.contains(folge.get(i))) {
                folge.remove(i);
                if (i <= pos) pos--;
            }
        }
        List<String> dazu = new ArrayList<>(neu);
        dazu.removeAll(bekannt);
        Collections.sort(dazu);
        for (String f : dazu) {
            int ab = pos + 1;
            folge.add(ab + zufall.nextInt(folge.size() - ab + 1), f);
        }
        bekannt.clear();
        bekannt.addAll(neu);
    }
}
