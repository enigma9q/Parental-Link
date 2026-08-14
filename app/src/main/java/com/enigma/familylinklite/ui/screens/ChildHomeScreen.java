package com.enigma.familylinklite.ui.screens;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.enigma.familylinklite.R;
import com.enigma.familylinklite.ui.UiFactory;

public final class ChildHomeScreen {
    private ChildHomeScreen() {}

    public static class PairViews {
        public TextView code;
        public TextView countdown;
        public android.widget.ProgressBar expiry;
        public ImageView qr;
    }

    public static PairViews render(
            Activity activity,
            LinearLayout root,
            boolean connected,
            boolean showPairingDetails,
            String parentName,
            boolean permissionsOk,
            View.OnClickListener restartServer,
            View.OnClickListener unlockSettings,
            View.OnClickListener showHidePairing,
            View.OnClickListener sendAudio,
            View.OnClickListener callParent,
            boolean chatUnread,
            View.OnClickListener askParent,
            View.OnClickListener openLanguage,
            View.OnClickListener openHelp,
            View.OnClickListener openMenu,
            String childIcon,
            View.OnClickListener changeIcon
    ) {
        PairViews pairViews = new PairViews();

        if (connected) {
            LinearLayout statusCard = card(activity);
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);

            FrameLayout avatarWrap = new FrameLayout(activity);
            TextView avatar = UiFactory.text(activity, childIcon == null || childIcon.length() == 0 ? "\uD83D\uDCFA" : childIcon, 32);
            avatar.setGravity(Gravity.CENTER);
            android.graphics.drawable.GradientDrawable av = new android.graphics.drawable.GradientDrawable();
            av.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            av.setColor(UiFactory.isDark(activity) ? Color.rgb(37, 54, 76) : Color.rgb(212, 230, 255));
            avatar.setBackground(av);
            avatarWrap.addView(avatar, new FrameLayout.LayoutParams(UiFactory.dp(activity, 68), UiFactory.dp(activity, 68), Gravity.CENTER));

            TextView edit = UiFactory.text(activity, "\u270E", 13);
            edit.setGravity(Gravity.CENTER);
            edit.setTextColor(Color.WHITE);
            edit.setTypeface(Typeface.DEFAULT_BOLD);
            edit.setBackground(UiFactory.rounded(activity, UiFactory.blue(), 12));
            FrameLayout.LayoutParams editLp = new FrameLayout.LayoutParams(UiFactory.dp(activity, 24), UiFactory.dp(activity, 24), Gravity.RIGHT | Gravity.BOTTOM);
            editLp.setMargins(0, 0, UiFactory.dp(activity, 2), UiFactory.dp(activity, 2));
            avatarWrap.addView(edit, editLp);
            avatarWrap.setOnClickListener(changeIcon);
            row.addView(avatarWrap, new LinearLayout.LayoutParams(UiFactory.dp(activity, 74), UiFactory.dp(activity, 74)));

            LinearLayout info = new LinearLayout(activity);
            info.setOrientation(LinearLayout.VERTICAL);
            info.setPadding(UiFactory.dp(activity, 12), 0, 0, 0);

            TextView title = UiFactory.text(activity, "Child tablet", 20);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            info.addView(title);

            info.addView(UiFactory.mutedText(activity, "Connected to " + parentName, 13));

            TextView status = UiFactory.text(activity, permissionsOk ? "\u25CF Supervision active" : "\u26A0 Permissions need review", 14);
            status.setTextColor(permissionsOk ? UiFactory.green() : UiFactory.red());
            status.setTypeface(Typeface.DEFAULT_BOLD);
            status.setPadding(0, UiFactory.dp(activity, 2), 0, 0);
            info.addView(status);

            row.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            statusCard.addView(row);
            root.addView(statusCard);
        }

        if (connected) {
            GridLayout quick = new GridLayout(activity);
            quick.setColumnCount(4);
            quick.setPadding(0, UiFactory.dp(activity, 10), 0, UiFactory.dp(activity, 8));
            String[] icons = new String[]{"ic_proto_bell", chatUnread ? "ic_proto_bell" : "ic_proto_chat", "ic_menu_settings", "ic_proto_more"};
            String[] labels = new String[]{"Ask", "Chat", "Options", "Menu"};
            View.OnClickListener[] listeners = new View.OnClickListener[]{askParent, callParent, unlockSettings, openMenu};
            for (int i = 0; i < labels.length; i++) {
                final View.OnClickListener listener = listeners[i];
                if (listener == null) continue;
                LinearLayout tile = actionTile(activity, icons[i], labels[i]);
                GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
                lp.width = 0;
                lp.height = UiFactory.dp(activity, 82);
                lp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
                lp.setMargins(UiFactory.dp(activity, 3), UiFactory.dp(activity, 4), UiFactory.dp(activity, 3), UiFactory.dp(activity, 4));
                quick.addView(tile, lp);
                tile.setOnClickListener(listener);
            }
            root.addView(quick);
        }

