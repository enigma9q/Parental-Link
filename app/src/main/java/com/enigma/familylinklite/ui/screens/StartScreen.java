package com.enigma.familylinklite.ui.screens;

import android.app.Activity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.enigma.familylinklite.ui.UiFactory;

/** Initial role-selection content for an unconfigured device. */
public final class StartScreen {
    private StartScreen() {}

    public interface Actions {
        void chooseParent();
        void chooseChild();
        void showCrashLog();
    }

    public static void render(Activity context, LinearLayout root, Actions actions) {
        root.addView(UiFactory.text(context, "Parental-Link", 28));
        root.addView(UiFactory.text(context, "Choose how this device will be used.", 16));

        Button parent = UiFactory.button(context, "Parent device");
        Button child = UiFactory.button(context, "Child device");
        Button crash = UiFactory.button(context, "Show crash log");
        root.addView(parent);
        root.addView(child);
        root.addView(crash);
        parent.setOnClickListener(v -> actions.chooseParent());
        child.setOnClickListener(v -> actions.chooseChild());
        crash.setOnClickListener(v -> actions.showCrashLog());
    }
}
