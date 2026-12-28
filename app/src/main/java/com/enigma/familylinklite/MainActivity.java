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
import com.enigma.familylinklite.core.AppConfig;
import com.enigma.familylinklite.devices.ChildDevice;
import com.enigma.familylinklite.network.CommandClient;
import com.enigma.familylinklite.services.ParentMonitorService;
import com.enigma.familylinklite.storage.AppLog;
import com.enigma.familylinklite.storage.BlockedAppEntry;
import com.enigma.familylinklite.storage.DeviceStore;
import com.enigma.familylinklite.storage.SavedConnection;
import com.enigma.familylinklite.ui.LanguageManager;
import com.enigma.familylinklite.ui.screens.StartScreen;
import com.enigma.familylinklite.updates.UpdateChecker;
import com.google.zxing.*;
import com.google.zxing.integration.android.IntentIntegrator;
import com.google.zxing.integration.android.IntentResult;
import java.io.*;
import java.net.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import org.json.*;

public class MainActivity extends Activity {
    final ActivityViews activityViews = new ActivityViews(this);
    final CrashReports crashReports = new CrashReports(this);
    final ParentDashboard parentDashboard = new ParentDashboard(this);
    final DashboardSync dashboardSync = new DashboardSync(this);
    final ParentLock parentLock = new ParentLock(this);
    final DashboardActivityFeed dashboardActivityFeed = new DashboardActivityFeed(this);
    final MediaControls mediaControls = new MediaControls(this);
    final ChildPairing childPairing = new ChildPairing(this);
    final ChildHome childHome = new ChildHome(this);
    final AppRestrictions appRestrictions = new AppRestrictions(this);
    final MenuScreens menuScreens = new MenuScreens(this);
    final SettingsScreens settingsScreens = new SettingsScreens(this);
    final ParentEnrollment parentEnrollment = new ParentEnrollment(this);
    final DeviceHub deviceHub = new DeviceHub(this);
    final ParentChat parentChat = new ParentChat(this);
    final DeviceSettings deviceSettings = new DeviceSettings(this);
    final PairingRecovery pairingRecovery = new PairingRecovery(this);
    final ActivityLogs activityLogs = new ActivityLogs(this);
    final Diagnostics diagnostics = new Diagnostics(this);
    final ChildPermissions childPermissions = new ChildPermissions(this);
    final ChildSettings childSettings = new ChildSettings(this);
    final FamilySettings familySettings = new FamilySettings(this);
    final ChildDiscovery childDiscovery = new ChildDiscovery(this);
    final ParentCommands parentCommands = new ParentCommands(this);
    final NetworkTools networkTools = new NetworkTools(this);
    final ParentNotifications parentNotifications = new ParentNotifications(this);

    // Shared activity state. New features should prefer a focused collaborator over adding fields here.

    PopupWindow sidePanel;

    String currentScreen = "";

    float swipeStartX = 0, swipeStartY = 0;

    long lastDashboardBackMs = 0;

    static final int CAMERA_SCAN_REQUEST = 701;

    static final int PORT = AppConfig.COMMAND_PORT;

    static final int DISCOVERY_PORT = AppConfig.DISCOVERY_PORT;

    static final int PROTOCOL_VERSION = AppConfig.PROTOCOL_VERSION;

    static final int MIN_PROTOCOL = AppConfig.MIN_SUPPORTED_PROTOCOL;

    static final int AUTH_REQUEST = 900;

    static final String APP_VERSION = AppConfig.APP_VERSION;

    static final String DEFAULT_REPO = AppConfig.DEFAULT_REPO;

    LinearLayout root;

    byte[] key;

    String childIp = "";

    String pendingSecureAction = "";

    TextView log;

    TextView childPairCodeView;

    TextView childCountdownView;

    ImageView childQrView;

    android.widget.ProgressBar childPairExpiryView;

    Handler handler = new Handler(Looper.getMainLooper());

    Handler searchHandler = new Handler(Looper.getMainLooper());

    BroadcastReceiver br;

    public static final class DiscoveredChildDevice {
        public final String ip;
        public String name;
        public String version;
        public String ready;
        public String code;
        public long lastSeenMs;
        public long codeUpdatedAtMs;
        public boolean codeJustChanged;

        public DiscoveredChildDevice(
            String ip, String name, String version, String ready, String code, long now) {
            this.ip = ip;
            this.name = name == null || name.trim().length() == 0 ? "Child tablet" : name.trim();
            this.version = version == null ? "" : version.trim();
            this.ready = ready == null ? "" : ready.trim();
            this.code = code == null ? "" : code.replaceAll("\\D", "");
            this.lastSeenMs = now;
            this.codeUpdatedAtMs = now;
            this.codeJustChanged = false;
        }
    }

