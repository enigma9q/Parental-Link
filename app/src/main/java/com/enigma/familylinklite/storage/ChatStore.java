package com.enigma.familylinklite.storage;

import android.content.Context;
import android.content.SharedPreferences;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;

public final class ChatStore {
    private ChatStore() {}

    private static final String PREF = "p";
    private static final String KEY = "chatHistory";
    private static final int MAX = 30;

    public static class Message {
        public final String time;
        public final String sender;
        public final String text;
        public final String status;

        public Message(String time, String sender, String text, String status) {
            this.time = time != null ? time : now();
            this.sender = sender != null ? sender : "Chat";
            this.text = text != null ? text : "";
            this.status = status != null ? status : "";
        }

        public String toLine() {
            return time + "  " + sender + ": " + text + (status.length() > 0 ? "  " + status : "");
        }
    }

    public static String now() {
        return new SimpleDateFormat("HH:mm", Locale.US).format(new Date());
    }

    public static Message parse(String line) {
        if (line == null || line.trim().length() == 0) return null;
        String raw = line.trim();
        String time = now();
        String sender = "Chat";
        String text = raw;
        String status = "";

        // Standard format: "HH:mm  Sender: Text  status" or "HH:mm  Sender: Text"
        if (raw.length() >= 7 && raw.charAt(2) == ':' && raw.contains("  ")) {
            int timeEnd = raw.indexOf("  ");
            time = raw.substring(0, timeEnd).trim();
            String rest = raw.substring(timeEnd + 2).trim();
            int colonIdx = rest.indexOf(':');
            if (colonIdx > 0) {
                sender = rest.substring(0, colonIdx).trim();
                text = rest.substring(colonIdx + 1).trim();
            } else {
                text = rest;
            }
        } else if (raw.contains(":")) {
            int colonIdx = raw.indexOf(':');
            sender = raw.substring(0, colonIdx).trim();
            text = raw.substring(colonIdx + 1).trim();
        }

        // Check for known trailing status tokens
        String[] statuses = new String[]{"quick_action", "quick", "sent", "seen", "reply", "delivered"};
        for (String s : statuses) {
            if (text.endsWith("  " + s)) {
                status = s;
                text = text.substring(0, text.length() - (s.length() + 2)).trim();
                break;
            }
        }

        return new Message(time, sender, text, status);
    }

    public static synchronized void append(Context c, String who, String text, String status) {
        if (text == null || text.trim().length() == 0) return;
        if (who == null || who.length() == 0) who = "Chat";
        if (status == null) status = "";

        Message msg = new Message(now(), who, text.trim(), status);
        appendMessage(c, msg);
    }

    public static synchronized void importLine(Context c, String rawLine) {
        Message msg = parse(rawLine);
        if (msg == null || msg.text.length() == 0) return;
        appendMessage(c, msg);
    }

    private static String normalizeText(String txt) {
        if (txt == null) return "";
        String s = txt.trim();
        int colon = s.indexOf(':');
        if (colon >= 0 && colon < 15) {
            s = s.substring(colon + 1).trim();
        }
        return s.toLowerCase(Locale.US).replaceAll("[^a-zA-Z0-9]", "");
    }

    private static synchronized void appendMessage(Context c, Message msg) {
        SharedPreferences p = c.getSharedPreferences(PREF, 0);
        String old = p.getString(KEY, "");
        String[] lines = old.length() == 0 ? new String[0] : old.split("\\n");

        String normMsg = normalizeText(msg.text);

        // Deduplication check: check if the same sender + normalized text was recorded recently
        for (int i = lines.length - 1; i >= Math.max(0, lines.length - 8); i--) {
            Message prev = parse(lines[i]);
            if (prev != null && prev.sender.equalsIgnoreCase(msg.sender)) {
                String normPrev = normalizeText(prev.text);
                if (normPrev.length() > 0 && normPrev.equals(normMsg)) {
                    // Exact same normalized text within recent history: do not duplicate
                    return;
                }
            }
        }

        StringBuilder sb = new StringBuilder();
        int start = Math.max(0, lines.length - (MAX - 1));
        for (int i = start; i < lines.length; i++) {
            if (lines[i].trim().length() > 0) sb.append(lines[i].trim()).append('\n');
        }
        sb.append(msg.toLine());
        p.edit().putString(KEY, sb.toString()).apply();
    }

    public static String history(Context c) {
        return c.getSharedPreferences(PREF, 0).getString(KEY, "");
    }

    public static String lastLines(Context c, int maxLines) {
        String h = history(c);
        if (h.length() == 0) return "No chat messages yet.";
        String[] lines = h.split("\\n");
        StringBuilder sb = new StringBuilder();
        int start = Math.max(0, lines.length - Math.max(1, maxLines));
        for (int i = start; i < lines.length; i++) {
            if (lines[i].trim().length() > 0) sb.append(lines[i].trim()).append('\n');
        }
        return sb.toString().trim();
    }

    public static String[] recentLines(Context c, int maxLines) {
        String h = history(c);
        if (h.length() == 0) return new String[0];
        String[] lines = h.split("\\n");
        int count = Math.max(1, maxLines);
        int start = Math.max(0, lines.length - count);
        ArrayList<String> out = new ArrayList<>();
        for (int i = start; i < lines.length; i++) {
            if (lines[i].trim().length() > 0) out.add(lines[i].trim());
        }
        return out.toArray(new String[0]);
    }

    public static synchronized void deleteLastMessage(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREF, 0);
        String old = p.getString(KEY, "");
        if (old.length() == 0) return;
        String[] lines = old.split("\\n");
        if (lines.length <= 1) {
            clear(c);
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.length - 1; i++) {
            if (lines[i].trim().length() > 0) sb.append(lines[i].trim()).append('\n');
        }
        p.edit().putString(KEY, sb.toString().trim()).apply();
    }

    public static void clear(Context c) {
        c.getSharedPreferences(PREF, 0).edit().remove(KEY).apply();
    }
}
