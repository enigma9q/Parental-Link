package com.enigma.familylinklite.ui.screens;

import android.app.Activity;
import android.widget.Button;
import android.widget.LinearLayout;
import com.enigma.familylinklite.ui.UiFactory;

/** Child-side requests that can be sent while a device is limited. */
public final class ChildRequestScreen {
    private ChildRequestScreen() {}

    public interface Actions {
        void request(String reason);
        void goBack();
    }

    public static void render(Activity context, LinearLayout root, Actions actions) {
        root.addView(UiFactory.text(context, "Send a request to your parent", 16));
        Button unlock = UiFactory.button(context, "Ask to unlock device\nRequest access now");
        Button minutes = UiFactory.button(context, "Ask for 5 more minutes\nRequest more time");
        Button free = UiFactory.button(context, "Ask for free use\nRequest free use today");
        Button back = UiFactory.button(context, "Back");
        root.addView(unlock);
        root.addView(minutes);
        root.addView(free);
        root.addView(back);
        unlock.setOnClickListener(v -> actions.request("unlock device"));
        minutes.setOnClickListener(v -> actions.request("5 more minutes"));
        free.setOnClickListener(v -> actions.request("free use"));
        back.setOnClickListener(v -> actions.goBack());
    }
}
