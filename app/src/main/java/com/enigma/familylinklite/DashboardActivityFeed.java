package com.enigma.familylinklite;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.media.*;
import android.net.*;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import com.enigma.familylinklite.devices.ChildDevice;
import com.enigma.familylinklite.storage.AppLog;
import com.enigma.familylinklite.storage.DeviceStore;
import com.enigma.familylinklite.ui.UiFactory;
import com.google.zxing.*;
import java.io.*;
import java.net.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import org.json.*;

import static com.enigma.familylinklite.MainActivity.*;

final class DashboardActivityFeed {
    private final MainActivity host;

    DashboardActivityFeed(MainActivity host) {
        this.host = host;
    }

    boolean childRecentlyConnected(SharedPreferences p) {
        long last = p.getLong("lastStatusMs", 0);
        return host.liveStatusThisRun && last > 0 && (System.currentTimeMillis() - last) < 2L * 60L * 1000L
                && !p.getBoolean("connectionSearchActive", false) && !p.getBoolean("pairingMismatch", false);
    }

    int requestCount(SharedPreferences p) {
        if (!childRecentlyConnected(p))
            return 0;
        int c = 0;
        if (p.getBoolean("childUnlockRequestPending", false))
            c++;
        if (p.getBoolean("childRemovalPending", false) || p.getBoolean("childRemovalRequested", false))
            c++;
        if (p.getBoolean("securityAttention", false)
                && p.getLong("securityAttentionIgnoredUntil", 0) < System.currentTimeMillis())
            c++;
        return c;
    }

    String requestKindAt(SharedPreferences p, int index) {
        ArrayList<String> items = new ArrayList<>();
        if (!childRecentlyConnected(p))
            return "none";
        if (p.getBoolean("childUnlockRequestPending", false))
            items.add("unlock");
        if (p.getBoolean("childRemovalPending", false) || p.getBoolean("childRemovalRequested", false))
            items.add("removal");
        if (p.getBoolean("securityAttention", false)
                && p.getLong("securityAttentionIgnoredUntil", 0) < System.currentTimeMillis())
            items.add("attention");
        if (items.size() == 0)
            return "none";
        return items.get(Math.max(0, Math.min(index, items.size() - 1)));
    }

    String requestText(SharedPreferences p, String kind) {
        if ("unlock".equals(kind))
            return "Unlock requested - " + p.getString("childUnlockRequestReason", "limitation");
        if ("removal".equals(kind))
            return "Removal request is waiting for child authorisation.";
        if ("attention".equals(kind))
            return p.getBoolean("pairingMismatch", false)
                    ? "Possible pairing mismatch. Repair pairing from troubleshooting."
                    : "Security attention needs review.";
        return "No requests";
    }

    LinearLayout activityCard(SharedPreferences p) {
        LinearLayout card = host.parentDashboard.dashboardCard();
        card.setPadding(UiFactory.dp(host, 14), UiFactory.dp(host, 10), UiFactory.dp(host, 14),
                UiFactory.dp(host, 12));
        LinearLayout.LayoutParams clp = (LinearLayout.LayoutParams) card.getLayoutParams();
        clp.setMargins(0, 0, 0, UiFactory.dp(host, 4));
        card.setLayoutParams(clp);

        // Header: Pulse / ECG wave + "Activity" on left, "View all" on right
        LinearLayout head = new LinearLayout(host);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(0, 0, 0, UiFactory.dp(host, 10));

        TextView pulseIcon = host.activityViews.tv("\uD83D\uDCC8", 16);
        pulseIcon.setPadding(0, 0, UiFactory.dp(host, 6), 0);
        pulseIcon.setTextColor(UiFactory.blue());
        head.addView(pulseIcon);

        TextView t = host.activityViews.tv("Activity", 17);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setTextColor(UiFactory.textColor(host));
        head.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        TextView view = host.activityViews.tv("View all", 14);
        view.setTextColor(UiFactory.blue());
        view.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        view.setOnClickListener(v -> host.activityLogs.showLogsScreen());
        head.addView(view,
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, UiFactory.dp(host, 28)));
        card.addView(head);

        ArrayList<String[]> rows = dashboardActivityRows();
        if (rows.isEmpty()) {
            rows.add(new String[] {"No recent activity", "Delivered", "", "--:--", "", ""});
        }

