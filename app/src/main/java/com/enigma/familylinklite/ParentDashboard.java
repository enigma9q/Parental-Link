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
import com.enigma.familylinklite.devices.DeviceProfile;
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

final class ParentDashboard {
    private final MainActivity host;

    ParentDashboard(MainActivity host) {
        this.host = host;
    }

    protected void showSafeDashboardJava() {
        host.activityViews.base("Parental-Link");
        host.currentScreen = "safe_dashboard_java";
        host.root.addView(host.activityViews.tv("Dashboard", 22));
        host.root.addView(UiFactory.mutedText(
                host, "Open the parent dashboard, test the saved child connection, or repair pairing.", 14));
        if (host.getSharedPreferences("p", 0).getBoolean("childRemovalPending", false))
            host.root.addView(host.activityViews.tv(
                    "Removal request sent. Authorisation is needed on the child device.", 14));
        Button javaDash = UiFactory.primaryButton(host, "Open dashboard");
        Button test = host.activityViews.btn("Test connection");
        Button devices = host.activityViews.btn("Devices");
        Button pair = host.activityViews.btn("Repair pairing");
        Button menu = host.activityViews.btn("Menu");
        Button logBtn = host.activityViews.btn("Show crash log");
        host.root.addView(javaDash);
        host.root.addView(test);
        host.root.addView(devices);
        host.root.addView(pair);
        host.root.addView(menu);
        host.root.addView(logBtn);
        javaDash.setOnClickListener(v -> showJavaDashboardPrototype());
        test.setOnClickListener(v -> {
            host.out("Testing connection...");
            host.parentCommands.cmdWithCallback(
                    "hello", "", resp -> { host.out(resp); }, err -> { host.out(err); });
        });
        devices.setOnClickListener(v -> host.deviceHub.showDevicesScreen());
        pair.setOnClickListener(v -> host.childPairing.showParentConnection("", host.childIp));
        menu.setOnClickListener(v -> host.menuScreens.showUserMenu());
        logBtn.setOnClickListener(v -> host.crashReports.showCrashLogScreen());
        host.root.addView(host.log);
    }

    protected void showJavaDashboardPrototype() {
        SharedPreferences p = host.getSharedPreferences("p", 0);
        host.dashboardSync.loadLatestSavedChild();
        ChildDevice activeDev = DeviceStore.getActiveDevice(host);
        String devTitle =
                activeDev != null ? activeDev.nickname : p.getString("childNickname", "Child tablet");
        host.activityViews.base(devTitle);
        host.currentScreen = "dashboard";
        host.root.setPadding(0, UiFactory.dp(host, 8), 0, 0);
        host.childDiscovery.startDiscoveryListener();
        host.childDiscovery.requestChildDiscovery();
        host.root.addView(prototypeConnectionCard(p, ""));
        host.root.addView(prototypeNotificationCard(p));
        host.root.addView(prototypeActionsCard(p));
        host.root.addView(host.dashboardActivityFeed.activityCard(p));
        host.root.addView(host.log);
        host.dashboardSync.prototypeRefresh(false);
        host.dashboardSync.startDashboardConnectionLoop(
                !host.dashboardConnectionActive || host.dashboardHeartbeatMode);
    }

