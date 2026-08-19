package com.enigma.familylinklite.ui.screens;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.enigma.familylinklite.ui.UiFactory;

/**
 * Modern 3-Step Setup Guide & First-Run Wizard
 * Step 1: Role Selection (Parent / Child)
 * Step 2: Connection / Pairing (Radar discovery / QR / Code)
 * Step 3: Permissions Request (Role-dependent OS permissions)
 */
public final class SetupWizard {
    private SetupWizard() {}

    /**
     * Renders the 3-step progress indicator header
     */
    public static void renderStepHeader(Activity context, LinearLayout root, int currentStep, String stepTitle) {
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(0, UiFactory.dp(context, 4), 0, UiFactory.dp(context, 14));

        // Step pills row
        LinearLayout pillsRow = new LinearLayout(context);
        pillsRow.setOrientation(LinearLayout.HORIZONTAL);
        pillsRow.setGravity(Gravity.CENTER_VERTICAL);

        for (int i = 1; i <= 3; i++) {
            View pill = new View(context);
            boolean active = i <= currentStep;
            boolean current = i == currentStep;
            
            GradientDrawable g = new GradientDrawable();
            g.setColor(current ? Color.rgb(37, 99, 235) : (active ? Color.rgb(96, 165, 250) : Color.rgb(226, 232, 240)));
            g.setCornerRadius(UiFactory.dp(context, 4));
            pill.setBackground(g);

            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, UiFactory.dp(context, current ? 6 : 4), 1);
            plp.setMargins(UiFactory.dp(context, 2), 0, UiFactory.dp(context, 2), 0);
            pillsRow.addView(pill, plp);
        }
        header.addView(pillsRow);

        // Step text label
        LinearLayout labelRow = new LinearLayout(context);
        labelRow.setOrientation(LinearLayout.HORIZONTAL);
        labelRow.setGravity(Gravity.CENTER_VERTICAL);
        labelRow.setPadding(UiFactory.dp(context, 2), UiFactory.dp(context, 8), UiFactory.dp(context, 2), 0);

        TextView stepBadge = new TextView(context);
        stepBadge.setText("STEP " + currentStep + " OF 3");
        stepBadge.setTextSize(11);
        stepBadge.setTypeface(Typeface.DEFAULT_BOLD);
        stepBadge.setTextColor(Color.rgb(37, 99, 235));
        labelRow.addView(stepBadge, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        TextView title = new TextView(context);
        title.setText(stepTitle);
        title.setTextSize(12);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Color.rgb(100, 116, 139));
        labelRow.addView(title);