    final java.util.concurrent.ConcurrentHashMap<String, DiscoveredChildDevice> liveDiscoveredChildren =
        new java.util.concurrent.ConcurrentHashMap<>();

    EditText pairIpInput;

    EditText pairCodeInput;

    LinearLayout pairDiscoveredContainer;

    TextView pairSearchStatus;

    TextView pairCodeAlertNotice;

    Thread discoveryListenThread;

    boolean unlockedThisRun = false;

    boolean authPromptLaunched = false;

    boolean credentialPromptActive = false;

    boolean childPairingDetailsVisible = false;

    boolean dashboardConnectionActive = false;

    boolean dashboardHeartbeatMode = false;

    boolean liveStatusThisRun = false;

    int heartbeatFailCount = 0;

    long heartbeatFailStart = 0;

    long heartbeatLastLogAt = 0;

    Runnable dashboardConnectionLoop = new Runnable() {
        public void run() {
            if (!dashboardConnectionActive)
                return;
            if (dashboardHeartbeatMode)
                dashboardSync.prototypeHeartbeat();
            else
                dashboardSync.prototypeRefresh("dashboard".equals(currentScreen));
            handler.postDelayed(this, dashboardHeartbeatMode ? dashboardSync.heartbeatDelayMs() : 12000);
        }
    };

    public void onCreate(Bundle b) {
        crashReports.installCrashLogger();
        super.onCreate(b);
        LanguageManager.applySavedLocale(this);
        migrateUiDefaults();
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        parentNotifications.ensureParentNotificationChannels();
        ensureIds();
        checkForUpdatesInBackground();
        dismissIncomingNotificationIfAny();
        startBackgroundDeviceSync();
        handleDeepLinkOrStart();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        dismissIncomingNotificationIfAny();
        if (intent != null && "child_dashboard".equals(intent.getStringExtra("open"))) {
            childPairingDetailsVisible = false;
            childHome.showChild();
            return;
        }
        if (intent != null && "child_settings".equals(intent.getStringExtra("open"))) {
            childSettings.showChildSettingsGate();
            return;
        }
        if (intent != null && "child_requests".equals(intent.getStringExtra("open"))) {
            childHome.showChildAskParentScreen();
            return;
        }
        handleDeepLinkOrStart();
    }

