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

final class MediaControls {
    private final MainActivity host;

    MediaControls(MainActivity host) {
        this.host = host;
    }

    void showVolumeScreen() {
        host.activityViews.base("Volume & Sound");
        host.currentScreen = "media_volume";
        SharedPreferences p = host.getSharedPreferences("p", 0);
        boolean isMuted = p.getBoolean("parentMediaMuted", false);

        // Mute Action Card
        LinearLayout muteCard = host.familySettings.settingsCard("🔇 Mute Control");
        TextView muteStatus = UiFactory.mutedText(host,
                isMuted ? "⚠️ Media audio is currently muted on the child tablet."
                        : "✓ Media audio is currently active on the child tablet.",
                13);
        muteStatus.setPadding(0, 0, 0, UiFactory.dp(host, 8));
        muteCard.addView(muteStatus);

        Button muteBtn =
                UiFactory.primaryButton(host, isMuted ? "🔊 Unmute child media" : "🔇 Mute child media");
        if (isMuted)
            muteBtn.setBackground(UiFactory.actionShape(host, UiFactory.green(), 14, UiFactory.green()));
        else
            muteBtn.setBackground(UiFactory.actionShape(host, UiFactory.red(), 14, UiFactory.red()));
        muteCard.addView(muteBtn,
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiFactory.dp(host, 46)));
        muteBtn.setOnClickListener(v -> toggleMediaMuteFromVolume());
        host.root.addView(muteCard);

        // Current Volume Levels Card
        LinearLayout curCard = host.familySettings.settingsCard("🔊 Current Volume Levels");
        volumeControlRowInCard(curCard, "Media", "media", "current", UiFactory.textColor(host));
        volumeControlRowInCard(curCard, "Calls", "calls", "current", UiFactory.textColor(host));
        volumeControlRowInCard(
                curCard, "Notifications", "notifications", "current", UiFactory.textColor(host));
        host.root.addView(curCard);

        // Maximum Limit Caps Card
        LinearLayout limCard = host.familySettings.settingsCard("⛔ Maximum Volume Caps");
        TextView limHelp = UiFactory.mutedText(
                host, "Prevents the child from turning volume higher than this limit.", 12);
        limHelp.setPadding(0, 0, 0, UiFactory.dp(host, 6));
        limCard.addView(limHelp);
        volumeControlRowInCard(limCard, "Media Cap", "media", "limit", UiFactory.red());
        volumeControlRowInCard(limCard, "Calls Cap", "calls", "limit", UiFactory.red());
        volumeControlRowInCard(limCard, "Notifications Cap", "notifications", "limit", UiFactory.red());
        host.root.addView(limCard);

