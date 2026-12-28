package com.enigma.familylinklite;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.media.*;
import android.net.*;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import com.enigma.familylinklite.storage.AppIconCache;
import com.enigma.familylinklite.storage.BlockedAppEntry;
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

final class AppRestrictions {
    private final MainActivity host;

    AppRestrictions(MainActivity host) {
        this.host = host;
    }

    void preloadInstalledApps(TextView status) {
        status.setText("Loading child app list...");
        host.parentCommands.cmdWithCallback("list_apps", "",
                resp
                -> {
                    if (resp.startsWith("Error")) {
                        status.setText(resp);
                        return;
                    }
                    host.getSharedPreferences("p", 0)
                            .edit()
                            .putString("cachedInstalledApps", resp)
                            .putLong("cachedInstalledAppsAt", System.currentTimeMillis())
                            .apply();
                    ArrayList<BlockedAppEntry> apps = BlockedAppEntry.parseInstalledList(resp);
                    status.setText(apps.size() + " apps loaded from child");
                },
                err -> { status.setText("Could not load child apps: " + err); });
    }

    void rememberBlockedPackages(ArrayList<BlockedAppEntry> apps) {
        StringBuilder sb = new StringBuilder();
        for (BlockedAppEntry e : apps) {
            if (e.pkg.length() > 0)
                sb.append(e.pkg).append("\n");
        }
        host.getSharedPreferences("p", 0).edit().putString("cachedBlockedPackages", sb.toString()).apply();
    }

    ArrayList<BlockedAppEntry> filterAlreadyBlocked(ArrayList<BlockedAppEntry> apps) {
        String raw = host.getSharedPreferences("p", 0).getString("cachedBlockedPackages", "");
        HashSet<String> blocked = new HashSet<>();
        for (String row : raw.split("\\n")) {
            String pkg = row.trim();
            if (pkg.length() > 0)
                blocked.add(pkg);
        }
        ArrayList<BlockedAppEntry> out = new ArrayList<>();
        for (BlockedAppEntry e : apps) {
            if (!blocked.contains(e.pkg))
                out.add(e);
        }
        return out;
    }

    boolean isCriticalSystemApp(String pkg) {
        if (pkg == null)
            return false;
        String p = pkg.toLowerCase(Locale.US);
        return p.contains("dialer") || p.contains("telecom") || p.contains("systemui")
                || p.contains("settings") || p.contains(".gms") || p.contains("familylinklite")
                || p.equals("android") || p.contains("launcher") || p.contains("phone");
    }