        if (!connected || showPairingDetails) {
            LinearLayout pairing = card(activity);
            pairing.setPadding(UiFactory.dp(activity, 16), UiFactory.dp(activity, 16), UiFactory.dp(activity, 16), UiFactory.dp(activity, 16));

            LinearLayout header = new LinearLayout(activity);
            header.setOrientation(LinearLayout.HORIZONTAL);
            header.setGravity(Gravity.CENTER_VERTICAL);
            TextView pairTitle = UiFactory.text(activity, connected ? "Pairing details" : "Pair this device", 18);
            pairTitle.setTypeface(Typeface.DEFAULT_BOLD);
            header.addView(pairTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

            TextView readyBadge = UiFactory.text(activity, "\u25CF Ready to pair", 12);
            readyBadge.setTextColor(UiFactory.green());
            readyBadge.setTypeface(Typeface.DEFAULT_BOLD);
            readyBadge.setPadding(UiFactory.dp(activity, 8), UiFactory.dp(activity, 3), UiFactory.dp(activity, 8), UiFactory.dp(activity, 3));
            readyBadge.setBackground(UiFactory.rounded(activity, UiFactory.isDark(activity) ? Color.rgb(20, 45, 28) : Color.rgb(230, 248, 235), 10));
            header.addView(readyBadge);
            pairing.addView(header);

            pairViews.code = UiFactory.text(activity, "--- ---", 36);
            pairViews.code.setGravity(Gravity.CENTER);
            pairViews.code.setTypeface(Typeface.DEFAULT_BOLD);
            pairViews.code.setTextColor(UiFactory.blue());
            pairViews.code.setPadding(0, UiFactory.dp(activity, 12), 0, UiFactory.dp(activity, 4));
            pairing.addView(pairViews.code);

            pairViews.countdown = UiFactory.mutedText(activity, "IP: -- \u2022 Code refreshes in --", 13);
            pairViews.countdown.setGravity(Gravity.CENTER);
            pairViews.countdown.setPadding(0, 0, 0, UiFactory.dp(activity, 6));
            pairing.addView(pairViews.countdown);

            pairViews.expiry = new android.widget.ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
            pairViews.expiry.setMax(300);
            pairing.addView(pairViews.expiry, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiFactory.dp(activity, 6)));

            pairViews.qr = new ImageView(activity);
            pairViews.qr.setAdjustViewBounds(true);
            int qrSize = isWide(activity) ? 180 : 210;
            LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(UiFactory.dp(activity, qrSize), UiFactory.dp(activity, qrSize));
            qlp.gravity = Gravity.CENTER_HORIZONTAL;
            qlp.setMargins(0, UiFactory.dp(activity, 10), 0, UiFactory.dp(activity, 10));
            pairing.addView(pairViews.qr, qlp);

            TextView helpText = UiFactory.mutedText(activity, connected ? "Pairing details are normally hidden after initial setup." : "On your parent phone: open Parental-Link, tap Pair child device, and enter the code above or scan the QR.", 12);
            helpText.setGravity(Gravity.CENTER);
            helpText.setPadding(UiFactory.dp(activity, 6), 0, UiFactory.dp(activity, 6), 0);
            pairing.addView(helpText);
            root.addView(pairing);
        }

        return pairViews;
    }

    private static LinearLayout actionTile(Activity activity, String icon, String label) {
        LinearLayout tile = new LinearLayout(activity);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setPadding(UiFactory.dp(activity, 2), UiFactory.dp(activity, 6), UiFactory.dp(activity, 2), UiFactory.dp(activity, 6));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(UiFactory.isDark(activity) ? UiFactory.panel(activity) : Color.WHITE);
        bg.setCornerRadius(UiFactory.dp(activity, 12));
        bg.setStroke(UiFactory.dp(activity, 1), UiFactory.border(activity));
        tile.setBackground(bg);

        ImageView iconView = new ImageView(activity);
        int res = activity.getResources().getIdentifier(icon, "drawable", activity.getPackageName());
        iconView.setImageResource(res != 0 ? res : R.drawable.ic_proto_question);
        iconView.setColorFilter(UiFactory.blue());
        iconView.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        iconView.setPadding(0, UiFactory.dp(activity, 2), 0, UiFactory.dp(activity, 2));

        TextView labelView = UiFactory.text(activity, label, 12);
        labelView.setGravity(Gravity.CENTER);
        labelView.setSingleLine(true);
        labelView.setIncludeFontPadding(false);

        tile.addView(iconView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiFactory.dp(activity, 32)));
        tile.addView(labelView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return tile;
    }

    private static LinearLayout card(Activity activity) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(UiFactory.dp(activity, 14), UiFactory.dp(activity, 14), UiFactory.dp(activity, 14), UiFactory.dp(activity, 14));
        card.setBackground(UiFactory.rounded(activity, UiFactory.isDark(activity) ? UiFactory.panel(activity) : UiFactory.panel2(activity), 14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(isWide(activity) ? UiFactory.dp(activity, 420) : ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, UiFactory.dp(activity, 10), 0, UiFactory.dp(activity, 4));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        card.setLayoutParams(lp);
        return card;
    }

    private static boolean isWide(Activity activity) {
        return activity.getResources().getConfiguration().screenWidthDp >= 600;
    }
}