        host.root.addView(host.log);
    }

    void volumeControlRowInCard(LinearLayout parent, String label, String stream, String mode, int color) {
        SharedPreferences p = host.getSharedPreferences("p", 0);
        String key = "volume_" + mode + "_" + stream;
        String limitKey = "volume_limit_" + stream;
        String currentKey = "volume_current_" + stream;
        final int[] percent = {p.getInt(key, p.getInt("parentVolume", 50))};
        if ("current".equals(mode))
            percent[0] = Math.min(percent[0], p.getInt(limitKey, 100));
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, UiFactory.dp(host, 4), 0, UiFactory.dp(host, 4));
        LinearLayout labelBox = new LinearLayout(host);
        labelBox.setOrientation(LinearLayout.VERTICAL);
        labelBox.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = host.activityViews.tv(label, 13);
        name.setTextColor(color);
        TextView value = host.activityViews.tv(percent[0] + "%", 12);
        value.setTextColor(color);
        labelBox.addView(name);
        labelBox.addView(value);
        Button down = host.activityViews.btn("-");
        Button up = host.activityViews.btn("+");
        compactStepButton(down);
        compactStepButton(up);
        SeekBar bar = new SeekBar(host);
        bar.setMax("current".equals(mode) ? Math.max(0, p.getInt(limitKey, 100)) : 100);
        bar.setProgress(percent[0]);
        row.addView(labelBox, new LinearLayout.LayoutParams(UiFactory.dp(host, 104), UiFactory.dp(host, 50)));
        row.addView(down, new LinearLayout.LayoutParams(UiFactory.dp(host, 38), UiFactory.dp(host, 42)));
        row.addView(bar, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 42), 1));
        row.addView(up, new LinearLayout.LayoutParams(UiFactory.dp(host, 38), UiFactory.dp(host, 42)));
        parent.addView(row);
        Runnable send = () -> {
            int maxAllowed = "current".equals(mode) ? p.getInt(limitKey, 100) : 100;
            percent[0] = Math.max(0, Math.min(maxAllowed, percent[0]));
            SharedPreferences.Editor edit =
                    p.edit().putInt(key, percent[0]).putInt("parentVolume", percent[0]);
            if ("limit".equals(mode))
                edit.putInt(currentKey, Math.min(p.getInt(currentKey, percent[0]), percent[0]));
            edit.apply();
            value.setText(percent[0] + "%");
            bar.setMax("current".equals(mode) ? Math.max(0, p.getInt(limitKey, 100)) : 100);
            bar.setProgress(percent[0]);
            host.parentCommands.cmd(
                    "volume", stream + "|" + percent[0] + "|" + ("current".equals(mode) ? "current" : "set"));
        };
        down.setOnClickListener(v -> {
            percent[0] -= 5;
            send.run();
        });
        up.setOnClickListener(v -> {
            percent[0] += 5;
            send.run();
        });
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int progress, boolean fromUser) {
                int max = "current".equals(mode) ? p.getInt(limitKey, 100) : 100;
                percent[0] = Math.max(0, Math.min(max, progress));
                value.setText(percent[0] + "%");
            }
            public void onStartTrackingTouch(SeekBar s) {}
            public void onStopTrackingTouch(SeekBar s) {
                send.run();
            }
        });
    }

    void compactStepButton(Button b) {
        b.setPadding(0, 0, 0, 0);
        b.setMinWidth(0);
        b.setMinHeight(0);
        b.setTextSize(17);
    }

    void toggleMediaMuteFromVolume() {
        SharedPreferences p = host.getSharedPreferences("p", 0);
        boolean muted = p.getBoolean("parentMediaMuted", false);
        if (muted) {
            host.parentCommands.cmdWithCallback("volume",
                    "media|" + p.getInt("volume_current_media", 50) + "|unmute",
                    resp
                    -> {
                        p.edit().putBoolean("parentMediaMuted", false).apply();
                        host.toast("Media unmuted on child tablet");
                        showVolumeScreen();
                    },
                    err -> {
                        host.toast("Unmute failed");
                        host.out(err);
                    });
        } else {
            host.parentCommands.cmdWithCallback("volume", "media|0|mute",
                    resp
                    -> {
                        p.edit().putBoolean("parentMediaMuted", true).apply();
                        host.toast("Media muted on child tablet");
                        showVolumeScreen();
                    },
                    err -> {
                        host.toast("Mute failed");
                        host.out(err);
                    });
        }
    }

    void showTimeoutDialog() {
        showTimeoutPicker(false);
    }

    void showTimeoutPicker(boolean prototype) {
        final int[] minutes = {
                Math.max(1, host.getSharedPreferences("p", 0).getInt("lastTimeoutMinutes", 5))};
        LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(UiFactory.dp(host, 8), UiFactory.dp(host, 8), UiFactory.dp(host, 8), 0);
        TextView value = host.activityViews.tv("", 34);
        value.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        value.setGravity(Gravity.CENTER);
        EditText input = host.activityViews.oneLine("Minutes");
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setGravity(Gravity.CENTER);
        input.setText(String.valueOf(minutes[0]));
        LinearLayout quick = new LinearLayout(host);
        quick.setOrientation(LinearLayout.HORIZONTAL);
        Button minus10 = host.activityViews.btn("-10");
        Button minus5 = host.activityViews.btn("-5");
        Button plus5 = host.activityViews.btn("+5");
        Button plus10 = host.activityViews.btn("+10");
        quick.addView(minus10, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 46), 1));
        quick.addView(minus5, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 46), 1));
        quick.addView(plus5, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 46), 1));
        quick.addView(plus10, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 46), 1));
        box.addView(value,
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiFactory.dp(host, 58)));
        box.addView(input,
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiFactory.dp(host, 54)));
        box.addView(quick);
        Runnable refresh = () -> {
            if (minutes[0] < 1)
                minutes[0] = 1;
            if (minutes[0] > 240)
                minutes[0] = 240;
            value.setText(minutes[0] + " min");
            if (!input.getText().toString().equals(String.valueOf(minutes[0])))
                input.setText(String.valueOf(minutes[0]));
        };
        View.OnClickListener adjust = v -> {
            String raw = input.getText().toString().trim();
            try {
                if (raw.length() > 0)
                    minutes[0] = Integer.parseInt(raw);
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
                .setTitle("Start timeout")
                .setMessage("Choose how long the child device should stay in timeout.")
                .setView(box)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Start",
                        (d, w) -> {
                            String raw = input.getText().toString().trim();
                            try {
                                if (raw.length() > 0)
                                    minutes[0] = Integer.parseInt(raw);
                            } catch (Exception ignored) {
                            }
                            minutes[0] = Math.max(1, Math.min(240, minutes[0]));
                            host.getSharedPreferences("p", 0)
                                    .edit()
                                    .putInt("lastTimeoutMinutes", minutes[0])
                                    .apply();
                            String m = String.valueOf(minutes[0]);
                            host.parentCommands.cmdWithCallback("lock_timeout", m,
                                    resp
                                    -> {
                                        host.dashboardSync.setLocalTimeoutState(true);
                                        host.out(resp);
                                        if (prototype)
                                            host.parentDashboard.showJavaDashboardPrototype();
                                        else
                                            host.parentDashboard.showConnectedParent(false);
                                    },
                                    err -> { host.out(err); });
                        })
                .show();
    }
}