        header.addView(labelRow);
        root.addView(header);
    }

    /**
     * Renders Step 1: Role Selection Cards
     */
    public static void renderRoleSelection(Activity context, LinearLayout root, Runnable onChooseParent, Runnable onChooseChild, Runnable onShowCrashLog) {
        renderStepHeader(context, root, 1, "Choose Device Role");

        TextView mainTitle = UiFactory.text(context, "Welcome to Parental-Link", 24);
        mainTitle.setTypeface(Typeface.DEFAULT_BOLD);
        mainTitle.setTextColor(Color.rgb(15, 23, 42));
        mainTitle.setPadding(0, UiFactory.dp(context, 4), 0, UiFactory.dp(context, 2));
        root.addView(mainTitle);

        TextView subTitle = UiFactory.mutedText(context, "Select how this device will be used in your family setup.", 14);
        subTitle.setPadding(0, 0, 0, UiFactory.dp(context, 16));
        root.addView(subTitle);

        // Card 1: Parent Device
        LinearLayout parentCard = createRoleCard(
                context,
                "👨‍👩‍👧",
                "Parent Device",
                "Control & monitor child devices, set screen time limits, block apps, and send messages or alerts.",
                Color.rgb(239, 246, 255), // light blue bg
                Color.rgb(59, 130, 246),  // blue border/accent
                onChooseParent
        );
        root.addView(parentCard);

        // Card 2: Child Device
        LinearLayout childCard = createRoleCard(
                context,
                "📱",
                "Child Device",
                "Supervised tablet or phone with a clean child launcher, screen timeouts, app protection, and safe chat.",
                Color.rgb(240, 253, 244), // light green bg
                Color.rgb(34, 197, 94),   // green border/accent
                onChooseChild
        );
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.setMargins(0, UiFactory.dp(context, 14), 0, UiFactory.dp(context, 18));
        root.addView(childCard, clp);

        // Footer: Crash Log / Diagnostics
        if (onShowCrashLog != null) {
            Button crash = UiFactory.button(context, "Show crash log & diagnostics");
            crash.setTextSize(12);
            root.addView(crash);
            crash.setOnClickListener(v -> onShowCrashLog.run());
        }
    }

    private static LinearLayout createRoleCard(Activity context, String iconEmoji, String title, String desc, int bgColor, int accentColor, Runnable click) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(UiFactory.dp(context, 16), UiFactory.dp(context, 16), UiFactory.dp(context, 16), UiFactory.dp(context, 16));

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(UiFactory.dp(context, 16));
        bg.setStroke(UiFactory.dp(context, 2), accentColor);
        card.setBackground(bg);

        // Left Icon box
        TextView iconTv = new TextView(context);
        iconTv.setText(iconEmoji);
        iconTv.setTextSize(32);
        iconTv.setGravity(Gravity.CENTER);
        card.addView(iconTv, new LinearLayout.LayoutParams(UiFactory.dp(context, 52), UiFactory.dp(context, 52)));

        // Middle Text content
        LinearLayout textCol = new LinearLayout(context);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setPadding(UiFactory.dp(context, 14), 0, UiFactory.dp(context, 8), 0);

        TextView titleTv = UiFactory.text(context, title, 18);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleTv.setTextColor(Color.rgb(15, 23, 42));

        TextView descTv = UiFactory.mutedText(context, desc, 13);
        descTv.setPadding(0, UiFactory.dp(context, 3), 0, 0);

        textCol.addView(titleTv);
        textCol.addView(descTv);
        card.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        // Right Arrow
        TextView arrow = new TextView(context);
        arrow.setText("➔");
        arrow.setTextSize(20);
        arrow.setTypeface(Typeface.DEFAULT_BOLD);
        arrow.setTextColor(accentColor);
        card.addView(arrow);

        card.setOnClickListener(v -> click.run());
        return card;
    }

    /**
     * Renders a permission item row in Step 3
     */
    public static View createPermissionItem(Activity context, String title, String subtitle, boolean isGranted, boolean isRequired, Runnable onGrantClick) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(UiFactory.dp(context, 14), UiFactory.dp(context, 12), UiFactory.dp(context, 14), UiFactory.dp(context, 12));

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(isGranted ? Color.rgb(240, 253, 244) : Color.WHITE);
        bg.setCornerRadius(UiFactory.dp(context, 12));
        bg.setStroke(UiFactory.dp(context, 1), isGranted ? Color.rgb(187, 247, 208) : Color.rgb(226, 232, 240));
        row.setBackground(bg);

        // Status indicator dot / check
        TextView statusIcon = new TextView(context);
        statusIcon.setText(isGranted ? "✓" : "•");
        statusIcon.setTextSize(16);
        statusIcon.setTypeface(Typeface.DEFAULT_BOLD);
        statusIcon.setTextColor(isGranted ? Color.rgb(22, 163, 74) : Color.rgb(234, 88, 12));
        statusIcon.setGravity(Gravity.CENTER);
        row.addView(statusIcon, new LinearLayout.LayoutParams(UiFactory.dp(context, 24), UiFactory.dp(context, 24)));

        // Description col
        LinearLayout textCol = new LinearLayout(context);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setPadding(UiFactory.dp(context, 10), 0, UiFactory.dp(context, 10), 0);

        TextView titleTv = UiFactory.text(context, title + (isRequired ? " *" : ""), 15);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleTv.setTextColor(Color.rgb(15, 23, 42));

        TextView subTv = UiFactory.mutedText(context, subtitle, 12);
        subTv.setPadding(0, UiFactory.dp(context, 2), 0, 0);

        textCol.addView(titleTv);
        textCol.addView(subTv);
        row.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        // Action Button or Granted badge
        if (isGranted) {
            TextView grantedBadge = new TextView(context);
            grantedBadge.setText("Granted");
            grantedBadge.setTextSize(12);
            grantedBadge.setTypeface(Typeface.DEFAULT_BOLD);
            grantedBadge.setTextColor(Color.rgb(22, 163, 74));
            grantedBadge.setPadding(UiFactory.dp(context, 8), UiFactory.dp(context, 4), UiFactory.dp(context, 8), UiFactory.dp(context, 4));
            row.addView(grantedBadge);
        } else {
            Button grantBtn = UiFactory.primaryButton(context, "Grant");
            grantBtn.setTextSize(12);
            grantBtn.setPadding(UiFactory.dp(context, 14), 0, UiFactory.dp(context, 14), 0);
            grantBtn.setOnClickListener(v -> onGrantClick.run());
            row.addView(grantBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, UiFactory.dp(context, 38)));
        }

        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.setMargins(0, 0, 0, UiFactory.dp(context, 8));
        row.setLayoutParams(rlp);
        return row;
    }

    /**
     * Renders Step 3 for Child: Device Linked & Ready
     */
    public static void renderChildReadyStep(
            Activity context,
            LinearLayout root,
            String parentName,
            boolean allPermsGranted,
            Runnable onOpenLauncher
    ) {
        renderStepHeader(context, root, 3, "Setup Complete");

        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(UiFactory.dp(context, 20), UiFactory.dp(context, 24), UiFactory.dp(context, 20), UiFactory.dp(context, 24));

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(UiFactory.isDark(context) ? UiFactory.panel(context) : Color.WHITE);
        bg.setCornerRadius(UiFactory.dp(context, 16));
        bg.setStroke(UiFactory.dp(context, 1), UiFactory.isDark(context) ? UiFactory.border(context) : Color.rgb(226, 232, 240));
        card.setBackground(bg);

        TextView icon = new TextView(context);
        icon.setText("🎉");
        icon.setTextSize(48);
        icon.setGravity(Gravity.CENTER);
        card.addView(icon);

        TextView title = UiFactory.text(context, "Device is linked", 22);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, UiFactory.dp(context, 12), 0, UiFactory.dp(context, 4));
        card.addView(title);

        TextView sub = UiFactory.mutedText(context, "Successfully connected to " + (parentName != null && parentName.length() > 0 ? parentName : "Parent Control") + ".\nYour child launcher is ready to use.", 14);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, 0, 0, UiFactory.dp(context, 16));
        card.addView(sub);

        if (!allPermsGranted) {
            LinearLayout reminderBox = new LinearLayout(context);
            reminderBox.setOrientation(LinearLayout.HORIZONTAL);
            reminderBox.setGravity(Gravity.CENTER_VERTICAL);
            reminderBox.setPadding(UiFactory.dp(context, 12), UiFactory.dp(context, 10), UiFactory.dp(context, 12), UiFactory.dp(context, 10));
            
            GradientDrawable rbg = new GradientDrawable();
            rbg.setColor(UiFactory.isDark(context) ? Color.rgb(35, 45, 60) : Color.rgb(241, 245, 249));
            rbg.setCornerRadius(UiFactory.dp(context, 10));
            reminderBox.setBackground(rbg);

            TextView infoIcon = new TextView(context);
            infoIcon.setText("ℹ️");
            infoIcon.setTextSize(16);
            reminderBox.addView(infoIcon);

            TextView reminderText = UiFactory.mutedText(context, "You can configure or grant additional permissions anytime from Settings.", 12);
            reminderText.setPadding(UiFactory.dp(context, 8), 0, 0, 0);
            reminderBox.addView(reminderText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.setMargins(0, 0, 0, UiFactory.dp(context, 16));
            card.addView(reminderBox, rlp);
        }

        Button launchBtn = UiFactory.primaryButton(context, "Open Child Launcher 🚀");
        launchBtn.setTextSize(15);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiFactory.dp(context, 50));
        card.addView(launchBtn, blp);
        launchBtn.setOnClickListener(v -> onOpenLauncher.run());

        root.addView(card);
    }
}
