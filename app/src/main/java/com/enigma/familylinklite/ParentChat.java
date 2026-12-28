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
import com.enigma.familylinklite.chat.ChatIcons;
import com.enigma.familylinklite.devices.ChildDevice;
import com.enigma.familylinklite.network.CommandClient;
import com.enigma.familylinklite.storage.ChatStore;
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

final class ParentChat {
    private final MainActivity host;

    ParentChat(MainActivity host) {
        this.host = host;
    }

    void showQuickChatScreen() {
        host.activityViews.fixedBase("Chat");
        host.currentScreen = "quick_chat";
        SharedPreferences p = host.getSharedPreferences("p", 0);
        String childName = p.getString("childNickname", "Child tablet");
        String childIcon = host.deviceHub.deviceIconEmoji(p.getString("childIcon", "\uD83D\uDCFA"));
        boolean hasPendingRequest = p.getBoolean("childUnlockRequestPending", false);

        // Fixed Top Header Card
        LinearLayout headerCard = new LinearLayout(host);
        headerCard.setOrientation(LinearLayout.HORIZONTAL);
        headerCard.setGravity(Gravity.CENTER_VERTICAL);
        headerCard.setPadding(
                UiFactory.dp(host, 12), UiFactory.dp(host, 8), UiFactory.dp(host, 12), UiFactory.dp(host, 8));
        headerCard.setBackground(UiFactory.rounded(host, UiFactory.panel(host), 12));

        TextView iconTv = host.activityViews.tv(childIcon, 24);
        iconTv.setPadding(0, 0, UiFactory.dp(host, 10), 0);
        headerCard.addView(iconTv);

        LinearLayout infoBox = new LinearLayout(host);
        infoBox.setOrientation(LinearLayout.VERTICAL);
        TextView nameTv = host.activityViews.tv(childName, 16);
        nameTv.setTypeface(Typeface.DEFAULT_BOLD);
        TextView statusTv = UiFactory.mutedText(host, "\u25CF Online", 12);
        statusTv.setTextColor(UiFactory.green());
        infoBox.addView(nameTv);
        infoBox.addView(statusTv);
        headerCard.addView(infoBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        // Pending notifications badge in header
        if (hasPendingRequest) {
            TextView notifBadge = host.activityViews.tv("\uD83D\uDD14 1", 12);
            notifBadge.setTypeface(Typeface.DEFAULT_BOLD);
            notifBadge.setTextColor(Color.WHITE);
            notifBadge.setBackground(
                    UiFactory.actionShape(host, Color.rgb(239, 68, 68), 10, Color.rgb(239, 68, 68)));
            notifBadge.setPadding(UiFactory.dp(host, 8), UiFactory.dp(host, 4), UiFactory.dp(host, 8),
                    UiFactory.dp(host, 4));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.setMargins(0, 0, UiFactory.dp(host, 6), 0);
            notifBadge.setLayoutParams(blp);
            notifBadge.setOnClickListener(v -> host.parentDashboard.showUnlockRequestScreen());
            headerCard.addView(notifBadge);
        }

        // 3-dot Chat Menu on right far side
        TextView menuBtn = host.activityViews.tv("\u22EE", 20);
        menuBtn.setGravity(Gravity.CENTER);
        menuBtn.setPadding(
                UiFactory.dp(host, 8), UiFactory.dp(host, 4), UiFactory.dp(host, 8), UiFactory.dp(host, 4));
        menuBtn.setOnClickListener(v -> showChatOptionsMenu());
        headerCard.addView(menuBtn);

        host.root.addView(headerCard);

        // Persistent notification banner directly below header with red outline
        if (hasPendingRequest) {
            LinearLayout alertBanner = new LinearLayout(host);
            alertBanner.setOrientation(LinearLayout.HORIZONTAL);
            alertBanner.setGravity(Gravity.CENTER_VERTICAL);
            alertBanner.setPadding(UiFactory.dp(host, 12), UiFactory.dp(host, 8), UiFactory.dp(host, 12),
                    UiFactory.dp(host, 8));
            alertBanner.setBackground(UiFactory.actionShape(host,
                    UiFactory.isDark(host) ? Color.argb(40, 239, 68, 68) : Color.argb(20, 239, 68, 68), 10,
                    Color.rgb(239, 68, 68)));
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            alp.setMargins(0, UiFactory.dp(host, 6), 0, 0);
            alertBanner.setLayoutParams(alp);

            TextView alertText = host.activityViews.tv("\u26A0\uFE0F " + childName + " requested unlock", 13);
            alertText.setTypeface(Typeface.DEFAULT_BOLD);
            alertText.setTextColor(Color.rgb(220, 38, 38));
            alertBanner.addView(
                    alertText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

            Button grantBtn = UiFactory.button(host, "Grant 15m");
            grantBtn.setOnClickListener(
                    v -> host.parentCommands.cmdWithCallback("enable_use", "chat_banner", resp -> {
                        host.parentDashboard.clearUnlockRequestLocal();
                        host.toast("Device enabled");
                        showQuickChatScreen();
                    }, err -> host.toast("Enable failed")));
            alertBanner.addView(grantBtn,
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, UiFactory.dp(host, 34)));

            host.root.addView(alertBanner);
        }

        // Chat messages scroll view (auto-scrolled to bottom)
        host.parentChatScroll = new ScrollView(host);
        host.parentChatScroll.setFillViewport(true);
        host.parentChatList = new LinearLayout(host);
        host.parentChatList.setOrientation(LinearLayout.VERTICAL);
        host.parentChatList.setPadding(0, UiFactory.dp(host, 8), 0, UiFactory.dp(host, 8));
        host.parentChatScroll.addView(host.parentChatList);
        host.root.addView(host.parentChatScroll,
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        // Mode Pill & Quick Presets Row
        LinearLayout presetsHeader = new LinearLayout(host);
        presetsHeader.setOrientation(LinearLayout.HORIZONTAL);
        presetsHeader.setGravity(Gravity.CENTER_VERTICAL);
        presetsHeader.setPadding(0, UiFactory.dp(host, 4), 0, UiFactory.dp(host, 4));

        Button modePill = host.activityViews.btn(parentChatDeliveryLabel(host.parentChatDeliveryMode));
        modePill.setTextSize(12);
        modePill.setPadding(UiFactory.dp(host, 10), 0, UiFactory.dp(host, 10), 0);
        modePill.setBackground(
                UiFactory.actionShape(host, UiFactory.panel2(host), 12, UiFactory.border(host)));
        modePill.setOnClickListener(v -> showChatDeliveryModeDialog(modePill));
        LinearLayout.LayoutParams mplp =
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, UiFactory.dp(host, 34));
        mplp.setMargins(0, 0, UiFactory.dp(host, 8), 0);
        presetsHeader.addView(modePill, mplp);

        HorizontalScrollView hScroll = new HorizontalScrollView(host);
        hScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout presetsBox = new LinearLayout(host);
        presetsBox.setOrientation(LinearLayout.HORIZONTAL);

        String[][] presets = {{"food", "\uD83C\uDF7D\uFE0F Come to eat"}, {"clock", "\u23F0 5 min left"},
                {"sleep", "\uD83D\uDECC Bedtime"}, {"phone", "\uD83D\uDCDE Call me"},
                {"tidy", "\uD83E\uDDF9 Tidy up"}, {"bath", "\uD83D\uDEC0 Bath time"},
                {"quiet", "\uD83E\uDD2B Quiet time"}, {"yes", "\uD83D\uDC4D Good job!"}};

        for (String[] preset : presets) {
            TextView chip = host.activityViews.tv(preset[1], 12);
            chip.setTextColor(UiFactory.textColor(host));
            chip.setBackground(
                    UiFactory.actionShape(host, UiFactory.panel(host), 14, UiFactory.border(host)));
            chip.setPadding(UiFactory.dp(host, 10), UiFactory.dp(host, 6), UiFactory.dp(host, 10),
                    UiFactory.dp(host, 6));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.setMargins(0, 0, UiFactory.dp(host, 6), 0);
            chip.setLayoutParams(clp);
            chip.setOnClickListener(v -> {
                String cleanText = preset[1].replaceFirst("^[^a-zA-Z0-9]+", "").trim();
                sendParentChatMessage(cleanText, preset[0]);
            });
            presetsBox.addView(chip);
        }
        hScroll.addView(presetsBox);
        presetsHeader.addView(
                hScroll, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        host.root.addView(presetsHeader);

        // Bottom text input box (sticky pinned at bottom)
        LinearLayout inputCard = new LinearLayout(host);
        inputCard.setOrientation(LinearLayout.HORIZONTAL);
        inputCard.setGravity(Gravity.CENTER_VERTICAL);
        inputCard.setPadding(
                UiFactory.dp(host, 10), UiFactory.dp(host, 6), UiFactory.dp(host, 10), UiFactory.dp(host, 6));
        inputCard.setBackground(
                UiFactory.actionShape(host, UiFactory.panel(host), 16, UiFactory.border(host)));

        host.parentChatInput = host.activityViews.oneLine("Type message to child...");
        host.parentChatInput.setBackgroundColor(Color.TRANSPARENT);
        host.parentChatInput.setTextColor(UiFactory.textColor(host));
        host.parentChatInput.setHintTextColor(UiFactory.mutedTextColor(host));
        inputCard.addView(host.parentChatInput,
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        Button sendBtn = UiFactory.primaryButton(host, "Send");
        sendBtn.setPadding(UiFactory.dp(host, 16), 0, UiFactory.dp(host, 16), 0);
        sendBtn.setOnClickListener(v -> {
            String msg = host.parentChatInput.getText().toString().trim();
            if (msg.length() == 0) {
                host.toast("Enter a message");
                return;
            }
            host.parentChatInput.setText("");
            sendParentChatMessage(msg, "chat");
        });
        inputCard.addView(sendBtn,
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, UiFactory.dp(host, 40)));

        host.root.addView(inputCard);

        renderParentChatHistory();
        syncChatStatusFromChildQuiet();
        startParentChatLivePoll();
    }

    void startParentChatLivePoll() {
        host.handler.removeCallbacks(host.chatLivePollRunnable);
        host.handler.postDelayed(host.chatLivePollRunnable, 1000L);
    }

    void renderParentChatHistory() {
        if (host.parentChatList == null)
            return;
        host.parentChatList.removeAllViews();
        ChildDevice activeDev = DeviceStore.getActiveDevice(host);
        String devId = activeDev != null ? activeDev.id : "";
        String[] rows = ChatStore.recentLines(host, devId, 40);
        if (rows.length == 0) {
            TextView empty = UiFactory.mutedText(
                    host, "No chat messages yet.\nSend a message or tap a quick phrase above.", 14);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, UiFactory.dp(host, 36), 0, UiFactory.dp(host, 36));
            host.parentChatList.addView(empty);
            return;
        }
        for (String line : rows) {
            host.parentChatList.addView(buildChatBubble(line));
        }
        if (host.parentChatScroll != null) {
            host.parentChatScroll.post(() -> host.parentChatScroll.fullScroll(View.FOCUS_DOWN));
        }
    }

    void showChatOptionsMenu() {
        String[] options = {"\uD83D\uDDD1\uFE0F Delete recent message", "\u274C Clear entire chat history"};
        ChildDevice activeDev = DeviceStore.getActiveDevice(host);
        String devId = activeDev != null ? activeDev.id : "";
        new AlertDialog.Builder(host)
                .setTitle("Chat options")
                .setItems(options,
                        (d, which) -> {
                            if (which == 0) {
                                ChatStore.deleteLastMessage(host, devId);
                                renderParentChatHistory();
                                host.toast("Recent message deleted");
                            } else {
                                ChatStore.clear(host, devId);
                                renderParentChatHistory();
                                host.toast("Chat history cleared");
                            }
                        })
                .show();
    }

    View buildChatBubble(String line) {
        ChatStore.Message msg = ChatStore.parse(line);
        boolean isChild = msg != null && "Child".equalsIgnoreCase(msg.sender);
        String stamp = msg != null ? msg.time : "--:--";
        String cleanMsg = msg != null ? msg.text : line;

        SharedPreferences p = host.getSharedPreferences("p", 0);
        ChildDevice activeDev = DeviceStore.getActiveDevice(host);
        String childName =
                activeDev != null ? activeDev.nickname : p.getString("childNickname", "Child tablet");
        String childIcon = host.deviceHub.deviceIconEmoji(
                activeDev != null ? activeDev.icon : p.getString("childIcon", "\uD83D\uDCFA"));

        LinearLayout wrap = new LinearLayout(host);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setGravity(isChild ? Gravity.LEFT : Gravity.RIGHT);
        wrap.setPadding(0, UiFactory.dp(host, 4), 0, UiFactory.dp(host, 4));

        TextView senderHeader = UiFactory.mutedText(host,
                isChild ? (childIcon + " " + childName + " \u2022 " + stamp) : ("You \u2022 " + stamp), 11);
        senderHeader.setPadding(UiFactory.dp(host, 6), 0, UiFactory.dp(host, 6), UiFactory.dp(host, 2));
        wrap.addView(senderHeader);

        LinearLayout bubble = new LinearLayout(host);
        bubble.setOrientation(LinearLayout.VERTICAL);
        bubble.setPadding(
                UiFactory.dp(host, 12), UiFactory.dp(host, 8), UiFactory.dp(host, 12), UiFactory.dp(host, 8));

        if (isChild) {
            bubble.setBackground(
                    UiFactory.actionShape(host, UiFactory.panel(host), 14, UiFactory.border(host)));
        } else {
            bubble.setBackground(UiFactory.actionShape(host, UiFactory.blue(), 14, UiFactory.blue()));
        }

        TextView textTv = host.activityViews.tv(cleanMsg, 14);
        textTv.setTextColor(isChild ? UiFactory.textColor(host) : Color.WHITE);
        bubble.addView(textTv);

        wrap.addView(bubble,
                new LinearLayout.LayoutParams(
                        (int) (host.getResources().getDisplayMetrics().widthPixels * 0.82f),
                        ViewGroup.LayoutParams.WRAP_CONTENT));
        return wrap;
    }

    String parentChatDeliveryLabel(int mode) {
        if (mode == 1)
            return "\uD83D\uDD14 Full Screen";
        if (mode == 2)
            return "\uD83D\uDED1 Lock Device";
        return "\uD83D\uDCAC Banner (5m)";
    }

    void showChatDeliveryModeDialog(Button modePill) {
        String[] options = {"\uD83D\uDCAC Small banner for 5 minutes (Recommended)",
                "\uD83D\uDD14 Full-screen attention overlay",
                "\uD83D\uDED1 Full-screen and block device until tomorrow"};
        new AlertDialog.Builder(host)
                .setTitle("Chat Delivery Mode")
                .setItems(options,
                        (d, which) -> {
                            host.parentChatDeliveryMode = which;
                            if (modePill != null)
                                modePill.setText(parentChatDeliveryLabel(host.parentChatDeliveryMode));
                        })
                .show();
    }

    void sendParentChatMessage(String text, String iconKey) {
        String mode = "banner";
        int minutes = 5;
        boolean block = false;
        if (host.parentChatDeliveryMode == 1) {
            mode = "full";
            minutes = 0;
        } else if (host.parentChatDeliveryMode == 2) {
            mode = "full";
            minutes = 0;
            block = true;
        }

        ChildDevice activeDev = DeviceStore.getActiveDevice(host);
        String devId = activeDev != null ? activeDev.id : "";
        ChatStore.append(host, devId, "Parent", text, "sent");
        renderParentChatHistory();

        String safeIcon = ChatIcons.cleanKey(iconKey);
        String safeText = text.replace("|", " ").trim();
        String payload =
                mode + "|" + safeIcon + "|" + safeText + "|" + minutes + "|" + (block ? "block" : "normal");
        String quickId = "chat_msg_" + System.currentTimeMillis();
        host.getSharedPreferences("p", 0)
                .edit()
                .putString("lastQuickCommandId", quickId)
                .putString("lastQuickCommandTitle", safeText)
                .putString("lastQuickPayload", payload)
                .putLong("quickChatFastPollUntil", System.currentTimeMillis() + 60000L)
                .apply();
        host.parentCommands.recordCommandStatus(quickId, "quick_chat", "Sending", "", payload);

        new CommandClient(host).send(host.childIp, host.key, "quick_chat", payload,
                resp
                -> {
                    host.parentCommands.recordCommandStatus(
                            quickId, "quick_chat", "Delivered", safeText, payload);
                    host.toast("Message delivered to child");
                    host.addLog("Activity", "Info", "Chat sent", safeText);
                    scheduleQuickChatAutoPoll();
                },
                err -> {
                    host.parentCommands.recordCommandStatus(quickId, "quick_chat", "Failed", err, payload);
                    host.toast("Chat delivery failed: " + err);
                    host.addLog("Commands", "Error", "Chat failed", err);
                });
    }

    void syncChatStatusFromChildQuiet() {
        if (host.childIp == null || host.childIp.length() == 0 || host.key == null)
            return;
        host.parentCommands.cmdWithCallback("chat_status", "",
                resp
                -> {
                    updateChatHistoryFromStatusResponse(resp);
                    if ("quick_chat".equals(host.currentScreen)) {
                        renderParentChatHistory();
                    }
                },
                err -> {});
    }

    void updateChatHistoryFromStatusResponse(String resp) {
        if (resp == null || resp.trim().length() == 0)
            return;
        ChildDevice activeDev = DeviceStore.getActiveDevice(host);
        String devId = activeDev != null ? activeDev.id : "";
        String[] lines = resp.split("\n");
        boolean inRecent = false;
        for (String line : lines) {
            line = line.trim();
            if (line.equals("Recent messages:")) {
                inRecent = true;
                continue;
            }
            if (inRecent && line.length() > 0) {
                ChatStore.Message msg = ChatStore.parse(line);
                if (msg != null && !"Parent".equalsIgnoreCase(msg.sender)) {
                    ChatStore.importLine(host, devId, line);
                }
            } else if (line.startsWith("Child action:")) {
                String action = line.substring(13).trim();
                ChatStore.append(host, devId, "Child", action, "quick_action");
            } else if (line.startsWith("Last child reply:")) {
                String reply = line.substring(17).trim();
                ChatStore.append(host, devId, "Child", reply, "reply");
            }
        }
    }

    void scheduleQuickChatAutoPoll() {
        long[] delays = {1500L, 3500L, 7000L, 15000L};
        for (long d : delays) {
            host.handler.postDelayed(() -> {
                if ("quick_chat".equals(host.currentScreen)) {
                    syncChatStatusFromChildQuiet();
                }
            }, d);
        }
    }

    void refreshQuickMessageStatus(TextView status) {
        host.parentCommands.cmdWithCallback("chat_status", "",
                resp
                -> {
                    if (status != null)
                        status.setText(resp);
                    updateQuickMessageStatusFromChild(resp);
                },
                err -> {
                    if (status != null)
                        status.setText(err);
                    host.out(err);
                });
    }

    void refreshQuickMessageStatusQuiet() {
        syncChatStatusFromChildQuiet();
    }

    void scheduleQuickMessageStatusPoll(TextView status) {
        scheduleQuickChatAutoPoll();
    }

    void updateQuickMessageStatusFromChild(String resp) {
        String compact = compactQuickMessageStatus(resp);
        if (compact.length() == 0)
            return;
        host.getSharedPreferences("p", 0).edit().putString("lastQuickChildStatus", compact).apply();
    }

    String compactQuickMessageStatus(String resp) {
        if (resp == null)
            return "";
        String line = "";
        for (String l : resp.split("\n")) {
            if (l.startsWith("Child action:")) {
                line = l.substring("Child action:".length()).trim();
                break;
            }
        }
        if (line.length() == 0)
            return "";
        int dash = line.indexOf(" - ");
        String action = dash >= 0 ? line.substring(dash + 3).trim() : line;
        int at = action.indexOf(" at ");
        if (at >= 0)
            action = action.substring(0, at).trim();
        String low = action.toLowerCase(java.util.Locale.US);
        if (low.startsWith("dismissed"))
            return "Dismissed";
        if (low.startsWith("snoozed"))
            return "Snoozed";
        if (low.startsWith("expired"))
            return "Expired";
        if (low.startsWith("asked parent"))
            return "Asked unlock";
        return action.length() > 0 ? action : "Updated";
    }

    String[] deviceIconChoices() {
        return new String[] {"\uD83D\uDCFA", "\uD83D\uDCF2", "\uD83D\uDC76", "\uD83D\uDC67", "\uD83D\uDC66",
                "\uD83E\uDDD2", "\uD83E\uDDD1", "\uD83C\uDF08", "\u2B50", "\uD83D\uDC99", "\uD83C\uDFAE",
                "\uD83D\uDCDA", "\uD83D\uDC31", "\uD83D\uDC36", "\uD83D\uDC3C", "\uD83E\uDD8A",
                "\uD83E\uDD84", "\uD83C\uDF4E", "\uD83C\uDF53", "\uD83C\uDF4C", "\uD83C\uDF49",
                "\uD83C\uDF4A"};
    }
}