    void showBlockedAppsScreen() {
        host.activityViews.base("Manage apps");
        host.currentScreen = "blocked_apps";
        String role = host.getSharedPreferences("p", 0).getString("role", "");
        if ("child".equals(role)) {
            host.root.addView(
                    host.activityViews.tv(host.activityViews.tr(R.string.apps_blocked_on_this_device), 16));
            LinearLayout list = new LinearLayout(host);
            list.setOrientation(LinearLayout.VERTICAL);
            host.root.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
            renderLocalBlockedAppsList(list);
            Button refresh = host.activityViews.btn(host.activityViews.tr(R.string.refresh));
            host.root.addView(refresh);
            refresh.setOnClickListener(v -> renderLocalBlockedAppsList(list));
            return;
        }

        // Top Filter Bar: User apps / All apps / System apps
        LinearLayout filterRow = new LinearLayout(host);
        filterRow.setOrientation(LinearLayout.HORIZONTAL);
        filterRow.setGravity(Gravity.CENTER_VERTICAL);
        filterRow.setPadding(0, UiFactory.dp(host, 4), 0, UiFactory.dp(host, 8));

        String[] filterLabels = {"👤 User apps", "📱 All apps", "⚙️ System apps"};
        for (int i = 0; i < filterLabels.length; i++) {
            final int modeIdx = i;
            boolean isSel = (host.appsFilterMode == modeIdx);
            Button fb = host.activityViews.btn(filterLabels[i]);
            fb.setTextSize(12);
            if (isSel) {
                fb.setBackground(UiFactory.actionShape(host, UiFactory.blue(), 12, UiFactory.blue()));
                fb.setTextColor(Color.WHITE);
            } else {
                fb.setBackground(
                        UiFactory.actionShape(host, UiFactory.panel(host), 12, UiFactory.border(host)));
                fb.setTextColor(UiFactory.textColor(host));
            }
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(0, UiFactory.dp(host, 38), 1);
            if (i > 0)
                flp.setMargins(UiFactory.dp(host, 6), 0, 0, 0);
            fb.setOnClickListener(v -> {
                host.appsFilterMode = modeIdx;
                showBlockedAppsScreen();
            });
            filterRow.addView(fb, flp);
        }
        host.root.addView(filterRow);

        host.manageAppsStatus = UiFactory.mutedText(host, "", 13);
        host.root.addView(host.manageAppsStatus);

        host.manageRestrictedLabel = host.menuScreens.sectionLabel("Restricted apps");
        host.root.addView(host.manageRestrictedLabel);
        host.manageRestrictedCard = new LinearLayout(host);
        host.manageRestrictedCard.setOrientation(LinearLayout.VERTICAL);
        host.manageRestrictedCard.setBackground(UiFactory.rounded(host, UiFactory.panel(host), 12));
        host.manageRestrictedCard.setPadding(
                UiFactory.dp(host, 6), UiFactory.dp(host, 4), UiFactory.dp(host, 6), UiFactory.dp(host, 4));
        host.root.addView(host.manageRestrictedCard);

        host.manageAvailableLabel = host.menuScreens.sectionLabel("Available apps");
        host.root.addView(host.manageAvailableLabel);
        host.manageAvailableCard = new LinearLayout(host);
        host.manageAvailableCard.setOrientation(LinearLayout.VERTICAL);
        host.manageAvailableCard.setBackground(UiFactory.rounded(host, UiFactory.panel(host), 12));
        host.manageAvailableCard.setPadding(
                UiFactory.dp(host, 6), UiFactory.dp(host, 4), UiFactory.dp(host, 6), UiFactory.dp(host, 4));
        host.root.addView(host.manageAvailableCard);

        Button refresh = host.deviceSettings.iconTextButton("ic_proto_test", "Sync apps from child");
        refresh.setTextSize(13);
        host.root.addView(refresh,
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiFactory.dp(host, 46)));
        refresh.setOnClickListener(v -> syncManageAppsFromChild(true));

