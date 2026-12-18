package io.rebrowser;

import java.util.*;

/** Process-local history. Only fixed event names may cross the extension boundary. */
public final class Diagnostics {
    public enum Event {
        LOAD, PAINT, LOAD_FAILED, ENGINE_ERROR, BRIDGE_CONNECTED, BRIDGE_CLOSED,
        SCRIPT_START, SCRIPT_READY, SCRIPT_ERROR, COMMAND_ERROR,
        LIBRARY_READY, LOCAL_SOURCE, CACHE_HIT, OFFLINE_SOURCE, STREAM_SOURCE, PREPARE, PLAY, PAUSE, ERROR,
        DOWNLOAD_READY, DOWNLOAD_FAILED, SOURCE_READY, SOURCE_UNAVAILABLE, ACCOUNT_ABSENT, TIMEOUT,
        MAIL_BODY, CHAT_OUTLINE, CHAT_MANUAL, LESSON_READY, LESSON_EMPTY, LESSON_TAP, LESSON_SELECTION,
        CLIENT_MISSING, SIGNATURE_MISMATCH, LAUNCHED, LAUNCH_FAILED
    }
    public static final Diagnostics history = new Diagnostics();
    public static final class Entry {
        public final long time = System.currentTimeMillis();
        public final String module;
        public final Event event;
        Entry(String module, Event event) { this.module = module; this.event = event; }
    }
    private final ArrayDeque<Entry> entries = new ArrayDeque<>(128);
    public synchronized void add(String module, Event event) {
        if (entries.size() == 128) entries.removeFirst();
        entries.addLast(new Entry(module, event));
    }
    public void script(String module, String code) {
        Event event;
        try { event = Event.valueOf(code); } catch (IllegalArgumentException invalid) { return; }
        switch (event) {
            case SCRIPT_START, SCRIPT_READY, SCRIPT_ERROR, COMMAND_ERROR -> add(module, event);
            case SOURCE_READY, SOURCE_UNAVAILABLE, ACCOUNT_ABSENT -> {
                if (module.equals("music")) add(module, event);
            }
            default -> { }
        }
    }
    public synchronized List<Entry> snapshot(String scope) {
        List<Entry> result = new ArrayList<>();
        entries.descendingIterator().forEachRemaining(e -> {
            if (scope.equals("all") || scope.equals(e.module)) result.add(e);
        });
        return result;
    }
}