        int count = 0;
        for (String[] row : rows) {
            if (count > 0)
                card.addView(host.menuScreens.menuDivider());
            String devName = row.length > 5 ? row[5] : "";
            card.addView(activityRow(row[0], row[1], row.length > 2 ? row[2] : "",
                    row.length > 3 ? row[3] : "--:--", devName));
            if (++count >= 6)
                break;
        }
        return card;
    }

    ArrayList<String[]> dashboardActivityRows() {
        SharedPreferences prefs = host.getSharedPreferences("p", 0);
        ArrayList<String[]> rows = new ArrayList<>();
        java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat("hh:mm a", java.util.Locale.US);
        String cmd = prefs.getString("commandHistory", "");
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        ChildDevice activeDev = DeviceStore.getActiveDevice(host);
        String activeName =
                activeDev != null ? activeDev.nickname : prefs.getString("childNickname", "Child tablet");

        if (cmd.trim().length() > 0) {
            for (String raw : cmd.split("\\n")) {
                String[] c = raw.split("\\|", -1);
                if (c.length < 4)
                    continue;
                String id = c.length > 1 ? c[1] : "";
                if (id.length() > 0 && !seen.add(id))
                    continue;
                long at = 0;
                try {
                    at = Long.parseLong(c[0]);
                } catch (Exception ignored) {
                }
                String command = c[2];
                String status = c[3];
                String details = c.length > 4 ? c[4] : "";
                String value = c.length > 5 ? c[5] : "";
                String label = "quick_chat".equals(command)
                        ? host.parentDashboard.quickMessageTitle(details, value)
                        : host.parentDashboard.prettyCommandName(command);
                rows.add(new String[] {cleanActivityLabel(label), status, details,
                        at > 0 ? fmt.format(new java.util.Date(at)) : "--:--", command, activeName});
                if (rows.size() >= 6)
                    return rows;
            }
        }
        String rawLogs = prefs.getString("logs", "");
        if (rawLogs.trim().length() > 0) {
            for (String line : rawLogs.split("\\n")) {
                if (line.trim().length() == 0 || line.contains("[Commands/"))
                    continue;
                String status = line.contains("/Error]")
                        ? "Failed"
                        : (line.contains("/Warning]") ? "Attention" : "Delivered");
                rows.add(new String[] {cleanActivityLabel(AppLog.lineSummary(line)), status, "",
                        logTime(line), "log", activeName});
                if (rows.size() >= 6)
                    break;
            }
        }
        return rows;
    }

    LinearLayout activityRow(String label, String status, String details, String time, String deviceName) {
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, UiFactory.dp(host, 8), 0, UiFactory.dp(host, 8));

        // Action Icon badge (fixed 38x38dp, theme colored)
        int iconColor = UiFactory.blue();
        String glyph = "\uD83D\uDD0A"; // speaker
        String lowLabel = label.toLowerCase(Locale.US);
        if (lowLabel.contains("timeout") || lowLabel.contains("hour")) {
            glyph = "\u23F3"; // hourglass
            iconColor = UiFactory.green();
        } else if (lowLabel.contains("ping") || lowLabel.contains("ring")) {
            glyph = "\uD83D\uDCF6"; // antenna
            iconColor = UiFactory.blue();
        } else if (lowLabel.contains("chat") || lowLabel.contains("message")) {
            glyph = "\uD83D\uDCAC"; // chat
            iconColor = UiFactory.blue();
        } else if (lowLabel.contains("block") || lowLabel.contains("enable") || lowLabel.contains("lock")) {
            glyph = "\uD83D\uDD12"; // lock
            iconColor = lowLabel.contains("enable") ? UiFactory.green() : UiFactory.red();
        } else if (lowLabel.contains("mute")) {
            glyph = "\uD83D\uDD07";
            iconColor = UiFactory.blue();
        }

        TextView circle = new TextView(host);
        circle.setText(glyph);
        circle.setTextSize(18);
        circle.setIncludeFontPadding(false);
        circle.setGravity(Gravity.CENTER);
        circle.setBackground(UiFactory.actionShape(host,
                UiFactory.isDark(host) ? Color.rgb(24, 34, 48) : Color.rgb(235, 243, 255), 12,
                UiFactory.border(host)));
        LinearLayout.LayoutParams clp =
                new LinearLayout.LayoutParams(UiFactory.dp(host, 38), UiFactory.dp(host, 38));
        clp.setMargins(0, 0, UiFactory.dp(host, 10), 0);
        row.addView(circle, clp);

        // Center: Title + Subtitle Column
        LinearLayout textCol = new LinearLayout(host);
        textCol.setOrientation(LinearLayout.VERTICAL);
        String titleStr = label + " \u2014 " + status;
        TextView titleTv = host.activityViews.tv(titleStr, 14);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleTv.setTextColor(UiFactory.textColor(host));
        titleTv.setSingleLine(true);
        textCol.addView(titleTv);

        String subStr =
                (deviceName != null && deviceName.length() > 0 ? (deviceName + " \u2022 ") : "") + time;
        TextView subTv = UiFactory.mutedText(host, subStr, 12);
        subTv.setSingleLine(true);
        textCol.addView(subTv);
        row.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        // Right: Status dot
        int dotColor = UiFactory.green();
        if ("Sending".equalsIgnoreCase(status) || "Pending".equalsIgnoreCase(status)) {
            dotColor = UiFactory.blue();
        } else if ("Failed".equalsIgnoreCase(status) || "Error".equalsIgnoreCase(status)
                || "Attention".equalsIgnoreCase(status)) {
            dotColor = UiFactory.red();
        }
        TextView dot = host.activityViews.tv("", 1);
        dot.setBackground(UiFactory.rounded(host, dotColor, 99));
        LinearLayout.LayoutParams dlp =
                new LinearLayout.LayoutParams(UiFactory.dp(host, 8), UiFactory.dp(host, 8));
        dlp.setMargins(UiFactory.dp(host, 8), 0, UiFactory.dp(host, 4), 0);
        row.addView(dot, dlp);

        if (details != null && details.length() > 0) {
            row.setOnClickListener(v
                    -> new AlertDialog.Builder(host)
                            .setTitle(label + " - " + status)
                            .setMessage(details)
                            .setPositiveButton("OK", null)
                            .show());
        }
        return row;
    }

    String statusIcon(String status) {
        if ("Delivered".equalsIgnoreCase(status) || "Executed".equalsIgnoreCase(status)
                || "Info".equalsIgnoreCase(status))
            return "\u2713";
        if ("Sending".equalsIgnoreCase(status) || "Attention".equalsIgnoreCase(status))
            return "\u2026";
        if ("Failed".equalsIgnoreCase(status) || "Error".equalsIgnoreCase(status))
            return "X";
        return "\u2022";
    }

    String cleanActivityLabel(String s) {
        if (s == null)
            return "";
        return s.replace("\u274C", "").replace("\u26A0\uFE0F", "").replace("\u2705", "").trim();
    }

    String logTime(String line) {
        try {
            int sp = line.indexOf(' ');
            if (sp > 0 && line.length() >= 16)
                return line.substring(11, 16);
        } catch (Exception ignored) {
        }
        return "--:--";
    }
}
