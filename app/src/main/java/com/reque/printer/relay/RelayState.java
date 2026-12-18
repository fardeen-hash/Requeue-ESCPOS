package com.reque.printer.relay;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** What the screen and notification show. Updated from socket threads, so everything is synchronized. */
public class RelayState {
    public enum Status { STOPPED, CONNECTING, ONLINE, OFFLINE, REPLACED, SIGNED_OUT }

    public static class Entry {
        public final long at;
        public final String station;
        public final boolean ok;
        public final String error;
        Entry(long at, String station, boolean ok, String error) { this.at = at; this.station = station; this.ok = ok; this.error = error; }
    }

    public interface Listener { void onChange(); }

    public static final RelayState INSTANCE = new RelayState();

    private final List<Entry> jobs = new ArrayList<>(); // newest first, last 20
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private Status status = Status.STOPPED;
    private String detail = "";
    private String branch = "";
    private int total;

    public void addListener(Listener l) { listeners.add(l); }
    public void removeListener(Listener l) { listeners.remove(l); }

    private void fire() { for (Listener l : listeners) l.onChange(); }

    public static boolean isFinal(Status s) { return s == Status.REPLACED || s == Status.SIGNED_OUT; }

    /** Replaced / SignedOut stick until reset. */
    public void set(Status s, String detail) {
        synchronized (this) {
            if (isFinal(status)) return;
            status = s;
            this.detail = detail == null ? "" : detail;
        }
        fire();
    }

    public void reset(Status s, String branch) {
        synchronized (this) {
            status = s;
            detail = "";
            this.branch = branch == null ? "" : branch;
            jobs.clear();
            total = 0;
        }
        fire();
    }

    public void addJob(String station, boolean ok, String error) {
        synchronized (this) {
            jobs.add(0, new Entry(System.currentTimeMillis(), station, ok, error));
            if (jobs.size() > 20) jobs.remove(20);
            total++;
        }
        fire();
    }

    public synchronized Status status() { return status; }
    public synchronized String detail() { return detail; }
    public synchronized String branch() { return branch; }
    public synchronized int total() { return total; }
    public synchronized List<Entry> jobs() { return new ArrayList<>(jobs); }
}
