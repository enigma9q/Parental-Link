package com.enigma.familylinklite.services;
import android.app.*;
import android.app.admin.DevicePolicyManager;
import android.app.usage.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.Bitmap;
import android.media.*;
import android.net.wifi.WifiManager;
import android.os.*;
import android.provider.Settings;
import com.enigma.familylinklite.AdminReceiver;
import com.enigma.familylinklite.ChildServerWatchdogReceiver;
import com.enigma.familylinklite.MainActivity;
import com.enigma.familylinklite.R;
import com.enigma.familylinklite.chat.ChatIcons;
import com.enigma.familylinklite.core.AppConfig;
import com.enigma.familylinklite.security.*;
import com.enigma.familylinklite.security.Credentials;
import com.enigma.familylinklite.security.CryptoUtils;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import org.json.*;

public class ChildServerService extends Service {
    final ChildDiscoveryResponder childDiscoveryResponder = new ChildDiscoveryResponder(this);
    final PrimaryPairing primaryPairing = new PrimaryPairing(this);
    final ChildCommandRouter childCommandRouter = new ChildCommandRouter(this);
    final ChildStatus childStatus = new ChildStatus(this);
    final ChildRestrictions childRestrictions = new ChildRestrictions(this);
    final ChildMessages childMessages = new ChildMessages(this);
    final ChildSound childSound = new ChildSound(this);
    final ChildUsage childUsage = new ChildUsage(this);

    static final int PORT = AppConfig.COMMAND_PORT;

    static final String CHANNEL = "child_server_v2";

    volatile boolean running = false;

    volatile boolean alarm = false;

    ServerSocket serverSocket;

    ToneGenerator tone;

    int previousDndFilter = -1;

    volatile byte[] key;

    Thread serverThread;

    Thread discoveryThread;

    Thread volumeThread;

    Handler watchdogHandler = new Handler(Looper.getMainLooper());

    Runnable watchdogTick;

    WifiManager.WifiLock wifiLock;

    PowerManager.WakeLock wakeLock;

    Map<String, Long> blockedIps = new HashMap<>();

    Set<String> recentCommands = Collections.synchronizedSet(new LinkedHashSet<String>());

    static final int PROTOCOL_VERSION = AppConfig.PROTOCOL_VERSION;

    static final int MIN_PROTOCOL = AppConfig.MIN_SUPPORTED_PROTOCOL;

    static final String APP_VERSION = AppConfig.APP_VERSION;

    static final String CAPABILITIES = AppConfig.CAPABILITIES;

