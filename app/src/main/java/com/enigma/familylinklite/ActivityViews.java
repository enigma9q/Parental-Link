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
import com.enigma.familylinklite.storage.DeviceStore;
import com.enigma.familylinklite.storage.SavedConnection;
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

final class ActivityViews {
    private final MainActivity host;

    ActivityViews(MainActivity host) {
        this.host = host;
    }

    TextView tv(String s, int sp) {
        return UiFactory.text(host, s, sp);
    }

    Button btn(String s) {
        return UiFactory.button(host, s);
    }

    EditText oneLine(String hint) {
        return UiFactory.oneLine(host, hint);
    }

    EditText edit(String hint) {
        return UiFactory.multiLine(host, hint);
    }

    String tr(int id) {
        return host.getString(id);
    }

    boolean isSetupScreen() {
        return "start".equals(host.currentScreen) || "pair_parent".equals(host.currentScreen)
                || "setup_step3".equals(host.currentScreen) || "parent_lock_setup".equals(host.currentScreen)
                || "pair_master_password".equals(host.currentScreen)
                || "crash_log".equals(host.currentScreen);
    }

    void base(String title) {
        host.clearUiCallbacks();
        host.root = UiFactory.attachRoot(host);
        SharedPreferences p = host.getSharedPreferences("p", 0);
        boolean parentNav = showParentBottomNav();
        boolean setupDone = p.getBoolean("setupCompleted", false);
        boolean allowMenu = setupDone && !isSetupScreen();
        String displayTitle = (title != null && title.trim().length() > 0) ? title.trim() : "Parental-Link";
        boolean isRootScreen = DeviceStore.count(host) > 1
                ? ("home".equals(host.currentScreen) || "start".equals(host.currentScreen)
                          || "child".equals(host.currentScreen))
                : ("dashboard".equals(host.currentScreen) || "home".equals(host.currentScreen)
                          || "start".equals(host.currentScreen) || "child".equals(host.currentScreen));
        UiFactory.addTopBar(host, host.root, p,
                isRootScreen ? (allowMenu ? (parentNav ? null : v -> host.menuScreens.showUserMenu()) : null)
                             : null,
                isRootScreen ? null : v -> host.goDashboardFromTopBar(), displayTitle);
        addParentBottomBarIfNeeded(host.root, displayTitle);
        host.menuScreens.attachDashboardSwipe(host.root);
        host.log = tv("", 14);
    }

    void fixedBase(String title) {
        host.clearUiCallbacks();
        host.root = UiFactory.attachFixedRoot(host);
        SharedPreferences p = host.getSharedPreferences("p", 0);
        boolean parentNav = showParentBottomNav();
        boolean setupDone = p.getBoolean("setupCompleted", false);
        boolean allowMenu = setupDone && !isSetupScreen();
        String displayTitle = (title != null && title.trim().length() > 0) ? title.trim() : "Parental-Link";
        boolean isRootScreen = DeviceStore.count(host) > 1
                ? ("home".equals(host.currentScreen) || "start".equals(host.currentScreen)
                          || "child".equals(host.currentScreen))
                : ("dashboard".equals(host.currentScreen) || "home".equals(host.currentScreen)
                          || "start".equals(host.currentScreen) || "child".equals(host.currentScreen));
        UiFactory.addTopBar(host, host.root, p,
                isRootScreen ? (allowMenu ? (parentNav ? null : v -> host.menuScreens.showUserMenu()) : null)
                             : null,
                isRootScreen ? null : v -> host.goDashboardFromTopBar(), displayTitle);
        addParentBottomBarIfNeeded(host.root, displayTitle);
        host.menuScreens.attachDashboardSwipe(host.root);
        host.log = tv("", 14);
    }

    boolean showParentBottomNav() {
        try {
            return new SavedConnection(host).hasParentConnection() && host.unlockedThisRun;
        } catch (Exception e) {
            return false;
        }
    }

    void addParentBottomBarIfNeeded(LinearLayout contentRoot, String title) {
        try {
            if (!showParentBottomNav())
                return;
            View scroll = (View) contentRoot.getParent();
            if (!(scroll instanceof ScrollView))
                return;
            ViewGroup shell = (ViewGroup) scroll.getParent();
            if (shell == null || shell.findViewWithTag("parent_bottom_bar") != null)
                return;
            String active = bottomActionForScreen(title);
            LinearLayout bar = new LinearLayout(host);
            bar.setTag("parent_bottom_bar");
            bar.setOrientation(LinearLayout.HORIZONTAL);
            bar.setGravity(Gravity.CENTER);
            bar.setPadding(0, UiFactory.dp(host, 4), 0, UiFactory.dp(host, 4));
            bar.setBackgroundColor(UiFactory.bg(host));
            shell.addView(bar,
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, UiFactory.dp(host, 76)));
            bar.addView(parentBottomItem("ic_menu_dashboard", "Home", "dashboard", active),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
            bar.addView(parentBottomItem("ic_menu_device", "Devices", "devices", active),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
            bar.addView(parentBottomItem("ic_proto_chat", "Chat", "quick_chat", active),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
            bar.addView(parentBottomItem("ic_menu_logs", "Activity", "logs", active),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
            bar.addView(parentBottomItem("ic_proto_more", "Menu", "menu", active),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
        } catch (Exception ignored) {
        }
    }

    TextView parentBottomItem(String icon, String label, String action, String active) {
        TextView item = tv(label, 11);
        item.setGravity(Gravity.CENTER);
        item.setSingleLine(false);
        item.setIncludeFontPadding(false);
        item.setPadding(0, UiFactory.dp(host, 3), 0, 0);
        boolean selected = action.equals(active);
        item.setTextColor(selected ? UiFactory.blue() : UiFactory.mutedTextColor(host));
        try {
            android.graphics.drawable.Drawable d = host.getResources().getDrawable(
                    host.getResources().getIdentifier(icon, "drawable", host.getPackageName()));
            d.setTint(selected ? UiFactory.blue() : UiFactory.mutedTextColor(host));
            d.setBounds(0, 0, UiFactory.dp(host, 25), UiFactory.dp(host, 25));
            item.setCompoundDrawables(null, d, null, null);
            item.setCompoundDrawablePadding(UiFactory.dp(host, 3));
        } catch (Exception ignored) {
        }
        item.setOnClickListener(v -> {
            if ("menu".equals(action))
                host.menuScreens.showUserMenu();
            else if ("dashboard".equals(action)) {
                if (DeviceStore.count(host) > 1)
                    host.deviceHub.showHomeScreen();
                else
                    host.parentDashboard.showJavaDashboardPrototype();
            } else
                host.menuScreens.handleMenuAction(action);
        });
        return item;
    }

    String bottomActionForScreen(String title) {
        String t = title == null ? "" : title.toLowerCase(Locale.US);
        if (title == null || "dashboard".equals(host.currentScreen))
            return "dashboard";
        if (t.contains("device") || t.contains("pair") || t.contains("connection"))
            return "devices";
        if (t.contains("chat"))
            return "quick_chat";
        if (t.contains("log") || t.contains("activity"))
            return "logs";
        if ("devices".equals(host.currentScreen) || "device_edit".equals(host.currentScreen)
                || "pair_parent".equals(host.currentScreen) || "pairing_recovery".equals(host.currentScreen))
            return "devices";
        if ("quick_chat".equals(host.currentScreen))
            return "quick_chat";
        if ("logs".equals(host.currentScreen) || "command_history".equals(host.currentScreen))
            return "logs";
        return "";
    }
}
