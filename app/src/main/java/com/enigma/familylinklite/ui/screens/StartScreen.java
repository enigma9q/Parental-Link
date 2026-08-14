package com.enigma.familylinklite.ui.screens;

import android.app.Activity;
import android.widget.LinearLayout;

/** Initial role-selection step in the guided setup wizard. */
public final class StartScreen {
    private StartScreen() {}

    public interface Actions {
        void chooseParent();
        void chooseChild();
        void showCrashLog();
    }

    public static void render(Activity context, LinearLayout root, Actions actions) {
        SetupWizard.renderRoleSelection(
                context,
                root,
                actions::chooseParent,
                actions::chooseChild,
                actions::showCrashLog
        );
    }
}