    LinearLayout prototypeTopBar(String tag) {
        LinearLayout bar = new LinearLayout(host);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(0, 0, 0, UiFactory.dp(host, 12));
        TextView logo = host.activityViews.tv("PL", 15);
        logo.setGravity(Gravity.CENTER);
        logo.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        logo.setTextColor(Color.WHITE);
        logo.setIncludeFontPadding(false);
        android.graphics.drawable.GradientDrawable logoBg = new android.graphics.drawable.GradientDrawable();
        logoBg.setColor(UiFactory.blue());
        logoBg.setCornerRadius(UiFactory.dp(host, 9));
        logo.setBackground(logoBg);
        bar.addView(logo, new LinearLayout.LayoutParams(UiFactory.dp(host, 38), UiFactory.dp(host, 38)));
        TextView title = host.activityViews.tv("Parental-Link", 20);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setPadding(UiFactory.dp(host, 12), 0, 0, 0);
        bar.addView(title, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 42), 1));
        TextView pill =
                statusPill(tag, UiFactory.isDark(host) ? Color.rgb(42, 55, 70) : Color.rgb(90, 120, 160));
        bar.addView(pill);
        return bar;
    }

    LinearLayout prototypeConnectionCard(SharedPreferences p, String subtitle) {
        LinearLayout card = dashboardCard();
        card.setPadding(0, 0, 0, 0);
        card.setBackgroundColor(connectionCardColor());
        LinearLayout.LayoutParams cardLp = (LinearLayout.LayoutParams) card.getLayoutParams();
        cardLp.setMargins(0, 0, 0, 0);
        card.setLayoutParams(cardLp);
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(UiFactory.dp(host, 12), UiFactory.dp(host, 12), UiFactory.dp(host, 12),
                UiFactory.dp(host, 4));
        FrameLayout avatarWrap = new FrameLayout(host);
        TextView avatar = host.activityViews.tv(
                host.deviceHub.deviceIconEmoji(p.getString("childIcon", "\uD83D\uDCFA")), 28);
        avatar.setGravity(Gravity.CENTER);
        avatar.setIncludeFontPadding(false);
        avatar.setPadding(0, 0, 0, 0);
        android.graphics.drawable.GradientDrawable avBg = new android.graphics.drawable.GradientDrawable();
        avBg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        avBg.setColor(UiFactory.isDark(host) ? Color.rgb(35, 53, 76) : Color.rgb(214, 232, 255));
        avatar.setBackground(avBg);
        avatarWrap.addView(avatar,
                new FrameLayout.LayoutParams(UiFactory.dp(host, 72), UiFactory.dp(host, 72), Gravity.CENTER));
        ImageView editBadge = protoIcon("ic_proto_edit", Color.WHITE, 18);
        editBadge.setBackground(UiFactory.rounded(host, UiFactory.blue(), 18));
        editBadge.setPadding(
                UiFactory.dp(host, 5), UiFactory.dp(host, 5), UiFactory.dp(host, 5), UiFactory.dp(host, 5));
        FrameLayout.LayoutParams ebp = new FrameLayout.LayoutParams(
                UiFactory.dp(host, 30), UiFactory.dp(host, 30), Gravity.RIGHT | Gravity.BOTTOM);
        avatarWrap.addView(editBadge, ebp);
        View.OnClickListener openEdit = v -> host.deviceSettings.askDeviceDetails(false);
        avatarWrap.setOnClickListener(openEdit);
        editBadge.setOnClickListener(openEdit);
        LinearLayout.LayoutParams avlp =
                new LinearLayout.LayoutParams(UiFactory.dp(host, 78), UiFactory.dp(host, 78));
        avlp.setMargins(0, 0, UiFactory.dp(host, 10), 0);
        row.addView(avatarWrap, avlp);
        LinearLayout info = new LinearLayout(host);
        info.setOrientation(LinearLayout.VERTICAL);
        LinearLayout head = new LinearLayout(host);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = host.activityViews.tv(new DeviceProfile(host).childNickname(), 21);
        name.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        name.setSingleLine(true);
        name.setIncludeFontPadding(false);
        name.setPadding(0, 0, UiFactory.dp(host, 8), 0);
        name.setOnClickListener(v -> host.deviceSettings.askDeviceDetails(false));
        head.addView(name, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 30), 1));
        head.addView(statusPill(shortConnectionLine(), connectionColor()));
        info.addView(head);
        LinearLayout metrics = new LinearLayout(host);
        metrics.setOrientation(LinearLayout.HORIZONTAL);
        metrics.setGravity(Gravity.CENTER_VERTICAL);
        boolean live = host.dashboardActivityFeed.childRecentlyConnected(p);
        metrics.addView(
                prototypeMetric("ic_proto_battery", live ? p.getInt("remoteBattery", 78) + "%" : "---"),
                new LinearLayout.LayoutParams(0, UiFactory.dp(host, 26), 1));
        metrics.addView(prototypeMetric("ic_proto_wifi", live ? "Wi-Fi connected" : "---"),
                new LinearLayout.LayoutParams(0, UiFactory.dp(host, 26), 1));
        info.addView(metrics);
        long active = p.getLong("todayMinutes", -1);
        LinearLayout activeLine = prototypeIconInfoLine("ic_proto_hourglass", UiFactory.blue(),
                live && active >= 0 ? String.format(Locale.US, "Today %02d:%02d", active / 60, active % 60)
                                    : "Today --:--",
                "Active app time");
        activeLine.setOnClickListener(v -> showTodayUsageBreakdown());
        info.addView(activeLine);
        info.addView(prototypeAppLine(live ? host.childHome.currentAppDisplay() : ""));
        String state = live
                ? (p.getBoolean("parentTimeoutActive", false)
                                  ? "Timeout active"
                                  : (p.getBoolean("parentChildDisabled", false) ? "Device disabled"
                                                                                : "Ready"))
                : "Status unknown";
        String stateSub = live
                ? (p.getBoolean("parentTimeoutActive", false) || p.getBoolean("parentChildDisabled", false)
                                  ? "Active state"
                                  : "Normal access")
                : "Waiting for live sync";
        LinearLayout stateRow = new LinearLayout(host);
        stateRow.setOrientation(LinearLayout.HORIZONTAL);
        stateRow.setGravity(Gravity.CENTER_VERTICAL);
        stateRow.addView(prototypeStateLine(state, stateSub),
                new LinearLayout.LayoutParams(0, UiFactory.dp(host, 34), 1));
        TextView refresh = host.activityViews.tv("\u21BB", 18);
        refresh.setGravity(Gravity.CENTER);
        refresh.setTextColor(UiFactory.blue());
        refresh.setPadding(0, 0, 0, 0);
        refresh.setBackground(UiFactory.actionShape(host,
                UiFactory.isDark(host) ? Color.rgb(18, 25, 33) : Color.WHITE, 11, UiFactory.border(host)));
        refresh.setOnClickListener(v -> host.dashboardSync.prototypeRefresh(true));
        stateRow.addView(
                refresh, new LinearLayout.LayoutParams(UiFactory.dp(host, 42), UiFactory.dp(host, 34)));
        info.addView(stateRow);
        row.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        card.addView(row);
        return card;
    }

    LinearLayout prototypeMetric(String icon, String value) {
        LinearLayout line = new LinearLayout(host);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.addView(protoIcon(icon, UiFactory.blue(), 18),
                new LinearLayout.LayoutParams(UiFactory.dp(host, 22), UiFactory.dp(host, 22)));
        TextView v = UiFactory.mutedText(host, value, 12);
        v.setSingleLine(true);
        v.setIncludeFontPadding(false);
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setPadding(UiFactory.dp(host, 5), 0, UiFactory.dp(host, 4), 0);
        line.addView(v, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 24), 1));
        return line;
    }

    LinearLayout prototypeAppLine(String rawApp) {
        String pkg = host.dashboardSync.currentAppPackage(rawApp);
        String app = cleanCurrentAppName(rawApp);
        String category = host.dashboardSync.currentAppCategory(rawApp);
        boolean unknown = app == null || app.trim().length() == 0 || "Unknown".equalsIgnoreCase(app.trim())
                || "Unavailable".equalsIgnoreCase(app.trim());
        LinearLayout line = new LinearLayout(host);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(0, UiFactory.dp(host, 2), 0, UiFactory.dp(host, 2));
        View icon = unknown ? protoIcon("ic_proto_question", Color.rgb(245, 160, 45), 28)
                            : host.dashboardSync.currentAppIcon(pkg, app);
        line.addView(icon, new LinearLayout.LayoutParams(UiFactory.dp(host, 28), UiFactory.dp(host, 28)));
        LinearLayout texts = new LinearLayout(host);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = host.activityViews.tv(unknown ? "No app detected" : app, 13);
        t.setSingleLine(true);
        t.setIncludeFontPadding(false);
        t.setPadding(UiFactory.dp(host, 8), 0, 0, 0);
        TextView sub = UiFactory.mutedText(host,
                unknown ? "Current app unavailable"
                        : ("Current app" + (category.length() > 0 ? " - " + category : "")),
                10);
        sub.setSingleLine(true);
        sub.setIncludeFontPadding(false);
        sub.setPadding(UiFactory.dp(host, 8), 0, 0, 0);
        texts.addView(t,
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiFactory.dp(host, 16)));
        texts.addView(sub,
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiFactory.dp(host, 13)));
        line.addView(texts, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 30), 1));
        if (!unknown)
            line.setOnClickListener(v -> showCurrentAppActions(rawApp));
        return line;
    }

    LinearLayout prototypeStateLine(String title, String sub) {
        String icon = title.equals("Ready")
                ? "ic_proto_check"
                : (title.equals("Timeout active") ? "ic_proto_bell" : "ic_proto_lock");
        int color = title.equals("Ready")
                ? UiFactory.green()
                : (title.equals("Timeout active") ? UiFactory.blue() : UiFactory.red());
        return prototypeIconInfoLine(icon, color, title, sub);
    }

    LinearLayout prototypeIconInfoLine(String icon, int color, String title, String subtitle) {
        LinearLayout line = new LinearLayout(host);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(0, UiFactory.dp(host, 1), 0, UiFactory.dp(host, 1));
        line.addView(protoIcon(icon, color, 24),
                new LinearLayout.LayoutParams(UiFactory.dp(host, 28), UiFactory.dp(host, 30)));
        LinearLayout texts = new LinearLayout(host);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = host.activityViews.tv(title, 13);
        t.setSingleLine(true);
        t.setIncludeFontPadding(false);
        t.setPadding(UiFactory.dp(host, 6), 0, 0, 0);
        TextView sub = UiFactory.mutedText(host, subtitle, 10);
        sub.setSingleLine(true);
        sub.setIncludeFontPadding(false);
        sub.setPadding(UiFactory.dp(host, 6), 0, 0, 0);
        texts.addView(t,
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiFactory.dp(host, 16)));
        texts.addView(sub,
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiFactory.dp(host, 13)));
        line.addView(texts, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 30), 1));
        return line;
    }

    void showTodayUsageBreakdown() {
        String rows = host.getSharedPreferences("p", 0).getString("todayUsageRows", "").trim();
        if (rows.length() == 0)
            rows = "No app usage rows yet. Refresh the dashboard after the child grants Usage Access.";
        new AlertDialog.Builder(host)
                .setTitle("Top apps today")
                .setMessage(rows)
                .setPositiveButton("OK", null)
                .setNeutralButton("Refresh", (d, w) -> host.dashboardSync.prototypeRefresh(true))
                .show();
    }

    void showCurrentAppActions(String rawApp) {
        String pkg = host.dashboardSync.currentAppPackage(rawApp);
        String app = cleanCurrentAppName(rawApp);
        if (pkg.length() == 0 || app.length() == 0 || "Unavailable".equalsIgnoreCase(app)) {
            host.toast("No current app detected");
            return;
        }
        String[] actions = {"Timeout app", "Block app", "Stop until tomorrow"};
        new AlertDialog.Builder(host)
                .setTitle(app)
                .setItems(actions,
                        (d, which) -> {
                            if (which == 0)
                                host.appRestrictions.showAppTimeoutDialog(pkg, null);
                            else if (which == 1)
                                host.parentCommands.cmdWithCallback("block_app", pkg,
                                        resp
                                        -> {
                                            host.toast("App blocked");
                                            host.addLog("Commands", "Info", "Blocked current app", app);
                                            showJavaDashboardPrototype();
                                        },
                                        err -> {
                                            host.toast("Block failed");
                                            host.out(err);
                                        });
                            else
                                host.parentCommands.cmdWithCallback("block_app", pkg + "|1440",
                                        resp
                                        -> {
                                            host.toast("Stopped until tomorrow");
                                            host.addLog(
                                                    "Commands", "Info", "Stopped app until tomorrow", app);
                                            showJavaDashboardPrototype();
                                        },
                                        err -> {
                                            host.toast("Stop failed");
                                            host.out(err);
                                        });
                        })
                .show();
    }

    ImageView protoIcon(String name, int color, int sizeDp) {
        ImageView icon = new ImageView(host);
        icon.setImageResource(host.getResources().getIdentifier(name, "drawable", host.getPackageName()));
        icon.setColorFilter(color);
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        icon.setPadding(
                UiFactory.dp(host, 2), UiFactory.dp(host, 2), UiFactory.dp(host, 2), UiFactory.dp(host, 2));
        return icon;
    }

    protected LinearLayout prototypeNotificationCard(SharedPreferences p) {
        LinearLayout card = dashboardCard();
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) card.getLayoutParams();
        lp.height = UiFactory.dp(host, 154);
        lp.setMargins(0, 0, 0, 0);
        card.setLayoutParams(lp);
        int count = host.dashboardActivityFeed.requestCount(p);
        int page = Math.min(p.getInt("requestPage", 0), Math.max(0, count - 1));
        boolean pending = count > 0;
        String kind = host.dashboardActivityFeed.requestKindAt(p, page);
        card.setPadding(UiFactory.dp(host, 12), UiFactory.dp(host, 10), UiFactory.dp(host, 12),
                UiFactory.dp(host, 10));
        card.setBackground(UiFactory.rounded(host,
                pending ? (UiFactory.isDark(host) ? Color.rgb(45, 24, 30) : Color.rgb(255, 242, 244))
                        : UiFactory.panel(host),
                16));
        LinearLayout head = new LinearLayout(host);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(protoIcon(pending ? "ic_proto_lock" : "ic_proto_bell",
                             pending ? UiFactory.red() : UiFactory.blue(), 26),
                new LinearLayout.LayoutParams(UiFactory.dp(host, 30), UiFactory.dp(host, 30)));
        TextView title = host.activityViews.tv("Requests", 16);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setPadding(UiFactory.dp(host, 7), 0, 0, 0);
        title.setTextColor(pending ? UiFactory.red() : UiFactory.textColor(host));
        head.addView(title, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 32), 1));
        if (pending)
            head.addView(statusPill(count > 1 ? count + " \u203A" : String.valueOf(count), UiFactory.red()));
        card.addView(head);
        if (pending) {
            TextView msg = UiFactory.mutedText(host, host.dashboardActivityFeed.requestText(p, kind), 15);
            msg.setPadding(UiFactory.dp(host, 30), UiFactory.dp(host, 4), 0, 0);
            card.addView(msg,
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, UiFactory.dp(host, 42)));
            LinearLayout actions = new LinearLayout(host);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            actions.setPadding(UiFactory.dp(host, 30), UiFactory.dp(host, 10), 0, 0);
            if ("unlock".equals(kind)) {
                Button primary = UiFactory.primaryButton(host, "Allow now");
                Button secondary = host.activityViews.btn("Snooze 15 min");
                actions.addView(primary, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 38), 1));
                actions.addView(secondary, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 38), 1));
                primary.setOnClickListener(v -> host.dashboardSync.prototypeAllowRequest());
                secondary.setOnClickListener(v -> host.dashboardSync.prototypeSnoozeRequest());
            } else if ("removal".equals(kind)) {
                Button open = host.activityViews.btn("Open devices");
                actions.addView(open, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 38), 1));
                open.setOnClickListener(v -> host.deviceHub.showDevicesScreen());
            } else {
                Button open = host.activityViews.btn("Review");
                Button ignore = host.activityViews.btn("Ignore 1 week");
                actions.addView(open, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 38), 1));
                actions.addView(ignore, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 38), 1));
                open.setOnClickListener(v -> host.diagnostics.showTroubleshootingScreen());
                ignore.setOnClickListener(v -> host.dashboardSync.ignoreSecurityAttention());
            }
            card.addView(actions);
            if (count > 1) {
                TextView hint = UiFactory.mutedText(host, "Swipe for other requests", 11);
                hint.setPadding(UiFactory.dp(host, 30), 0, 0, 0);
                card.addView(hint,
                        new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, UiFactory.dp(host, 18)));
            }
        } else {
            TextView empty = UiFactory.mutedText(host, "No requests", 13);
            empty.setGravity(Gravity.CENTER_VERTICAL);
            empty.setPadding(UiFactory.dp(host, 37), 0, 0, 0);
            card.addView(empty,
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, UiFactory.dp(host, 92)));
        }
        final float[] sx = new float[1];
        card.setOnTouchListener((view, event) -> {
            if (host.dashboardActivityFeed.requestCount(host.getSharedPreferences("p", 0)) < 2)
                return false;
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    sx[0] = event.getX();
                    return true;
                case MotionEvent.ACTION_UP:
                    float dx = event.getX() - sx[0];
                    if (Math.abs(dx) > 80) {
                        SharedPreferences pp = host.getSharedPreferences("p", 0);
                        int c = host.dashboardActivityFeed.requestCount(pp);
                        int n = pp.getInt("requestPage", 0) + (dx < 0 ? 1 : -1);
                        if (n < 0)
                            n = c - 1;
                        if (n >= c)
                            n = 0;
                        pp.edit().putInt("requestPage", n).apply();
                        showJavaDashboardPrototype();
                        return true;
                    }
            }
            return false;
        });
        return card;
    }

    String prototypeNotificationText(SharedPreferences p) {
        if (p.getBoolean("childRemovalPending", false))
            return "Removal authorisation is waiting on the child device.";
        return "Child asked to unlock: " + p.getString("childUnlockRequestReason", "limitation");
    }

    protected LinearLayout prototypeActionsCard(SharedPreferences p) {
        LinearLayout wrap = new LinearLayout(host);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(0, UiFactory.dp(host, 2), 0, 0);
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wlp.setMargins(0, 0, 0, 0);
        wrap.setLayoutParams(wlp);
        GridLayout grid = new GridLayout(host);
        grid.setColumnCount(4);
        grid.setRowCount(2);
        boolean disabled = p.getBoolean("parentChildDisabled", false);
        boolean timeout = p.getBoolean("parentTimeoutActive", false);
        addPrototypeAction(grid, disabled ? "ic_proto_power" : "ic_proto_lock",
                disabled ? "Enable\ndevice" : "Block\ndevice", disabled ? UiFactory.green() : UiFactory.red(),
                v -> {
                    if (host.getSharedPreferences("p", 0).getBoolean("parentChildDisabled", false))
                        host.parentCommands.cmdWithCallback("enable_use", "dashboard_prototype",
                                resp
                                -> {
                                    host.dashboardSync.setLocalLockState(false);
                                    host.toast("Device enabled");
                                    showJavaDashboardPrototype();
                                },
                                err -> { host.out(err); });
                    else
                        host.parentCommands.cmdWithCallback("disable_use", "24h",
                                resp
                                -> {
                                    host.dashboardSync.setLocalLockState(true);
                                    host.toast("Device blocked");
                                    showJavaDashboardPrototype();
                                },
                                err -> { host.out(err); });
                });
        addPrototypeAction(grid, timeout ? "ic_proto_check" : "ic_proto_hourglass",
                timeoutActionLabel(timeout, p), timeout ? UiFactory.green() : UiFactory.blue(), v -> {
                    if (host.getSharedPreferences("p", 0).getBoolean("parentTimeoutActive", false))
                        host.parentCommands.cmdWithCallback("stop_timeout", "dashboard_prototype",
                                resp
                                -> {
                                    host.dashboardSync.setLocalTimeoutState(false);
                                    host.toast("Timeout stopped");
                                    showJavaDashboardPrototype();
                                },
                                err -> { host.out(err); });
                    else
                        host.dashboardSync.showPrototypeTimeoutDialog();
                });
        addPrototypeAction(
                grid, customSlotIcon(1), customSlotLabel(1), UiFactory.blue(), v -> runCustomSlot(1));
        addPrototypeAction(
                grid, customSlotIcon(2), customSlotLabel(2), UiFactory.blue(), v -> runCustomSlot(2));
        addPrototypeAction(grid, "ic_proto_volume", "Media\nvolume", UiFactory.blue(),
                v -> host.mediaControls.showVolumeScreen());
        addPrototypeAction(grid, "ic_proto_ping", "Ping", UiFactory.blue(),
                v -> host.parentCommands.cmd("ping", "start"));
        addPrototypeAction(
                grid, "ic_proto_chat", "Chat", UiFactory.blue(), v -> host.parentChat.showQuickChatScreen());
        addPrototypeAction(grid, "ic_proto_more", "More", UiFactory.blue(),
                v -> host.menuScreens.showDeviceActionsMenu());
        wrap.addView(grid,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return wrap;
    }

    String timeoutActionLabel(boolean timeout, SharedPreferences p) {
        if (!timeout)
            return "Start\ntimeout";
        long until = p.getLong("childLockUntil", 0);
        long left = until - System.currentTimeMillis();
        if (left <= 0)
            return "Stop\ntimeout";
        long sec = (left + 999) / 1000;
        long h = sec / 3600;
        long m = (sec % 3600) / 60;
        long s = sec % 60;
        String value = h > 0 ? String.format(Locale.US, "%d:%02d", h, m)
                             : String.format(Locale.US, "%02d:%02d", m, s);
        return value + "\nleft";
    }

    void addPrototypeAction(
            GridLayout grid, String icon, String label, int color, View.OnClickListener click) {
        LinearLayout tile = new LinearLayout(host);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        boolean enabled =
                host.dashboardActivityFeed.childRecentlyConnected(host.getSharedPreferences("p", 0));
        tile.setClickable(true);
        tile.setAlpha(enabled ? 1f : 0.45f);
        tile.setOnClickListener(enabled ? click : v -> {
            host.toast("Connect to child first");
            host.childDiscovery.searchForChildOnNetwork("Action needs connection", true);
        });
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(UiFactory.isDark(host) ? Color.rgb(18, 25, 33) : Color.WHITE);
        bg.setCornerRadius(UiFactory.dp(host, 11));
        bg.setStroke(UiFactory.dp(host, 1), UiFactory.border(host));
        tile.setBackground(bg);
        tile.setPadding(
                UiFactory.dp(host, 2), UiFactory.dp(host, 4), UiFactory.dp(host, 2), UiFactory.dp(host, 4));
        tile.addView(protoIcon(icon, enabled ? color : UiFactory.mutedTextColor(host), 25),
                new LinearLayout.LayoutParams(UiFactory.dp(host, 30), UiFactory.dp(host, 28)));
        TextView text = host.activityViews.tv(label, 11);
        text.setGravity(Gravity.CENTER);
        text.setSingleLine(false);
        text.setIncludeFontPadding(false);
        text.setPadding(0, UiFactory.dp(host, 2), 0, 0);
        if (!enabled)
            text.setTextColor(UiFactory.mutedTextColor(host));
        tile.addView(text,
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiFactory.dp(host, 30)));
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
        lp.width = 0;
        lp.height = UiFactory.dp(host, 68);
        lp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
        lp.setMargins(
                UiFactory.dp(host, 3), UiFactory.dp(host, 3), UiFactory.dp(host, 3), UiFactory.dp(host, 3));
        grid.addView(tile, lp);
    }

    protected void showConnectedParent(boolean autoRefresh) {
        showJavaDashboardPrototype();
    }

    TextView parentMiniButton(String icon, String label) {
        TextView b = host.activityViews.tv(icon + "  " + label, 12);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setIncludeFontPadding(false);
        b.setBackground(UiFactory.rounded(host, UiFactory.panel2(host), 13));
        b.setPadding(UiFactory.dp(host, 4), 0, UiFactory.dp(host, 4), 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, UiFactory.dp(host, 42), 1);
        lp.setMargins(UiFactory.dp(host, 3), 0, UiFactory.dp(host, 3), 0);
        b.setLayoutParams(lp);
        return b;
    }

    LinearLayout parentHeaderCard(SharedPreferences p) {
        LinearLayout card = dashboardCard();
        card.setPadding(UiFactory.dp(host, 14), UiFactory.dp(host, 12), UiFactory.dp(host, 14),
                UiFactory.dp(host, 12));
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        TextView avatar = host.activityViews.tv("Kid", 18);
        avatar.setGravity(Gravity.CENTER);
        avatar.setIncludeFontPadding(false);
        android.graphics.drawable.GradientDrawable av = new android.graphics.drawable.GradientDrawable();
        av.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        av.setColor(UiFactory.isDark(host) ? Color.rgb(34, 52, 77) : Color.rgb(218, 234, 255));
        avatar.setBackground(av);
        LinearLayout.LayoutParams avlp =
                new LinearLayout.LayoutParams(UiFactory.dp(host, 66), UiFactory.dp(host, 66));
        avlp.setMargins(0, 0, UiFactory.dp(host, 13), 0);
        row.addView(avatar, avlp);

        LinearLayout info = new LinearLayout(host);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(0, 0, 0, 0);

        LinearLayout head = new LinearLayout(host);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = host.activityViews.tv(new DeviceProfile(host).childNickname(), 19);
        name.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        name.setSingleLine(true);
        name.setIncludeFontPadding(false);
        name.setPadding(0, 0, UiFactory.dp(host, 6), 0);
        head.addView(name, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 28), 1));
        head.addView(statusPill(shortConnectionLine(), connectionColor()));
        info.addView(head,
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiFactory.dp(host, 30)));

        LinearLayout metrics = new LinearLayout(host);
        metrics.setOrientation(LinearLayout.HORIZONTAL);
        metrics.setGravity(Gravity.CENTER_VERTICAL);
        TextView battery = smallMetric("BAT", p.getInt("remoteBattery", 78) + "%");
        TextView wifi = smallMetric("WIFI", "Wi-Fi connected");
        metrics.addView(battery, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 24), 1));
        metrics.addView(wifi, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 24), 1));
        info.addView(metrics);

        String app = cleanCurrentAppName(host.childHome.currentAppDisplay());
        info.addView(cardInfoLine("APP", app, "Current app"));
        String state = p.getBoolean("parentTimeoutActive", false)
                ? "Timeout active"
                : (p.getBoolean("parentChildDisabled", false) ? "Device disabled" : "Ready");
        String sub = p.getBoolean("parentTimeoutActive", false) || p.getBoolean("parentChildDisabled", false)
                ? "Active state"
                : "Normal access";
        info.addView(cardInfoLine(p.getBoolean("parentTimeoutActive", false)
                        ? "TIME"
                        : (p.getBoolean("parentChildDisabled", false) ? "LOCK" : "OK"),
                state, sub));

        row.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        card.addView(row);
        if (p.getBoolean("pairingMismatch", false)) {
            LinearLayout unlinkedBox = new LinearLayout(host);
            unlinkedBox.setOrientation(LinearLayout.VERTICAL);
            unlinkedBox.setPadding(UiFactory.dp(host, 10), UiFactory.dp(host, 8), UiFactory.dp(host, 10),
                    UiFactory.dp(host, 8));
            unlinkedBox.setBackground(UiFactory.actionShape(host,
                    UiFactory.isDark(host) ? Color.rgb(45, 24, 30) : Color.rgb(255, 242, 244), 12,
                    UiFactory.red()));
            LinearLayout.LayoutParams ubLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ubLp.setMargins(0, UiFactory.dp(host, 8), 0, 0);
            unlinkedBox.setLayoutParams(ubLp);

            TextView alertLabel = host.activityViews.tv("\u26A0 Child device is unlinked or was reset", 13);
            alertLabel.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            alertLabel.setTextColor(UiFactory.red());
            unlinkedBox.addView(alertLabel);

            TextView alertSub = UiFactory.mutedText(
                    host, "Parent cannot send commands until the child tablet is re-paired.", 12);
            alertSub.setPadding(0, UiFactory.dp(host, 2), 0, UiFactory.dp(host, 6));
            unlinkedBox.addView(alertSub);

            LinearLayout actionRow = new LinearLayout(host);
            actionRow.setOrientation(LinearLayout.HORIZONTAL);
            Button rePairBtn = UiFactory.primaryButton(host, "Pair Again");
            Button removeBtn = host.activityViews.btn("Remove Device");
            actionRow.addView(rePairBtn, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 40), 1));
            actionRow.addView(removeBtn, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 40), 1));
            unlinkedBox.addView(actionRow);

            rePairBtn.setOnClickListener(v -> host.childPairing.showParentConnection(""));
            removeBtn.setOnClickListener(v -> host.pairingRecovery.confirmResetLocalPairing());
            card.addView(unlinkedBox);
        }
        return card;
    }

    TextView smallMetric(String icon, String text) {
        TextView v = UiFactory.mutedText(host, icon + "  " + text, 12);
        v.setSingleLine(true);
        v.setIncludeFontPadding(false);
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setPadding(0, 0, UiFactory.dp(host, 5), 0);
        return v;
    }

    LinearLayout cardInfoLine(String icon, String title, String subtitle) {
        LinearLayout line = new LinearLayout(host);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(0, UiFactory.dp(host, 1), 0, UiFactory.dp(host, 1));
        TextView ic = host.activityViews.tv(icon, 16);
        ic.setGravity(Gravity.CENTER);
        ic.setIncludeFontPadding(false);
        ic.setPadding(0, 0, UiFactory.dp(host, 7), 0);
        line.addView(ic, new LinearLayout.LayoutParams(UiFactory.dp(host, 26), UiFactory.dp(host, 30)));
        LinearLayout texts = new LinearLayout(host);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = host.activityViews.tv(title, 13);
        t.setSingleLine(true);
        t.setIncludeFontPadding(false);
        t.setPadding(0, 0, 0, 0);
        TextView sub = UiFactory.mutedText(host, subtitle, 10);
        sub.setSingleLine(true);
        sub.setIncludeFontPadding(false);
        sub.setPadding(0, 0, 0, 0);
        texts.addView(t,
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiFactory.dp(host, 16)));
        texts.addView(sub,
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiFactory.dp(host, 13)));
        line.addView(texts, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 30), 1));
        return line;
    }

    String cleanCurrentAppName(String app) {
        if (app == null || app.trim().length() == 0 || "unknown".equalsIgnoreCase(app.trim()))
            return "Unknown";
        String a = app.trim();
        int par = a.indexOf(" (");
        if (par > 0)
            a = a.substring(0, par).trim();
        if (a.equals("com.sec.android.app.launcher"))
            return "One UI Home";
        if (a.equals("com.google.android.youtube"))
            return "YouTube";
        if (a.startsWith("com.") || a.startsWith("org."))
            return a.substring(a.lastIndexOf('.') + 1);
        return a;
    }

    TextView statusPill(String text, int color) {
        TextView v = host.activityViews.tv(text, 11);
        v.setSingleLine(true);
        v.setGravity(Gravity.CENTER);
        v.setTextColor(Color.WHITE);
        v.setIncludeFontPadding(false);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(UiFactory.dp(host, 999));
        v.setBackground(g);
        v.setPadding(UiFactory.dp(host, 8), 0, UiFactory.dp(host, 8), 0);
        LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, UiFactory.dp(host, 22));
        lp.setMargins(0, UiFactory.dp(host, 3), UiFactory.dp(host, 6), UiFactory.dp(host, 4));
        v.setLayoutParams(lp);
        return v;
    }

    String shortConnectionLine() {
        SharedPreferences p = host.getSharedPreferences("p", 0);
        if (p.getBoolean("connectionSearchActive", false))
            return "Connecting: " + p.getString("connectionSearchStatus", "searching");
        if (p.getBoolean("pairingMismatch", false))
            return "Unlinked / Reset";
        long last = p.getLong("lastStatusMs", 0);
        if (!host.liveStatusThisRun || last <= 0)
            return "No status";
        long age = (System.currentTimeMillis() - last) / 60000;
        if (age < 2)
            return "Online";
        if (age < 30)
            return elapsedMinutesText(age) + " ago";
        return "Not connected";
    }

    int connectionColor() {
        SharedPreferences p = host.getSharedPreferences("p", 0);
        if (p.getBoolean("connectionSearchActive", false))
            return Color.rgb(22, 122, 255);
        if (p.getBoolean("pairingMismatch", false))
            return UiFactory.red();
        long last = p.getLong("lastStatusMs", 0);
        if (!host.liveStatusThisRun || last <= 0)
            return Color.rgb(120, 130, 145);
        long age = (System.currentTimeMillis() - last) / 60000;
        if (age < 2)
            return UiFactory.green();
        if (age < 30)
            return Color.rgb(245, 160, 45);
        return UiFactory.red();
    }

    int connectionCardColor() {
        SharedPreferences p = host.getSharedPreferences("p", 0);
        if (!p.getBoolean("connectionSearchActive", false))
            return UiFactory.bg(host);
        boolean pulse = ((System.currentTimeMillis() / 800) % 2) == 0;
        return UiFactory.isDark(host) ? (pulse ? Color.rgb(8, 14, 20) : Color.rgb(10, 17, 24))
                                      : (pulse ? Color.rgb(246, 249, 253) : Color.rgb(242, 247, 253));
    }

    LinearLayout parentActionsCard(SharedPreferences p) {
        LinearLayout card = dashboardCard();
        card.setPadding(UiFactory.dp(host, 10), UiFactory.dp(host, 9), UiFactory.dp(host, 10),
                UiFactory.dp(host, 10));
        GridLayout grid = new GridLayout(host);
        grid.setColumnCount(4);
        grid.setPadding(0, 0, 0, 0);
        boolean disabled = p.getBoolean("parentChildDisabled", false);
        boolean timeout = p.getBoolean("parentTimeoutActive", false);
        addParentTile(grid, disabled ? "ic_proto_power" : "ic_proto_lock",
                disabled ? "Enable\ndevice" : "Block\ndevice", disabled ? UiFactory.green() : UiFactory.red(),
                v -> {
                    if (host.getSharedPreferences("p", 0).getBoolean("parentChildDisabled", false))
                        host.parentCommands.cmdWithCallback("enable_use", "dashboard",
                                resp
                                -> {
                                    host.dashboardSync.setLocalLockState(false);
                                    host.out(resp);
                                    showConnectedParent(false);
                                },
                                err -> { host.out(err); });
                    else
                        host.parentCommands.cmdWithCallback("disable_use", "24h",
                                resp
                                -> {
                                    host.dashboardSync.setLocalLockState(true);
                                    host.out(resp);
                                    showConnectedParent(false);
                                },
                                err -> { host.out(err); });
                });
        addParentTile(grid, timeout ? "ic_proto_check" : "ic_proto_hourglass", timeoutActionLabel(timeout, p),
                timeout ? UiFactory.green() : UiFactory.blue(), v -> {
                    if (host.getSharedPreferences("p", 0).getBoolean("parentTimeoutActive", false))
                        host.parentCommands.cmdWithCallback("stop_timeout", "dashboard",
                                resp
                                -> {
                                    host.dashboardSync.setLocalTimeoutState(false);
                                    host.out(resp);
                                    showConnectedParent(false);
                                },
                                err -> { host.out(err); });
                    else
                        host.mediaControls.showTimeoutDialog();
                });
        addParentTile(grid, customSlotIcon(1), customSlotLabel(1), UiFactory.blue(), v -> runCustomSlot(1));
        addParentTile(grid, customSlotIcon(2), customSlotLabel(2), UiFactory.blue(), v -> runCustomSlot(2));
        addParentTile(grid, "ic_proto_volume", "Media\nvolume", UiFactory.blue(),
                v -> host.mediaControls.showVolumeScreen());
        addParentTile(grid, "ic_proto_ping", "Ring\ndevice", UiFactory.blue(),
                v -> host.parentCommands.cmd("ping", "start"));
        addParentTile(
                grid, "ic_proto_chat", "Chat", UiFactory.blue(), v -> host.parentChat.showQuickChatScreen());
        addParentTile(grid, "ic_proto_more", "More", UiFactory.blue(),
                v -> host.menuScreens.showDeviceActionsMenu());
        card.addView(grid);
        return card;
    }

    void addParentTile(GridLayout grid, String icon, String title, int accent, View.OnClickListener click) {
        LinearLayout tile = new LinearLayout(host);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setOnClickListener(click);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(UiFactory.isDark(host) ? Color.rgb(24, 33, 43) : Color.WHITE);
        bg.setCornerRadius(UiFactory.dp(host, 12));
        bg.setStroke(UiFactory.dp(host, 1), accent);
        tile.setBackground(bg);
        tile.addView(protoIcon(icon, accent, 22),
                new LinearLayout.LayoutParams(UiFactory.dp(host, 28), UiFactory.dp(host, 24)));
        TextView label = host.activityViews.tv(title, 11);
        label.setGravity(Gravity.CENTER);
        label.setSingleLine(false);
        label.setIncludeFontPadding(false);
        tile.addView(label,
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiFactory.dp(host, 30)));
        int w = (host.getResources().getDisplayMetrics().widthPixels - UiFactory.dp(host, 48)) / 4;
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
        lp.width = w;
        lp.height = UiFactory.dp(host, 68);
        lp.setMargins(
                UiFactory.dp(host, 3), UiFactory.dp(host, 2), UiFactory.dp(host, 3), UiFactory.dp(host, 2));
        grid.addView(tile, lp);
    }

    LinearLayout dashboardCard() {
        LinearLayout card = new LinearLayout(host);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(
                UiFactory.dp(host, 10), UiFactory.dp(host, 8), UiFactory.dp(host, 10), UiFactory.dp(host, 8));
        card.setBackground(UiFactory.rounded(host, UiFactory.panel(host), 16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, UiFactory.dp(host, 6), 0, UiFactory.dp(host, 2));
        card.setLayoutParams(lp);
        return card;
    }

    LinearLayout deviceStatusCard(SharedPreferences p) {
        LinearLayout card = dashboardCard();
        LinearLayout top = new LinearLayout(host);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView avatar = host.activityViews.tv("Kid", 18);
        avatar.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable av = new android.graphics.drawable.GradientDrawable();
        av.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        av.setColor(UiFactory.isDark(host) ? Color.rgb(37, 54, 76) : Color.rgb(212, 230, 255));
        avatar.setBackground(av);
        top.addView(avatar, new LinearLayout.LayoutParams(UiFactory.dp(host, 70), UiFactory.dp(host, 70)));
        LinearLayout info = new LinearLayout(host);
        info.setOrientation(LinearLayout.VERTICAL);
        TextView name = host.activityViews.tv(new DeviceProfile(host).childNickname(), 22);
        name.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        info.addView(name);
        info.addView(UiFactory.mutedText(host, connectionLine(), 13));
        String app = host.childHome.currentAppDisplay();
        info.addView(UiFactory.mutedText(
                host, "Battery " + p.getInt("remoteBattery", 78) + "% - Wi-Fi connected", 13));
        info.addView(UiFactory.mutedText(host, "Current app: " + app, 13));
        String state = p.getBoolean("parentTimeoutActive", false)
                ? "Timeout active"
                : (p.getBoolean("parentChildDisabled", false) ? "Device disabled" : "Ready");
        info.addView(host.activityViews.tv(state, 15));
        top.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        card.addView(top);
        if (p.getBoolean("pairingMismatch", false)) {
            Button repair = host.activityViews.btn("Repair pairing");
            card.addView(repair);
            repair.setOnClickListener(v -> host.pairingRecovery.showRepairPairingScreen());
        }
        return card;
    }

    LinearLayout requestCard(SharedPreferences p) {
        LinearLayout card = dashboardCard();
        int count = host.dashboardActivityFeed.requestCount(p);
        int page = Math.min(p.getInt("requestPage", 0), Math.max(0, count - 1));
        boolean pending = count > 0;
        LinearLayout.LayoutParams cardLp = (LinearLayout.LayoutParams) card.getLayoutParams();
        cardLp.height = UiFactory.dp(host, 136);
        card.setLayoutParams(cardLp);
        card.setBackground(UiFactory.rounded(host,
                pending ? (UiFactory.isDark(host) ? Color.rgb(45, 24, 30) : Color.rgb(255, 242, 244))
                        : UiFactory.panel(host),
                16));
        LinearLayout head = new LinearLayout(host);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = host.activityViews.tv("Requests", 16);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setTextColor(pending ? UiFactory.red() : UiFactory.textColor(host));
        title.setPadding(0, 0, 0, 0);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (count > 1)
            head.addView(statusPill(String.valueOf(count), UiFactory.red()));
        card.addView(head);
        if (pending) {
            String kind = host.dashboardActivityFeed.requestKindAt(p, page);
            TextView msg = UiFactory.mutedText(host, host.dashboardActivityFeed.requestText(p, kind), 14);
            msg.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
            msg.setPadding(0, UiFactory.dp(host, 2), 0, UiFactory.dp(host, 2));
            card.addView(msg,
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, UiFactory.dp(host, 42)));
            LinearLayout row = new LinearLayout(host);
            row.setOrientation(LinearLayout.HORIZONTAL);
            if ("unlock".equals(kind)) {
                Button allow = UiFactory.primaryButton(host, "Allow now");
                Button snooze = host.activityViews.btn("Snooze 15 min");
                row.addView(allow, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 38), 1));
                row.addView(snooze, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 38), 1));
                allow.setOnClickListener(v
                        -> host.parentCommands.cmdWithCallback("enable_use", "parent_dashboard",
                                resp
                                -> {
                                    clearUnlockRequestLocal();
                                    host.dashboardSync.setLocalLockState(false);
                                    host.dashboardSync.setLocalTimeoutState(false);
                                    host.toast("Device enabled");
                                    showConnectedParent(false);
                                },
                                err -> {
                                    host.toast("Enable failed");
                                    host.out(err);
                                }));
                snooze.setOnClickListener(v
                        -> host.parentCommands.cmdWithCallback("snooze_ask_parent", "15",
                                resp
                                -> {
                                    clearUnlockRequestLocal();
                                    host.toast("Snoozed");
                                    showConnectedParent(false);
                                },
                                err -> {
                                    host.toast("Snooze failed");
                                    host.out(err);
                                }));
            } else if ("removal".equals(kind)) {
                Button devices = host.activityViews.btn("Open devices");
                row.addView(devices, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 38), 1));
                devices.setOnClickListener(v -> host.deviceHub.showDevicesScreen());
            } else {
                Button open = host.activityViews.btn("Review");
                row.addView(open, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 38), 1));
                open.setOnClickListener(v -> host.diagnostics.showTroubleshootingScreen());
            }
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, UiFactory.dp(host, 40));
            rlp.setMargins(0, UiFactory.dp(host, 6), 0, 0);
            card.addView(row, rlp);
            if (count > 1)
                card.addView(UiFactory.mutedText(host, "Swipe left or right for other requests", 11));
        } else {
            TextView empty = UiFactory.mutedText(host, "No requests", 13);
            empty.setGravity(Gravity.CENTER_VERTICAL);
            empty.setPadding(0, 0, 0, 0);
            card.addView(empty,
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, UiFactory.dp(host, 60)));
        }
        final float[] sx = new float[1];
        card.setOnTouchListener((view, event) -> {
            if (host.dashboardActivityFeed.requestCount(host.getSharedPreferences("p", 0)) < 2)
                return false;
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    sx[0] = event.getX();
                    return true;
                case MotionEvent.ACTION_UP:
                    float dx = event.getX() - sx[0];
                    if (Math.abs(dx) > 80) {
                        SharedPreferences pp = host.getSharedPreferences("p", 0);
                        int c = host.dashboardActivityFeed.requestCount(pp);
                        int n = pp.getInt("requestPage", 0) + (dx < 0 ? 1 : -1);
                        if (n < 0)
                            n = c - 1;
                        if (n >= c)
                            n = 0;
                        pp.edit().putInt("requestPage", n).apply();
                        showConnectedParent(false);
                        return true;
                    }
            }
            return false;
        });
        return card;
    }

    String customSlotLabel(int slot) {
        String action = host.getSharedPreferences("p", 0).getString("quickSlot" + slot, "");
        return action.length() == 0 ? "Choose\naction"
                                    : host.menuScreens.shortMenuLabel(action).replace(" ", "\n");
    }

    String customSlotIcon(int slot) {
        String action = host.getSharedPreferences("p", 0).getString("quickSlot" + slot, "");
        String icon = host.menuScreens.menuIconDrawable(action);
        return icon.length() > 0 ? icon : "ic_proto_plus";
    }

    void runCustomSlot(int slot) {
        String action = host.getSharedPreferences("p", 0).getString("quickSlot" + slot, "");
        if (action.length() == 0)
            host.menuScreens.chooseQuickSlot(slot);
        else
            host.menuScreens.handleMenuAction(action);
    }

    String connectionLine() {
        SharedPreferences p = host.getSharedPreferences("p", 0);
        if (p.getBoolean("pairingMismatch", false))
            return "Possible pairing mismatch";
        long last = p.getLong("lastStatusMs", 0);
        if (last <= 0)
            return "Connected locally - no child status yet";
        long age = (System.currentTimeMillis() - last) / 60000;
        return age < 2 ? "Online" : "Last sync: " + elapsedMinutesText(age) + " ago";
    }

    String elapsedMinutesText(long min) {
        if (min < 1)
            return "just now";
        if (min < 60)
            return min + " min";
        long h = min / 60, m = min % 60;
        return m == 0 ? h + "h" : h + "h " + m + "m";
    }

    String latestActivityLines() {
        SharedPreferences prefs = host.getSharedPreferences("p", 0);
        StringBuilder sb = new StringBuilder("Activity\n");
        int n = 0;
        String cmd = prefs.getString("commandHistory", "");
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        if (cmd.trim().length() > 0) {
            for (String row : cmd.split("\\n")) {
                String[] c = row.split("\\|", -1);
                if (c.length < 4)
                    continue;
                String id = c.length > 1 ? c[1] : "";
                if (id.length() > 0 && !seen.add(id))
                    continue;
                String command = c[2];
                String status = c[3];
                String details = c.length > 4 ? c[4] : "";
                String value = c.length > 5 ? c[5] : "";
                sb.append(compactActivityLine(command, status, details, value)).append("\n");
                if (++n >= 3)
                    break;
            }
        }
        String raw = prefs.getString("logs", "");
        if (raw.trim().length() > 0) {
            for (String line : raw.split("\\n")) {
                if (line.trim().length() == 0)
                    continue;
                if (line.contains("[Commands/"))
                    continue;
                sb.append(AppLog.lineSummary(line)).append("\n");
                if (++n >= 5)
                    break;
            }
        }
        if (n == 0)
            sb.append("No recent activity");
        return sb.toString().trim();
    }

    String compactActivityLine(String command, String status, String details, String value) {
        if ("quick_chat".equals(command)) {
            String title = quickMessageTitle(details, value);
            return "Message: " + title + " - " + status;
        }
        return prettyCommandName(command) + " - " + status;
    }

    String quickMessageTitle(String details, String value) {
        String d = details == null ? "" : details.trim();
        if (d.length() > 0 && !d.equalsIgnoreCase("Delivered") && !d.equalsIgnoreCase("Sending"))
            return d;
        String v = value == null ? "" : value;
        String[] parts = v.split("\\|", 5);
        if (parts.length >= 3)
            return (parts[1] + " " + parts[2]).trim();
        return "Chat";
    }

    String prettyCommandName(String command) {
        if (command == null)
            return "Command";
        String c = command.trim();
        if (c.equals("volume"))
            return "Media volume";
        if (c.equals("disable_use"))
            return "Block device";
        if (c.equals("enable_use"))
            return "Enable device";
        if (c.equals("lock_timeout"))
            return "Start timeout";
        if (c.equals("stop_timeout"))
            return "Stop timeout";
        if (c.equals("remove_all_limitations"))
            return "Remove all limitations";
        if (c.equals("quick_chat"))
            return "Chat";
        if (c.equals("ping"))
            return "Ring device";
        return c.replace('_', ' ');
    }

    void refreshParentDashboard() {
        host.parentCommands.cmdWithCallback("usage", "today",
                resp
                -> {
                    TextView dummy = host.activityViews.tv("", 1);
                    host.appRestrictions.updateUsageViews(resp, dummy, null);
                    host.dashboardSync.rememberUsageRows(resp);
                    host.dashboardSync.refreshRemoteLockState(resp);
                    host.addLog("Connection", "Info", "Parent dashboard refreshed", "Child status updated");
                    showConnectedParent(false);
                },
                err -> {
                    host.out(err);
                    host.addLog("Connection", "Warning", "Parent dashboard refresh failed", err);
                });
    }

    void clearUnlockRequestLocal() {
        host.getSharedPreferences("p", 0)
                .edit()
                .remove("childUnlockRequestPending")
                .remove("childUnlockRequestReason")
                .remove("childUnlockRequestAt")
                .remove("childUnlockSnoozeUntil")
                .remove("lastParentUnlockAlertAt")
                .apply();
    }

    void showUnlockRequestScreen() {
        host.activityViews.base("Unlock request");
        host.currentScreen = "unlock_request";
        SharedPreferences p = host.getSharedPreferences("p", 0);
        host.root.addView(host.activityViews.tv("The child asked the parent to unlock the device.", 17));
        host.root.addView(host.activityViews.tv(
                "Reason: " + p.getString("childUnlockRequestReason", "limitation"), 15));
        Button allow = host.activityViews.btn("Allow / enable device now");
        Button snooze = host.activityViews.btn("Snooze Ask Parent for 15 minutes");
        Button stop = host.activityViews.btn("Stop timeout only");
        Button back = host.activityViews.btn("Back to dashboard");
        host.root.addView(allow);
        host.root.addView(snooze);
        host.root.addView(stop);
        host.root.addView(back);
        allow.setOnClickListener(v
                -> host.parentCommands.cmdWithCallback("enable_use", "unlock_request",
                        resp
                        -> {
                            clearUnlockRequestLocal();
                            host.toast("Device enabled");
                            showConnectedParent(false);
                        },
                        err -> {
                            host.toast("Enable failed");
                            host.out(err);
                        }));
        snooze.setOnClickListener(v
                -> host.parentCommands.cmdWithCallback("snooze_ask_parent", "15",
                        resp
                        -> {
                            clearUnlockRequestLocal();
                            host.toast("Snoozed");
                            showConnectedParent(false);
                        },
                        err -> {
                            host.toast("Snooze failed");
                            host.out(err);
                        }));
        stop.setOnClickListener(v
                -> host.parentCommands.cmdWithCallback("stop_timeout", "unlock_request",
                        resp
                        -> {
                            clearUnlockRequestLocal();
                            host.toast("Timeout stopped");
                            showConnectedParent(false);
                        },
                        err -> {
                            host.toast("Stop timeout failed");
                            host.out(err);
                        }));
        back.setOnClickListener(v -> showConnectedParent(false));
        host.root.addView(host.log);
    }
}