        SharedPreferences p = host.getSharedPreferences("p", 0);
        String cachedBlocked = p.getString("cachedBlockedApps", "");
        String cachedInstalled = p.getString("cachedInstalledApps", "");
        if (cachedBlocked.length() > 0 || cachedInstalled.length() > 0) {
            if (cachedBlocked.length() > 0)
                host.currentRestrictedApps = BlockedAppEntry.parseList(cachedBlocked);
            if (cachedInstalled.length() > 0)
                host.currentInstalledApps = BlockedAppEntry.parseInstalledList(cachedInstalled);
            renderManagedAppsViews();
        } else {
            syncManageAppsFromChild(false);
        }
    }

    void syncManageAppsFromChild(boolean showStatusNotice) {
        if (host.manageAppsStatus != null && showStatusNotice)
            host.manageAppsStatus.setText("Syncing with child device...");
        host.parentCommands.cmdWithCallback("blocked_apps", "",
                blockedResp
                -> {
                    ArrayList<BlockedAppEntry> restricted = BlockedAppEntry.parseList(blockedResp);
                    rememberBlockedPackages(restricted);
                    host.currentRestrictedApps = restricted;
                    host.getSharedPreferences("p", 0)
                            .edit()
                            .putString("cachedBlockedApps", blockedResp)
                            .apply();

                    SharedPreferences p = host.getSharedPreferences("p", 0);
                    String cached = p.getString("cachedInstalledApps", "");
                    long age = System.currentTimeMillis() - p.getLong("cachedInstalledAppsAt", 0);
                    if (cached.trim().length() > 0 && age < 30L * 60L * 1000L && !showStatusNotice) {
                        host.currentInstalledApps = BlockedAppEntry.parseInstalledList(cached);
                        renderManagedAppsViews();
                    } else {
                        host.parentCommands.cmdWithCallback("list_apps", "", installedResp -> {
                            if (!installedResp.startsWith("Error")) {
                                host.getSharedPreferences("p", 0)
                                        .edit()
                                        .putString("cachedInstalledApps", installedResp)
                                        .putLong("cachedInstalledAppsAt", System.currentTimeMillis())
                                        .apply();
                                host.currentInstalledApps = BlockedAppEntry.parseInstalledList(installedResp);
                            }
                            renderManagedAppsViews();
                        }, err -> renderManagedAppsViews());
                    }
                },
                err -> {
                    if (host.manageAppsStatus != null)
                        host.manageAppsStatus.setText("Offline (showing saved apps)");
                    renderManagedAppsViews();
                });
    }

    void renderManagedAppsViews() {
        if (host.manageRestrictedCard == null || host.manageAvailableCard == null
                || !"blocked_apps".equals(host.currentScreen))
            return;
        ArrayList<BlockedAppEntry> available = filterAlreadyBlocked(host.currentInstalledApps);
        ArrayList<BlockedAppEntry> filtered = new ArrayList<>();
        for (BlockedAppEntry app : available) {
            if (host.appsFilterMode == 0 && !app.isSystem)
                filtered.add(app);
            else if (host.appsFilterMode == 2 && app.isSystem)
                filtered.add(app);
            else if (host.appsFilterMode == 1)
                filtered.add(app);
        }

        if (host.manageAppsStatus != null) {
            host.manageAppsStatus.setText(host.currentRestrictedApps.size() + " restricted • "
                    + filtered.size() + " "
                    + (host.appsFilterMode == 0 ? "user" : (host.appsFilterMode == 2 ? "system" : "total"))
                    + " apps");
        }
        renderRestrictedAppsList(
                host.manageRestrictedLabel, host.manageRestrictedCard, host.currentRestrictedApps);
        renderAvailableAppsList(host.manageAvailableLabel, host.manageAvailableCard, filtered);
    }

    void performAppBlock(BlockedAppEntry e) {
        if (isCriticalSystemApp(e.pkg) || e.isSystem) {
            new AlertDialog.Builder(host)
                    .setTitle("⚠️ System Component Warning")
                    .setMessage("Blocking '" + e.displayName() + "' (" + e.pkg
                            + ") may disable core system features such as phone calls, emergency services, or device settings.\n\nAre you sure you want to block it?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Block anyway", (d, w) -> executeAppBlock(e))
                    .show();
            return;
        }
        executeAppBlock(e);
    }

    void executeAppBlock(BlockedAppEntry e) {
        removeFromRestricted(e.pkg);
        host.currentRestrictedApps.add(0, new BlockedAppEntry(e.displayName(), e.pkg, "Blocked", e.isSystem));
        renderManagedAppsViews();
        saveCachedRestrictions();
        host.parentCommands.cmdWithCallback("block_app", e.pkg,
                ok -> host.toast("Blocked " + e.displayName()), err -> host.toast("Block failed: " + err));
    }

    void performAppTimeout(BlockedAppEntry e, int minutes) {
        if (isCriticalSystemApp(e.pkg) || e.isSystem) {
            new AlertDialog.Builder(host)
                    .setTitle("⚠️ System Component Warning")
                    .setMessage("Putting '" + e.displayName()
                            + "' into timeout may restrict core functionality on the child device. Continue?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Continue", (d, w) -> executeAppTimeout(e, minutes))
                    .show();
            return;
        }
        executeAppTimeout(e, minutes);
    }

    void executeAppTimeout(BlockedAppEntry e, int minutes) {
        removeFromRestricted(e.pkg);
        long untilMs = System.currentTimeMillis() + minutes * 60000L;
        java.text.SimpleDateFormat sdf =
                new java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault());
        String timeStr = "until " + sdf.format(new java.util.Date(untilMs)) + " (" + minutes + " min)";
        host.currentRestrictedApps.add(0, new BlockedAppEntry(e.displayName(), e.pkg, timeStr, e.isSystem));
        renderManagedAppsViews();
        saveCachedRestrictions();
        host.parentCommands.cmdWithCallback("block_app", e.pkg + "|" + minutes,
                ok
                -> host.toast("Timeout set for " + e.displayName() + " (" + minutes + " min)"),
                err -> host.toast("Timeout failed: " + err));
    }

    void performAppUnblock(BlockedAppEntry e) {
        removeFromRestricted(e.pkg);
        renderManagedAppsViews();
        saveCachedRestrictions();
        host.parentCommands.cmdWithCallback("unblock_app", e.pkg,
                ok -> host.toast("Restored " + e.displayName()), err -> host.toast("Restore failed: " + err));
    }

    void removeFromRestricted(String pkg) {
        for (int i = host.currentRestrictedApps.size() - 1; i >= 0; i--) {
            if (host.currentRestrictedApps.get(i).pkg.equals(pkg)) {
                host.currentRestrictedApps.remove(i);
            }
        }
    }

    void saveCachedRestrictions() {
        StringBuilder sb = new StringBuilder();
        for (BlockedAppEntry e : host.currentRestrictedApps) {
            sb.append(e.pkg).append("|").append(e.untilText).append("\n");
        }
        host.getSharedPreferences("p", 0).edit().putString("cachedBlockedApps", sb.toString().trim()).apply();
    }

    void bindAppIcon(ImageView iv, String pkg) {
        if (iv == null || pkg == null || pkg.length() == 0)
            return;
        iv.setTag(pkg);
        Bitmap bmp = AppIconCache.get(host, pkg);
        if (bmp != null) {
            iv.setImageBitmap(bmp);
            iv.setVisibility(View.VISIBLE);
            return;
        }
        iv.setImageResource(R.drawable.ic_notification_link);
        iv.setVisibility(View.VISIBLE);
        if (host.childIp != null && host.childIp.length() > 0) {
            host.parentCommands.cmdWithCallback("app_icon", pkg,
                    resp
                    -> {
                        if (resp != null && resp.startsWith("ICON:")) {
                            Bitmap loaded = AppIconCache.put(host, pkg, resp.substring(5));
                            if (loaded != null) {
                                host.runOnUiThread(() -> {
                                    try {
                                        if (iv.getTag() != null && iv.getTag().equals(pkg)) {
                                            iv.setImageBitmap(loaded);
                                        }
                                    } catch (Exception ignored) {
                                    }
                                });
                            }
                        }
                    },
                    err -> {});
        }
    }

    void renderRestrictedAppsList(TextView label, LinearLayout list, ArrayList<BlockedAppEntry> apps) {
        list.removeAllViews();
        if (label != null)
            label.setText("Restricted apps (" + apps.size() + ")");
        if (apps.size() == 0) {
            TextView empty = UiFactory.mutedText(host, "No apps currently in timeout or blocked.", 13);
            empty.setPadding(UiFactory.dp(host, 8), UiFactory.dp(host, 8), UiFactory.dp(host, 8),
                    UiFactory.dp(host, 8));
            list.addView(empty);
            return;
        }
        for (int i = 0; i < apps.size(); i++) {
            BlockedAppEntry e = apps.get(i);
            LinearLayout row = new LinearLayout(host);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(UiFactory.dp(host, 8), UiFactory.dp(host, 6), UiFactory.dp(host, 8),
                    UiFactory.dp(host, 6));

            ImageView icon = new ImageView(host);
            LinearLayout.LayoutParams icLp =
                    new LinearLayout.LayoutParams(UiFactory.dp(host, 32), UiFactory.dp(host, 32));
            icLp.setMargins(0, 0, UiFactory.dp(host, 10), 0);
            row.addView(icon, icLp);
            bindAppIcon(icon, e.pkg);

            LinearLayout nameBox = new LinearLayout(host);
            nameBox.setOrientation(LinearLayout.VERTICAL);
            TextView name = host.activityViews.tv(e.displayName(), 14);
            name.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            name.setSingleLine(true);
            String desc = e.untilText.length() > 0 ? e.untilText : "Blocked";
            TextView sub = UiFactory.mutedText(host, desc, 12);
            sub.setTextColor(UiFactory.red());
            sub.setSingleLine(true);
            nameBox.addView(name);
            nameBox.addView(sub);
            row.addView(nameBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

            Button infoBtn = host.activityViews.btn("ℹ️");
            infoBtn.setTextSize(14);
            infoBtn.setPadding(0, 0, 0, 0);
            LinearLayout.LayoutParams ilp =
                    new LinearLayout.LayoutParams(UiFactory.dp(host, 36), UiFactory.dp(host, 36));
            ilp.setMargins(0, 0, UiFactory.dp(host, 6), 0);
            row.addView(infoBtn, ilp);
            infoBtn.setOnClickListener(v -> showAppInfoDialog(e, true, desc));

            Button allowBtn = host.activityViews.btn("✓ Allow");
            allowBtn.setTextSize(12);
            allowBtn.setPadding(UiFactory.dp(host, 8), 0, UiFactory.dp(host, 8), 0);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, UiFactory.dp(host, 36));
            row.addView(allowBtn, rlp);
            allowBtn.setOnClickListener(v -> performAppUnblock(e));

            list.addView(row);
            if (i < apps.size() - 1)
                list.addView(host.menuScreens.menuDivider());
        }
    }

    void renderAvailableAppsList(TextView label, LinearLayout list, ArrayList<BlockedAppEntry> apps) {
        list.removeAllViews();
        String filterName = host.appsFilterMode == 0
                ? "User apps"
                : (host.appsFilterMode == 2 ? "System apps" : "All apps");
        if (label != null)
            label.setText(filterName + " (" + apps.size() + ")");
        if (apps.size() == 0) {
            TextView empty = UiFactory.mutedText(host, "No apps found matching this filter.", 13);
            empty.setPadding(UiFactory.dp(host, 8), UiFactory.dp(host, 8), UiFactory.dp(host, 8),
                    UiFactory.dp(host, 8));
            list.addView(empty);
            return;
        }
        int max = Math.min(apps.size(), 150);
        for (int i = 0; i < max; i++) {
            BlockedAppEntry e = apps.get(i);
            LinearLayout row = new LinearLayout(host);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(UiFactory.dp(host, 8), UiFactory.dp(host, 6), UiFactory.dp(host, 8),
                    UiFactory.dp(host, 6));

            ImageView icon = new ImageView(host);
            LinearLayout.LayoutParams icLp =
                    new LinearLayout.LayoutParams(UiFactory.dp(host, 32), UiFactory.dp(host, 32));
            icLp.setMargins(0, 0, UiFactory.dp(host, 10), 0);
            row.addView(icon, icLp);
            bindAppIcon(icon, e.pkg);

            LinearLayout nameBox = new LinearLayout(host);
            nameBox.setOrientation(LinearLayout.VERTICAL);
            TextView name = host.activityViews.tv(e.displayName() + (e.isSystem ? "  [System]" : ""), 14);
            name.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            name.setSingleLine(true);
            if (e.isSystem) {
                name.setTextColor(UiFactory.isDark(host) ? Color.rgb(200, 210, 225) : Color.rgb(70, 80, 95));
            }
            TextView pkgText = UiFactory.mutedText(host, e.pkg, 11);
            pkgText.setSingleLine(true);
            nameBox.addView(name);
            nameBox.addView(pkgText);
            row.addView(nameBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

            Button infoBtn = host.activityViews.btn("ℹ️");
            infoBtn.setTextSize(14);
            infoBtn.setPadding(0, 0, 0, 0);
            LinearLayout.LayoutParams ilp =
                    new LinearLayout.LayoutParams(UiFactory.dp(host, 36), UiFactory.dp(host, 36));
            ilp.setMargins(0, 0, UiFactory.dp(host, 6), 0);
            row.addView(infoBtn, ilp);
            infoBtn.setOnClickListener(v -> showAppInfoDialog(e, false, ""));

            Button timeoutBtn = host.activityViews.btn("⏳");
            timeoutBtn.setTextSize(14);
            timeoutBtn.setPadding(0, 0, 0, 0);
            LinearLayout.LayoutParams tlp =
                    new LinearLayout.LayoutParams(UiFactory.dp(host, 36), UiFactory.dp(host, 36));
            tlp.setMargins(0, 0, UiFactory.dp(host, 6), 0);
            row.addView(timeoutBtn, tlp);
            timeoutBtn.setOnClickListener(v -> showAppTimeoutDialog(e.pkg, e.displayName()));

            Button blockBtn = host.activityViews.btn("🚫 Block");
            blockBtn.setTextSize(12);
            blockBtn.setTextColor(UiFactory.red());
            blockBtn.setPadding(UiFactory.dp(host, 8), 0, UiFactory.dp(host, 8), 0);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, UiFactory.dp(host, 36));
            row.addView(blockBtn, blp);
            blockBtn.setOnClickListener(v -> performAppBlock(e));

            list.addView(row);
            if (i < max - 1)
                list.addView(host.menuScreens.menuDivider());
        }
    }

    void showAppInfoDialog(BlockedAppEntry app, boolean isRestricted, String restrictionDetails) {
        LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(UiFactory.dp(host, 18), UiFactory.dp(host, 12), UiFactory.dp(host, 18),
                UiFactory.dp(host, 12));

        ImageView icon = new ImageView(host);
        LinearLayout.LayoutParams icLp =
                new LinearLayout.LayoutParams(UiFactory.dp(host, 48), UiFactory.dp(host, 48));
        icLp.gravity = Gravity.CENTER_HORIZONTAL;
        icLp.setMargins(0, 0, 0, UiFactory.dp(host, 10));
        box.addView(icon, icLp);
        bindAppIcon(icon, app.pkg);

        TextView pkg = UiFactory.mutedText(host, "Package: " + app.pkg, 13);
        pkg.setPadding(0, 0, 0, UiFactory.dp(host, 6));
        box.addView(pkg);

        if (app.isSystem) {
            TextView sysBadge = host.activityViews.tv("⚠️ System Application Component", 12);
            sysBadge.setTextColor(Color.rgb(234, 179, 8));
            sysBadge.setPadding(0, 0, 0, UiFactory.dp(host, 6));
            box.addView(sysBadge);
        }

        String statusStr = isRestricted
                ? ("Status: Restricted (" + (restrictionDetails.length() > 0 ? restrictionDetails : "Blocked")
                          + ")")
                : "Status: Allowed / Active";
        TextView statusTv = host.activityViews.tv(statusStr, 14);
        statusTv.setTextColor(isRestricted ? UiFactory.red() : UiFactory.green());
        statusTv.setPadding(0, 0, 0, UiFactory.dp(host, 6));
        box.addView(statusTv);

        AlertDialog.Builder b = new AlertDialog.Builder(host)
                                        .setTitle(app.displayName())
                                        .setView(box)
                                        .setNegativeButton("Close", null);

        if (isRestricted) {
            b.setPositiveButton(host.activityViews.tr(R.string.remove), (d, w) -> performAppUnblock(app));
        } else {
            b.setNeutralButton("Timeout", (d, w) -> showAppTimeoutDialog(app.pkg, app.displayName()));
            b.setPositiveButton("Block", (d, w) -> performAppBlock(app));
        }
        b.show();
    }

    void showAppTimeoutDialog(String pkg) {
        showAppTimeoutDialog(pkg, null);
    }

    void showAppTimeoutDialog(String pkg, String appLabel) {
        String title = (appLabel != null && appLabel.length() > 0) ? appLabel : friendlyAppName(pkg);
        final int[] minutes = {
                Math.max(1, host.getSharedPreferences("p", 0).getInt("lastAppTimeoutMinutes", 30))};
        LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView value = host.activityViews.tv("", 30);
        value.setGravity(Gravity.CENTER);
        EditText input = host.activityViews.oneLine("Minutes");
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setGravity(Gravity.CENTER);
        LinearLayout quick = new LinearLayout(host);
        quick.setOrientation(LinearLayout.HORIZONTAL);
        Button minus10 = host.activityViews.btn("-10");
        Button minus5 = host.activityViews.btn("-5");
        Button plus5 = host.activityViews.btn("+5");
        Button plus10 = host.activityViews.btn("+10");
        quick.addView(minus10, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 44), 1));
        quick.addView(minus5, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 44), 1));
        quick.addView(plus5, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 44), 1));
        quick.addView(plus10, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 44), 1));
        box.addView(value);
        box.addView(input);
        box.addView(quick);
        Runnable refresh = () -> {
            minutes[0] = Math.max(1, Math.min(240, minutes[0]));
            value.setText(minutes[0] + " min");
            input.setText(String.valueOf(minutes[0]));
        };
        View.OnClickListener adjust = v -> {
            try {
                minutes[0] = Integer.parseInt(input.getText().toString().trim());
            } catch (Exception ignored) {
            }
            if (v == minus10)
                minutes[0] -= 10;
            else if (v == minus5)
                minutes[0] -= 5;
            else if (v == plus5)
                minutes[0] += 5;
            else if (v == plus10)
                minutes[0] += 10;
            refresh.run();
        };
        minus10.setOnClickListener(adjust);
        minus5.setOnClickListener(adjust);
        plus5.setOnClickListener(adjust);
        plus10.setOnClickListener(adjust);
        refresh.run();
        new AlertDialog.Builder(host)
                .setTitle("Timeout: " + title)
                .setView(box)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Start",
                        (d, w) -> {
                            try {
                                minutes[0] = Integer.parseInt(input.getText().toString().trim());
                            } catch (Exception ignored) {
                            }
                            minutes[0] = Math.max(1, Math.min(240, minutes[0]));
                            host.getSharedPreferences("p", 0)
                                    .edit()
                                    .putInt("lastAppTimeoutMinutes", minutes[0])
                                    .apply();
                            performAppTimeout(new BlockedAppEntry(title, pkg, ""), minutes[0]);
                        })
                .show();
    }

    void renderLocalBlockedAppsList(LinearLayout list) {
        list.removeAllViews();
        Map<String, ?> all = host.getSharedPreferences("rules", 0).getAll();
        long now = System.currentTimeMillis();
        int count = 0;
        for (String k : all.keySet()) {
            if (!k.startsWith("blocked_until_"))
                continue;
            long until = 0;
            try {
                until = ((Number) all.get(k)).longValue();
            } catch (Exception ignored) {
            }
            if (until <= now)
                continue;
            String pkg = k.substring("blocked_until_".length());
            LinearLayout row = new LinearLayout(host);
            row.setOrientation(LinearLayout.HORIZONTAL);
            TextView name = host.activityViews.tv(friendlyAppName(pkg) + "\nuntil "
                            + new java.text.SimpleDateFormat("HH:mm", java.util.Locale.US)
                                    .format(new java.util.Date(until)),
                    14);
            Button remove = host.activityViews.btn(host.activityViews.tr(R.string.remove));
            row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            row.addView(remove);
            list.addView(row);
            remove.setOnClickListener(v -> {
                host.getSharedPreferences("rules", 0).edit().remove("blocked_until_" + pkg).apply();
                host.addLog("Activity", "Info", "Blocked app removed locally", friendlyAppName(pkg));
                renderLocalBlockedAppsList(list);
            });
            count++;
        }
        if (count == 0)
            list.addView(host.activityViews.tv(host.activityViews.tr(R.string.no_blocked_apps), 15));
    }

    String friendlyAppName(String pkg) {
        try {
            PackageManager pm = host.getPackageManager();
            return String.valueOf(pm.getApplicationInfo(pkg, 0).loadLabel(pm));
        } catch (Exception e) {
            return pkg;
        }
    }

    String blockedAppsSummary(String resp) {
        ArrayList<BlockedAppEntry> apps = BlockedAppEntry.parseList(resp);
        return "Blocked apps: " + apps.size() + "    View >";
    }

    void updateUsageViews(String resp, TextView screen, TextView apps) {
        long total = 0;
        boolean explicitTotal = false;
        String[] lines = resp.split("\\n");
        StringBuilder top = new StringBuilder("Most active apps:\n");
        int n = 0;
        SharedPreferences.Editor ed = host.getSharedPreferences("p", 0).edit();
        for (String line : lines) {
            if (line.startsWith("VERSION:")) {
                ed.putString("remoteVersion", line.substring(8).trim());
                continue;
            }
            if (line.startsWith("PROTOCOL:")) {
                ed.putString("remoteProtocol", line.substring(9).trim());
                continue;
            }
            if (line.startsWith("CAPABILITIES:")) {
                ed.putString("remoteCapabilities", line.substring(13).trim());
                continue;
            }
            if (line.startsWith("PERMISSIONS:")) {
                ed.putString("remotePermissions", line.substring(12).trim());
                continue;
            }
            if (line.startsWith("DND:")) {
                ed.putString("remoteDnd", line.substring(4).trim());
                continue;
            }
            if (line.startsWith("BATTERY:")) {
                try {
                    ed.putInt("remoteBattery", Integer.parseInt(line.substring(8).trim()));
                } catch (Exception ignored) {
                }
                continue;
            }
            if (line.startsWith("CHARGING:")) {
                ed.putBoolean("remoteCharging", Boolean.parseBoolean(line.substring(9).trim()));
                continue;
            }
            if (line.startsWith("WIFI_BARS:")) {
                try {
                    ed.putInt("remoteWifiBars", Integer.parseInt(line.substring(10).trim()));
                } catch (Exception ignored) {
                }
                continue;
            }
            if (line.startsWith("CURRENT_APP:")) {
                String app = line.substring(12).trim();
                ed.putString("lastCurrentApp", app)
                        .putString("lastCurrentPackage", host.dashboardSync.currentAppPackage(app));
                continue;
            }
            if (line.startsWith("USAGE_TOTAL_MINUTES:")) {
                try {
                    total = Long.parseLong(line.substring(20).trim());
                    explicitTotal = true;
                } catch (Exception ignored) {
                }
                continue;
            }
            if (line.startsWith("CHILD_LANGUAGE:")) {
                ed.putString("childLanguage", line.substring(15).trim());
                continue;
            }
            if (line.startsWith("CHILD_REMOVAL_REQUESTED:")) {
                String val = line.substring(24).trim();
                ed.putBoolean("childRemovalRequested", Boolean.parseBoolean(val));
                continue;
            }
            if (line.startsWith("ASK_PARENT_REQUESTED:")) {
                String val = line.substring(21).trim();
                ed.putBoolean("childUnlockRequestPending", Boolean.parseBoolean(val));
                continue;
            }
            if (line.startsWith("CHILD_REMOVAL_METHOD:")) {
                ed.putString("childRemovalMethod", line.substring(21).trim());
                continue;
            }
            if (line.startsWith("ASK_PARENT_REASON:")) {
                ed.putString("childUnlockRequestReason", line.substring(18).trim());
                continue;
            }
            if (line.startsWith("ASK_PARENT_AT:")) {
                try {
                    ed.putLong("childUnlockRequestAt", Long.parseLong(line.substring(14).trim()));
                } catch (Exception ignored) {
                }
                continue;
            }
            if (line.startsWith("ASK_PARENT_SNOOZE_UNTIL:")) {
                try {
                    ed.putLong("childUnlockSnoozeUntil", Long.parseLong(line.substring(24).trim()));
                } catch (Exception ignored) {
                }
                continue;
            }
            if (!line.contains(": ") || !line.endsWith(" min"))
                continue;
            try {
                long mins =
                        Long.parseLong(line.substring(line.indexOf(": ") + 2, line.indexOf(" min")).trim());
                if (!explicitTotal)
                    total += mins;
                if (n < 3) {
                    top.append(n + 1).append(". ").append(line).append("\n");
                    n++;
                }
            } catch (Exception ignored) {
            }
        }
        host.liveStatusThisRun = true;
        ed.putLong("lastStatusMs", System.currentTimeMillis())
                .putLong("todayMinutes", total)
                .putBoolean("childDeviceRemoved", false)
                .putBoolean("pairingMismatch", false)
                .remove("pairingMismatchMessage")
                .apply();
        if (host.getSharedPreferences("p", 0).getBoolean("childRemovalRequested", false)) {
            host.getSharedPreferences("p", 0).edit().putBoolean("childRemovalPending", true).apply();
            String m = host.getSharedPreferences("p", 0).getString("childRemovalMethod", "child request");
            host.addLog("Security", "Warning", "Child requested supervision removal", "Authorised by: " + m);
            host.deviceSettings.tryRemoveChildDeviceOnline();
            return;
        }
        if (host.getSharedPreferences("p", 0).getBoolean("childUnlockRequestPending", false)) {
            SharedPreferences pp = host.getSharedPreferences("p", 0);
            String reason = pp.getString("childUnlockRequestReason", "limitation");
            long askAt = pp.getLong("childUnlockRequestAt", System.currentTimeMillis());
            long alertedAt = pp.getLong("lastParentUnlockAlertAt", 0);
            if (askAt <= 0)
                askAt = System.currentTimeMillis();
            if (askAt != alertedAt) {
                pp.edit().putLong("lastParentUnlockAlertAt", askAt).apply();
                host.addLog("Security", "Warning", "Child asked parent to unlock", reason);
                host.parentNotifications.showParentAlertNotification("Unlock request", reason);
            }
        }
        screen.setText(String.format(Locale.US, "Today\n%02d:%02d", total / 60, total % 60));
        if (apps != null) {
            while (n < 3) {
                top.append(n + 1).append(". --\n");
                n++;
            }
            apps.setText(top.toString());
        }
    }
}