    void dismissIncomingNotificationIfAny() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.cancel(31);
                nm.cancel(32);
                nm.cancel(100);
                nm.cancel(101);
                nm.cancel(ParentMonitorService.NOTIFICATION_ID);
            }
        } catch (Exception ignored) {
        }
    }

    void startBackgroundDeviceSync() {
        SharedPreferences p = getSharedPreferences("p", 0);
        if ("parent".equals(p.getString("role", ""))) {
            childDiscovery.startDiscoveryListener();
            childDiscovery.requestChildDiscovery();
            List<ChildDevice> devices = DeviceStore.getAllDevices(this);
            for (ChildDevice d : devices) {
                if (d != null && d.ip != null && d.ip.length() > 0 && key != null) {
                    new CommandClient(this).send(d.ip, key, "usage", "today",
                        resp
                        -> {
                            try {
                                DeviceStore.updateFromUsageResponse(this, d.id, resp);
                            } catch (Exception ignored) {
                            }
                        },
                        err -> {});
                }
            }
        }
    }

    void migrateUiDefaults() {
        SharedPreferences p = getSharedPreferences("p", 0);
        SharedPreferences.Editor e = p.edit();
        boolean changed = false;
        if (!p.getBoolean("lightUiDefaultV1", false)) {
            e.putString("themeMode", "light").putBoolean("lightUiDefaultV1", true);
            changed = true;
        }
        if (!p.getBoolean("darkUiDefault2918", false)) {
            e.putBoolean("darkUiDefault2918", true);
            changed = true;
        }
        if (changed)
            e.apply();
    }

    void checkForUpdatesInBackground() {
        try {
            UpdateChecker.checkLatestRelease(this, DEFAULT_REPO, null);
        } catch (Exception ignored) {
        }
    }

    void handleDeepLinkOrStart() {
        Intent launch = getIntent();
        if (launch != null && "unlock_request".equals(launch.getStringExtra("open"))) {
            if (shouldRequireParentLockNow()) {
                pendingSecureAction = "unlock_request";
                authPromptLaunched = false;
                parentLock.showParentAppLock();
                return;
            }
            unlockedThisRun = true;
            parentDashboard.showUnlockRequestScreen();
            return;
        }
        if (launch != null && "child_dashboard".equals(launch.getStringExtra("open"))) {
            childHome.showChild();
            return;
        }
        if (launch != null && "child_settings".equals(launch.getStringExtra("open"))) {
            childSettings.showChildSettingsGate();
            return;
        }
        if (launch != null && "child_requests".equals(launch.getStringExtra("open"))) {
            childHome.showChildAskParentScreen();
            return;
        }
        Uri u = launch != null ? launch.getData() : null;
        if (u != null && "family-link".equals(u.getScheme()) && "pair".equals(u.getHost())) {
            String code = u.getQueryParameter("code");
            getSharedPreferences("p", 0)
                .edit()
                .putString("pendingPairCode", code == null ? "" : code)
                .apply();
            childPairing.showParentConnection(code == null ? "" : code);
            return;
        }
        if (u != null && "family-link".equals(u.getScheme()) && "add-parent".equals(u.getHost())) {
            toast("Use the in-app parent scanner");
            showStartOrSaved();
            return;
        }
        showStartOrSaved();
    }

    void ensureIds() {
        SharedPreferences p = getSharedPreferences("p", 0);
        SharedPreferences.Editor e = p.edit();
        boolean changed = false;
        if (p.getString("localDeviceId", "").length() == 0) {
            e.putString("localDeviceId", UUID.randomUUID().toString())
                .putString("parentName", "Parent Control");
            changed = true;
        }
        if (p.getString("childInternalId", "").length() == 0) {
            e.putString("childInternalId", "child-" + UUID.randomUUID().toString());
            changed = true;
        }
        if (changed)
            e.apply();
    }

    void showStartOrSaved() {
        SavedConnection c = new SavedConnection(this);
        String role = c.role();
        SharedPreferences p = getSharedPreferences("p", 0);
        boolean setupDone = p.getBoolean("setupCompleted", false);
        if (c.hasParentConnection()) {
            int devCount = DeviceStore.count(this);
            if (devCount > 0) {
                DeviceStore.syncActiveDeviceToLegacyPrefs(this);
            }
            childIp = c.childIp();
            key = c.parentKeyBytesOrNull();
            if (!unlockedThisRun && p.getBoolean("parentLockConfigured", false)
                && p.getBoolean("requireUnlockOnStart", true)) {
                authPromptLaunched = false;
                parentLock.showParentAppLock();
                return;
            }
            unlockedThisRun = true;
            if (!setupDone) {
                childPairing.showSetupStep3();
            } else if (devCount > 1) {
                deviceHub.showHomeScreen();
            } else {
                parentDashboard.showJavaDashboardPrototype();
            }
        } else if (role.equals("child")) {
            if (p.getBoolean("setupCompleted", false) || p.getBoolean("childConnected", false)
                || p.getBoolean("childLinked", false)) {
                startActivity(new Intent(this, ChildLauncherActivity.class));
                finish();
                return;
            }
            childHome.showChild();
        } else {
            showStart();
        }
    }

    @Override
    public void onBackPressed() {
        if (sidePanel != null && sidePanel.isShowing()) {
            sidePanel.dismiss();
            return;
        }
        if (isHomeScreen()) {
            long now = System.currentTimeMillis();
            if (now - lastDashboardBackMs < 1600) {
                moveTaskToBack(true);
            } else {
                lastDashboardBackMs = now;
                toast("Press Back again to leave Parental-Link");
            }
            return;
        }
        goDashboardFromTopBar();
    }

    boolean isHomeScreen() {
        if (DeviceStore.count(this) > 1) {
            return "home".equals(currentScreen) || "device_hub".equals(currentScreen)
                || "child".equals(currentScreen) || "child_ready".equals(currentScreen)
                || "start".equals(currentScreen);
        }
        return "dashboard".equals(currentScreen) || "child".equals(currentScreen)
            || "child_ready".equals(currentScreen) || "start".equals(currentScreen);
    }

    void goDashboardFromTopBar() {
        SharedPreferences p = getSharedPreferences("p", 0);
        SavedConnection c = new SavedConnection(this);
        if (c.hasParentConnection() && unlockedThisRun) {
            if (DeviceStore.count(this) > 1) {
                if ("home".equals(currentScreen) || "device_hub".equals(currentScreen)) {
                    return;
                }
                deviceHub.showHomeScreen();
                return;
            }
            parentDashboard.showJavaDashboardPrototype();
            return;
        }
        if ("child".equals(p.getString("role", ""))) {
            childHome.showChild();
            return;
        }
        showStartOrSaved();
    }

    protected void onDestroy() {
        try {
            if (br != null)
                unregisterReceiver(br);
        } catch (Exception ignored) {
        }
        super.onDestroy();
    }

    @Override
    protected void onPause() {
        dashboardHeartbeatMode = true;
        super.onPause();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (shouldLockParentWhenHidden())
            unlockedThisRun = false;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (shouldShowParentLockOnResume()) {
            authPromptLaunched = false;
            parentLock.showParentAppLock();
            return;
        }
        if ("setup_step3".equals(currentScreen)) {
            childPairing.showSetupStep3();
            return;
        }
        startBackgroundDeviceSync();
        if (dashboardConnectionActive || "dashboard".equals(currentScreen))
            dashboardSync.startDashboardConnectionLoop(true);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == CAMERA_SCAN_REQUEST && parentEnrollment.isScanning()) {
            if (grantResults.length > 0
                && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED)
                childSettings.startQrScanSafely();
            else
                parentEnrollment.cancelScan();
            return;
        }
        if ("setup_step3".equals(currentScreen)) {
            childPairing.showSetupStep3();
        }
    }

    boolean shouldLockParentWhenHidden() {
        SavedConnection c = new SavedConnection(this);
        return c.hasParentConnection()
            && getSharedPreferences("p", 0).getBoolean("parentLockConfigured", false)
            && getSharedPreferences("p", 0).getBoolean("requireUnlockOnStart", true)
            && !"parent_app_lock".equals(currentScreen) && !credentialPromptActive;
    }

    boolean shouldShowParentLockOnResume() {
        SavedConnection c = new SavedConnection(this);
        return c.hasParentConnection()
            && getSharedPreferences("p", 0).getBoolean("parentLockConfigured", false)
            && getSharedPreferences("p", 0).getBoolean("requireUnlockOnStart", true) && !unlockedThisRun
            && !"parent_app_lock".equals(currentScreen) && !credentialPromptActive;
    }

    boolean shouldRequireParentLockNow() {
        SavedConnection c = new SavedConnection(this);
        return c.hasParentConnection()
            && getSharedPreferences("p", 0).getBoolean("parentLockConfigured", false)
            && getSharedPreferences("p", 0).getBoolean("requireUnlockOnStart", true) && !unlockedThisRun;
    }

    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == AUTH_REQUEST) {
            credentialPromptActive = false;
            if (resultCode == RESULT_OK) {
                parentLock.unlockParentApp("biometrics");
            } else
                toast("Unlock cancelled");
            return;
        }
        IntentResult result = IntentIntegrator.parseActivityResult(requestCode, resultCode, data);
        if (result != null) {
            if (result.getContents() != null)
                childPairing.handlePairQr(result.getContents().trim());
            else {
                parentEnrollment.cancelScan();
                toast("QR scan cancelled");
            }
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    void addLog(String msg) {
        AppLog.add(this, msg);
    }

    void addLog(String category, String severity, String summary, String details) {
        AppLog.add(this, category, severity, summary, details);
    }

    void clearUiCallbacks() {
        handler.removeCallbacksAndMessages(null);
        if (dashboardConnectionActive)
            handler.postDelayed(
                dashboardConnectionLoop, dashboardHeartbeatMode ? dashboardSync.heartbeatDelayMs() : 12000);
    }

    void showStart() {
        activityViews.base("");
        currentScreen = "start";
        StartScreen.render(this, root, new StartScreen.Actions() {
            public void chooseParent() {
                new AlertDialog.Builder(MainActivity.this)
                    .setTitle("Set up parent")
                    .setItems(new String[] {"Primary parent", "Join as second parent"},
                        (dialog, index) -> {
                            if (index == 1) {
                                parentEnrollment.join();
                                return;
                            }
                            getSharedPreferences("p", 0).edit().putString("role", "parent").apply();
                            childPairing.showParentConnection("");
                        })
                    .show();
            }
            public void chooseChild() {
                getSharedPreferences("p", 0).edit().putString("role", "child").apply();
                childHome.showChild();
            }
            public void showCrashLog() {
                crashReports.showCrashLogScreen();
            }
        });
    }

    void checkLatestRelease(String repo, TextView status) {
        UpdateChecker.checkLatestRelease(this, repo, status);
    }

    long lastHomeSyncMs = 0;

    ScrollView parentChatScroll;

    LinearLayout parentChatList;

    boolean childSettingsSessionUnlocked = false;

    EditText parentChatInput;

    int parentChatDeliveryMode = 0;

    Runnable chatLivePollRunnable = new Runnable() {
        public void run() {
            if ("quick_chat".equals(currentScreen)) {
                parentChat.syncChatStatusFromChildQuiet();
                handler.postDelayed(this, 2500L);
            }
        }
    };

    ArrayList<BlockedAppEntry> currentRestrictedApps = new ArrayList<>();

    ArrayList<BlockedAppEntry> currentInstalledApps = new ArrayList<>();

    int appsFilterMode = 0;

    TextView manageAppsStatus;

    TextView manageRestrictedLabel;

    LinearLayout manageRestrictedCard;

    TextView manageAvailableLabel;

    LinearLayout manageAvailableCard;

    interface Ok {
        void call(String s);
    }

    interface Err {
        void call(String s);
    }

    void out(String s) {
        runOnUiThread(() -> {
            if (log != null)
                log.setText(s + "\n\n" + log.getText());
        });
    }

    void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
