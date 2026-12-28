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
import com.enigma.familylinklite.storage.CommandStatusStore;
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

final class ActivityLogs {
    private final MainActivity host;

    ActivityLogs(MainActivity host) {
        this.host = host;
    }

    void showLogsScreen() {
        host.activityViews.base("Activity & Logs");
        host.currentScreen = "logs";
        SharedPreferences p = host.getSharedPreferences("p", 0);
        final String[] currentFilter = {"All"};
        final String[] currentDevFilter = {"All devices"};
        final boolean[] full = {false};

        List<ChildDevice> devices = DeviceStore.getAllDevices(host);
        if (devices.size() > 1) {
            HorizontalScrollView hsv = new HorizontalScrollView(host);
            hsv.setHorizontalScrollBarEnabled(false);
            LinearLayout chips = new LinearLayout(host);
            chips.setOrientation(LinearLayout.HORIZONTAL);
            chips.setPadding(0, 0, 0, UiFactory.dp(host, 8));

            String[] devOptions = new String[devices.size() + 1];
            devOptions[0] = "All devices";
            for (int i = 0; i < devices.size(); i++) devOptions[i + 1] = devices.get(i).nickname;

            for (String devName : devOptions) {
                TextView chip = host.activityViews.tv(devName, 12);
                chip.setBackground(UiFactory.actionShape(host,
                        devName.equals(currentDevFilter[0]) ? UiFactory.blue() : UiFactory.panel(host), 12,
                        UiFactory.border(host)));
                chip.setTextColor(
                        devName.equals(currentDevFilter[0]) ? Color.WHITE : UiFactory.textColor(host));
                chip.setPadding(UiFactory.dp(host, 10), UiFactory.dp(host, 4), UiFactory.dp(host, 10),
                        UiFactory.dp(host, 4));
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                clp.setMargins(0, 0, UiFactory.dp(host, 6), 0);
                chip.setLayoutParams(clp);
                chips.addView(chip);
            }
            hsv.addView(chips);
            host.root.addView(hsv);
        }

        LinearLayout controls = new LinearLayout(host);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        Button type = host.activityViews.btn("Type: All");
        Button view = host.activityViews.btn("View: One line");
        Button more = host.activityViews.btn("\u22EE");
        controls.addView(type, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 44), 1));
        controls.addView(view, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 44), 1));
        controls.addView(more, new LinearLayout.LayoutParams(UiFactory.dp(host, 44), UiFactory.dp(host, 44)));
        host.root.addView(controls);

        LinearLayout list = new LinearLayout(host);
        list.setOrientation(LinearLayout.VERTICAL);
        host.root.addView(list);

        String[] types = {"All", "Activity", "Security", "Connection", "Commands", "Debug"};
        type.setOnClickListener(v -> showSmallMenu(type, types, item -> {
            currentFilter[0] = item;
            type.setText("Type: " + item);
            renderLogsListRows(list, p.getString("logs", ""), currentFilter[0], full[0]);
        }));
        view.setOnClickListener(v -> showSmallMenu(view, new String[] {"One line", "Full"}, item -> {
            full[0] = "Full".equals(item);
            view.setText("View: " + item);
            renderLogsListRows(list, p.getString("logs", ""), currentFilter[0], full[0]);
        }));
        more.setOnClickListener(v
                -> showSmallMenu(more, new String[] {"Clear logs"},
                        item
                        -> new AlertDialog.Builder(host)
                                .setTitle("Clear logs?")
                                .setMessage("This will remove the event history from this device.")
                                .setNegativeButton("Cancel", null)
                                .setPositiveButton("Clear",
                                        (dd, w) -> {
                                            host.getSharedPreferences("p", 0)
                                                    .edit()
                                                    .remove("logs")
                                                    .remove("latestLog")
                                                    .apply();
                                            showLogsScreen();
                                        })
                                .show()));

        renderLogsListRows(list, p.getString("logs", ""), "All", false);
    }

    void renderLogsListRows(LinearLayout list, String raw, String filter, boolean full) {
        list.removeAllViews();
        if (raw == null || raw.trim().length() == 0) {
            list.addView(host.activityViews.tv("No logs yet", 15));
            return;
        }
        ChildDevice activeDev = DeviceStore.getActiveDevice(host);
        String devLabel = activeDev != null ? (" [" + activeDev.nickname + "]") : "";
        for (String line : raw.split("\n")) {
            if (line.trim().length() == 0)
                continue;
            if (!"All".equals(filter) && !line.contains("[" + filter + "/"))
                continue;
            String text = full ? AppLog.detail(line) : (AppLog.lineSummary(line) + devLabel);
            TextView row = UiFactory.mutedText(host, text, 13);
            row.setSingleLine(!full);
            row.setEllipsize(TextUtils.TruncateAt.END);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(UiFactory.dp(host, 8), UiFactory.dp(host, 4), UiFactory.dp(host, 8),
                    UiFactory.dp(host, 4));
            row.setBackgroundColor(Color.TRANSPARENT);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    full ? ViewGroup.LayoutParams.WRAP_CONTENT : UiFactory.dp(host, 40));
            row.setLayoutParams(lp);
            row.setOnClickListener(v
                    -> new AlertDialog.Builder(host)
                            .setTitle("Log details")
                            .setMessage(AppLog.detail(line))
                            .setPositiveButton("OK", null)
                            .show());
            list.addView(row);
            list.addView(host.menuScreens.menuDivider());
        }
    }

    void showSmallMenu(View anchor, String[] items, Ok choose) {
        LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(UiFactory.rounded(host, UiFactory.panel(host), 12));
        box.setPadding(
                UiFactory.dp(host, 6), UiFactory.dp(host, 6), UiFactory.dp(host, 6), UiFactory.dp(host, 6));
        PopupWindow pop =
                new PopupWindow(box, UiFactory.dp(host, 190), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        for (String item : items) {
            Button b = host.activityViews.btn(item);
            b.setTextSize(13);
            box.addView(b,
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, UiFactory.dp(host, 40)));
            b.setOnClickListener(v -> {
                pop.dismiss();
                choose.call(item);
            });
        }
        pop.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        pop.setOutsideTouchable(true);
        pop.showAsDropDown(anchor, 0, UiFactory.dp(host, 2));
    }

    void renderLogsList(String raw, String filter, boolean full) {
        while (host.root.getChildCount() > 4) host.root.removeViewAt(4);
        if (raw == null || raw.trim().length() == 0) {
            host.root.addView(host.activityViews.tv("No logs yet", 15));
            return;
        }
        String[] lines = raw.split("\n");
        for (String line : lines) {
            if (line.trim().length() == 0)
                continue;
            if (!"All".equals(filter) && !line.contains("[" + filter + "/"))
                continue;
            TextView row = host.activityViews.tv(full ? AppLog.detail(line) : AppLog.lineSummary(line), 14);
            row.setSingleLine(!full);
            row.setEllipsize(TextUtils.TruncateAt.END);
            row.setOnClickListener(v
                    -> new AlertDialog.Builder(host)
                            .setTitle("Log details")
                            .setMessage(AppLog.detail(line))
                            .setPositiveButton("OK", null)
                            .show());
            host.root.addView(row);
        }
    }

    void showCommandHistoryScreen() {
        host.activityViews.base(host.activityViews.tr(R.string.command_history_title));
        host.currentScreen = "command_history";
        host.root.addView(host.activityViews.tv(host.activityViews.tr(R.string.command_history_help), 14));
        LinearLayout list = new LinearLayout(host);
        list.setOrientation(LinearLayout.VERTICAL);
        host.root.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        renderCommandHistoryRows(list);
        LinearLayout actions = new LinearLayout(host);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        Button clear = host.activityViews.btn(host.activityViews.tr(R.string.clear));
        Button refresh = host.activityViews.btn(host.activityViews.tr(R.string.refresh));
        actions.addView(clear, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        actions.addView(refresh, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        host.root.addView(actions);
        clear.setOnClickListener(v -> {
            CommandStatusStore.clear(host);
            showCommandHistoryScreen();
        });
        refresh.setOnClickListener(v -> showCommandHistoryScreen());
    }

    void renderCommandHistoryRows(LinearLayout list) {
        list.removeAllViews();
        String raw = host.getSharedPreferences("p", 0).getString("commandLifecycleHistory", "");
        if (raw.trim().length() == 0) {
            list.addView(host.activityViews.tv("No command history", 15));
            return;
        }
        ChildDevice activeDev = DeviceStore.getActiveDevice(host);
        String devName = activeDev != null ? activeDev.nickname : "Child tablet";
        java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US);
        for (String row : raw.split("\\n")) {
            String[] p = row.split("\\|", -1);
            if (p.length < 4)
                continue;
            long t = 0;
            try {
                t = Long.parseLong(p[0]);
            } catch (Exception ignored) {
            }
            String time = t > 0 ? fmt.format(new java.util.Date(t)) : "--:--";
            String command = p[2];
            String status = p[3];
            String details = p.length > 4 ? p[4] : "";
            String value = p.length > 5 ? p[5] : "";
            LinearLayout line = new LinearLayout(host);
            line.setOrientation(LinearLayout.HORIZONTAL);
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.setPadding(0, UiFactory.dp(host, 6), 0, UiFactory.dp(host, 6));
            TextView item = host.activityViews.tv(time + " \u2022 [" + devName + "] "
                            + (command.equals("quick_chat")
                                            ? host.parentDashboard.compactActivityLine(
                                                      command, status, details, value)
                                            : commandIcon(command, status) + " " + command + " - " + status
                                                    + (details.length() > 0 ? "\n" + shortText(details, 90)
                                                                            : "")),
                    13);
            line.addView(item, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            if ("Failed".equalsIgnoreCase(status)) {
                Button retry = host.activityViews.btn("Retry");
                retry.setTextSize(12);
                line.addView(retry,
                        new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT, UiFactory.dp(host, 34)));
                retry.setOnClickListener(v -> {
                    host.parentCommands.cmdWithCallback(command, value,
                            resp
                            -> {
                                host.toast(host.activityViews.tr(R.string.retry_executed));
                                showCommandHistoryScreen();
                            },
                            err -> {
                                host.toast(host.activityViews.tr(R.string.retry_failed));
                                showCommandHistoryScreen();
                            });
                });
            }
            line.setOnClickListener(v
                    -> new AlertDialog.Builder(host)
                            .setTitle(command + " - " + status)
                            .setMessage("Device: " + devName + "\nTime: " + time + "\nDetails: " + details
                                    + "\nValue: " + value)
                            .setPositiveButton("OK", null)
                            .show());
            list.addView(line);
            list.addView(host.menuScreens.menuDivider());
        }
    }

    String commandIcon(String command, String status) {
        String s = (command + " " + status).toLowerCase(java.util.Locale.US);
        if (s.contains("failed"))
            return "X";
        if (s.contains("sending"))
            return "...";
        if (s.contains("ping"))
            return "PING";
        if (s.contains("timeout"))
            return "TIME";
        if (s.contains("disable") || s.contains("lock"))
            return "LOCK";
        if (s.contains("volume"))
            return "VOL";
        if (s.contains("mute"))
            return "MUTE";
        if (s.contains("chat") || s.contains("message"))
            return "MSG";
        if (s.contains("call"))
            return "CALL";
        if (s.contains("block"))
            return "BLOCK";
        return "OK";
    }

    String shortText(String s, int max) {
        if (s == null)
            return "";
        return s.length() <= max ? s : s.substring(0, Math.max(0, max - 3)) + "...";
    }

    void listenLogs() {
        try {
            if (host.br != null)
                host.unregisterReceiver(host.br);
        } catch (Exception ignored) {
        }
        host.br = new BroadcastReceiver() {
            public void onReceive(Context c, Intent i) {
                host.out(i.getStringExtra("msg"));
            }
        };
        if (Build.VERSION.SDK_INT >= 33)
            host.registerReceiver(
                    host.br, new IntentFilter("com.enigma.familylinklite.LOG"), RECEIVER_NOT_EXPORTED);
        else
            host.registerReceiver(host.br, new IntentFilter("com.enigma.familylinklite.LOG"));
    }
}
