// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import java.util.ArrayDeque;
import java.util.Iterator;

/**
 * Recent lab actions for the Hardware screen. Entries never include coordinates,
 * IMEI, SIM identity, or a real host fix.
 */
public final class LabFeed {
    public static final int LIMIT = 12;
    private final ArrayDeque<String> events = new ArrayDeque<String>();

    public static String clock(int hour, int minute, int second) {
        return two(hour) + ":" + two(minute) + ":" + two(second);
    }

    public static String event(String time, String action) {
        if (time == null) time = "00:00:00";
        if (action == null) action = "";
        return time + " · " + action;
    }

    public static String health(boolean battery, boolean radio, boolean location,
            boolean motion, boolean camera, boolean link) {
        return "Battery " + on(battery) + " · Radio " + on(radio)
                + " · Location " + on(location) + " · Motion " + on(motion)
                + " · Camera " + on(camera) + " · AIOS Link " + on(link);
    }

    public synchronized void add(String line) {
        if (line == null || line.isEmpty()) return;
        events.addLast(line);
        while (events.size() > LIMIT) events.removeFirst();
    }

    public synchronized int size() {
        return events.size();
    }

    public synchronized String recent() {
        return recent(LIMIT);
    }

    public synchronized String recent(int limit) {
        if (events.isEmpty()) return "No lab actions yet.";
        int keep = limit < 1 ? 1 : limit;
        StringBuilder text = new StringBuilder();
        Iterator<String> it = events.descendingIterator();
        int shown = 0;
        while (it.hasNext() && shown < keep) {
            if (text.length() > 0) text.append('\n');
            text.append(it.next());
            shown++;
        }
        return text.toString();
    }

    public synchronized String snapshot(String registry, String health) {
        StringBuilder text = new StringBuilder("AIOS lab snapshot\n");
        if (health != null && !health.isEmpty()) text.append(health).append('\n');
        if (registry != null && !registry.isEmpty()) text.append(registry.trim()).append('\n');
        text.append(recent());
        return text.toString();
    }

    private static String on(boolean value) {
        return value ? "ready" : "waiting";
    }

    private static String two(int value) {
        int n = value < 0 ? 0 : value;
        return n < 10 ? "0" + n : Integer.toString(n);
    }
}