    public IBinder onBind(Intent i) {
        return null;
    }

    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "STOP_PING".equals(intent.getAction())) {
            childSound.stopAlarm();
            sendBroadcast(new Intent("com.enigma.familylinklite.CLOSE_PING"));
            broadcast("Ping stopped by child");
            return START_STICKY;
        }
        try {
            key = Base64.getDecoder().decode(Credentials.read(getSharedPreferences("p", 0), "key"));
        } catch (Exception e) {
            broadcast("No pairing key found. Open Child mode once.");
            stopSelf();
            return START_NOT_STICKY;
        }
        String reason = intent == null ? "manual" : intent.getStringExtra("restart_reason");
        getSharedPreferences("p", 0)
            .edit()
            .putString("role", "child")
            .putBoolean("childServerEnabled", true)
            .putLong("childServerLastStart", System.currentTimeMillis())
            .putString("childServerLastStartReason", reason == null ? "manual" : reason)
            .apply();
        startForegroundCompat(1, notification("Parental-Link child", childNotificationText(reason)));
        acquireLocks();
        startWatchdog();
        if (serverThread == null || !serverThread.isAlive()) {
            running = true;
            serverThread = new Thread(this::runServer, "Parental-LinkChildServer");
            serverThread.start();
            childDiscoveryResponder.startDiscovery();
            childSound.startVolumeEnforcer();
            broadcast("Server start requested");
        } else
            broadcast("Server already running");
        if (intent != null && "ASK_PARENT_UNLOCK".equals(intent.getAction()))
            childMessages.requestParentUnlock(intent.getStringExtra("reason"));
        return START_STICKY;
    }

    private ParentAccess access;
    public void onCreate() {
        super.onCreate();
        access = new ParentAccess(this);
        createChannel();
    }

    public void onDestroy() {
        running = false;
        try {
            watchdogHandler.removeCallbacksAndMessages(null);
        } catch (Exception ignored) {
        }
        try {
            if (serverSocket != null)
                serverSocket.close();
        } catch (Exception ignored) {
        }
        childSound.stopAlarm();
        releaseLocks();
        ChildServerWatchdogReceiver.schedule(this, "service_destroyed");
        super.onDestroy();
    }

    public void onTaskRemoved(Intent rootIntent) {
        ChildServerWatchdogReceiver.schedule(this, "task_removed");
        super.onTaskRemoved(rootIntent);
    }

    void startForegroundCompat(int id, Notification n) {
        if (Build.VERSION.SDK_INT >= 29)
            startForeground(id, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        else
            startForeground(id, n);
    }

    void startWatchdog() {
        if (watchdogTick != null)
            return;
        watchdogTick = () -> {
            try {
                getSharedPreferences("p", 0)
                    .edit()
                    .putLong("childServerLastAlive", System.currentTimeMillis())
                    .apply();
                ChildServerWatchdogReceiver.schedule(this, "watchdog_tick");
            } catch (Exception ignored) {
            }
            watchdogHandler.postDelayed(watchdogTick, 5L * 60L * 1000L);
        };
        watchdogTick.run();
    }

    void acquireLocks() {
        try {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
            wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "Parental-LinkWifiLock");
            wifiLock.setReferenceCounted(false);
            wifiLock.acquire();
        } catch (Exception e) {
            broadcast("Wi-Fi lock unavailable: " + e.getMessage());
        }
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Parental-Link:ChildServer");
            wakeLock.setReferenceCounted(false);
            wakeLock.acquire();
        } catch (Exception e) {
            broadcast("Wake lock unavailable: " + e.getMessage());
        }
    }

    void releaseLocks() {
        try {
            if (wifiLock != null && wifiLock.isHeld())
                wifiLock.release();
        } catch (Exception ignored) {
        }
        try {
            if (wakeLock != null && wakeLock.isHeld())
                wakeLock.release();
        } catch (Exception ignored) {
        }
    }

    void runServer() {
        try {
            serverSocket = new ServerSocket();
            serverSocket.setReuseAddress(true);
            serverSocket.bind(new InetSocketAddress(PORT));
            broadcast("Server running in background on port " + PORT);
            while (running) {
                Socket s = serverSocket.accept();
                handleSocket(s);
            }
        } catch (BindException e) {
            broadcast("Server already active on port " + PORT + ". Force stop the app if commands fail.");
        } catch (Exception e) {
            if (running)
                broadcast("Server stopped: " + e.getMessage());
        }
    }

    void handleSocket(Socket s) {
        String ip = "";
        try {
            s.setSoTimeout(5000);
            ip = s.getInetAddress().getHostAddress();
            Long until = blockedIps.get(ip);
            if (until != null && until > System.currentTimeMillis()) {
                s.close();
                return;
            }
            BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream()));
            StringBuilder buffer = new StringBuilder();
            int ch;
            while ((ch = r.read()) != -1 && ch != '\n') {
                if (buffer.length() >= 1048576)
                    throw new IOException("Command too large");
                if (ch != '\r')
                    buffer.append((char) ch);
            }
            String line = buffer.toString();
            PrintWriter w = new PrintWriter(s.getOutputStream(), true);
            if (line != null && line.startsWith("PAIR|")) {
                w.println(primaryPairing.handlePair(line, ip));
                s.close();
                return;
            }
            w.println(access.reply(line));
            s.close();
        } catch (Exception e) {
            try {
                s.close();
            } catch (Exception ignored) {
            }
            broadcast("Rejected invalid command");
        }
    }

    void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(
                CHANNEL, "Parental-Link Child Supervision", NotificationManager.IMPORTANCE_DEFAULT);
            ch.setDescription("Keeps the child app connected to parent commands");
            ch.setShowBadge(false);
            getSystemService(NotificationManager.class).createNotificationChannel(ch);
        }
    }

    String childNotificationText(String reason) {
        String parent = getSharedPreferences("p", 0).getString("parentName", "Parent Control");
        String why = reason == null || reason.length() == 0 ? "listening" : "listening - " + reason;
        return "Connected to " + parent + " and " + why + ". Keep this visible so parent commands arrive.";
    }

    Notification notification(String title, String text) {
        Intent i = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = new Notification.Builder(this, CHANNEL)
                                     .setContentTitle(title)
                                     .setContentText(text)
                                     .setStyle(new Notification.BigTextStyle().bigText(text))
                                     .setSmallIcon(R.drawable.ic_notification_link)
                                     .setContentIntent(pi)
                                     .setOngoing(true)
                                     .setOnlyAlertOnce(true)
                                     .setCategory(Notification.CATEGORY_SERVICE)
                                     .setPriority(Notification.PRIORITY_HIGH);
        if (Build.VERSION.SDK_INT >= 31)
            b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        Notification n = b.build();
        n.flags |= Notification.FLAG_ONGOING_EVENT | Notification.FLAG_NO_CLEAR;
        return n;
    }

    String getAppIconBase64(String pkg) {
        if (pkg == null || pkg.trim().length() == 0)
            return "NOT_FOUND";
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg.trim(), 0);
            android.graphics.drawable.Drawable d = ai.loadIcon(pm);
            if (d == null)
                return "NOT_FOUND";
            int size = 72;
            Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            android.graphics.Canvas canvas = new android.graphics.Canvas(bmp);
            d.setBounds(0, 0, size, size);
            d.draw(canvas);
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            bmp.compress(Bitmap.CompressFormat.PNG, 85, baos);
            return "ICON:" + Base64.getEncoder().encodeToString(baos.toByteArray());
        } catch (Exception e) {
            return "NOT_FOUND";
        }
    }

    public static String offlineCode(String primaryKey) {
        if (primaryKey == null || primaryKey.isEmpty())
            return "";
        return calculateDailyOfflineChallenge("offline-v2", primaryKey);
    }
    private static String calculateDailyOfflineChallenge(String deviceId, String masterPassword) {
        try {
            java.text.SimpleDateFormat sdf = new java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US);
            String dateStr = sdf.format(new java.util.Date());
            String input = (deviceId == null ? "" : deviceId) + ":" + dateStr + ":"
                + (masterPassword == null ? "" : masterPassword);
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(input.getBytes(StandardCharsets.UTF_8));
            int num = ((hash[0] & 0x7F) << 24) | ((hash[1] & 0xFF) << 16) | ((hash[2] & 0xFF) << 8)
                | (hash[3] & 0xFF);
            return String.format(java.util.Locale.US, "%06d", Math.abs(num % 1000000));
        } catch (Exception e) {
            return "";
        }
    }

    String verifyOfflineChallenge(String code) {
        if (code == null || code.trim().length() == 0)
            return "NO|empty-code";
        SharedPreferences p = getSharedPreferences("p", 0);
        String currentExpected = offlineCode(Credentials.read(p, "key"));
        if (code.trim().equals(currentExpected)) {
            childRestrictions.removeAllLimitations("offline emergency challenge");
            broadcast("Emergency offline challenge accepted! Limitations cleared.");
            return "OK|emergency-challenge-accepted";
        }
        return "NO|invalid-challenge";
    }

    void showCommandNotification(String title, String text) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.notify(2,
            new Notification.Builder(this, CHANNEL)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setSmallIcon(R.drawable.ic_notification_link)
                .build());
        broadcast(title + ": " + text);
    }

    void broadcast(String s) {
        sendBroadcast(new Intent("com.enigma.familylinklite.LOG").putExtra("msg", s));
    }
}
