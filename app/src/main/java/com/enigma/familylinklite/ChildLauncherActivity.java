package com.enigma.familylinklite;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.admin.DevicePolicyManager;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.DragEvent;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import com.enigma.familylinklite.chat.ChildChatActivity;
import com.enigma.familylinklite.ui.UiFactory;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class ChildLauncherActivity extends Activity {
    private PackageManager packageManager;
    private ArrayList<AppItem> allApps = new ArrayList<>();
    private ArrayList<AppItem> displayedDrawerApps = new ArrayList<>();

    private FrameLayout rootFrame;
    private LinearLayout desktopLayer;
    private LinearLayout drawerLayer;

    // Desktop elements
    private TextView desktopTimeView;
    private TextView desktopDateView;
    private TextView desktopStatusLabel;
    private TextView desktopIconView;
    private LinearLayout desktopStatusContainer;
    private TextView desktopStatusBadge;
    private LinearLayout desktopRemoveBar;
    private GridLayout desktopAppsGrid;
    private LinearLayout desktopDockCard;
    private ScrollView desktopScrollView;

    // Drawer elements
    private TextView drawerTimeView;
    private TextView drawerDateView;
    private TextView drawerStatusLabel;
    private TextView drawerIconView;
    private EditText drawerSearchInput;
    private GridLayout drawerAppsGrid;
    private ScrollView drawerScrollView;

    private boolean isDrawerOpen = false;
    private GestureDetector desktopGestureDetector;
    private GestureDetector drawerGestureDetector;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        packageManager = getPackageManager();

        // Support system wallpaper / transparency for the Desktop
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER);
        getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));

        initGestureDetectors();
        buildDualLauncherUI();
    }

    private void initGestureDetectors() {
        desktopGestureDetector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float velocityX, float velocityY) {
                if (e1 != null && e2 != null && (e1.getY() - e2.getY() > 120) && Math.abs(velocityY) > 200) {
                    openAppDrawer();
                    return true;
                }
                return false;
            }
        });

        drawerGestureDetector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float velocityX, float velocityY) {
                if (e1 != null && e2 != null && (e2.getY() - e1.getY() > 120) && Math.abs(velocityY) > 200) {
                    closeAppDrawer();
                    return true;
                }
                return false;
            }
        });
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (isDrawerOpen) {
            closeAppDrawer();
        }
        refreshLauncher();
    }

    @Override
    protected void onResume() {
        super.onResume();
        checkActiveLockAndRegainControl();
        tryStartLockTaskIfAllowed();
        updateClockAndStatus();
        refreshLauncher();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            checkActiveLockAndRegainControl();
        }
    }

    private void checkActiveLockAndRegainControl() {
        long lockUntil = getSharedPreferences("rules", 0).getLong("lock_until", 0);
        if (lockUntil > System.currentTimeMillis()) {
            String mode = getSharedPreferences("rules", 0).getString("lock_mode", "");
            String title = "Device disabled";
            String text = "This tablet is currently disabled or in timeout by your parent.";
            if ("timeout".equals(mode)) {
                title = "Timeout active";
                text = "This tablet is in timeout by your parent.";
            } else if ("bedtime".equals(mode)) {
                title = "Bedtime mode";
                text = "Bedtime mode is active.";
            }
            Intent attention = new Intent(this, AttentionActivity.class);
            attention.putExtra("title", title);
            attention.putExtra("text", text);
            attention.putExtra("blocking", true);
            attention.putExtra("reason", "limitation");
            attention.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            startActivity(attention);
        }
    }

    @Override
    public void onBackPressed() {
        if (isDrawerOpen) {
            closeAppDrawer();
        } else {
            // In launcher mode, home/back remains on desktop
        }
    }

    private void buildDualLauncherUI() {
        rootFrame = new FrameLayout(this);
        rootFrame.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 1. Transparent Desktop Layer
        desktopLayer = buildDesktopView();
        rootFrame.addView(desktopLayer, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 2. Light App Drawer Layer (Initially GONE)
        drawerLayer = buildDrawerView();
        drawerLayer.setVisibility(View.GONE);
        rootFrame.addView(drawerLayer, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT_WATCH) {
            rootFrame.setOnApplyWindowInsetsListener((v, insets) -> {
                int bottom = insets.getSystemWindowInsetBottom();
                int top = insets.getSystemWindowInsetTop();
                if (desktopDockCard != null) {
                    LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) desktopDockCard.getLayoutParams();
                    if (lp != null) {
                        lp.bottomMargin = bottom + UiFactory.dp(ChildLauncherActivity.this, 8);
                        desktopDockCard.setLayoutParams(lp);
                    }
                }
                if (desktopLayer != null) {
                    desktopLayer.setPadding(UiFactory.dp(ChildLauncherActivity.this, 16),
                            top + UiFactory.dp(ChildLauncherActivity.this, 18),
                            UiFactory.dp(ChildLauncherActivity.this, 16),
                            UiFactory.dp(ChildLauncherActivity.this, 8));
                }
                if (drawerLayer != null) {
                    drawerLayer.setPadding(UiFactory.dp(ChildLauncherActivity.this, 16),
                            top + UiFactory.dp(ChildLauncherActivity.this, 18),
                            UiFactory.dp(ChildLauncherActivity.this, 16),
                            bottom + UiFactory.dp(ChildLauncherActivity.this, 8));
                }
                return insets;
            });
        }

        setContentView(rootFrame);
    }

    // ==========================================
    // 1. DESKTOP (HOME) LAYER
    // ==========================================
    private LinearLayout buildDesktopView() {
        LinearLayout desktop = new LinearLayout(this);
        desktop.setOrientation(LinearLayout.VERTICAL);
        desktop.setBackgroundColor(Color.TRANSPARENT);
        desktop.setPadding(UiFactory.dp(this, 16), UiFactory.dp(this, 28), UiFactory.dp(this, 16), UiFactory.dp(this, 12));

        desktop.setOnTouchListener((v, event) -> desktopGestureDetector.onTouchEvent(event));

        // Desktop Clock: Big time in middle, small date below, no icon/status widgets
        LinearLayout headerCard = new LinearLayout(this);
        headerCard.setOrientation(LinearLayout.VERTICAL);
        headerCard.setGravity(Gravity.CENTER);
        headerCard.setPadding(UiFactory.dp(this, 20), UiFactory.dp(this, 16), UiFactory.dp(this, 20), UiFactory.dp(this, 16));
        headerCard.setBackground(translucentCardShape(22, Color.argb(170, 255, 255, 255), Color.argb(80, 255, 255, 255)));

        desktopTimeView = new TextView(this);
        desktopTimeView.setTextSize(46);
        desktopTimeView.setTypeface(Typeface.DEFAULT_BOLD);
        desktopTimeView.setTextColor(Color.rgb(15, 23, 42));
        desktopTimeView.setGravity(Gravity.CENTER);
        desktopTimeView.setIncludeFontPadding(false);

        desktopDateView = new TextView(this);
        desktopDateView.setTextSize(14);
        desktopDateView.setTextColor(Color.rgb(71, 85, 105));
        desktopDateView.setGravity(Gravity.CENTER);
        desktopDateView.setPadding(0, UiFactory.dp(this, 4), 0, 0);

        headerCard.addView(desktopTimeView);
        headerCard.addView(desktopDateView);

        desktop.addView(headerCard);

        // Remove Drop Bar (Appears when dragging an app)
        desktopRemoveBar = new LinearLayout(this);
        desktopRemoveBar.setOrientation(LinearLayout.HORIZONTAL);
        desktopRemoveBar.setGravity(Gravity.CENTER);
        desktopRemoveBar.setPadding(UiFactory.dp(this, 14), UiFactory.dp(this, 8), UiFactory.dp(this, 14), UiFactory.dp(this, 8));
        desktopRemoveBar.setBackground(lightCardShape(16, Color.argb(230, 239, 68, 68), Color.rgb(220, 38, 38)));
        desktopRemoveBar.setVisibility(View.GONE);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.setMargins(0, UiFactory.dp(this, 8), 0, 0);
        desktopRemoveBar.setLayoutParams(rlp);

        TextView trashIcon = new TextView(this);
        trashIcon.setText("\uD83D\uDDD1\uFE0F  Drop here to remove from Home Screen");
        trashIcon.setTextColor(Color.WHITE);
        trashIcon.setTextSize(13);
        trashIcon.setTypeface(Typeface.DEFAULT_BOLD);
        trashIcon.setGravity(Gravity.CENTER);
        desktopRemoveBar.addView(trashIcon);

        desktopRemoveBar.setOnDragListener((v, event) -> {
            switch (event.getAction()) {
                case DragEvent.ACTION_DRAG_STARTED:
                    return true;
                case DragEvent.ACTION_DRAG_ENTERED:
                    desktopRemoveBar.setScaleX(1.03f);
                    desktopRemoveBar.setScaleY(1.03f);
                    return true;
                case DragEvent.ACTION_DRAG_EXITED:
                    desktopRemoveBar.setScaleX(1.0f);
                    desktopRemoveBar.setScaleY(1.0f);
                    return true;
                case DragEvent.ACTION_DROP:
                    int fromIndex = -1;
                    if (event.getLocalState() instanceof Integer) {
                        fromIndex = (Integer) event.getLocalState();
                    } else if (event.getClipData() != null && event.getClipData().getItemCount() > 0) {
                        try {
                            fromIndex = Integer.parseInt(event.getClipData().getItemAt(0).getText().toString());
                        } catch (Exception ignored) {}
                    }
                    if (fromIndex >= 0) {
                        removeDesktopAppAtCell(fromIndex);
                    }
                    return true;
                case DragEvent.ACTION_DRAG_ENDED:
                    desktopRemoveBar.setVisibility(View.GONE);
                    desktopRemoveBar.setScaleX(1.0f);
                    desktopRemoveBar.setScaleY(1.0f);
                    return true;
            }
            return false;
        });

        desktop.addView(desktopRemoveBar);

        // Apps Grid in Desktop (Pinned Apps)
        desktopScrollView = new ScrollView(this);
        desktopScrollView.setVerticalScrollBarEnabled(false);
        desktopScrollView.setOnTouchListener((v, event) -> desktopGestureDetector.onTouchEvent(event));

        desktopAppsGrid = new GridLayout(this);
        desktopAppsGrid.setColumnCount(isWideLandscape() ? 6 : 4);
        desktopAppsGrid.setPadding(0, UiFactory.dp(this, 12), 0, UiFactory.dp(this, 12));
        desktopScrollView.addView(desktopAppsGrid, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        desktop.addView(desktopScrollView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        // Bottom Floating Dock with Theme-Aware Glassmorphism
        boolean isDark = (getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        int dockBg = isDark ? Color.argb(175, 15, 23, 42) : Color.argb(195, 255, 255, 255);
        int dockBorder = isDark ? Color.argb(90, 71, 85, 105) : Color.argb(120, 255, 255, 255);

        desktopDockCard = new LinearLayout(this);
        desktopDockCard.setOrientation(LinearLayout.HORIZONTAL);
        desktopDockCard.setGravity(Gravity.CENTER_VERTICAL);
        desktopDockCard.setPadding(UiFactory.dp(this, 10), UiFactory.dp(this, 8), UiFactory.dp(this, 10), UiFactory.dp(this, 8));
        desktopDockCard.setBackground(translucentCardShape(22, dockBg, dockBorder));

        desktop.addView(desktopDockCard, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        return desktop;
    }

    // ==========================================
    // 2. APP DRAWER (OVERLAY) LAYER
    // ==========================================
    private LinearLayout buildDrawerView() {
        LinearLayout drawer = new LinearLayout(this);
        drawer.setOrientation(LinearLayout.VERTICAL);
        drawer.setBackgroundColor(Color.argb(248, 248, 250, 252));
        drawer.setPadding(UiFactory.dp(this, 16), UiFactory.dp(this, 28), UiFactory.dp(this, 16), UiFactory.dp(this, 12));

        drawer.setOnTouchListener((v, event) -> drawerGestureDetector.onTouchEvent(event));

        // Top Drawer Header Card (Clock + Device Name & Parent Status + Avatar)
        LinearLayout headerCard = new LinearLayout(this);
        headerCard.setOrientation(LinearLayout.VERTICAL);
        headerCard.setPadding(UiFactory.dp(this, 16), UiFactory.dp(this, 12), UiFactory.dp(this, 16), UiFactory.dp(this, 12));
        headerCard.setBackground(lightCardShape(18, Color.WHITE, Color.rgb(226, 232, 240)));

        LinearLayout clockRow = new LinearLayout(this);
        clockRow.setOrientation(LinearLayout.HORIZONTAL);
        clockRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout clockCol = new LinearLayout(this);
        clockCol.setOrientation(LinearLayout.VERTICAL);

        drawerTimeView = new TextView(this);
        drawerTimeView.setTextSize(26);
        drawerTimeView.setTypeface(Typeface.DEFAULT_BOLD);
        drawerTimeView.setTextColor(Color.rgb(15, 23, 42));
        drawerTimeView.setIncludeFontPadding(false);

        drawerDateView = new TextView(this);
        drawerDateView.setTextSize(12);
        drawerDateView.setTextColor(Color.rgb(100, 116, 139));
        drawerDateView.setPadding(0, UiFactory.dp(this, 2), 0, 0);

        clockCol.addView(drawerTimeView);
        clockCol.addView(drawerDateView);
        clockRow.addView(clockCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        // Label with device name and status of connection with parent
        LinearLayout centerStatus = new LinearLayout(this);
        centerStatus.setOrientation(LinearLayout.VERTICAL);
        centerStatus.setGravity(Gravity.CENTER);
        centerStatus.setPadding(UiFactory.dp(this, 6), 0, UiFactory.dp(this, 6), 0);

        drawerStatusLabel = new TextView(this);
        drawerStatusLabel.setTextSize(12);
        drawerStatusLabel.setTypeface(Typeface.DEFAULT_BOLD);
        drawerStatusLabel.setTextColor(Color.rgb(30, 41, 59));
        drawerStatusLabel.setGravity(Gravity.CENTER);
        drawerStatusLabel.setSingleLine(true);
        centerStatus.addView(drawerStatusLabel);
        clockRow.addView(centerStatus, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.4f));

        drawerIconView = new TextView(this);
        drawerIconView.setTextSize(22);
        drawerIconView.setGravity(Gravity.CENTER);
        drawerIconView.setBackground(lightCardShape(14, Color.rgb(241, 245, 249), Color.rgb(203, 213, 225)));
        clockRow.addView(drawerIconView, new LinearLayout.LayoutParams(UiFactory.dp(this, 44), UiFactory.dp(this, 44)));

        headerCard.addView(clockRow);
        drawer.addView(headerCard);

        // Search Bar with Close Drawer Button
        LinearLayout searchRow = new LinearLayout(this);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        searchRow.setPadding(0, UiFactory.dp(this, 8), 0, UiFactory.dp(this, 6));

        LinearLayout searchCard = new LinearLayout(this);
        searchCard.setOrientation(LinearLayout.HORIZONTAL);
        searchCard.setGravity(Gravity.CENTER_VERTICAL);
        searchCard.setPadding(UiFactory.dp(this, 12), UiFactory.dp(this, 4), UiFactory.dp(this, 12), UiFactory.dp(this, 4));
        searchCard.setBackground(lightCardShape(14, Color.WHITE, Color.rgb(226, 232, 240)));

        TextView searchIcon = new TextView(this);
        searchIcon.setText("\uD83D\uDD0D");
        searchIcon.setTextSize(14);
        searchIcon.setPadding(0, 0, UiFactory.dp(this, 8), 0);
        searchCard.addView(searchIcon);

        drawerSearchInput = new EditText(this);
        drawerSearchInput.setHint("Search all apps...");
        drawerSearchInput.setHintTextColor(Color.rgb(148, 163, 184));
        drawerSearchInput.setTextColor(Color.rgb(15, 23, 42));
        drawerSearchInput.setTextSize(14);
        drawerSearchInput.setBackgroundColor(Color.TRANSPARENT);
        drawerSearchInput.setSingleLine(true);
        drawerSearchInput.setPadding(0, UiFactory.dp(this, 6), 0, UiFactory.dp(this, 6));
        drawerSearchInput.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                filterDrawerApps(s.toString());
            }
            public void afterTextChanged(Editable s) {}
        });
        searchCard.addView(drawerSearchInput, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        searchRow.addView(searchCard, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        // Close Drawer Button
        TextView closeBtn = new TextView(this);
        closeBtn.setText("\u2715");
        closeBtn.setTextSize(16);
        closeBtn.setTextColor(Color.rgb(100, 116, 139));
        closeBtn.setGravity(Gravity.CENTER);
        closeBtn.setBackground(lightCardShape(12, Color.WHITE, Color.rgb(226, 232, 240)));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(UiFactory.dp(this, 38), UiFactory.dp(this, 38));
        clp.setMargins(UiFactory.dp(this, 8), 0, 0, 0);
        closeBtn.setLayoutParams(clp);
        closeBtn.setOnClickListener(v -> closeAppDrawer());
        searchRow.addView(closeBtn);

        drawer.addView(searchRow);

        // App Grid in Drawer
        drawerScrollView = new ScrollView(this);
        drawerScrollView.setVerticalScrollBarEnabled(false);
        drawerScrollView.setOnTouchListener((v, event) -> drawerGestureDetector.onTouchEvent(event));

        drawerAppsGrid = new GridLayout(this);
        drawerAppsGrid.setColumnCount(isWideLandscape() ? 6 : 4);
        drawerAppsGrid.setPadding(0, UiFactory.dp(this, 8), 0, UiFactory.dp(this, 16));
        drawerScrollView.addView(drawerAppsGrid, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        drawer.addView(drawerScrollView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        return drawer;
    }

    // ==========================================
    // DRAWER OPEN / CLOSE TRANSITIONS
    // ==========================================
    private void openAppDrawer() {
        if (isDrawerOpen) return;
        isDrawerOpen = true;
        drawerLayer.setVisibility(View.VISIBLE);
        drawerLayer.setAlpha(0f);
        drawerLayer.setTranslationY(UiFactory.dp(this, 100));
        drawerLayer.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(220)
                .setInterpolator(new AccelerateDecelerateInterpolator())
                .start();
        if (drawerSearchInput != null) {
            drawerSearchInput.setText("");
        }
        filterDrawerApps("");
    }

    private void closeAppDrawer() {
        if (!isDrawerOpen) return;
        isDrawerOpen = false;
        drawerLayer.animate()
                .alpha(0f)
                .translationY(UiFactory.dp(this, 80))
                .setDuration(180)
                .withEndAction(() -> {
                    drawerLayer.setVisibility(View.GONE);
                    refreshDesktopApps();
                })
                .start();
    }

    // ==========================================
    // DATA REFRESH & PERSISTENCE
    // ==========================================
    private void refreshLauncher() {
        allApps = loadRealInstalledApps();
        updateClockAndStatus();
        renderDock();
        refreshDesktopApps();
        filterDrawerApps(drawerSearchInput != null ? drawerSearchInput.getText().toString() : "");
    }

    private int getGridColumns() {
        return isWideLandscape() ? 6 : 4;
    }

    private int getGridRows() {
        return isWideLandscape() ? 4 : 5;
    }

    private int getTotalGridCells() {
        return getGridColumns() * getGridRows();
    }

    private void refreshDesktopApps() {
        if (desktopAppsGrid == null) return;
        desktopAppsGrid.removeAllViews();

        int cols = getGridColumns();
        int rows = getGridRows();
        int total = cols * rows;
        desktopAppsGrid.setColumnCount(cols);
        desktopAppsGrid.setRowCount(rows);

        ArrayList<String> grid = getDesktopGrid();
        int screenWidth = getResources().getDisplayMetrics().widthPixels;
        int gridPadding = UiFactory.dp(this, 32);
        int cellWidth = Math.max(UiFactory.dp(this, 70), (screenWidth - gridPadding) / cols);
        int cellHeight = UiFactory.dp(this, 88);

        for (int i = 0; i < total; i++) {
            final int cellIndex = i;
            String pkg = i < grid.size() ? grid.get(i) : "";
            AppItem item = pkg.length() > 0 ? findAppByPackage(pkg) : null;

            FrameLayout cellLayout = new FrameLayout(this);
            GridLayout.LayoutParams glp = new GridLayout.LayoutParams();
            glp.width = cellWidth;
            glp.height = cellHeight;
            glp.setMargins(UiFactory.dp(this, 2), UiFactory.dp(this, 3), UiFactory.dp(this, 2), UiFactory.dp(this, 3));
            cellLayout.setLayoutParams(glp);

            // Placeholder view shown when dragging
            final View dropPlaceholder = new View(this);
            dropPlaceholder.setBackground(translucentCardShape(16, Color.argb(45, 59, 130, 246), Color.argb(130, 59, 130, 246)));
            dropPlaceholder.setVisibility(View.GONE);
            cellLayout.addView(dropPlaceholder, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            if (item != null) {
                View tile = createDesktopAppTile(item, cellIndex);
                cellLayout.addView(tile, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            }

            // Cell Drag Listener for dropping onto any spot on the grid
            cellLayout.setOnDragListener((v, event) -> {
                switch (event.getAction()) {
                    case DragEvent.ACTION_DRAG_STARTED:
                        dropPlaceholder.setVisibility(View.VISIBLE);
                        dropPlaceholder.setBackground(translucentCardShape(16, Color.argb(35, 59, 130, 246), Color.argb(100, 59, 130, 246)));
                        return true;
                    case DragEvent.ACTION_DRAG_ENTERED:
                        dropPlaceholder.setBackground(translucentCardShape(16, Color.argb(120, 59, 130, 246), Color.rgb(37, 99, 235)));
                        return true;
                    case DragEvent.ACTION_DRAG_EXITED:
                        dropPlaceholder.setBackground(translucentCardShape(16, Color.argb(35, 59, 130, 246), Color.argb(100, 59, 130, 246)));
                        return true;
                    case DragEvent.ACTION_DROP:
                        int fromIndex = -1;
                        if (event.getLocalState() instanceof Integer) {
                            fromIndex = (Integer) event.getLocalState();
                        } else if (event.getClipData() != null && event.getClipData().getItemCount() > 0) {
                            try {
                                fromIndex = Integer.parseInt(event.getClipData().getItemAt(0).getText().toString());
                            } catch (Exception ignored) {}
                        }
                        if (fromIndex >= 0 && fromIndex < grid.size() && fromIndex != cellIndex) {
                            moveDesktopAppFromTo(fromIndex, cellIndex);
                        }
                        return true;
                    case DragEvent.ACTION_DRAG_ENDED:
                        dropPlaceholder.setVisibility(View.GONE);
                        return true;
                }
                return false;
            });

            desktopAppsGrid.addView(cellLayout);
        }
    }

    private View createDesktopAppTile(AppItem item, int cellIndex) {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setPadding(UiFactory.dp(this, 4), UiFactory.dp(this, 4), UiFactory.dp(this, 4), UiFactory.dp(this, 4));

        boolean blocked = blockedUntil(item.packageName) > System.currentTimeMillis();

        ImageView icon = new ImageView(this);
        if (item.icon != null) {
            icon.setImageDrawable(item.icon);
        } else {
            icon.setImageResource(R.mipmap.ic_launcher);
        }
        icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
        icon.setBackground(lightCardShape(16, Color.WHITE, blocked ? Color.rgb(252, 165, 165) : Color.rgb(226, 232, 240)));
        icon.setPadding(UiFactory.dp(this, 6), UiFactory.dp(this, 6), UiFactory.dp(this, 6), UiFactory.dp(this, 6));
        tile.addView(icon, new LinearLayout.LayoutParams(UiFactory.dp(this, 52), UiFactory.dp(this, 52)));

        TextView label = new TextView(this);
        label.setText((blocked ? "\uD83D\uDD12 " : "") + item.label);
        label.setGravity(Gravity.CENTER);
        label.setMaxLines(1);
        label.setTextSize(11);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setTextColor(blocked ? Color.rgb(220, 38, 38) : Color.rgb(15, 23, 42));
        label.setShadowLayer(3, 0, 1, Color.argb(120, 255, 255, 255));
        label.setPadding(0, UiFactory.dp(this, 2), 0, 0);
        tile.addView(label, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        tile.setOnClickListener(v -> openApp(item));
        tile.setOnLongClickListener(v -> {
            if (desktopRemoveBar != null) desktopRemoveBar.setVisibility(View.VISIBLE);

            ClipData clipData = ClipData.newPlainText("cell_index", String.valueOf(cellIndex));
            View.DragShadowBuilder shadow = new View.DragShadowBuilder(tile);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                tile.startDragAndDrop(clipData, shadow, Integer.valueOf(cellIndex), 0);
            } else {
                tile.startDrag(clipData, shadow, Integer.valueOf(cellIndex), 0);
            }
            return true;
        });

        return tile;
    }

    private void showDesktopAppOptionsDialog(AppItem item, int cellIndex) {
        ArrayList<String> dock = getDockFavorites();
        boolean inDock = dock.contains(item.packageName);

        ArrayList<String> opts = new ArrayList<>();
        opts.add("\uD83D\uDE80 Open app");
        opts.add(inDock ? "\u2B50 Remove from dock" : "\u2B50 Add to dock");
        opts.add("\u274C Remove from Home Screen");
        opts.add("\u2139\uFE0F App info");

        String[] options = opts.toArray(new String[0]);
        new AlertDialog.Builder(this)
                .setTitle(item.label)
                .setItems(options, (d, which) -> {
                    String choice = options[which];
                    if (choice.contains("Open app")) {
                        openApp(item);
                    } else if (choice.contains("dock")) {
                        if (inDock) removeDockFavorite(item.packageName);
                        else addDockFavorite(item.packageName);
                    } else if (choice.contains("Remove from Home Screen")) {
                        removeDesktopAppAtCell(cellIndex);
                    } else if (choice.contains("App info")) {
                        openAppInfo(item.packageName);
                    }
                }).show();
    }

    // ==========================================
    // DRAWER APPS GRID & DIALOGS
    // ==========================================
    private void filterDrawerApps(String query) {
        if (drawerAppsGrid == null) return;
        drawerAppsGrid.removeAllViews();
        displayedDrawerApps.clear();
        String q = query == null ? "" : query.trim().toLowerCase(Locale.getDefault());

        for (AppItem item : allApps) {
            if (q.length() == 0 || item.label.toLowerCase(Locale.getDefault()).contains(q)) {
                displayedDrawerApps.add(item);
            }
        }

        if (displayedDrawerApps.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(q.length() == 0 ? "No apps installed" : "No matching apps");
            empty.setTextSize(14);
            empty.setTextColor(Color.rgb(148, 163, 184));
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, UiFactory.dp(this, 40), 0, UiFactory.dp(this, 40));
            drawerAppsGrid.addView(empty);
            return;
        }

        for (AppItem item : displayedDrawerApps) {
            drawerAppsGrid.addView(createDrawerAppTile(item));
        }
    }

    private View createDrawerAppTile(AppItem item) {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setPadding(UiFactory.dp(this, 6), UiFactory.dp(this, 6), UiFactory.dp(this, 6), UiFactory.dp(this, 6));

        boolean blocked = blockedUntil(item.packageName) > System.currentTimeMillis();

        ImageView icon = new ImageView(this);
        if (item.icon != null) {
            icon.setImageDrawable(item.icon);
        } else {
            icon.setImageResource(R.mipmap.ic_launcher);
        }
        icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
        icon.setBackground(lightCardShape(16, Color.WHITE, blocked ? Color.rgb(252, 165, 165) : Color.rgb(226, 232, 240)));
        icon.setPadding(UiFactory.dp(this, 6), UiFactory.dp(this, 6), UiFactory.dp(this, 6), UiFactory.dp(this, 6));
        tile.addView(icon, new LinearLayout.LayoutParams(UiFactory.dp(this, 56), UiFactory.dp(this, 56)));

        TextView label = new TextView(this);
        label.setText((blocked ? "\uD83D\uDD12 " : "") + item.label);
        label.setGravity(Gravity.CENTER);
        label.setMaxLines(2);
        label.setTextSize(12);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setTextColor(blocked ? Color.rgb(220, 38, 38) : Color.rgb(30, 41, 59));
        label.setPadding(0, UiFactory.dp(this, 4), 0, 0);
        tile.addView(label, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        tile.setOnClickListener(v -> openApp(item));
        tile.setOnLongClickListener(v -> {
            showDrawerAppOptionsDialog(item);
            return true;
        });

        GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
        lp.width = (getResources().getDisplayMetrics().widthPixels - UiFactory.dp(this, 48)) / (isWideLandscape() ? 6 : 4);
        lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
        lp.setMargins(0, 0, 0, UiFactory.dp(this, 10));
        tile.setLayoutParams(lp);
        return tile;
    }

    private void showDrawerAppOptionsDialog(AppItem item) {
        ArrayList<String> grid = getDesktopGrid();
        boolean inDesktop = grid.contains(item.packageName);
        ArrayList<String> dock = getDockFavorites();
        boolean inDock = dock.contains(item.packageName);

        String[] options = {
                inDesktop ? "\u274C Remove from Home Screen" : "\uD83D\uDCCC Add to Home Screen",
                inDock ? "\u2B50 Remove from dock" : "\u2B50 Add to dock",
                "\u2139\uFE0F App info",
                "\uD83D\uDE80 Open app"
        };
        new AlertDialog.Builder(this)
                .setTitle(item.label)
                .setItems(options, (d, which) -> {
                    if (which == 0) {
                        if (inDesktop) {
                            int idx = grid.indexOf(item.packageName);
                            if (idx >= 0) removeDesktopAppAtCell(idx);
                        } else {
                            addAppToDesktopGrid(item.packageName);
                        }
                    } else if (which == 1) {
                        if (inDock) removeDockFavorite(item.packageName);
                        else addDockFavorite(item.packageName);
                    } else if (which == 2) {
                        openAppInfo(item.packageName);
                    } else {
                        openApp(item);
                    }
                }).show();
    }

    // ==========================================
    // BOTTOM DOCK RENDERING
    // ==========================================
    private void renderDock() {
        if (desktopDockCard == null) return;
        desktopDockCard.removeAllViews();

        // 1. Chat Tile (Always left on dock)
        SharedPreferences p = getSharedPreferences("p", 0);
        boolean hasUnread = p.getString("lastParentChat", "").length() > 0;
        LinearLayout chatTile = createDockActionTile(
                hasUnread ? "ic_proto_bell" : "ic_proto_chat",
                "\uD83D\uDCAC",
                "Chat",
                hasUnread ? Color.rgb(239, 68, 68) : UiFactory.blue(),
                v -> startActivity(new Intent(this, ChildChatActivity.class))
        );
        desktopDockCard.addView(chatTile, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        // 2. Favorite Apps pinned to Dock (up to 3 items)
        ArrayList<String> favorites = getDockFavorites();
        for (String pkg : favorites) {
            AppItem item = findAppByPackage(pkg);
            if (item != null) {
                View tile = createDockAppItem(item);
                desktopDockCard.addView(tile, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            }
        }

        // 3. All Apps / App Drawer Button
        LinearLayout drawerTile = createDockActionTile(
                "ic_proto_more",
                "\u2B21",
                "All Apps",
                Color.rgb(71, 85, 105),
                v -> openAppDrawer()
        );
        desktopDockCard.addView(drawerTile, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        // 4. Parent Gate Option
        LinearLayout parentTile = createDockActionTile(
                "ic_menu_settings",
                "\u2699\uFE0F",
                "Parent",
                Color.rgb(100, 116, 139),
                v -> openParentGate()
        );
        desktopDockCard.addView(parentTile, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
    }

    private LinearLayout createDockActionTile(String iconName, String fallbackEmoji, String label, int accentColor, View.OnClickListener click) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER);
        item.setPadding(UiFactory.dp(this, 4), UiFactory.dp(this, 2), UiFactory.dp(this, 4), UiFactory.dp(this, 2));

        int res = getResources().getIdentifier(iconName, "drawable", getPackageName());
        if (res != 0) {
            ImageView icon = new ImageView(this);
            icon.setImageResource(res);
            icon.setColorFilter(accentColor);
            icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            icon.setBackground(lightCardShape(12, Color.rgb(241, 245, 249), Color.rgb(226, 232, 240)));
            icon.setPadding(UiFactory.dp(this, 6), UiFactory.dp(this, 6), UiFactory.dp(this, 6), UiFactory.dp(this, 6));
            item.addView(icon, new LinearLayout.LayoutParams(UiFactory.dp(this, 38), UiFactory.dp(this, 38)));
        } else {
            TextView icon = new TextView(this);
            icon.setText(fallbackEmoji);
            icon.setTextSize(16);
            icon.setGravity(Gravity.CENTER);
            icon.setBackground(lightCardShape(12, Color.rgb(241, 245, 249), Color.rgb(226, 232, 240)));
            item.addView(icon, new LinearLayout.LayoutParams(UiFactory.dp(this, 38), UiFactory.dp(this, 38)));
        }

        TextView labelView = new TextView(this);
        labelView.setText(label);
        labelView.setTextSize(10);
        labelView.setTypeface(Typeface.DEFAULT_BOLD);
        labelView.setTextColor(Color.rgb(51, 65, 85));
        labelView.setGravity(Gravity.CENTER);
        labelView.setSingleLine(true);
        labelView.setPadding(0, UiFactory.dp(this, 1), 0, 0);
        item.addView(labelView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        item.setOnClickListener(click);
        return item;
    }

    private View createDockAppItem(AppItem item) {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setPadding(UiFactory.dp(this, 4), UiFactory.dp(this, 2), UiFactory.dp(this, 4), UiFactory.dp(this, 2));

        ImageView icon = new ImageView(this);
        if (item.icon != null) {
            icon.setImageDrawable(item.icon);
        } else {
            icon.setImageResource(R.mipmap.ic_launcher);
        }
        icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
        icon.setBackground(lightCardShape(12, Color.rgb(241, 245, 249), Color.rgb(226, 232, 240)));
        icon.setPadding(UiFactory.dp(this, 4), UiFactory.dp(this, 4), UiFactory.dp(this, 4), UiFactory.dp(this, 4));
        tile.addView(icon, new LinearLayout.LayoutParams(UiFactory.dp(this, 38), UiFactory.dp(this, 38)));

        TextView label = new TextView(this);
        label.setText(item.label);
        label.setTextSize(10);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setSingleLine(true);
        label.setTextColor(Color.rgb(51, 65, 85));
        label.setGravity(Gravity.CENTER);
        label.setPadding(0, UiFactory.dp(this, 1), 0, 0);
        tile.addView(label, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        tile.setOnClickListener(v -> openApp(item));
        tile.setOnLongClickListener(v -> {
            showDockAppMenu(item);
            return true;
        });
        return tile;
    }

    private void showDockAppMenu(AppItem item) {
        String[] options = {"\u274C Remove from dock", "\uD83D\uDE80 Open app"};
        new AlertDialog.Builder(this)
                .setTitle(item.label)
                .setItems(options, (d, which) -> {
                    if (which == 0) {
                        removeDockFavorite(item.packageName);
                    } else {
                        openApp(item);
                    }
                }).show();
    }

    // ==========================================
    // PREFERENCES: DESKTOP 2D GRID & DOCK APPS
    // ==========================================
    private ArrayList<String> getDesktopGrid() {
        int total = getTotalGridCells();
        ArrayList<String> grid = new ArrayList<>(total);
        for (int i = 0; i < total; i++) grid.add("");

        SharedPreferences prefs = getSharedPreferences("launcher_v3", 0);
        String raw = prefs.getString("desktopGrid", null);
        if (raw == null) {
            // First run defaults: only browser, pictures/gallery, calls/phone, camera
            ArrayList<String> defaultApps = new ArrayList<>();
            String browserPkg = null;
            String picturesPkg = null;
            String callsPkg = null;
            String cameraPkg = null;
            for (AppItem it : allApps) {
                String p = it.packageName.toLowerCase(Locale.US);
                String l = it.label.toLowerCase(Locale.US);
                if (browserPkg == null && (p.contains("browser") || p.contains("chrome") || p.contains("firefox") || p.contains("safari") || l.contains("browser") || l.contains("chrome") || l.contains("internet") || l.contains("web"))) {
                    browserPkg = it.packageName;
                } else if (picturesPkg == null && (p.contains("gallery") || p.contains("photo") || p.contains("picture") || p.contains("image") || l.contains("gallery") || l.contains("photo") || l.contains("picture") || l.contains("image"))) {
                    picturesPkg = it.packageName;
                } else if (callsPkg == null && (p.contains("dialer") || p.contains("phone") || p.contains("call") || l.contains("phone") || l.contains("call") || l.contains("dialer"))) {
                    callsPkg = it.packageName;
                } else if (cameraPkg == null && (p.contains("camera") || l.contains("camera"))) {
                    cameraPkg = it.packageName;
                }
            }
            if (browserPkg != null) defaultApps.add(browserPkg);
            if (picturesPkg != null) defaultApps.add(picturesPkg);
            if (callsPkg != null) defaultApps.add(callsPkg);
            if (cameraPkg != null) defaultApps.add(cameraPkg);
            if (defaultApps.isEmpty() && !allApps.isEmpty()) {
                for (int i = 0; i < Math.min(4, allApps.size()); i++) {
                    defaultApps.add(allApps.get(i).packageName);
                }
            }

            // Place default apps at the BOTTOM row of the grid!
            int cols = getGridColumns();
            int bottomRowStart = Math.max(0, total - cols);
            for (int i = 0; i < defaultApps.size() && (bottomRowStart + i) < total; i++) {
                grid.set(bottomRowStart + i, defaultApps.get(i));
            }
            saveDesktopGrid(grid);
            return grid;
        }

        String[] parts = raw.split("\\|", -1);
        for (int i = 0; i < total && i < parts.length; i++) {
            grid.set(i, parts[i].trim());
        }
        return grid;
    }

    private void saveDesktopGrid(ArrayList<String> grid) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < grid.size(); i++) {
            if (i > 0) sb.append("|");
            sb.append(grid.get(i));
        }
        getSharedPreferences("launcher_v3", 0).edit().putString("desktopGrid", sb.toString()).apply();
    }

    private void moveDesktopAppFromTo(int fromIndex, int toIndex) {
        ArrayList<String> grid = getDesktopGrid();
        if (fromIndex < 0 || fromIndex >= grid.size() || toIndex < 0 || toIndex >= grid.size()) return;
        String sourcePkg = grid.get(fromIndex);
        String targetPkg = grid.get(toIndex);
        grid.set(toIndex, sourcePkg);
        grid.set(fromIndex, targetPkg);
        saveDesktopGrid(grid);
        refreshDesktopApps();
        Toast.makeText(this, "Moved icon", Toast.LENGTH_SHORT).show();
    }

    private void removeDesktopAppAtCell(int cellIndex) {
        ArrayList<String> grid = getDesktopGrid();
        if (cellIndex >= 0 && cellIndex < grid.size()) {
            grid.set(cellIndex, "");
            saveDesktopGrid(grid);
            refreshDesktopApps();
            Toast.makeText(this, "Removed from Home Screen", Toast.LENGTH_SHORT).show();
        }
    }

    private void addAppToDesktopGrid(String pkg) {
        ArrayList<String> grid = getDesktopGrid();
        int emptySlot = -1;
        for (int i = 0; i < grid.size(); i++) {
            if (grid.get(i).length() == 0) {
                emptySlot = i;
                break;
            }
        }
        if (emptySlot >= 0) {
            grid.set(emptySlot, pkg);
            saveDesktopGrid(grid);
            refreshDesktopApps();
            Toast.makeText(this, "Added to Home Screen", Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, "Home Screen grid is full", Toast.LENGTH_SHORT).show();
        }
    }

    private ArrayList<String> getDockFavorites() {
        ArrayList<String> out = new ArrayList<>();
        String raw = getSharedPreferences("launcher_v2", 0).getString("dockFavorites", "");
        for (String part : raw.split("\\|")) {
            String pkg = part.trim();
            if (pkg.length() > 0 && !out.contains(pkg)) out.add(pkg);
        }
        return out;
    }

    private void addDockFavorite(String pkg) {
        ArrayList<String> pinned = getDockFavorites();
        if (pinned.size() >= 3) {
            Toast.makeText(this, "Dock is full (max 3 favorites)", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!pinned.contains(pkg)) pinned.add(pkg);
        saveDockFavorites(pinned);
        renderDock();
        Toast.makeText(this, "Added to Dock", Toast.LENGTH_SHORT).show();
    }

    private void removeDockFavorite(String pkg) {
        ArrayList<String> pinned = getDockFavorites();
        pinned.remove(pkg);
        saveDockFavorites(pinned);
        renderDock();
        Toast.makeText(this, "Removed from Dock", Toast.LENGTH_SHORT).show();
    }

    private void saveDockFavorites(ArrayList<String> pinned) {
        StringBuilder sb = new StringBuilder();
        for (String pkg : pinned) {
            if (sb.length() > 0) sb.append("|");
            sb.append(pkg);
        }
        getSharedPreferences("launcher_v2", 0).edit().putString("dockFavorites", sb.toString()).apply();
    }

    // ==========================================
    // APP EXECUTION & SETTINGS GATE
    // ==========================================
    private void openApp(AppItem item) {
        try {
            long lockUntil = getSharedPreferences("rules", 0).getLong("lock_until", 0);
            if (lockUntil > System.currentTimeMillis()) {
                String mode = getSharedPreferences("rules", 0).getString("lock_mode", "");
                String title = "Device disabled";
                String text = "This tablet is currently disabled or in timeout by your parent.";
                if ("timeout".equals(mode)) {
                    title = "Timeout active";
                    text = "This tablet is in timeout by your parent.";
                } else if ("bedtime".equals(mode)) {
                    title = "Bedtime mode";
                    text = "Bedtime mode is active.";
                }
                Intent attention = new Intent(this, AttentionActivity.class);
                attention.putExtra("title", title);
                attention.putExtra("text", text);
                attention.putExtra("blocking", true);
                attention.putExtra("reason", "limitation");
                attention.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_NO_ANIMATION);
                startActivity(attention);
                return;
            }
            long blocked = blockedUntil(item.packageName);
            if (blocked > System.currentTimeMillis()) {
                Intent attention = new Intent(this, AttentionActivity.class);
                attention.putExtra("title", "App blocked");
                attention.putExtra("text", item.label + " is blocked or in timeout by your parent.");
                attention.putExtra("blocking", true);
                attention.putExtra("reason", "blocked_" + item.packageName);
                startActivity(attention);
                return;
            }
            Intent launch = new Intent(item.launch);
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(launch);
        } catch (Exception e) {
            Toast.makeText(this, "Could not open " + item.label, Toast.LENGTH_SHORT).show();
        }
    }

    private void openAppInfo(String packageName) {
        try {
            Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            intent.setData(Uri.parse("package:" + packageName));
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, "Could not open App Info", Toast.LENGTH_SHORT).show();
        }
    }

    private void openParentGate() {
        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        startActivity(intent);
    }

    private AppItem findAppByPackage(String pkg) {
        if (pkg == null || pkg.length() == 0) return null;
        for (AppItem item : allApps) {
            if (pkg.equals(item.packageName)) return item;
        }
        return null;
    }

    private void updateClockAndStatus() {
        String timeStr = new SimpleDateFormat("h:mm a", Locale.getDefault()).format(new Date());
        String dateStr = new SimpleDateFormat("EEEE, MMMM d", Locale.getDefault()).format(new Date());

        if (desktopTimeView != null) desktopTimeView.setText(timeStr);
        if (desktopDateView != null) desktopDateView.setText(dateStr);
        if (drawerTimeView != null) drawerTimeView.setText(timeStr);
        if (drawerDateView != null) drawerDateView.setText(dateStr);

        SharedPreferences p = getSharedPreferences("p", 0);
        String childName = p.getString("childNickname", "Child tablet");
        String parentName = p.getString("parentName", "Parent Control");
        boolean connected = p.getBoolean("childConnected", false) || p.getBoolean("childLinked", false);

        String statusStr = childName + "\n" + (connected ? ("\u25CF " + parentName) : "\u25CB Offline");
        if (desktopStatusLabel != null) {
            desktopStatusLabel.setText(statusStr);
            desktopStatusLabel.setTextColor(connected ? UiFactory.green() : Color.rgb(100, 116, 139));
        }
        if (drawerStatusLabel != null) {
            drawerStatusLabel.setText(statusStr);
            drawerStatusLabel.setTextColor(connected ? UiFactory.green() : Color.rgb(100, 116, 139));
        }

        String icon = p.getString("childIcon", "\uD83D\uDCFA");
        if (desktopIconView != null) desktopIconView.setText(icon);
        if (drawerIconView != null) drawerIconView.setText(icon);

        if (desktopStatusContainer != null && desktopStatusBadge != null) {
            long now = System.currentTimeMillis();
            SharedPreferences rules = getSharedPreferences("rules", 0);
            long lockUntil = rules.getLong("lock_until", 0);
            String mode = rules.getString("lock_mode", "");
            if (lockUntil > now) {
                desktopStatusContainer.setVisibility(View.VISIBLE);
                long sec = Math.max(1, (lockUntil - now + 999) / 1000);
                long min = sec / 60;
                String text = "timeout".equals(mode) ? "\u23F3 Timeout active: " + min + " min left" : "\uD83D\uDD12 Tablet disabled by parent";
                desktopStatusBadge.setText(text);
            } else {
                desktopStatusContainer.setVisibility(View.GONE);
            }
        }
    }

    private ArrayList<AppItem> loadRealInstalledApps() {
        ArrayList<AppItem> apps = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Set<String> homes = homePackages();
        Intent launcher = new Intent(Intent.ACTION_MAIN);
        launcher.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> resolved = packageManager.queryIntentActivities(launcher, 0);
        if (resolved == null) return apps;

        for (ResolveInfo ri : resolved) {
            if (!shouldShowApp(ri, homes)) continue;
            String pkg = ri.activityInfo.packageName;
            if (!seen.add(pkg)) continue;
            Intent launch = packageManager.getLaunchIntentForPackage(pkg);
            if (launch == null) continue;

            CharSequence rawLabel = ri.loadLabel(packageManager);
            String label = rawLabel == null ? pkg : rawLabel.toString().trim();
            if (label.length() == 0) label = pkg;
            Drawable icon;
            try {
                icon = ri.loadIcon(packageManager);
            } catch (Exception e) {
                icon = getDrawable(R.mipmap.ic_launcher);
            }
            apps.add(new AppItem(label, pkg, icon, launch));
        }

        apps.sort((a, b) -> a.label.compareToIgnoreCase(b.label));
        return apps;
    }

    private boolean shouldShowApp(ResolveInfo ri, Set<String> homePackages) {
        if (ri == null || ri.activityInfo == null || ri.activityInfo.packageName == null) return false;
        String pkg = ri.activityInfo.packageName;
        if (pkg.equals(getPackageName())) return false;
        if (homePackages.contains(pkg)) return false;
        String lower = pkg.toLowerCase(Locale.US);
        if (lower.equals("com.android.settings") || lower.equals("com.samsung.android.settings")) return false;
        if (lower.contains(".settings") || lower.endsWith(".settings")) return false;
        if (lower.equals("android") || lower.startsWith("com.android.systemui")) return false;
        ApplicationInfo appInfo = ri.activityInfo.applicationInfo;
        if (appInfo == null) return false;
        boolean system = (appInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
        boolean updatedSystem = (appInfo.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0;
        if (system && !updatedSystem && !isAllowedFixedSystemApp(lower)) return false;
        return packageManager.getLaunchIntentForPackage(pkg) != null;
    }

    private boolean isAllowedFixedSystemApp(String pkg) {
        return "com.android.vending".equals(pkg)
                || pkg.contains("chrome")
                || pkg.contains("browser")
                || pkg.contains("sbrowser")
                || pkg.contains("firefox")
                || pkg.contains("emmx")
                || pkg.contains("camera")
                || pkg.contains("gallery")
                || pkg.contains("calculator")
                || pkg.contains("clock");
    }

    private Set<String> homePackages() {
        Set<String> out = new HashSet<>();
        try {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            List<ResolveInfo> infos = packageManager.queryIntentActivities(home, 0);
            if (infos != null) {
                for (ResolveInfo ri : infos) {
                    if (ri != null && ri.activityInfo != null && ri.activityInfo.packageName != null) {
                        out.add(ri.activityInfo.packageName);
                    }
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    private long blockedUntil(String pkg) {
        return getSharedPreferences("rules", 0).getLong("blocked_until_" + pkg, 0);
    }

    private void tryStartLockTaskIfAllowed() {
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
            if (dpm != null && dpm.isAdminActive(new ComponentName(this, AdminReceiver.class)) && dpm.isLockTaskPermitted(getPackageName())) {
                startLockTask();
            }
        } catch (Exception ignored) {}
    }

    private boolean isWideLandscape() {
        return getResources().getConfiguration().screenWidthDp >= 600
                && getResources().getConfiguration().screenWidthDp > getResources().getConfiguration().screenHeightDp;
    }

    private GradientDrawable lightCardShape(float radiusDp, int fillColor, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fillColor);
        g.setCornerRadius(UiFactory.dp(this, radiusDp));
        g.setStroke(UiFactory.dp(this, 1), strokeColor);
        return g;
    }

    private GradientDrawable translucentCardShape(float radiusDp, int fillColor, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fillColor);
        g.setCornerRadius(UiFactory.dp(this, radiusDp));
        g.setStroke(UiFactory.dp(this, 1), strokeColor);
        return g;
    }

    private static final class AppItem {
        final String label;
        final String packageName;
        final Drawable icon;
        final Intent launch;

        AppItem(String label, String packageName, Drawable icon, Intent launch) {
            this.label = label;
            this.packageName = packageName;
            this.icon = icon;
            this.launch = launch;
        }
    }
}
