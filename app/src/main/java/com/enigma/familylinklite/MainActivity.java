package com.enigma.familylinklite;

import android.Manifest;
import android.app.*;
import android.app.admin.DevicePolicyManager;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.*;
import android.media.*;
import android.net.*;
import android.net.wifi.WifiManager;
import android.os.*;
import android.provider.Settings;
import android.text.*;
import android.text.format.Formatter;
import android.view.*;
import android.widget.*;
import com.enigma.familylinklite.chat.ChatIcons;
import com.enigma.familylinklite.core.AppConfig;
import com.enigma.familylinklite.devices.ChildDevice;
import com.enigma.familylinklite.devices.DeviceProfile;
import com.enigma.familylinklite.network.CommandClient;
import com.enigma.familylinklite.network.PairingClient;
import com.enigma.familylinklite.protocol.CommandPacket;
import com.enigma.familylinklite.security.CryptoUtils;
import com.enigma.familylinklite.services.ChildServerService;
import com.enigma.familylinklite.services.ParentMonitorService;
import com.enigma.familylinklite.storage.AppIconCache;
import com.enigma.familylinklite.storage.AppLog;
import com.enigma.familylinklite.storage.BlockedAppEntry;
import com.enigma.familylinklite.storage.ChatStore;
import com.enigma.familylinklite.storage.CommandStatusStore;
import com.enigma.familylinklite.storage.DeviceStore;
import com.enigma.familylinklite.storage.PermissionReport;
import com.enigma.familylinklite.storage.SavedConnection;
import com.enigma.familylinklite.ui.LanguageManager;
import com.enigma.familylinklite.ui.StatusFormatter;
import com.enigma.familylinklite.ui.UiFactory;
import com.enigma.familylinklite.ui.screens.ChildHomeScreen;
import com.enigma.familylinklite.ui.screens.ChildRequestScreen;
import com.enigma.familylinklite.ui.screens.SetupWizard;
import com.enigma.familylinklite.ui.screens.StartScreen;
import com.enigma.familylinklite.updates.UpdateChecker;
import com.enigma.familylinklite.updates.VersionUtils;
import com.google.zxing.*;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.integration.android.IntentIntegrator;
import com.google.zxing.integration.android.IntentResult;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import org.json.*;

public class MainActivity extends Activity {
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

        public DiscoveredChildDevice(String ip, String name, String version, String ready, String code, long now) {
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

    final java.util.concurrent.ConcurrentHashMap<String, DiscoveredChildDevice> liveDiscoveredChildren = new java.util.concurrent.ConcurrentHashMap<>();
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
    Runnable dashboardConnectionLoop=new Runnable(){public void run(){if(!dashboardConnectionActive)return;if(dashboardHeartbeatMode)prototypeHeartbeat();else prototypeRefresh("dashboard".equals(currentScreen));handler.postDelayed(this,dashboardHeartbeatMode?heartbeatDelayMs():12000);}};

    public void onCreate(Bundle b){
        installCrashLogger();
        super.onCreate(b);
        LanguageManager.applySavedLocale(this);
        migrateUiDefaults();
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        ensureParentNotificationChannels();
        ensureIds();
        checkForUpdatesInBackground();
        dismissIncomingNotificationIfAny();
        startBackgroundDeviceSync();
        handleDeepLinkOrStart();
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);
        setIntent(intent);
        dismissIncomingNotificationIfAny();
        if(intent!=null&&"child_dashboard".equals(intent.getStringExtra("open"))){childPairingDetailsVisible=false;showChild();return;}
        if(intent!=null&&"child_settings".equals(intent.getStringExtra("open"))){showChildSettingsGate();return;}
        if(intent!=null&&"child_requests".equals(intent.getStringExtra("open"))){showChildAskParentScreen();return;}
        handleDeepLinkOrStart();
    }
    void dismissIncomingNotificationIfAny(){
        try{
            NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
            if(nm!=null){
                nm.cancel(31);
                nm.cancel(32);
                nm.cancel(100);
                nm.cancel(101);
                nm.cancel(ParentMonitorService.NOTIFICATION_ID);
            }
        }catch(Exception ignored){}
    }
    void startBackgroundDeviceSync(){
        SharedPreferences p=getSharedPreferences("p",0);
        if("parent".equals(p.getString("role",""))){
            startDiscoveryListener();
            requestChildDiscovery();
            List<ChildDevice> devices=DeviceStore.getAllDevices(this);
            for(ChildDevice d:devices){
                if(d!=null&&d.ip!=null&&d.ip.length()>0&&key!=null){
                    new CommandClient(this).send(d.ip,key,"usage","today",resp->{
                        try{
                            DeviceStore.updateFromUsageResponse(this,d.id,resp);
                        }catch(Exception ignored){}
                    },err->{});
                }
            }
        }
    }
    void migrateUiDefaults(){SharedPreferences p=getSharedPreferences("p",0);SharedPreferences.Editor e=p.edit();boolean changed=false;if(!p.getBoolean("lightUiDefaultV1",false)){e.putString("themeMode","light").putBoolean("lightUiDefaultV1",true);changed=true;}if(!p.getBoolean("darkUiDefault2918",false)){e.putBoolean("darkUiDefault2918",true);changed=true;}if(changed)e.apply();}
    void checkForUpdatesInBackground(){try{UpdateChecker.checkLatestRelease(this,DEFAULT_REPO,null);}catch(Exception ignored){}}
    void handleDeepLinkOrStart(){Intent launch=getIntent();if(launch!=null&&"unlock_request".equals(launch.getStringExtra("open"))){if(shouldRequireParentLockNow()){pendingSecureAction="unlock_request";authPromptLaunched=false;showParentAppLock();return;}unlockedThisRun=true;showUnlockRequestScreen();return;}if(launch!=null&&"child_dashboard".equals(launch.getStringExtra("open"))){showChild();return;}if(launch!=null&&"child_settings".equals(launch.getStringExtra("open"))){showChildSettingsGate();return;}if(launch!=null&&"child_requests".equals(launch.getStringExtra("open"))){showChildAskParentScreen();return;}Uri u=launch!=null?launch.getData():null;if(u!=null&&"family-link".equals(u.getScheme())&&"pair".equals(u.getHost())){String code=u.getQueryParameter("code");getSharedPreferences("p",0).edit().putString("pendingPairCode",code==null?"":code).apply();showParentConnection(code==null?"":code);return;}if(u!=null&&"family-link".equals(u.getScheme())&&"add-parent".equals(u.getHost())){handleAddParentInvite(u);return;}showStartOrSaved();}
    void ensureIds(){SharedPreferences p=getSharedPreferences("p",0);SharedPreferences.Editor e=p.edit();boolean changed=false;if(p.getString("localDeviceId","").length()==0){e.putString("localDeviceId",UUID.randomUUID().toString()).putString("parentName","Parent Control");changed=true;}if(p.getString("childInternalId","").length()==0){e.putString("childInternalId","child-"+UUID.randomUUID().toString());changed=true;}if(changed)e.apply();}
    void showStartOrSaved(){
        SavedConnection c=new SavedConnection(this);
        String role=c.role();
        SharedPreferences p=getSharedPreferences("p",0);
        boolean setupDone=p.getBoolean("setupCompleted",false);
        if(c.hasParentConnection()){
            int devCount = DeviceStore.count(this);
            if(devCount > 0){
                DeviceStore.syncActiveDeviceToLegacyPrefs(this);
            }
            childIp=c.childIp();
            key=c.parentKeyBytesOrNull();
            if(!unlockedThisRun&&p.getBoolean("parentLockConfigured",false)&&p.getBoolean("requireUnlockOnStart",true)){
                authPromptLaunched=false;
                showParentAppLock();
                return;
            }
            unlockedThisRun=true;
            if(!setupDone){
                showSetupStep3();
            } else if(devCount > 1) {
                showHomeScreen();
            } else {
                showJavaDashboardPrototype();
            }
        } else if(role.equals("child")){
            if(p.getBoolean("setupCompleted",false)||p.getBoolean("childConnected",false)||p.getBoolean("childLinked",false)){
                startActivity(new Intent(this,ChildLauncherActivity.class));
                finish();
                return;
            }
            showChild();
        } else {
            showStart();
        }
    }
    @Override public void onBackPressed(){
        if(sidePanel!=null&&sidePanel.isShowing()){sidePanel.dismiss();return;}
        if(isHomeScreen()){
            long now=System.currentTimeMillis();
            if(now-lastDashboardBackMs<1600){
                moveTaskToBack(true);
            } else {
                lastDashboardBackMs=now;
                toast("Press Back again to leave Parental-Link");
            }
            return;
        }
        goDashboardFromTopBar();
    }
    boolean isHomeScreen(){
        if(DeviceStore.count(this) > 1){
            return "home".equals(currentScreen)||"device_hub".equals(currentScreen)||"child".equals(currentScreen)||"child_ready".equals(currentScreen)||"start".equals(currentScreen);
        }
        return "dashboard".equals(currentScreen)||"child".equals(currentScreen)||"child_ready".equals(currentScreen)||"start".equals(currentScreen);
    }
    void goDashboardFromTopBar(){
        SharedPreferences p=getSharedPreferences("p",0);
        SavedConnection c=new SavedConnection(this);
        if(c.hasParentConnection()&&unlockedThisRun){
            if(DeviceStore.count(this) > 1){
                if("home".equals(currentScreen)||"device_hub".equals(currentScreen)){
                    return;
                }
                showHomeScreen();
                return;
            }
            showJavaDashboardPrototype();
            return;
        }
        if("child".equals(p.getString("role",""))){showChild();return;}
        showStartOrSaved();
    }
    protected void onDestroy(){try{if(br!=null)unregisterReceiver(br);}catch(Exception ignored){}super.onDestroy();}
    @Override protected void onPause(){dashboardHeartbeatMode=true;super.onPause();}
    @Override protected void onStop(){super.onStop();if(shouldLockParentWhenHidden())unlockedThisRun=false;}
    @Override protected void onResume(){
        super.onResume();
        if(shouldShowParentLockOnResume()){authPromptLaunched=false;showParentAppLock();return;}
        if("setup_step3".equals(currentScreen)){showSetupStep3();return;}
        startBackgroundDeviceSync();
        if(dashboardConnectionActive||"dashboard".equals(currentScreen))startDashboardConnectionLoop(true);
    }
    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults){super.onRequestPermissionsResult(requestCode, permissions, grantResults);if("setup_step3".equals(currentScreen)){showSetupStep3();}}
    boolean shouldLockParentWhenHidden(){SavedConnection c=new SavedConnection(this);return c.hasParentConnection()&&getSharedPreferences("p",0).getBoolean("parentLockConfigured",false)&&getSharedPreferences("p",0).getBoolean("requireUnlockOnStart",true)&&!"parent_app_lock".equals(currentScreen)&&!credentialPromptActive;}
    boolean shouldShowParentLockOnResume(){SavedConnection c=new SavedConnection(this);return c.hasParentConnection()&&getSharedPreferences("p",0).getBoolean("parentLockConfigured",false)&&getSharedPreferences("p",0).getBoolean("requireUnlockOnStart",true)&&!unlockedThisRun&&!"parent_app_lock".equals(currentScreen)&&!credentialPromptActive;}
    boolean shouldRequireParentLockNow(){SavedConnection c=new SavedConnection(this);return c.hasParentConnection()&&getSharedPreferences("p",0).getBoolean("parentLockConfigured",false)&&getSharedPreferences("p",0).getBoolean("requireUnlockOnStart",true)&&!unlockedThisRun;}
    protected void onActivityResult(int requestCode,int resultCode,Intent data){if(requestCode==AUTH_REQUEST){credentialPromptActive=false;if(resultCode==RESULT_OK){unlockParentApp("biometrics");}else toast("Unlock cancelled");return;}IntentResult result=IntentIntegrator.parseActivityResult(requestCode,resultCode,data);if(result!=null){if(result.getContents()!=null)handlePairQr(result.getContents().trim());else toast("QR scan cancelled");return;}super.onActivityResult(requestCode,resultCode,data);}

    void addLog(String msg){AppLog.add(this,msg);}
    void addLog(String category,String severity,String summary,String details){AppLog.add(this,category,severity,summary,details);}
    TextView tv(String s,int sp){return UiFactory.text(this,s,sp);} Button btn(String s){return UiFactory.button(this,s);} EditText oneLine(String hint){return UiFactory.oneLine(this,hint);} EditText edit(String hint){return UiFactory.multiLine(this,hint);} String tr(int id){return getString(id);}
    boolean isSetupScreen(){
        return "start".equals(currentScreen)||"pair_parent".equals(currentScreen)||"setup_step3".equals(currentScreen)||"parent_lock_setup".equals(currentScreen)||"pair_master_password".equals(currentScreen)||"crash_log".equals(currentScreen);
    }
    void base(String title){
        clearUiCallbacks();
        root=UiFactory.attachRoot(this);
        SharedPreferences p=getSharedPreferences("p",0);
        boolean parentNav=showParentBottomNav();
        boolean setupDone=p.getBoolean("setupCompleted",false);
        boolean allowMenu=setupDone && !isSetupScreen();
        String displayTitle = (title != null && title.trim().length() > 0) ? title.trim() : "Parental-Link";
        boolean isRootScreen = DeviceStore.count(this) > 1 ? ("home".equals(currentScreen)||"start".equals(currentScreen)||"child".equals(currentScreen)) : ("dashboard".equals(currentScreen)||"home".equals(currentScreen)||"start".equals(currentScreen)||"child".equals(currentScreen));
        UiFactory.addTopBar(this,root,p,isRootScreen?(allowMenu?(parentNav?null:v->showUserMenu()):null):null,isRootScreen?null:v->goDashboardFromTopBar(),displayTitle);
        addParentBottomBarIfNeeded(root,displayTitle);
        attachDashboardSwipe(root);
        log=tv("",14);
    }
    void fixedBase(String title){
        clearUiCallbacks();
        root=UiFactory.attachFixedRoot(this);
        SharedPreferences p=getSharedPreferences("p",0);
        boolean parentNav=showParentBottomNav();
        boolean setupDone=p.getBoolean("setupCompleted",false);
        boolean allowMenu=setupDone && !isSetupScreen();
        String displayTitle = (title != null && title.trim().length() > 0) ? title.trim() : "Parental-Link";
        boolean isRootScreen = DeviceStore.count(this) > 1 ? ("home".equals(currentScreen)||"start".equals(currentScreen)||"child".equals(currentScreen)) : ("dashboard".equals(currentScreen)||"home".equals(currentScreen)||"start".equals(currentScreen)||"child".equals(currentScreen));
        UiFactory.addTopBar(this,root,p,isRootScreen?(allowMenu?(parentNav?null:v->showUserMenu()):null):null,isRootScreen?null:v->goDashboardFromTopBar(),displayTitle);
        addParentBottomBarIfNeeded(root,displayTitle);
        attachDashboardSwipe(root);
        log=tv("",14);
    }
    boolean showParentBottomNav(){try{return new SavedConnection(this).hasParentConnection()&&unlockedThisRun;}catch(Exception e){return false;}}
    void addParentBottomBarIfNeeded(LinearLayout contentRoot,String title){try{if(!showParentBottomNav())return;View scroll=(View)contentRoot.getParent();if(!(scroll instanceof ScrollView))return;ViewGroup shell=(ViewGroup)scroll.getParent();if(shell==null||shell.findViewWithTag("parent_bottom_bar")!=null)return;String active=bottomActionForScreen(title);LinearLayout bar=new LinearLayout(this);bar.setTag("parent_bottom_bar");bar.setOrientation(LinearLayout.HORIZONTAL);bar.setGravity(Gravity.CENTER);bar.setPadding(0,UiFactory.dp(this,4),0,UiFactory.dp(this,4));bar.setBackgroundColor(UiFactory.bg(this));shell.addView(bar,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,UiFactory.dp(this,76)));bar.addView(parentBottomItem("ic_menu_dashboard","Home","dashboard",active),new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.MATCH_PARENT,1));bar.addView(parentBottomItem("ic_menu_device","Devices","devices",active),new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.MATCH_PARENT,1));bar.addView(parentBottomItem("ic_proto_chat","Chat","quick_chat",active),new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.MATCH_PARENT,1));bar.addView(parentBottomItem("ic_menu_logs","Activity","logs",active),new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.MATCH_PARENT,1));bar.addView(parentBottomItem("ic_proto_more","Menu","menu",active),new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.MATCH_PARENT,1));}catch(Exception ignored){}}
    TextView parentBottomItem(String icon,String label,String action,String active){TextView item=tv(label,11);item.setGravity(Gravity.CENTER);item.setSingleLine(false);item.setIncludeFontPadding(false);item.setPadding(0,UiFactory.dp(this,3),0,0);boolean selected=action.equals(active);item.setTextColor(selected?UiFactory.blue():UiFactory.mutedTextColor(this));try{android.graphics.drawable.Drawable d=getResources().getDrawable(getResources().getIdentifier(icon,"drawable",getPackageName()));d.setTint(selected?UiFactory.blue():UiFactory.mutedTextColor(this));d.setBounds(0,0,UiFactory.dp(this,25),UiFactory.dp(this,25));item.setCompoundDrawables(null,d,null,null);item.setCompoundDrawablePadding(UiFactory.dp(this,3));}catch(Exception ignored){}item.setOnClickListener(v->{if("menu".equals(action))showUserMenu();else if("dashboard".equals(action)){if(DeviceStore.count(this)>1)showHomeScreen();else showJavaDashboardPrototype();}else handleMenuAction(action);});return item;}
    String bottomActionForScreen(String title){String t=title==null?"":title.toLowerCase(Locale.US);if(title==null||"dashboard".equals(currentScreen))return "dashboard";if(t.contains("device")||t.contains("pair")||t.contains("connection"))return "devices";if(t.contains("chat"))return "quick_chat";if(t.contains("log")||t.contains("activity"))return "logs";if("devices".equals(currentScreen)||"device_edit".equals(currentScreen)||"pair_parent".equals(currentScreen)||"pairing_recovery".equals(currentScreen))return "devices";if("quick_chat".equals(currentScreen))return "quick_chat";if("logs".equals(currentScreen)||"command_history".equals(currentScreen))return "logs";return "";}
    void clearUiCallbacks(){handler.removeCallbacksAndMessages(null);if(dashboardConnectionActive)handler.postDelayed(dashboardConnectionLoop,dashboardHeartbeatMode?heartbeatDelayMs():12000);}

    void installCrashLogger(){final Thread.UncaughtExceptionHandler previous=Thread.getDefaultUncaughtExceptionHandler();Thread.setDefaultUncaughtExceptionHandler((thread,throwable)->{try{writeCrashLog(throwable);}catch(Exception ignored){}if(previous!=null)previous.uncaughtException(thread,throwable);else System.exit(2);});}
    void writeCrashLog(Throwable throwable){try{StringWriter sw=new StringWriter();throwable.printStackTrace(new PrintWriter(sw));SharedPreferences p=getSharedPreferences("p",0);StringBuilder b=new StringBuilder();b.append("Parental-Link crash log\n");b.append("Time: ").append(new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss",java.util.Locale.US).format(new java.util.Date())).append("\n");b.append("Version: ").append(AppConfig.APP_VERSION).append("\n");b.append("Android: ").append(Build.VERSION.SDK_INT).append(" / ").append(Build.VERSION.RELEASE).append("\n");b.append("Device: ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL).append("\n");b.append("Thread: ").append(threadNameSafe()).append("\n");b.append("Last screen: ").append(currentScreen).append("\n");b.append("Role: ").append(p.getString("role","")).append("\n");b.append("Child IP: ").append(p.getString("childIp","")).append("\n");b.append("Has parent key: ").append(p.getString("parentKey","").length()>0).append("\n");b.append("Pairing mismatch: ").append(p.getBoolean("pairingMismatch",false)).append("\n");b.append("Last status ms: ").append(p.getLong("lastStatusMs",0)).append("\n\n");b.append(sw.toString());File f=new File(getFilesDir(),"parental-link-crash-log.txt");try(FileOutputStream out=new FileOutputStream(f,false)){out.write(b.toString().getBytes(StandardCharsets.UTF_8));}}catch(Exception ignored){}}
    String threadNameSafe(){try{return Thread.currentThread().getName();}catch(Exception e){return "unknown";}}
    String readCrashLogText(){try{File f=new File(getFilesDir(),"parental-link-crash-log.txt");if(!f.exists())return "No crash log found.";byte[] data=new byte[(int)Math.min(f.length(),200000)];try(FileInputStream in=new FileInputStream(f)){int n=in.read(data);return new String(data,0,Math.max(0,n),StandardCharsets.UTF_8);}}catch(Exception e){return "Could not read crash log: "+e.getMessage();}}
    void clearCrashLog(){try{new File(getFilesDir(),"parental-link-crash-log.txt").delete();toast("Crash log cleared");}catch(Exception e){toast("Could not clear crash log");}}
    void showCrashLogScreen(){base("Crash log");currentScreen="crash_log";TextView body=tv(readCrashLogText(),12);body.setTextIsSelectable(true);Button copy=btn("Copy crash log");Button clear=btn("Clear crash log");Button back=btn("Back");root.addView(tv("Copy this text and send it here if the app crashes.",14));root.addView(copy);root.addView(clear);root.addView(back);root.addView(body);copy.setOnClickListener(v->{try{((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(android.content.ClipData.newPlainText("Parental-Link crash log",readCrashLogText()));toast("Crash log copied");}catch(Exception e){toast("Copy failed");}});clear.setOnClickListener(v->{clearCrashLog();showCrashLogScreen();});back.setOnClickListener(v->showStartOrSaved());}
    protected void showSafeDashboardJava(){base("Parental-Link");currentScreen="safe_dashboard_java";root.addView(tv("Dashboard",22));root.addView(UiFactory.mutedText(this,"Open the parent dashboard, test the saved child connection, or repair pairing.",14));if(getSharedPreferences("p",0).getBoolean("childRemovalPending",false))root.addView(tv("Removal request sent. Authorisation is needed on the child device.",14));Button javaDash=UiFactory.primaryButton(this,"Open dashboard");Button test=btn("Test connection");Button devices=btn("Devices");Button pair=btn("Repair pairing");Button menu=btn("Menu");Button logBtn=btn("Show crash log");root.addView(javaDash);root.addView(test);root.addView(devices);root.addView(pair);root.addView(menu);root.addView(logBtn);javaDash.setOnClickListener(v->showJavaDashboardPrototype());test.setOnClickListener(v->{out("Testing connection...");cmdWithCallback("hello","",resp->{out(resp);},err->{out(err);});});devices.setOnClickListener(v->showDevicesScreen());pair.setOnClickListener(v->showParentConnection("",childIp));menu.setOnClickListener(v->showUserMenu());logBtn.setOnClickListener(v->showCrashLogScreen());root.addView(log);}

    protected void showJavaDashboardPrototype(){
        SharedPreferences p=getSharedPreferences("p",0);
        loadLatestSavedChild();
        ChildDevice activeDev=DeviceStore.getActiveDevice(this);
        String devTitle=activeDev!=null?activeDev.nickname:p.getString("childNickname","Child tablet");
        base(devTitle);
        currentScreen="dashboard";
        root.setPadding(0,UiFactory.dp(this,8),0,0);
        startDiscoveryListener();
        requestChildDiscovery();
        root.addView(prototypeConnectionCard(p,""));
        root.addView(prototypeNotificationCard(p));
        root.addView(prototypeActionsCard(p));
        root.addView(activityCard(p));
        root.addView(log);
        prototypeRefresh(false);
        startDashboardConnectionLoop(!dashboardConnectionActive||dashboardHeartbeatMode);
    }

    LinearLayout prototypeTopBar(String tag){
        LinearLayout bar=new LinearLayout(this);bar.setOrientation(LinearLayout.HORIZONTAL);bar.setGravity(Gravity.CENTER_VERTICAL);bar.setPadding(0,0,0,UiFactory.dp(this,12));
        TextView logo=tv("PL",15);logo.setGravity(Gravity.CENTER);logo.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);logo.setTextColor(Color.WHITE);logo.setIncludeFontPadding(false);
        android.graphics.drawable.GradientDrawable logoBg=new android.graphics.drawable.GradientDrawable();logoBg.setColor(UiFactory.blue());logoBg.setCornerRadius(UiFactory.dp(this,9));logo.setBackground(logoBg);
        bar.addView(logo,new LinearLayout.LayoutParams(UiFactory.dp(this,38),UiFactory.dp(this,38)));
        TextView title=tv("Parental-Link",20);title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);title.setPadding(UiFactory.dp(this,12),0,0,0);bar.addView(title,new LinearLayout.LayoutParams(0,UiFactory.dp(this,42),1));
        TextView pill=statusPill(tag,UiFactory.isDark(this)?Color.rgb(42,55,70):Color.rgb(90,120,160));bar.addView(pill);
        return bar;
    }

    LinearLayout prototypeConnectionCard(SharedPreferences p,String subtitle){
        LinearLayout card=dashboardCard();card.setPadding(0,0,0,0);card.setBackgroundColor(connectionCardColor());LinearLayout.LayoutParams cardLp=(LinearLayout.LayoutParams)card.getLayoutParams();cardLp.setMargins(0,0,0,0);card.setLayoutParams(cardLp);
        LinearLayout row=new LinearLayout(this);row.setOrientation(LinearLayout.HORIZONTAL);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(UiFactory.dp(this,12),UiFactory.dp(this,12),UiFactory.dp(this,12),UiFactory.dp(this,4));
        FrameLayout avatarWrap=new FrameLayout(this);
        TextView avatar=tv(deviceIconEmoji(p.getString("childIcon","\uD83D\uDCFA")),28);
        avatar.setGravity(Gravity.CENTER);
        avatar.setIncludeFontPadding(false);
        avatar.setPadding(0,0,0,0);
        android.graphics.drawable.GradientDrawable avBg=new android.graphics.drawable.GradientDrawable();
        avBg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        avBg.setColor(UiFactory.isDark(this)?Color.rgb(35,53,76):Color.rgb(214,232,255));
        avatar.setBackground(avBg);
        avatarWrap.addView(avatar,new FrameLayout.LayoutParams(UiFactory.dp(this,72),UiFactory.dp(this,72),Gravity.CENTER));
        ImageView editBadge=protoIcon("ic_proto_edit",Color.WHITE,18);
        editBadge.setBackground(UiFactory.rounded(this,UiFactory.blue(),18));
        editBadge.setPadding(UiFactory.dp(this,5),UiFactory.dp(this,5),UiFactory.dp(this,5),UiFactory.dp(this,5));
        FrameLayout.LayoutParams ebp=new FrameLayout.LayoutParams(UiFactory.dp(this,30),UiFactory.dp(this,30),Gravity.RIGHT|Gravity.BOTTOM);
        avatarWrap.addView(editBadge,ebp);
        View.OnClickListener openEdit=v->askDeviceDetails(false);
        avatarWrap.setOnClickListener(openEdit);
        editBadge.setOnClickListener(openEdit);
        LinearLayout.LayoutParams avlp=new LinearLayout.LayoutParams(UiFactory.dp(this,78),UiFactory.dp(this,78));
        avlp.setMargins(0,0,UiFactory.dp(this,10),0);
        row.addView(avatarWrap,avlp);
        LinearLayout info=new LinearLayout(this);info.setOrientation(LinearLayout.VERTICAL);
        LinearLayout head=new LinearLayout(this);head.setOrientation(LinearLayout.HORIZONTAL);head.setGravity(Gravity.CENTER_VERTICAL);
        TextView name=tv(new DeviceProfile(this).childNickname(),21);name.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);name.setSingleLine(true);name.setIncludeFontPadding(false);name.setPadding(0,0,UiFactory.dp(this,8),0);name.setOnClickListener(v->askDeviceDetails(false));head.addView(name,new LinearLayout.LayoutParams(0,UiFactory.dp(this,30),1));
        head.addView(statusPill(shortConnectionLine(),connectionColor()));info.addView(head);
        LinearLayout metrics=new LinearLayout(this);metrics.setOrientation(LinearLayout.HORIZONTAL);metrics.setGravity(Gravity.CENTER_VERTICAL);
        boolean live=childRecentlyConnected(p);
        metrics.addView(prototypeMetric("ic_proto_battery",live?p.getInt("remoteBattery",78)+"%":"---"),new LinearLayout.LayoutParams(0,UiFactory.dp(this,26),1));
        metrics.addView(prototypeMetric("ic_proto_wifi",live?"Wi-Fi connected":"---"),new LinearLayout.LayoutParams(0,UiFactory.dp(this,26),1));info.addView(metrics);
        long active=p.getLong("todayMinutes",-1);
        LinearLayout activeLine=prototypeIconInfoLine("ic_proto_hourglass",UiFactory.blue(),live&&active>=0?String.format(Locale.US,"Today %02d:%02d",active/60,active%60):"Today --:--","Active app time");
        activeLine.setOnClickListener(v->showTodayUsageBreakdown());
        info.addView(activeLine);
        info.addView(prototypeAppLine(live?currentAppDisplay():""));
        String state=live?(p.getBoolean("parentTimeoutActive",false)?"Timeout active":(p.getBoolean("parentChildDisabled",false)?"Device disabled":"Ready")):"Status unknown";
        String stateSub=live?(p.getBoolean("parentTimeoutActive",false)||p.getBoolean("parentChildDisabled",false)?"Active state":"Normal access"):"Waiting for live sync";
        LinearLayout stateRow=new LinearLayout(this);stateRow.setOrientation(LinearLayout.HORIZONTAL);stateRow.setGravity(Gravity.CENTER_VERTICAL);stateRow.addView(prototypeStateLine(state,stateSub),new LinearLayout.LayoutParams(0,UiFactory.dp(this,34),1));TextView refresh=tv("\u21BB",18);refresh.setGravity(Gravity.CENTER);refresh.setTextColor(UiFactory.blue());refresh.setPadding(0,0,0,0);refresh.setBackground(UiFactory.actionShape(this,UiFactory.isDark(this)?Color.rgb(18,25,33):Color.WHITE,11,UiFactory.border(this)));refresh.setOnClickListener(v->prototypeRefresh(true));stateRow.addView(refresh,new LinearLayout.LayoutParams(UiFactory.dp(this,42),UiFactory.dp(this,34)));info.addView(stateRow);
        row.addView(info,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));card.addView(row);
        return card;
    }

    LinearLayout prototypeMetric(String icon,String value){LinearLayout line=new LinearLayout(this);line.setOrientation(LinearLayout.HORIZONTAL);line.setGravity(Gravity.CENTER_VERTICAL);line.addView(protoIcon(icon,UiFactory.blue(),18),new LinearLayout.LayoutParams(UiFactory.dp(this,22),UiFactory.dp(this,22)));TextView v=UiFactory.mutedText(this,value,12);v.setSingleLine(true);v.setIncludeFontPadding(false);v.setGravity(Gravity.CENTER_VERTICAL);v.setPadding(UiFactory.dp(this,5),0,UiFactory.dp(this,4),0);line.addView(v,new LinearLayout.LayoutParams(0,UiFactory.dp(this,24),1));return line;}
    LinearLayout prototypeAppLine(String rawApp){String pkg=currentAppPackage(rawApp);String app=cleanCurrentAppName(rawApp);String category=currentAppCategory(rawApp);boolean unknown=app==null||app.trim().length()==0||"Unknown".equalsIgnoreCase(app.trim())||"Unavailable".equalsIgnoreCase(app.trim());LinearLayout line=new LinearLayout(this);line.setOrientation(LinearLayout.HORIZONTAL);line.setGravity(Gravity.CENTER_VERTICAL);line.setPadding(0,UiFactory.dp(this,2),0,UiFactory.dp(this,2));View icon=unknown?protoIcon("ic_proto_question",Color.rgb(245,160,45),28):currentAppIcon(pkg,app);line.addView(icon,new LinearLayout.LayoutParams(UiFactory.dp(this,28),UiFactory.dp(this,28)));LinearLayout texts=new LinearLayout(this);texts.setOrientation(LinearLayout.VERTICAL);TextView t=tv(unknown?"No app detected":app,13);t.setSingleLine(true);t.setIncludeFontPadding(false);t.setPadding(UiFactory.dp(this,8),0,0,0);TextView sub=UiFactory.mutedText(this,unknown?"Current app unavailable":("Current app"+(category.length()>0?" - "+category:"")),10);sub.setSingleLine(true);sub.setIncludeFontPadding(false);sub.setPadding(UiFactory.dp(this,8),0,0,0);texts.addView(t,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,UiFactory.dp(this,16)));texts.addView(sub,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,UiFactory.dp(this,13)));line.addView(texts,new LinearLayout.LayoutParams(0,UiFactory.dp(this,30),1));if(!unknown)line.setOnClickListener(v->showCurrentAppActions(rawApp));return line;}
    LinearLayout prototypeStateLine(String title,String sub){String icon=title.equals("Ready")?"ic_proto_check":(title.equals("Timeout active")?"ic_proto_bell":"ic_proto_lock");int color=title.equals("Ready")?UiFactory.green():(title.equals("Timeout active")?UiFactory.blue():UiFactory.red());return prototypeIconInfoLine(icon,color,title,sub);}
    LinearLayout prototypeIconInfoLine(String icon,int color,String title,String subtitle){LinearLayout line=new LinearLayout(this);line.setOrientation(LinearLayout.HORIZONTAL);line.setGravity(Gravity.CENTER_VERTICAL);line.setPadding(0,UiFactory.dp(this,1),0,UiFactory.dp(this,1));line.addView(protoIcon(icon,color,24),new LinearLayout.LayoutParams(UiFactory.dp(this,28),UiFactory.dp(this,30)));LinearLayout texts=new LinearLayout(this);texts.setOrientation(LinearLayout.VERTICAL);TextView t=tv(title,13);t.setSingleLine(true);t.setIncludeFontPadding(false);t.setPadding(UiFactory.dp(this,6),0,0,0);TextView sub=UiFactory.mutedText(this,subtitle,10);sub.setSingleLine(true);sub.setIncludeFontPadding(false);sub.setPadding(UiFactory.dp(this,6),0,0,0);texts.addView(t,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,UiFactory.dp(this,16)));texts.addView(sub,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,UiFactory.dp(this,13)));line.addView(texts,new LinearLayout.LayoutParams(0,UiFactory.dp(this,30),1));return line;}
    void showTodayUsageBreakdown(){String rows=getSharedPreferences("p",0).getString("todayUsageRows","").trim();if(rows.length()==0)rows="No app usage rows yet. Refresh the dashboard after the child grants Usage Access.";new AlertDialog.Builder(this).setTitle("Top apps today").setMessage(rows).setPositiveButton("OK",null).setNeutralButton("Refresh",(d,w)->prototypeRefresh(true)).show();}
    void showCurrentAppActions(String rawApp){String pkg=currentAppPackage(rawApp);String app=cleanCurrentAppName(rawApp);if(pkg.length()==0||app.length()==0||"Unavailable".equalsIgnoreCase(app)){toast("No current app detected");return;}String[] actions={"Timeout app","Block app","Stop until tomorrow"};new AlertDialog.Builder(this).setTitle(app).setItems(actions,(d,which)->{if(which==0)showAppTimeoutDialog(pkg,null);else if(which==1)cmdWithCallback("block_app",pkg,resp->{toast("App blocked");addLog("Commands","Info","Blocked current app",app);showJavaDashboardPrototype();},err->{toast("Block failed");out(err);});else cmdWithCallback("block_app",pkg+"|1440",resp->{toast("Stopped until tomorrow");addLog("Commands","Info","Stopped app until tomorrow",app);showJavaDashboardPrototype();},err->{toast("Stop failed");out(err);});}).show();}
    ImageView protoIcon(String name,int color,int sizeDp){ImageView icon=new ImageView(this);icon.setImageResource(getResources().getIdentifier(name,"drawable",getPackageName()));icon.setColorFilter(color);icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);icon.setPadding(UiFactory.dp(this,2),UiFactory.dp(this,2),UiFactory.dp(this,2),UiFactory.dp(this,2));return icon;}
    protected LinearLayout prototypeNotificationCard(SharedPreferences p){
        LinearLayout card=dashboardCard();LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)card.getLayoutParams();lp.height=UiFactory.dp(this,154);lp.setMargins(0,0,0,0);card.setLayoutParams(lp);
        int count=requestCount(p);int page=Math.min(p.getInt("requestPage",0),Math.max(0,count-1));boolean pending=count>0;String kind=requestKindAt(p,page);
        card.setPadding(UiFactory.dp(this,12),UiFactory.dp(this,10),UiFactory.dp(this,12),UiFactory.dp(this,10));card.setBackground(UiFactory.rounded(this,pending?(UiFactory.isDark(this)?Color.rgb(45,24,30):Color.rgb(255,242,244)):UiFactory.panel(this),16));
        LinearLayout head=new LinearLayout(this);head.setOrientation(LinearLayout.HORIZONTAL);head.setGravity(Gravity.CENTER_VERTICAL);head.addView(protoIcon(pending?"ic_proto_lock":"ic_proto_bell",pending?UiFactory.red():UiFactory.blue(),26),new LinearLayout.LayoutParams(UiFactory.dp(this,30),UiFactory.dp(this,30)));
        TextView title=tv("Requests",16);title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);title.setPadding(UiFactory.dp(this,7),0,0,0);title.setTextColor(pending?UiFactory.red():UiFactory.textColor(this));head.addView(title,new LinearLayout.LayoutParams(0,UiFactory.dp(this,32),1));if(pending)head.addView(statusPill(count>1?count+" \u203A":String.valueOf(count),UiFactory.red()));card.addView(head);
        if(pending){
            TextView msg=UiFactory.mutedText(this,requestText(p,kind),15);msg.setPadding(UiFactory.dp(this,30),UiFactory.dp(this,4),0,0);card.addView(msg,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,UiFactory.dp(this,42)));
            LinearLayout actions=new LinearLayout(this);actions.setOrientation(LinearLayout.HORIZONTAL);actions.setPadding(UiFactory.dp(this,30),UiFactory.dp(this,10),0,0);
            if("unlock".equals(kind)){Button primary=UiFactory.primaryButton(this,"Allow now");Button secondary=btn("Snooze 15 min");actions.addView(primary,new LinearLayout.LayoutParams(0,UiFactory.dp(this,38),1));actions.addView(secondary,new LinearLayout.LayoutParams(0,UiFactory.dp(this,38),1));primary.setOnClickListener(v->prototypeAllowRequest());secondary.setOnClickListener(v->prototypeSnoozeRequest());}
            else if("removal".equals(kind)){Button open=btn("Open devices");actions.addView(open,new LinearLayout.LayoutParams(0,UiFactory.dp(this,38),1));open.setOnClickListener(v->showDevicesScreen());}
            else{Button open=btn("Review");Button ignore=btn("Ignore 1 week");actions.addView(open,new LinearLayout.LayoutParams(0,UiFactory.dp(this,38),1));actions.addView(ignore,new LinearLayout.LayoutParams(0,UiFactory.dp(this,38),1));open.setOnClickListener(v->showTroubleshootingScreen());ignore.setOnClickListener(v->ignoreSecurityAttention());}
            card.addView(actions);if(count>1){TextView hint=UiFactory.mutedText(this,"Swipe for other requests",11);hint.setPadding(UiFactory.dp(this,30),0,0,0);card.addView(hint,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,UiFactory.dp(this,18)));}
        }else{TextView empty=UiFactory.mutedText(this,"No requests",13);empty.setGravity(Gravity.CENTER_VERTICAL);empty.setPadding(UiFactory.dp(this,37),0,0,0);card.addView(empty,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,UiFactory.dp(this,92)));}
        final float[] sx=new float[1];card.setOnTouchListener((view,event)->{if(requestCount(getSharedPreferences("p",0))<2)return false;switch(event.getAction()){case MotionEvent.ACTION_DOWN:sx[0]=event.getX();return true;case MotionEvent.ACTION_UP:float dx=event.getX()-sx[0];if(Math.abs(dx)>80){SharedPreferences pp=getSharedPreferences("p",0);int c=requestCount(pp);int n=pp.getInt("requestPage",0)+(dx<0?1:-1);if(n<0)n=c-1;if(n>=c)n=0;pp.edit().putInt("requestPage",n).apply();showJavaDashboardPrototype();return true;}}return false;});return card;
    }
    String prototypeNotificationText(SharedPreferences p){if(p.getBoolean("childRemovalPending",false))return "Removal authorisation is waiting on the child device.";return "Child asked to unlock: "+p.getString("childUnlockRequestReason","limitation");}
    protected LinearLayout prototypeActionsCard(SharedPreferences p){LinearLayout wrap=new LinearLayout(this);wrap.setOrientation(LinearLayout.VERTICAL);wrap.setPadding(0,UiFactory.dp(this,2),0,0);LinearLayout.LayoutParams wlp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);wlp.setMargins(0,0,0,0);wrap.setLayoutParams(wlp);GridLayout grid=new GridLayout(this);grid.setColumnCount(4);grid.setRowCount(2);boolean disabled=p.getBoolean("parentChildDisabled",false);boolean timeout=p.getBoolean("parentTimeoutActive",false);addPrototypeAction(grid,disabled?"ic_proto_power":"ic_proto_lock",disabled?"Enable\ndevice":"Block\ndevice",disabled?UiFactory.green():UiFactory.red(),v->{if(getSharedPreferences("p",0).getBoolean("parentChildDisabled",false))cmdWithCallback("enable_use","dashboard_prototype",resp->{setLocalLockState(false);toast("Device enabled");showJavaDashboardPrototype();},err->{out(err);});else cmdWithCallback("disable_use","24h",resp->{setLocalLockState(true);toast("Device blocked");showJavaDashboardPrototype();},err->{out(err);});});addPrototypeAction(grid,timeout?"ic_proto_check":"ic_proto_hourglass",timeoutActionLabel(timeout,p),timeout?UiFactory.green():UiFactory.blue(),v->{if(getSharedPreferences("p",0).getBoolean("parentTimeoutActive",false))cmdWithCallback("stop_timeout","dashboard_prototype",resp->{setLocalTimeoutState(false);toast("Timeout stopped");showJavaDashboardPrototype();},err->{out(err);});else showPrototypeTimeoutDialog();});addPrototypeAction(grid,customSlotIcon(1),customSlotLabel(1),UiFactory.blue(),v->runCustomSlot(1));addPrototypeAction(grid,customSlotIcon(2),customSlotLabel(2),UiFactory.blue(),v->runCustomSlot(2));addPrototypeAction(grid,"ic_proto_volume","Media\nvolume",UiFactory.blue(),v->showVolumeScreen());addPrototypeAction(grid,"ic_proto_ping","Ping",UiFactory.blue(),v->cmd("ping","start"));addPrototypeAction(grid,"ic_proto_chat","Chat",UiFactory.blue(),v->showQuickChatScreen());addPrototypeAction(grid,"ic_proto_more","More",UiFactory.blue(),v->showDeviceActionsMenu());wrap.addView(grid,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));return wrap;}
    String timeoutActionLabel(boolean timeout,SharedPreferences p){if(!timeout)return "Start\ntimeout";long until=p.getLong("childLockUntil",0);long left=until-System.currentTimeMillis();if(left<=0)return "Stop\ntimeout";long sec=(left+999)/1000;long h=sec/3600;long m=(sec%3600)/60;long s=sec%60;String value=h>0?String.format(Locale.US,"%d:%02d",h,m):String.format(Locale.US,"%02d:%02d",m,s);return value+"\nleft";}
    void addPrototypeAction(GridLayout grid,String icon,String label,int color,View.OnClickListener click){LinearLayout tile=new LinearLayout(this);tile.setOrientation(LinearLayout.VERTICAL);tile.setGravity(Gravity.CENTER);boolean enabled=childRecentlyConnected(getSharedPreferences("p",0));tile.setClickable(true);tile.setAlpha(enabled?1f:0.45f);tile.setOnClickListener(enabled?click:v->{toast("Connect to child first");searchForChildOnNetwork("Action needs connection",true);});android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();bg.setColor(UiFactory.isDark(this)?Color.rgb(18,25,33):Color.WHITE);bg.setCornerRadius(UiFactory.dp(this,11));bg.setStroke(UiFactory.dp(this,1),UiFactory.border(this));tile.setBackground(bg);tile.setPadding(UiFactory.dp(this,2),UiFactory.dp(this,4),UiFactory.dp(this,2),UiFactory.dp(this,4));tile.addView(protoIcon(icon,enabled?color:UiFactory.mutedTextColor(this),25),new LinearLayout.LayoutParams(UiFactory.dp(this,30),UiFactory.dp(this,28)));TextView text=tv(label,11);text.setGravity(Gravity.CENTER);text.setSingleLine(false);text.setIncludeFontPadding(false);text.setPadding(0,UiFactory.dp(this,2),0,0);if(!enabled)text.setTextColor(UiFactory.mutedTextColor(this));tile.addView(text,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,UiFactory.dp(this,30)));GridLayout.LayoutParams lp=new GridLayout.LayoutParams();lp.width=0;lp.height=UiFactory.dp(this,68);lp.columnSpec=GridLayout.spec(GridLayout.UNDEFINED,1f);lp.setMargins(UiFactory.dp(this,3),UiFactory.dp(this,3),UiFactory.dp(this,3),UiFactory.dp(this,3));grid.addView(tile,lp);}
    void startDashboardConnectionLoop(boolean immediate){loadLatestSavedChild();dashboardConnectionActive=true;dashboardHeartbeatMode=false;handler.removeCallbacks(dashboardConnectionLoop);if(immediate)prototypeRefresh(true);handler.postDelayed(dashboardConnectionLoop,12000);}
    void loadLatestSavedChild(){SavedConnection c=new SavedConnection(this);if(c.hasParentConnection()){childIp=c.childIp();key=c.parentKeyBytesOrNull();}}
    void prototypeRefresh(){prototypeRefresh(true);}
    void prototypeRefresh(boolean redraw){loadLatestSavedChild();if(childIp==null||childIp.length()==0){searchForChildOnNetwork("No saved child IP",redraw);return;}cmdWithCallback("usage","today",resp->{clearConnectionSearch();TextView dummy=tv("",1);updateUsageViews(resp,dummy,null);rememberUsageRows(resp);refreshRemoteLockState(resp);refreshQuickMessageStatusQuiet();if(redraw&&"dashboard".equals(currentScreen))showJavaDashboardPrototype();},err->{searchForChildOnNetwork("Saved IP did not answer",redraw);out(err);if(redraw&&"dashboard".equals(currentScreen))showJavaDashboardPrototype();});}
    long heartbeatDelayMs(){if(quickChatDeliveryActive())return 3000L;if(getSharedPreferences("p",0).getBoolean("childUnlockRequestPending",false))return 5000L;if(heartbeatFailCount<=2)return 60000L;if(heartbeatFailCount==3)return 5L*60000L;if(heartbeatFailCount==4)return 15L*60000L;return 30L*60000L;}
    boolean quickChatDeliveryActive(){long until=getSharedPreferences("p",0).getLong("quickChatFastPollUntil",0);return until>System.currentTimeMillis();}
    void prototypeHeartbeat(){loadLatestSavedChild();if(childIp==null||childIp.length()==0){searchForChildOnNetwork("No saved child IP",false);return;}cmdWithCallback("hello","",resp->{clearConnectionSearch();heartbeatFailCount=0;heartbeatFailStart=0;heartbeatLastLogAt=0;updateStatusFromHello(resp);refreshQuickMessageStatusQuiet();},err->{searchForChildOnNetwork("Heartbeat could not reach child",false);long now=System.currentTimeMillis();heartbeatFailCount++;if(heartbeatFailStart==0)heartbeatFailStart=now;long delay=heartbeatDelayMs();if(heartbeatFailCount<=2||now-heartbeatLastLogAt>=delay){heartbeatLastLogAt=now;java.text.SimpleDateFormat fmt=new java.text.SimpleDateFormat("HH:mm",java.util.Locale.US);addLog("Connection","Error","Heartbeat failed","Failed from "+fmt.format(new java.util.Date(heartbeatFailStart))+" to "+fmt.format(new java.util.Date(now))+": "+err);}});}
    void updateStatusFromHello(String resp){try{SharedPreferences.Editor ed=getSharedPreferences("p",0).edit();String reportedP2Fp="";for(String line:(resp==null?"":resp).split("\\n")){if(line.startsWith("VERSION:"))ed.putString("remoteVersion",line.substring(8).trim());else if(line.startsWith("PROTOCOL:"))ed.putString("remoteProtocol",line.substring(9).trim());else if(line.startsWith("CAPABILITIES:"))ed.putString("remoteCapabilities",line.substring(13).trim());else if(line.startsWith("PERMISSIONS:"))ed.putString("remotePermissions",line.substring(12).trim());else if(line.startsWith("DND:"))ed.putString("remoteDnd",line.substring(4).trim());else if(line.startsWith("CHILD_ICON:"))ed.putString("childIcon",normalDeviceIcon(line.substring(11).trim()));else if(line.startsWith("BATTERY:")){try{ed.putInt("remoteBattery",Integer.parseInt(line.substring(8).trim()));}catch(Exception ignored){}}else if(line.startsWith("CHARGING:"))ed.putBoolean("remoteCharging",Boolean.parseBoolean(line.substring(9).trim()));else if(line.startsWith("WIFI_BARS:")){try{ed.putInt("remoteWifiBars",Integer.parseInt(line.substring(10).trim()));}catch(Exception ignored){}}else if(line.startsWith("CURRENT_APP:")){String app=line.substring(12).trim();ed.putString("lastCurrentApp",app).putString("lastCurrentPackage",currentAppPackage(app));}else if(line.startsWith("ASK_PARENT_REQUESTED:"))ed.putBoolean("childUnlockRequestPending",Boolean.parseBoolean(line.substring(21).trim()));else if(line.startsWith("ASK_PARENT_REASON:"))ed.putString("childUnlockRequestReason",line.substring(18).trim());else if(line.startsWith("ASK_PARENT_AT:")){try{ed.putLong("childUnlockRequestAt",Long.parseLong(line.substring(14).trim()));}catch(Exception ignored){}}else if(line.startsWith("SECOND_PARENT_FINGERPRINT:")){reportedP2Fp=line.substring(26).trim();}}applyRemoteLockState(resp,ed);liveStatusThisRun=true;ed.putLong("lastStatusMs",System.currentTimeMillis()).putBoolean("pairingMismatch",false).remove("pairingMismatchMessage").apply();if(reportedP2Fp.length()>0){String regFp=getSharedPreferences("p",0).getString("registeredSecondParentFingerprint","");ChildDevice act=DeviceStore.getActiveDevice(this);if(act!=null){act.secondParentFingerprint=reportedP2Fp;if(regFp.length()>0&&regFp.equals(reportedP2Fp)){act.hasRogueParentDetected=false;act.rogueParentFingerprint="";}else{act.hasRogueParentDetected=true;act.rogueParentFingerprint=reportedP2Fp;showRogueParentNotification(act.nickname,reportedP2Fp);}DeviceStore.saveOrUpdateDevice(this,act);}}if("dashboard".equals(currentScreen))runOnUiThread(()->showJavaDashboardPrototype());}catch(Exception e){addLog("Connection","Error","Heartbeat parse failed",e.getMessage());}}
    void showRogueParentNotification(String deviceName,String fingerprint){try{NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);String ch="security_alerts_v1";if(Build.VERSION.SDK_INT>=26){NotificationChannel c=new NotificationChannel(ch,"Parental-Link Security Alerts",NotificationManager.IMPORTANCE_HIGH);c.setDescription("Unauthorized parent access alerts");c.enableVibration(true);nm.createNotificationChannel(c);}Intent open=new Intent(this,MainActivity.class);open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP);PendingIntent pi=PendingIntent.getActivity(this,901,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);Notification.Builder b=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,ch):new Notification.Builder(this);b.setContentTitle("🚨 Unauthorized Parent Detected").setContentText("Unknown parent device sent commands to "+deviceName+". Tap to re-instate.").setStyle(new Notification.BigTextStyle().bigText("An unknown parent device (fingerprint: "+fingerprint+") sent commands to '"+deviceName+"'. Re-instate this device by removing and re-pairing to generate fresh security keys.")).setSmallIcon(R.drawable.ic_notification_link).setContentIntent(pi).setOngoing(true).setPriority(Notification.PRIORITY_MAX);nm.notify(901,b.build());}catch(Exception ignored){}}
    void clearRogueAlertsIfNoneRemaining(){try{boolean any=false;for(ChildDevice d:DeviceStore.getAllDevices(this)){if(d!=null&&d.hasRogueParentDetected){any=true;break;}}if(!any){NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);nm.cancel(901);}}catch(Exception ignored){}}
    void prototypeAllowRequest(){cmdWithCallback("enable_use","prototype_request",resp->{clearUnlockRequestLocal();setLocalLockState(false);setLocalTimeoutState(false);toast("Device enabled");showJavaDashboardPrototype();},err->{toast("Enable failed");out(err);});}
    void prototypeSnoozeRequest(){cmdWithCallback("snooze_ask_parent","15",resp->{clearUnlockRequestLocal();toast("Snoozed");showJavaDashboardPrototype();},err->{toast("Snooze failed");out(err);});}
    void ignoreSecurityAttention(){getSharedPreferences("p",0).edit().putLong("securityAttentionIgnoredUntil",System.currentTimeMillis()+7L*24L*60L*60L*1000L).apply();toast("Security attention hidden for 1 week");showJavaDashboardPrototype();}
    void showPrototypeTimeoutDialog(){showTimeoutPicker(true);}
    String currentAppPackage(String raw){String app=raw==null?"":raw.trim();int start=app.lastIndexOf('('),end=app.lastIndexOf(')');if(start>=0&&end>start)return app.substring(start+1,end).trim();if(app.startsWith("com.")||app.startsWith("org."))return app;return getSharedPreferences("p",0).getString("lastCurrentPackage","");}
    String currentAppCategory(String raw){String app=raw==null?"":raw.trim();int start=app.lastIndexOf('['),end=app.lastIndexOf(']');if(start>=0&&end>start)return app.substring(start+1,end).trim();return "";}
    View currentAppIcon(String pkg,String app){ImageView icon=new ImageView(this);try{if(pkg!=null&&pkg.length()>0){icon.setImageDrawable(getPackageManager().getApplicationIcon(pkg));icon.setScaleType(ImageView.ScaleType.CENTER_CROP);return icon;}}catch(Exception ignored){}if("YouTube".equalsIgnoreCase(app)||"youtube".equalsIgnoreCase(app)){icon.setImageResource(getResources().getIdentifier("mock_youtube_icon","drawable",getPackageName()));icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);return icon;}return protoIcon("ic_proto_question",Color.rgb(245,160,45),28);}


    void showParentAppLock(){currentScreen="parent_app_lock";lockBase();SharedPreferences p=getSharedPreferences("p",0);String savedMaster=parentMasterPassword();long lockUntil=p.getLong("pinLockUntil",0);long now=System.currentTimeMillis();boolean bioEnabled=p.getBoolean("parentBiometricUnlock",false)&&canUseDeviceCredential();root.addView(tv("Parental-Link",26));root.addView(tv(parentLockPurposeTitle(),18));root.addView(UiFactory.mutedText(this,"Use the parent master password. This is the same password used for child devices.",14));if(lockUntil>now){long sec=Math.max(1,(lockUntil-now+999)/1000);root.addView(tv("Too many wrong attempts. Try again in "+sec+" seconds.",16));handler.postDelayed(()->showParentAppLock(),Math.min(lockUntil-now,60000));return;}if(savedMaster.length()==0){showCreateParentMasterPassword(p);return;}if(!authPromptLaunched&&bioEnabled){authPromptLaunched=true;handler.postDelayed(()->launchDeviceCredential(),250);}TextView dots=tv("",32);dots.setGravity(Gravity.CENTER);root.addView(dots);final StringBuilder entered=new StringBuilder();GridLayout pad=new GridLayout(this);pad.setColumnCount(3);pad.setPadding(0,24,0,16);String[] labels=bioEnabled?new String[]{"1","2","3","4","5","6","7","8","9","Back","0","Bio"}:new String[]{"1","2","3","4","5","6","7","8","9","Back","0","Clear"};for(String label:labels){Button b=btn(label);pad.addView(b,new ViewGroup.LayoutParams(getResources().getDisplayMetrics().widthPixels/3-28,130));b.setOnClickListener(v->{String t=((Button)v).getText().toString();if(t.equals("Back")){if(entered.length()>0)entered.deleteCharAt(entered.length()-1);}else if(t.equals("Clear")){entered.setLength(0);}else if(t.equals("Bio")){launchDeviceCredential();}else{if(entered.length()<8)entered.append(t);}StringBuilder stars=new StringBuilder();for(int i=0;i<entered.length();i++)stars.append("* ");dots.setText(stars.toString());if(entered.length()>=4&&entered.toString().equals(savedMaster)){unlockParentApp("master password");}else if(entered.length()==8&&!entered.toString().equals(savedMaster)){registerWrongPinAttempt();}});}root.addView(pad);root.addView(tv(bioEnabled?"Biometrics are enabled. Master password remains the fallback.":"Biometric unlock can be enabled from Settings.",13));}
    String parentLockPurposeTitle(){if("add_parent".equals(pendingSecureAction))return "Authorize add parent";if("disable_parent_biometric".equals(pendingSecureAction)||"toggle_require_unlock_on_start".equals(pendingSecureAction))return "Authorize lock setting change";return "Unlock parent dashboard";}
    void lockBase(){clearUiCallbacks();root=UiFactory.attachRoot(this);root.setPadding(36,72,36,36);log=tv("",14);}
    boolean canUseDeviceCredential(){KeyguardManager km=(KeyguardManager)getSystemService(KEYGUARD_SERVICE);return Build.VERSION.SDK_INT>=21&&km!=null&&km.isDeviceSecure();}
    void launchDeviceCredential(){try{KeyguardManager km=(KeyguardManager)getSystemService(KEYGUARD_SERVICE);if(Build.VERSION.SDK_INT>=21&&km!=null&&km.isDeviceSecure()){Intent i=km.createConfirmDeviceCredentialIntent("Parental-Link",parentLockPurposeTitle());if(i!=null){credentialPromptActive=true;startActivityForResult(i,AUTH_REQUEST);}}}catch(Exception e){credentialPromptActive=false;toast("Biometric unlock unavailable");}}
    void unlockParentApp(String method){SharedPreferences.Editor e=getSharedPreferences("p",0).edit();e.putInt("pinFailCount",0).putLong("pinLockUntil",0).apply();unlockedThisRun=true;addLog("Parent app unlocked by "+method);String action=pendingSecureAction;pendingSecureAction="";if("add_parent".equals(action)){addLog("Security","Info","Add parent unlocked","Parent security unlock completed before showing second-parent QR");showAddParentScaffoldUnlocked();return;}if("unlock_request".equals(action)){showUnlockRequestScreen();return;}if("disable_parent_biometric".equals(action)){getSharedPreferences("p",0).edit().putBoolean("parentBiometricUnlock",false).putBoolean("parentLockConfigured",true).apply();addLog("Security","Info","Biometric unlock disabled","Parent lock check completed first");toast("Biometric unlock disabled");showSettingsScreen();return;}if("toggle_require_unlock_on_start".equals(action)){SharedPreferences p=getSharedPreferences("p",0);boolean current=p.getBoolean("requireUnlockOnStart",true);boolean next=!current;p.edit().putBoolean("requireUnlockOnStart",next).putBoolean("parentLockConfigured",true).apply();addLog("Security","Info","Require password on startup toggled","New value: "+next);toast(next?"Password required on startup":"Direct startup without password enabled");showSettingsScreen();return;}showJavaDashboardPrototype();}
    void registerWrongPinAttempt(){SharedPreferences p=getSharedPreferences("p",0);int fails=p.getInt("pinFailCount",0)+1;long[] delays={5000L,30000L,60000L,900000L,3600000L};long d=delays[Math.min(fails-1,delays.length-1)];p.edit().putInt("pinFailCount",fails).putLong("pinLockUntil",System.currentTimeMillis()+d).apply();addLog("Wrong parent master password attempt");toast("Wrong master password");showParentAppLock();}
    String parentMasterPassword(){SharedPreferences p=getSharedPreferences("p",0);String master=p.getString("masterPassword","");if(master.length()==0)master=p.getString("parentPassword","");if(master.length()==0){String oldPin=p.getString("appPin","");if(oldPin.length()>0){p.edit().putString("masterPassword",oldPin).putString("parentPassword",oldPin).putBoolean("masterPasswordSet",true).remove("appPin").apply();master=oldPin;}}return master;}
    void showCreateParentMasterPassword(SharedPreferences p){root.addView(tv("Create one 4 to 8 digit master password for this parent.",15));root.addView(UiFactory.mutedText(this,"This same password unlocks the parent app and supervises child device settings.",13));EditText p1=new EditText(this);p1.setHint("Master password");p1.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD);p1.setFilters(new InputFilter[]{new InputFilter.LengthFilter(8)});root.addView(p1);addNumericPad(p1,8,false);Button save=btn("Save master password and unlock");root.addView(save);save.setOnClickListener(v->{String a=p1.getText().toString().trim();if(a.length()<4||a.length()>8){toast("Use 4 to 8 digits");return;}p.edit().putString("masterPassword",a).putString("parentPassword",a).putBoolean("masterPasswordSet",true).remove("appPin").putInt("pinFailCount",0).putLong("pinLockUntil",0).apply();unlockParentApp("new master password");});}
    void addNumericPad(EditText target,int maxDigits,boolean compact){GridLayout pad=new GridLayout(this);pad.setColumnCount(3);pad.setPadding(0,UiFactory.dp(this,8),0,UiFactory.dp(this,8));for(String label:new String[]{"1","2","3","4","5","6","7","8","9","\u232B","0","Clear"}){Button b=btn(label);GridLayout.LayoutParams lp=new GridLayout.LayoutParams();lp.width=(getResources().getDisplayMetrics().widthPixels-UiFactory.dp(this,56))/3;lp.height=UiFactory.dp(this,compact?48:56);lp.setMargins(UiFactory.dp(this,3),UiFactory.dp(this,3),UiFactory.dp(this,3),UiFactory.dp(this,3));pad.addView(b,lp);b.setOnClickListener(v->{String t=((Button)v).getText().toString();String s=target.getText().toString();if(t.equals("\u232B")){if(s.length()>0)target.setText(s.substring(0,s.length()-1));}else if(t.equals("Clear"))target.setText("");else if(s.length()<maxDigits)target.setText(s+t);target.setSelection(target.getText().length());});}root.addView(pad);}
    void addLargeUnlockPad(EditText target,int maxDigits){GridLayout pad=new GridLayout(this);pad.setColumnCount(3);pad.setPadding(0,UiFactory.dp(this,8),0,UiFactory.dp(this,8));int wide=getResources().getConfiguration().screenWidthDp>=600?1:0;int keyWidth=Math.min((getResources().getDisplayMetrics().widthPixels-UiFactory.dp(this,64))/3,UiFactory.dp(this,wide==1?86:96));int keyHeight=UiFactory.dp(this,wide==1?46:54);for(String label:new String[]{"1","2","3","4","5","6","7","8","9","\u232B","0","Clear"}){Button b=btn(label);b.setTextSize(label.length()==1?20:13);GridLayout.LayoutParams lp=new GridLayout.LayoutParams();lp.width=keyWidth;lp.height=keyHeight;lp.setMargins(UiFactory.dp(this,3),UiFactory.dp(this,3),UiFactory.dp(this,3),UiFactory.dp(this,3));pad.addView(b,lp);b.setOnClickListener(v->{String t=((Button)v).getText().toString();String s=target.getText().toString();if(t.equals("\u232B")){if(s.length()>0)target.setText(s.substring(0,s.length()-1));}else if(t.equals("Clear"))target.setText("");else if(s.length()<maxDigits)target.setText(s+t);target.setSelection(target.getText().length());});}LinearLayout.LayoutParams plp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT);plp.gravity=Gravity.CENTER_HORIZONTAL;root.addView(pad,plp);}

    void showStart(){base("");currentScreen="start";StartScreen.render(this,root,new StartScreen.Actions(){public void chooseParent(){getSharedPreferences("p",0).edit().putString("role","parent").apply();showParentConnection("");}public void chooseChild(){getSharedPreferences("p",0).edit().putString("role","child").apply();showChild();}public void showCrashLog(){showCrashLogScreen();}});}

    protected void showConnectedParent(boolean autoRefresh){showJavaDashboardPrototype();}
    TextView parentMiniButton(String icon,String label){TextView b=tv(icon+"  "+label,12);b.setGravity(Gravity.CENTER);b.setSingleLine(true);b.setIncludeFontPadding(false);b.setBackground(UiFactory.rounded(this,UiFactory.panel2(this),13));b.setPadding(UiFactory.dp(this,4),0,UiFactory.dp(this,4),0);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,UiFactory.dp(this,42),1);lp.setMargins(UiFactory.dp(this,3),0,UiFactory.dp(this,3),0);b.setLayoutParams(lp);return b;}
    LinearLayout parentHeaderCard(SharedPreferences p){
        LinearLayout card=dashboardCard();
        card.setPadding(UiFactory.dp(this,14),UiFactory.dp(this,12),UiFactory.dp(this,14),UiFactory.dp(this,12));
        LinearLayout row=new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        TextView avatar=tv("Kid",18);
        avatar.setGravity(Gravity.CENTER);
        avatar.setIncludeFontPadding(false);
        android.graphics.drawable.GradientDrawable av=new android.graphics.drawable.GradientDrawable();
        av.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        av.setColor(UiFactory.isDark(this)?Color.rgb(34,52,77):Color.rgb(218,234,255));
        avatar.setBackground(av);
        LinearLayout.LayoutParams avlp=new LinearLayout.LayoutParams(UiFactory.dp(this,66),UiFactory.dp(this,66));
        avlp.setMargins(0,0,UiFactory.dp(this,13),0);
        row.addView(avatar,avlp);

        LinearLayout info=new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(0,0,0,0);

        LinearLayout head=new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView name=tv(new DeviceProfile(this).childNickname(),19);
        name.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        name.setSingleLine(true);
        name.setIncludeFontPadding(false);
        name.setPadding(0,0,UiFactory.dp(this,6),0);
        head.addView(name,new LinearLayout.LayoutParams(0,UiFactory.dp(this,28),1));
        head.addView(statusPill(shortConnectionLine(),connectionColor()));
        info.addView(head,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,UiFactory.dp(this,30)));

        LinearLayout metrics=new LinearLayout(this);
        metrics.setOrientation(LinearLayout.HORIZONTAL);
        metrics.setGravity(Gravity.CENTER_VERTICAL);
        TextView battery=smallMetric("BAT",p.getInt("remoteBattery",78)+"%");
        TextView wifi=smallMetric("WIFI","Wi-Fi connected");
        metrics.addView(battery,new LinearLayout.LayoutParams(0,UiFactory.dp(this,24),1));
        metrics.addView(wifi,new LinearLayout.LayoutParams(0,UiFactory.dp(this,24),1));
        info.addView(metrics);

        String app=cleanCurrentAppName(currentAppDisplay());
        info.addView(cardInfoLine("APP",app,"Current app"));
        String state=p.getBoolean("parentTimeoutActive",false)?"Timeout active":(p.getBoolean("parentChildDisabled",false)?"Device disabled":"Ready");
        String sub=p.getBoolean("parentTimeoutActive",false)||p.getBoolean("parentChildDisabled",false)?"Active state":"Normal access";
        info.addView(cardInfoLine(p.getBoolean("parentTimeoutActive",false)?"TIME":(p.getBoolean("parentChildDisabled",false)?"LOCK":"OK"),state,sub));

        row.addView(info,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));
        card.addView(row);
        if(p.getBoolean("pairingMismatch",false)){
            LinearLayout unlinkedBox=new LinearLayout(this);
            unlinkedBox.setOrientation(LinearLayout.VERTICAL);
            unlinkedBox.setPadding(UiFactory.dp(this,10),UiFactory.dp(this,8),UiFactory.dp(this,10),UiFactory.dp(this,8));
            unlinkedBox.setBackground(UiFactory.actionShape(this,UiFactory.isDark(this)?Color.rgb(45,24,30):Color.rgb(255,242,244),12,UiFactory.red()));
            LinearLayout.LayoutParams ubLp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
            ubLp.setMargins(0,UiFactory.dp(this,8),0,0);
            unlinkedBox.setLayoutParams(ubLp);

            TextView alertLabel=tv("\u26A0 Child device is unlinked or was reset",13);
            alertLabel.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            alertLabel.setTextColor(UiFactory.red());
            unlinkedBox.addView(alertLabel);

            TextView alertSub=UiFactory.mutedText(this,"Parent cannot send commands until the child tablet is re-paired.",12);
            alertSub.setPadding(0,UiFactory.dp(this,2),0,UiFactory.dp(this,6));
            unlinkedBox.addView(alertSub);

            LinearLayout actionRow=new LinearLayout(this);
            actionRow.setOrientation(LinearLayout.HORIZONTAL);
            Button rePairBtn=UiFactory.primaryButton(this,"Pair Again");
            Button removeBtn=btn("Remove Device");
            actionRow.addView(rePairBtn,new LinearLayout.LayoutParams(0,UiFactory.dp(this,40),1));
            actionRow.addView(removeBtn,new LinearLayout.LayoutParams(0,UiFactory.dp(this,40),1));
            unlinkedBox.addView(actionRow);

            rePairBtn.setOnClickListener(v->showParentConnection(""));
            removeBtn.setOnClickListener(v->confirmResetLocalPairing());
            card.addView(unlinkedBox);
        }
        return card;
    }
    TextView smallMetric(String icon,String text){
        TextView v=UiFactory.mutedText(this,icon+"  "+text,12);
        v.setSingleLine(true);
        v.setIncludeFontPadding(false);
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setPadding(0,0,UiFactory.dp(this,5),0);
        return v;
    }
    LinearLayout cardInfoLine(String icon,String title,String subtitle){
        LinearLayout line=new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(0,UiFactory.dp(this,1),0,UiFactory.dp(this,1));
        TextView ic=tv(icon,16);
        ic.setGravity(Gravity.CENTER);
        ic.setIncludeFontPadding(false);
        ic.setPadding(0,0,UiFactory.dp(this,7),0);
        line.addView(ic,new LinearLayout.LayoutParams(UiFactory.dp(this,26),UiFactory.dp(this,30)));
        LinearLayout texts=new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t=tv(title,13);
        t.setSingleLine(true);
        t.setIncludeFontPadding(false);
        t.setPadding(0,0,0,0);
        TextView sub=UiFactory.mutedText(this,subtitle,10);
        sub.setSingleLine(true);
        sub.setIncludeFontPadding(false);
        sub.setPadding(0,0,0,0);
        texts.addView(t,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,UiFactory.dp(this,16)));
        texts.addView(sub,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,UiFactory.dp(this,13)));
        line.addView(texts,new LinearLayout.LayoutParams(0,UiFactory.dp(this,30),1));
        return line;
    }
    String cleanCurrentAppName(String app){
        if(app==null||app.trim().length()==0||"unknown".equalsIgnoreCase(app.trim()))return "Unknown";
        String a=app.trim();
        int par=a.indexOf(" (");
        if(par>0)a=a.substring(0,par).trim();
        if(a.equals("com.sec.android.app.launcher"))return "One UI Home";
        if(a.equals("com.google.android.youtube"))return "YouTube";
        if(a.startsWith("com.")||a.startsWith("org."))return a.substring(a.lastIndexOf('.')+1);
        return a;
    }
    TextView statusPill(String text,int color){TextView v=tv(text,11);v.setSingleLine(true);v.setGravity(Gravity.CENTER);v.setTextColor(Color.WHITE);v.setIncludeFontPadding(false);android.graphics.drawable.GradientDrawable g=new android.graphics.drawable.GradientDrawable();g.setColor(color);g.setCornerRadius(UiFactory.dp(this,999));v.setBackground(g);v.setPadding(UiFactory.dp(this,8),0,UiFactory.dp(this,8),0);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,UiFactory.dp(this,22));lp.setMargins(0,UiFactory.dp(this,3),UiFactory.dp(this,6),UiFactory.dp(this,4));v.setLayoutParams(lp);return v;}
    String shortConnectionLine(){SharedPreferences p=getSharedPreferences("p",0);if(p.getBoolean("connectionSearchActive",false))return "Connecting: "+p.getString("connectionSearchStatus","searching");if(p.getBoolean("pairingMismatch",false))return "Unlinked / Reset";long last=p.getLong("lastStatusMs",0);if(!liveStatusThisRun||last<=0)return "No status";long age=(System.currentTimeMillis()-last)/60000;if(age<2)return "Online";if(age<30)return elapsedMinutesText(age)+" ago";return "Not connected";}
    int connectionColor(){SharedPreferences p=getSharedPreferences("p",0);if(p.getBoolean("connectionSearchActive",false))return Color.rgb(22,122,255);if(p.getBoolean("pairingMismatch",false))return UiFactory.red();long last=p.getLong("lastStatusMs",0);if(!liveStatusThisRun||last<=0)return Color.rgb(120,130,145);long age=(System.currentTimeMillis()-last)/60000;if(age<2)return UiFactory.green();if(age<30)return Color.rgb(245,160,45);return UiFactory.red();}
    int connectionCardColor(){SharedPreferences p=getSharedPreferences("p",0);if(!p.getBoolean("connectionSearchActive",false))return UiFactory.bg(this);boolean pulse=((System.currentTimeMillis()/800)%2)==0;return UiFactory.isDark(this)?(pulse?Color.rgb(8,14,20):Color.rgb(10,17,24)):(pulse?Color.rgb(246,249,253):Color.rgb(242,247,253));}
    LinearLayout parentActionsCard(SharedPreferences p){
        LinearLayout card=dashboardCard();
        card.setPadding(UiFactory.dp(this,10),UiFactory.dp(this,9),UiFactory.dp(this,10),UiFactory.dp(this,10));
        GridLayout grid=new GridLayout(this);grid.setColumnCount(4);grid.setPadding(0,0,0,0);
        boolean disabled=p.getBoolean("parentChildDisabled",false);boolean timeout=p.getBoolean("parentTimeoutActive",false);
        addParentTile(grid,disabled?"ic_proto_power":"ic_proto_lock",disabled?"Enable\ndevice":"Block\ndevice",disabled?UiFactory.green():UiFactory.red(),v->{if(getSharedPreferences("p",0).getBoolean("parentChildDisabled",false))cmdWithCallback("enable_use","dashboard",resp->{setLocalLockState(false);out(resp);showConnectedParent(false);},err->{out(err);});else cmdWithCallback("disable_use","24h",resp->{setLocalLockState(true);out(resp);showConnectedParent(false);},err->{out(err);});});
        addParentTile(grid,timeout?"ic_proto_check":"ic_proto_hourglass",timeoutActionLabel(timeout,p),timeout?UiFactory.green():UiFactory.blue(),v->{if(getSharedPreferences("p",0).getBoolean("parentTimeoutActive",false))cmdWithCallback("stop_timeout","dashboard",resp->{setLocalTimeoutState(false);out(resp);showConnectedParent(false);},err->{out(err);});else showTimeoutDialog();});
        addParentTile(grid,customSlotIcon(1),customSlotLabel(1),UiFactory.blue(),v->runCustomSlot(1));
        addParentTile(grid,customSlotIcon(2),customSlotLabel(2),UiFactory.blue(),v->runCustomSlot(2));
        addParentTile(grid,"ic_proto_volume","Media\nvolume",UiFactory.blue(),v->showVolumeScreen());
        addParentTile(grid,"ic_proto_ping","Ring\ndevice",UiFactory.blue(),v->cmd("ping","start"));
        addParentTile(grid,"ic_proto_chat","Chat",UiFactory.blue(),v->showQuickChatScreen());
        addParentTile(grid,"ic_proto_more","More",UiFactory.blue(),v->showDeviceActionsMenu());
        card.addView(grid);
        return card;
    }
    void addParentTile(GridLayout grid,String icon,String title,int accent,View.OnClickListener click){LinearLayout tile=new LinearLayout(this);tile.setOrientation(LinearLayout.VERTICAL);tile.setGravity(Gravity.CENTER);tile.setOnClickListener(click);android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();bg.setColor(UiFactory.isDark(this)?Color.rgb(24,33,43):Color.WHITE);bg.setCornerRadius(UiFactory.dp(this,12));bg.setStroke(UiFactory.dp(this,1),accent);tile.setBackground(bg);tile.addView(protoIcon(icon,accent,22),new LinearLayout.LayoutParams(UiFactory.dp(this,28),UiFactory.dp(this,24)));TextView label=tv(title,11);label.setGravity(Gravity.CENTER);label.setSingleLine(false);label.setIncludeFontPadding(false);tile.addView(label,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,UiFactory.dp(this,30)));int w=(getResources().getDisplayMetrics().widthPixels-UiFactory.dp(this,48))/4;GridLayout.LayoutParams lp=new GridLayout.LayoutParams();lp.width=w;lp.height=UiFactory.dp(this,68);lp.setMargins(UiFactory.dp(this,3),UiFactory.dp(this,2),UiFactory.dp(this,3),UiFactory.dp(this,2));grid.addView(tile,lp);}
    LinearLayout dashboardCard(){LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.VERTICAL);card.setPadding(UiFactory.dp(this,10),UiFactory.dp(this,8),UiFactory.dp(this,10),UiFactory.dp(this,8));card.setBackground(UiFactory.rounded(this,UiFactory.panel(this),16));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);lp.setMargins(0,UiFactory.dp(this,6),0,UiFactory.dp(this,2));card.setLayoutParams(lp);return card;}
    LinearLayout deviceStatusCard(SharedPreferences p){LinearLayout card=dashboardCard();LinearLayout top=new LinearLayout(this);top.setOrientation(LinearLayout.HORIZONTAL);top.setGravity(Gravity.CENTER_VERTICAL);TextView avatar=tv("Kid",18);avatar.setGravity(Gravity.CENTER);android.graphics.drawable.GradientDrawable av=new android.graphics.drawable.GradientDrawable();av.setShape(android.graphics.drawable.GradientDrawable.OVAL);av.setColor(UiFactory.isDark(this)?Color.rgb(37,54,76):Color.rgb(212,230,255));avatar.setBackground(av);top.addView(avatar,new LinearLayout.LayoutParams(UiFactory.dp(this,70),UiFactory.dp(this,70)));LinearLayout info=new LinearLayout(this);info.setOrientation(LinearLayout.VERTICAL);TextView name=tv(new DeviceProfile(this).childNickname(),22);name.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);info.addView(name);info.addView(UiFactory.mutedText(this,connectionLine(),13));String app=currentAppDisplay();info.addView(UiFactory.mutedText(this,"Battery "+p.getInt("remoteBattery",78)+"% - Wi-Fi connected",13));info.addView(UiFactory.mutedText(this,"Current app: "+app,13));String state=p.getBoolean("parentTimeoutActive",false)?"Timeout active":(p.getBoolean("parentChildDisabled",false)?"Device disabled":"Ready");info.addView(tv(state,15));top.addView(info,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));card.addView(top);if(p.getBoolean("pairingMismatch",false)){Button repair=btn("Repair pairing");card.addView(repair);repair.setOnClickListener(v->showRepairPairingScreen());}return card;}
    LinearLayout requestCard(SharedPreferences p){
        LinearLayout card=dashboardCard();
        int count=requestCount(p);int page=Math.min(p.getInt("requestPage",0),Math.max(0,count-1));boolean pending=count>0;
        LinearLayout.LayoutParams cardLp=(LinearLayout.LayoutParams)card.getLayoutParams();cardLp.height=UiFactory.dp(this,136);card.setLayoutParams(cardLp);
        card.setBackground(UiFactory.rounded(this,pending?(UiFactory.isDark(this)?Color.rgb(45,24,30):Color.rgb(255,242,244)):UiFactory.panel(this),16));
        LinearLayout head=new LinearLayout(this);head.setOrientation(LinearLayout.HORIZONTAL);head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=tv("Requests",16);title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);title.setTextColor(pending?UiFactory.red():UiFactory.textColor(this));title.setPadding(0,0,0,0);head.addView(title,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));
        if(count>1)head.addView(statusPill(String.valueOf(count),UiFactory.red()));
        card.addView(head);
        if(pending){
            String kind=requestKindAt(p,page);
            TextView msg=UiFactory.mutedText(this,requestText(p,kind),14);msg.setGravity(Gravity.CENTER_VERTICAL|Gravity.LEFT);msg.setPadding(0,UiFactory.dp(this,2),0,UiFactory.dp(this,2));card.addView(msg,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,UiFactory.dp(this,42)));
            LinearLayout row=new LinearLayout(this);row.setOrientation(LinearLayout.HORIZONTAL);
            if("unlock".equals(kind)){
                Button allow=UiFactory.primaryButton(this,"Allow now");Button snooze=btn("Snooze 15 min");row.addView(allow,new LinearLayout.LayoutParams(0,UiFactory.dp(this,38),1));row.addView(snooze,new LinearLayout.LayoutParams(0,UiFactory.dp(this,38),1));
                allow.setOnClickListener(v->cmdWithCallback("enable_use","parent_dashboard",resp->{clearUnlockRequestLocal();setLocalLockState(false);setLocalTimeoutState(false);toast("Device enabled");showConnectedParent(false);},err->{toast("Enable failed");out(err);}));
                snooze.setOnClickListener(v->cmdWithCallback("snooze_ask_parent","15",resp->{clearUnlockRequestLocal();toast("Snoozed");showConnectedParent(false);},err->{toast("Snooze failed");out(err);}));
            }else if("removal".equals(kind)){
                Button devices=btn("Open devices");row.addView(devices,new LinearLayout.LayoutParams(0,UiFactory.dp(this,38),1));devices.setOnClickListener(v->showDevicesScreen());
            }else{
                Button open=btn("Review");row.addView(open,new LinearLayout.LayoutParams(0,UiFactory.dp(this,38),1));open.setOnClickListener(v->showTroubleshootingScreen());
            }
            LinearLayout.LayoutParams rlp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,UiFactory.dp(this,40));rlp.setMargins(0,UiFactory.dp(this,6),0,0);card.addView(row,rlp);
            if(count>1)card.addView(UiFactory.mutedText(this,"Swipe left or right for other requests",11));
        }else{
            TextView empty=UiFactory.mutedText(this,"No requests",13);empty.setGravity(Gravity.CENTER_VERTICAL);empty.setPadding(0,0,0,0);card.addView(empty,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,UiFactory.dp(this,60)));
        }
        final float[] sx=new float[1];card.setOnTouchListener((view,event)->{if(requestCount(getSharedPreferences("p",0))<2)return false;switch(event.getAction()){case MotionEvent.ACTION_DOWN:sx[0]=event.getX();return true;case MotionEvent.ACTION_UP:float dx=event.getX()-sx[0];if(Math.abs(dx)>80){SharedPreferences pp=getSharedPreferences("p",0);int c=requestCount(pp);int n=pp.getInt("requestPage",0)+(dx<0?1:-1);if(n<0)n=c-1;if(n>=c)n=0;pp.edit().putInt("requestPage",n).apply();showConnectedParent(false);return true;}}return false;});
        return card;
    }
    boolean childRecentlyConnected(SharedPreferences p){long last=p.getLong("lastStatusMs",0);return liveStatusThisRun&&last>0&&(System.currentTimeMillis()-last)<2L*60L*1000L&&!p.getBoolean("connectionSearchActive",false)&&!p.getBoolean("pairingMismatch",false);}
    int requestCount(SharedPreferences p){if(!childRecentlyConnected(p))return 0;int c=0;if(p.getBoolean("childUnlockRequestPending",false))c++;if(p.getBoolean("childRemovalPending",false)||p.getBoolean("childRemovalRequested",false))c++;if(p.getBoolean("securityAttention",false)&&p.getLong("securityAttentionIgnoredUntil",0)<System.currentTimeMillis())c++;return c;}
    String requestKindAt(SharedPreferences p,int index){ArrayList<String> items=new ArrayList<>();if(!childRecentlyConnected(p))return "none";if(p.getBoolean("childUnlockRequestPending",false))items.add("unlock");if(p.getBoolean("childRemovalPending",false)||p.getBoolean("childRemovalRequested",false))items.add("removal");if(p.getBoolean("securityAttention",false)&&p.getLong("securityAttentionIgnoredUntil",0)<System.currentTimeMillis())items.add("attention");if(items.size()==0)return "none";return items.get(Math.max(0,Math.min(index,items.size()-1)));}
    String requestText(SharedPreferences p,String kind){if("unlock".equals(kind))return "Unlock requested - "+p.getString("childUnlockRequestReason","limitation");if("removal".equals(kind))return "Removal request is waiting for child authorisation.";if("attention".equals(kind))return p.getBoolean("pairingMismatch",false)?"Possible pairing mismatch. Repair pairing from troubleshooting.":"Security attention needs review.";return "No requests";}
    LinearLayout activityCard(SharedPreferences p){
        LinearLayout card=dashboardCard();
        card.setPadding(UiFactory.dp(this,14),UiFactory.dp(this,10),UiFactory.dp(this,14),UiFactory.dp(this,12));
        LinearLayout.LayoutParams clp=(LinearLayout.LayoutParams)card.getLayoutParams();
        clp.setMargins(0,0,0,UiFactory.dp(this,4));
        card.setLayoutParams(clp);

        // Header: Pulse / ECG wave + "Activity" on left, "View all" on right
        LinearLayout head=new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(0,0,0,UiFactory.dp(this,10));

        TextView pulseIcon=tv("\uD83D\uDCC8",16);
        pulseIcon.setPadding(0,0,UiFactory.dp(this,6),0);
        pulseIcon.setTextColor(UiFactory.blue());
        head.addView(pulseIcon);

        TextView t=tv("Activity",17);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setTextColor(UiFactory.textColor(this));
        head.addView(t,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));

        TextView view=tv("View all",14);
        view.setTextColor(UiFactory.blue());
        view.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);
        view.setOnClickListener(v->showLogsScreen());
        head.addView(view,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,UiFactory.dp(this,28)));
        card.addView(head);

        ArrayList<String[]> rows=dashboardActivityRows();
        if(rows.isEmpty()){
            rows.add(new String[]{"No recent activity","Delivered","","--:--","",""});
        }

        int count=0;
        for(String[] row:rows){
            if(count>0) card.addView(menuDivider());
            String devName = row.length>5?row[5]:"";
            card.addView(activityRow(row[0],row[1],row.length>2?row[2]:"",row.length>3?row[3]:"--:--",devName));
            if(++count>=6) break;
        }
        return card;
    }

    ArrayList<String[]> dashboardActivityRows(){
        SharedPreferences prefs=getSharedPreferences("p",0);
        ArrayList<String[]> rows=new ArrayList<>();
        java.text.SimpleDateFormat fmt=new java.text.SimpleDateFormat("hh:mm a",java.util.Locale.US);
        String cmd=prefs.getString("commandHistory","");
        java.util.HashSet<String> seen=new java.util.HashSet<>();
        ChildDevice activeDev = DeviceStore.getActiveDevice(this);
        String activeName = activeDev != null ? activeDev.nickname : prefs.getString("childNickname", "Child tablet");

        if(cmd.trim().length()>0){
            for(String raw:cmd.split("\\n")){
                String[] c=raw.split("\\|",-1);
                if(c.length<4)continue;
                String id=c.length>1?c[1]:"";
                if(id.length()>0&&!seen.add(id))continue;
                long at=0;
                try{at=Long.parseLong(c[0]);}catch(Exception ignored){}
                String command=c[2];
                String status=c[3];
                String details=c.length>4?c[4]:"";
                String value=c.length>5?c[5]:"";
                String label="quick_chat".equals(command)?quickMessageTitle(details,value):prettyCommandName(command);
                rows.add(new String[]{cleanActivityLabel(label),status,details,at>0?fmt.format(new java.util.Date(at)):"--:--",command,activeName});
                if(rows.size()>=6)return rows;
            }
        }
        String rawLogs=prefs.getString("logs","");
        if(rawLogs.trim().length()>0){
            for(String line:rawLogs.split("\\n")){
                if(line.trim().length()==0||line.contains("[Commands/"))continue;
                String status=line.contains("/Error]")?"Failed":(line.contains("/Warning]")?"Attention":"Delivered");
                rows.add(new String[]{cleanActivityLabel(AppLog.lineSummary(line)),status,"",logTime(line),"log",activeName});
                if(rows.size()>=6)break;
            }
        }
        return rows;
    }

    LinearLayout activityRow(String label,String status,String details,String time,String deviceName){
        LinearLayout row=new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0,UiFactory.dp(this,8),0,UiFactory.dp(this,8));

        // Action Icon badge (fixed 38x38dp, theme colored)
        int iconColor=UiFactory.blue();
        String glyph="\uD83D\uDD0A"; // speaker
        String lowLabel=label.toLowerCase(Locale.US);
        if(lowLabel.contains("timeout")||lowLabel.contains("hour")){
            glyph="\u23F3"; // hourglass
            iconColor=UiFactory.green();
        } else if(lowLabel.contains("ping")||lowLabel.contains("ring")){
            glyph="\uD83D\uDCF6"; // antenna
            iconColor=UiFactory.blue();
        } else if(lowLabel.contains("chat")||lowLabel.contains("message")){
            glyph="\uD83D\uDCAC"; // chat
            iconColor=UiFactory.blue();
        } else if(lowLabel.contains("block")||lowLabel.contains("enable")||lowLabel.contains("lock")){
            glyph="\uD83D\uDD12"; // lock
            iconColor=lowLabel.contains("enable")?UiFactory.green():UiFactory.red();
        } else if(lowLabel.contains("mute")){
            glyph="\uD83D\uDD07";
            iconColor=UiFactory.blue();
        }

        TextView circle=new TextView(this);
        circle.setText(glyph);
        circle.setTextSize(18);
        circle.setIncludeFontPadding(false);
        circle.setGravity(Gravity.CENTER);
        circle.setBackground(UiFactory.actionShape(this,UiFactory.isDark(this)?Color.rgb(24,34,48):Color.rgb(235,243,255),12,UiFactory.border(this)));
        LinearLayout.LayoutParams clp=new LinearLayout.LayoutParams(UiFactory.dp(this,38),UiFactory.dp(this,38));
        clp.setMargins(0,0,UiFactory.dp(this,10),0);
        row.addView(circle,clp);

        // Center: Title + Subtitle Column
        LinearLayout textCol=new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        String titleStr=label+" \u2014 "+status;
        TextView titleTv=tv(titleStr,14);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleTv.setTextColor(UiFactory.textColor(this));
        titleTv.setSingleLine(true);
        textCol.addView(titleTv);

        String subStr=(deviceName!=null&&deviceName.length()>0?(deviceName+" \u2022 "):"")+time;
        TextView subTv=UiFactory.mutedText(this,subStr,12);
        subTv.setSingleLine(true);
        textCol.addView(subTv);
        row.addView(textCol,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));

        // Right: Status dot
        int dotColor=UiFactory.green();
        if("Sending".equalsIgnoreCase(status)||"Pending".equalsIgnoreCase(status)){
            dotColor=UiFactory.blue();
        } else if("Failed".equalsIgnoreCase(status)||"Error".equalsIgnoreCase(status)||"Attention".equalsIgnoreCase(status)){
            dotColor=UiFactory.red();
        }
        TextView dot=tv("",1);
        dot.setBackground(UiFactory.rounded(this,dotColor,99));
        LinearLayout.LayoutParams dlp=new LinearLayout.LayoutParams(UiFactory.dp(this,8),UiFactory.dp(this,8));
        dlp.setMargins(UiFactory.dp(this,8),0,UiFactory.dp(this,4),0);
        row.addView(dot,dlp);

        if(details!=null&&details.length()>0){
            row.setOnClickListener(v->new AlertDialog.Builder(this).setTitle(label+" - "+status).setMessage(details).setPositiveButton("OK",null).show());
        }
        return row;
    }
    String statusIcon(String status){if("Delivered".equalsIgnoreCase(status)||"Executed".equalsIgnoreCase(status)||"Info".equalsIgnoreCase(status))return "\u2713";if("Sending".equalsIgnoreCase(status)||"Attention".equalsIgnoreCase(status))return "\u2026";if("Failed".equalsIgnoreCase(status)||"Error".equalsIgnoreCase(status))return "X";return "\u2022";}
    String cleanActivityLabel(String s){if(s==null)return "";return s.replace("\u274C","").replace("\u26A0\uFE0F","").replace("\u2705","").trim();}
    String logTime(String line){try{int sp=line.indexOf(' ');if(sp>0&&line.length()>=16)return line.substring(11,16);}catch(Exception ignored){}return "--:--";}
        void setLocalLockState(boolean disabled){getSharedPreferences("p",0).edit().putBoolean("parentChildDisabled",disabled).apply();}
    void setLocalTimeoutState(boolean active){getSharedPreferences("p",0).edit().putBoolean("parentTimeoutActive",active).apply();}
    void applyRemoteLockState(String resp,SharedPreferences.Editor ed){try{Boolean active=null;String mode="";long until=0;for(String line:(resp==null?"":resp).split("\\n")){if(line.startsWith("LOCK_ACTIVE:"))active=Boolean.parseBoolean(line.substring(12).trim());else if(line.startsWith("LOCK_MODE:"))mode=line.substring(10).trim();else if(line.startsWith("LOCK_UNTIL:")){try{until=Long.parseLong(line.substring(11).trim());}catch(Exception ignored){}}}if(active==null)return;boolean oldTimeout=getSharedPreferences("p",0).getBoolean("parentTimeoutActive",false);boolean oldDisabled=getSharedPreferences("p",0).getBoolean("parentChildDisabled",false);boolean timeout=active&&"timeout".equals(mode);boolean disabled=active&&!timeout;ed.putBoolean("parentTimeoutActive",timeout).putBoolean("parentChildDisabled",disabled).putString("childLockMode",mode).putLong("childLockUntil",until);if(oldTimeout&&!timeout)addLog("Activity","Info","Child tablet left timeout","Child reported timeout is no longer active");if(oldDisabled&&!disabled)addLog("Activity","Info","Child tablet unblocked","Child reported device block is no longer active");}catch(Exception e){addLog("Connection","Warning","Lock state parse failed",e.getMessage());}}
    void refreshRemoteLockState(String resp){SharedPreferences.Editor ed=getSharedPreferences("p",0).edit();applyRemoteLockState(resp,ed);ed.apply();}
    void rememberUsageRows(String resp){StringBuilder rows=new StringBuilder();boolean usage=false;int n=0;for(String line:(resp==null?"":resp).split("\\n")){String clean=line.trim();if(clean.equals("Usage today:")){usage=true;continue;}if(!usage||clean.length()==0)continue;if(clean.endsWith(" min")&&clean.contains(": ")){rows.append(clean).append("\n");if(++n>=20)break;}}getSharedPreferences("p",0).edit().putString("todayUsageRows",rows.toString().trim()).apply();}
    String customSlotLabel(int slot){String action=getSharedPreferences("p",0).getString("quickSlot"+slot,"");return action.length()==0?"Choose\naction":shortMenuLabel(action).replace(" ","\n");}
    String customSlotIcon(int slot){String action=getSharedPreferences("p",0).getString("quickSlot"+slot,"");String icon=menuIconDrawable(action);return icon.length()>0?icon:"ic_proto_plus";}
    void runCustomSlot(int slot){String action=getSharedPreferences("p",0).getString("quickSlot"+slot,"");if(action.length()==0)chooseQuickSlot(slot);else handleMenuAction(action);}
    String connectionLine(){SharedPreferences p=getSharedPreferences("p",0);if(p.getBoolean("pairingMismatch",false))return "Possible pairing mismatch";long last=p.getLong("lastStatusMs",0);if(last<=0)return "Connected locally - no child status yet";long age=(System.currentTimeMillis()-last)/60000;return age<2?"Online":"Last sync: "+elapsedMinutesText(age)+" ago";}
    String elapsedMinutesText(long min){if(min<1)return "just now";if(min<60)return min+" min";long h=min/60,m=min%60;return m==0?h+"h":h+"h "+m+"m";}
    String latestActivityLines(){SharedPreferences prefs=getSharedPreferences("p",0);StringBuilder sb=new StringBuilder("Activity\n");int n=0;String cmd=prefs.getString("commandHistory","");java.util.HashSet<String> seen=new java.util.HashSet<>();if(cmd.trim().length()>0){for(String row:cmd.split("\\n")){String[] c=row.split("\\|",-1);if(c.length<4)continue;String id=c.length>1?c[1]:"";if(id.length()>0&&!seen.add(id))continue;String command=c[2];String status=c[3];String details=c.length>4?c[4]:"";String value=c.length>5?c[5]:"";sb.append(compactActivityLine(command,status,details,value)).append("\n");if(++n>=3)break;}}String raw=prefs.getString("logs","");if(raw.trim().length()>0){for(String line:raw.split("\\n")){if(line.trim().length()==0)continue;if(line.contains("[Commands/"))continue;sb.append(AppLog.lineSummary(line)).append("\n");if(++n>=5)break;}}if(n==0)sb.append("No recent activity");return sb.toString().trim();}
    String compactActivityLine(String command,String status,String details,String value){if("quick_chat".equals(command)){String title=quickMessageTitle(details,value);return "Message: "+title+" - "+status;}return prettyCommandName(command)+" - "+status;}
    String quickMessageTitle(String details,String value){String d=details==null?"":details.trim();if(d.length()>0&&!d.equalsIgnoreCase("Delivered")&&!d.equalsIgnoreCase("Sending"))return d;String v=value==null?"":value;String[] parts=v.split("\\|",5);if(parts.length>=3)return (parts[1]+" "+parts[2]).trim();return "Chat";}
    String prettyCommandName(String command){if(command==null)return "Command";String c=command.trim();if(c.equals("volume"))return "Media volume";if(c.equals("disable_use"))return "Block device";if(c.equals("enable_use"))return "Enable device";if(c.equals("lock_timeout"))return "Start timeout";if(c.equals("stop_timeout"))return "Stop timeout";if(c.equals("remove_all_limitations"))return "Remove all limitations";if(c.equals("quick_chat"))return "Chat";if(c.equals("ping"))return "Ring device";return c.replace('_',' ');}
    void refreshParentDashboard(){cmdWithCallback("usage","today",resp->{TextView dummy=tv("",1);updateUsageViews(resp,dummy,null);rememberUsageRows(resp);refreshRemoteLockState(resp);addLog("Connection","Info","Parent dashboard refreshed","Child status updated");showConnectedParent(false);},err->{out(err);addLog("Connection","Warning","Parent dashboard refresh failed",err);});}
    void clearUnlockRequestLocal(){getSharedPreferences("p",0).edit().remove("childUnlockRequestPending").remove("childUnlockRequestReason").remove("childUnlockRequestAt").remove("childUnlockSnoozeUntil").remove("lastParentUnlockAlertAt").apply();}
    void showUnlockRequestScreen(){base("Unlock request");currentScreen="unlock_request";SharedPreferences p=getSharedPreferences("p",0);root.addView(tv("The child asked the parent to unlock the device.",17));root.addView(tv("Reason: "+p.getString("childUnlockRequestReason","limitation"),15));Button allow=btn("Allow / enable device now");Button snooze=btn("Snooze Ask Parent for 15 minutes");Button stop=btn("Stop timeout only");Button back=btn("Back to dashboard");root.addView(allow);root.addView(snooze);root.addView(stop);root.addView(back);allow.setOnClickListener(v->cmdWithCallback("enable_use","unlock_request",resp->{clearUnlockRequestLocal();toast("Device enabled");showConnectedParent(false);},err->{toast("Enable failed");out(err);}));snooze.setOnClickListener(v->cmdWithCallback("snooze_ask_parent","15",resp->{clearUnlockRequestLocal();toast("Snoozed");showConnectedParent(false);},err->{toast("Snooze failed");out(err);}));stop.setOnClickListener(v->cmdWithCallback("stop_timeout","unlock_request",resp->{clearUnlockRequestLocal();toast("Timeout stopped");showConnectedParent(false);},err->{toast("Stop timeout failed");out(err);}));back.setOnClickListener(v->showConnectedParent(false));root.addView(log);}
    void showVolumeScreen(){
        base("Volume & Sound");
        currentScreen="media_volume";
        SharedPreferences p=getSharedPreferences("p",0);
        boolean isMuted=p.getBoolean("parentMediaMuted",false);

        // Mute Action Card
        LinearLayout muteCard=settingsCard("🔇 Mute Control");
        TextView muteStatus=UiFactory.mutedText(this,isMuted?"⚠️ Media audio is currently muted on the child tablet.":"✓ Media audio is currently active on the child tablet.",13);
        muteStatus.setPadding(0,0,0,UiFactory.dp(this,8));
        muteCard.addView(muteStatus);

        Button muteBtn=UiFactory.primaryButton(this,isMuted?"🔊 Unmute child media":"🔇 Mute child media");
        if(isMuted) muteBtn.setBackground(UiFactory.actionShape(this,UiFactory.green(),14,UiFactory.green()));
        else muteBtn.setBackground(UiFactory.actionShape(this,UiFactory.red(),14,UiFactory.red()));
        muteCard.addView(muteBtn,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,UiFactory.dp(this,46)));
        muteBtn.setOnClickListener(v->toggleMediaMuteFromVolume());
        root.addView(muteCard);

        // Current Volume Levels Card
        LinearLayout curCard=settingsCard("🔊 Current Volume Levels");
        volumeControlRowInCard(curCard,"Media","media","current",UiFactory.textColor(this));
        volumeControlRowInCard(curCard,"Calls","calls","current",UiFactory.textColor(this));
        volumeControlRowInCard(curCard,"Notifications","notifications","current",UiFactory.textColor(this));
        root.addView(curCard);

        // Maximum Limit Caps Card
        LinearLayout limCard=settingsCard("⛔ Maximum Volume Caps");
        TextView limHelp=UiFactory.mutedText(this,"Prevents the child from turning volume higher than this limit.",12);
        limHelp.setPadding(0,0,0,UiFactory.dp(this,6));
        limCard.addView(limHelp);
        volumeControlRowInCard(limCard,"Media Cap","media","limit",UiFactory.red());
        volumeControlRowInCard(limCard,"Calls Cap","calls","limit",UiFactory.red());
        volumeControlRowInCard(limCard,"Notifications Cap","notifications","limit",UiFactory.red());
        root.addView(limCard);

        root.addView(log);
    }
    void volumeControlRowInCard(LinearLayout parent,String label,String stream,String mode,int color){
        SharedPreferences p=getSharedPreferences("p",0);
        String key="volume_"+mode+"_"+stream;
        String limitKey="volume_limit_"+stream;
        String currentKey="volume_current_"+stream;
        final int[] percent={p.getInt(key,p.getInt("parentVolume",50))};
        if("current".equals(mode))percent[0]=Math.min(percent[0],p.getInt(limitKey,100));
        LinearLayout row=new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0,UiFactory.dp(this,4),0,UiFactory.dp(this,4));
        LinearLayout labelBox=new LinearLayout(this);
        labelBox.setOrientation(LinearLayout.VERTICAL);
        labelBox.setGravity(Gravity.CENTER_VERTICAL);
        TextView name=tv(label,13);
        name.setTextColor(color);
        TextView value=tv(percent[0]+"%",12);
        value.setTextColor(color);
        labelBox.addView(name);
        labelBox.addView(value);
        Button down=btn("-");
        Button up=btn("+");
        compactStepButton(down);
        compactStepButton(up);
        SeekBar bar=new SeekBar(this);
        bar.setMax("current".equals(mode)?Math.max(0,p.getInt(limitKey,100)):100);
        bar.setProgress(percent[0]);
        row.addView(labelBox,new LinearLayout.LayoutParams(UiFactory.dp(this,104),UiFactory.dp(this,50)));
        row.addView(down,new LinearLayout.LayoutParams(UiFactory.dp(this,38),UiFactory.dp(this,42)));
        row.addView(bar,new LinearLayout.LayoutParams(0,UiFactory.dp(this,42),1));
        row.addView(up,new LinearLayout.LayoutParams(UiFactory.dp(this,38),UiFactory.dp(this,42)));
        parent.addView(row);
        Runnable send=()->{
            int maxAllowed="current".equals(mode)?p.getInt(limitKey,100):100;
            percent[0]=Math.max(0,Math.min(maxAllowed,percent[0]));
            SharedPreferences.Editor edit=p.edit().putInt(key,percent[0]).putInt("parentVolume",percent[0]);
            if("limit".equals(mode))edit.putInt(currentKey,Math.min(p.getInt(currentKey,percent[0]),percent[0]));
            edit.apply();
            value.setText(percent[0]+"%");
            bar.setMax("current".equals(mode)?Math.max(0,p.getInt(limitKey,100)):100);
            bar.setProgress(percent[0]);
            cmd("volume",stream+"|"+percent[0]+"|"+("current".equals(mode)?"current":"set"));
        };
        down.setOnClickListener(v->{percent[0]-=5;send.run();});
        up.setOnClickListener(v->{percent[0]+=5;send.run();});
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar s,int progress,boolean fromUser){
                int max="current".equals(mode)?p.getInt(limitKey,100):100;
                percent[0]=Math.max(0,Math.min(max,progress));
                value.setText(percent[0]+"%");
            }
            public void onStartTrackingTouch(SeekBar s){}
            public void onStopTrackingTouch(SeekBar s){send.run();}
        });
    }
    void compactStepButton(Button b){b.setPadding(0,0,0,0);b.setMinWidth(0);b.setMinHeight(0);b.setTextSize(17);}
    void toggleMediaMuteFromVolume(){
        SharedPreferences p=getSharedPreferences("p",0);
        boolean muted=p.getBoolean("parentMediaMuted",false);
        if(muted){
            cmdWithCallback("volume","media|"+p.getInt("volume_current_media",50)+"|unmute",resp->{
                p.edit().putBoolean("parentMediaMuted",false).apply();
                toast("Media unmuted on child tablet");
                showVolumeScreen();
            },err->{
                toast("Unmute failed");
                out(err);
            });
        }else{
            cmdWithCallback("volume","media|0|mute",resp->{
                p.edit().putBoolean("parentMediaMuted",true).apply();
                toast("Media muted on child tablet");
                showVolumeScreen();
            },err->{
                toast("Mute failed");
                out(err);
            });
        }
    }

    void showTimeoutDialog(){showTimeoutPicker(false);}
    void showTimeoutPicker(boolean prototype){final int[] minutes={Math.max(1,getSharedPreferences("p",0).getInt("lastTimeoutMinutes",5))};LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(UiFactory.dp(this,8),UiFactory.dp(this,8),UiFactory.dp(this,8),0);TextView value=tv("",34);value.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);value.setGravity(Gravity.CENTER);EditText input=oneLine("Minutes");input.setInputType(InputType.TYPE_CLASS_NUMBER);input.setGravity(Gravity.CENTER);input.setText(String.valueOf(minutes[0]));LinearLayout quick=new LinearLayout(this);quick.setOrientation(LinearLayout.HORIZONTAL);Button minus10=btn("-10");Button minus5=btn("-5");Button plus5=btn("+5");Button plus10=btn("+10");quick.addView(minus10,new LinearLayout.LayoutParams(0,UiFactory.dp(this,46),1));quick.addView(minus5,new LinearLayout.LayoutParams(0,UiFactory.dp(this,46),1));quick.addView(plus5,new LinearLayout.LayoutParams(0,UiFactory.dp(this,46),1));quick.addView(plus10,new LinearLayout.LayoutParams(0,UiFactory.dp(this,46),1));box.addView(value,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,UiFactory.dp(this,58)));box.addView(input,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,UiFactory.dp(this,54)));box.addView(quick);Runnable refresh=()->{if(minutes[0]<1)minutes[0]=1;if(minutes[0]>240)minutes[0]=240;value.setText(minutes[0]+" min");if(!input.getText().toString().equals(String.valueOf(minutes[0])))input.setText(String.valueOf(minutes[0]));};View.OnClickListener adjust=v->{String raw=input.getText().toString().trim();try{if(raw.length()>0)minutes[0]=Integer.parseInt(raw);}catch(Exception ignored){}if(v==minus10)minutes[0]-=10;else if(v==minus5)minutes[0]-=5;else if(v==plus5)minutes[0]+=5;else if(v==plus10)minutes[0]+=10;refresh.run();};minus10.setOnClickListener(adjust);minus5.setOnClickListener(adjust);plus5.setOnClickListener(adjust);plus10.setOnClickListener(adjust);refresh.run();new AlertDialog.Builder(this).setTitle("Start timeout").setMessage("Choose how long the child device should stay in timeout.").setView(box).setNegativeButton("Cancel",null).setPositiveButton("Start",(d,w)->{String raw=input.getText().toString().trim();try{if(raw.length()>0)minutes[0]=Integer.parseInt(raw);}catch(Exception ignored){}minutes[0]=Math.max(1,Math.min(240,minutes[0]));getSharedPreferences("p",0).edit().putInt("lastTimeoutMinutes",minutes[0]).apply();String m=String.valueOf(minutes[0]);cmdWithCallback("lock_timeout",m,resp->{setLocalTimeoutState(true);out(resp);if(prototype)showJavaDashboardPrototype();else showConnectedParent(false);},err->{out(err);});}).show();}

    void showParentConnection(String prefill){showParentConnection(prefill,"");}
    void showParentConnection(String prefill,String ipPrefill){
        base("Pair child device");
        currentScreen="pair_parent";
        getSharedPreferences("p",0).edit().remove("pairBroadcasts").remove("lastPairBroadcastIp").apply();
        liveDiscoveredChildren.clear();
        startDiscoveryListener();
        requestChildDiscovery();

        if(!getSharedPreferences("p",0).getBoolean("setupCompleted",false)){
            SetupWizard.renderStepHeader(this,root,2,"Pair with Child Tablet");
        }

        LinearLayout scanBanner=new LinearLayout(this);
        scanBanner.setOrientation(LinearLayout.VERTICAL);
        scanBanner.setPadding(UiFactory.dp(this,14),UiFactory.dp(this,12),UiFactory.dp(this,14),UiFactory.dp(this,12));
        scanBanner.setBackground(UiFactory.actionShape(this,UiFactory.panel(this),14,UiFactory.border(this)));

        LinearLayout scanHeader=new LinearLayout(this);
        scanHeader.setOrientation(LinearLayout.HORIZONTAL);
        scanHeader.setGravity(Gravity.CENTER_VERTICAL);
        TextView scanIcon=tv("\uD83D\uDD0E",18);
        scanIcon.setPadding(0,0,UiFactory.dp(this,8),0);
        pairSearchStatus=tv("Searching local Wi-Fi for child devices...",14);
        pairSearchStatus.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        pairSearchStatus.setPadding(0,0,0,0);
        scanHeader.addView(scanIcon);
        scanHeader.addView(pairSearchStatus,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));
        scanBanner.addView(scanHeader);

        android.widget.ProgressBar scanProgress=new android.widget.ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        scanProgress.setIndeterminate(true);
        scanBanner.addView(scanProgress,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,UiFactory.dp(this,6)));
        scanBanner.addView(UiFactory.mutedText(this,"Make sure the child tablet is turned on and showing the pairing screen on the same Wi-Fi network.",12));
        root.addView(scanBanner,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));

        pairCodeAlertNotice=tv("",13);
        pairCodeAlertNotice.setTextColor(Color.rgb(220,130,20));
        pairCodeAlertNotice.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        pairCodeAlertNotice.setPadding(UiFactory.dp(this,6),UiFactory.dp(this,4),UiFactory.dp(this,6),UiFactory.dp(this,4));
        pairCodeAlertNotice.setVisibility(View.GONE);
        root.addView(pairCodeAlertNotice);

        TextView discoveredTitle=sectionLabel("Discovered child devices");
        root.addView(discoveredTitle);

        pairDiscoveredContainer=new LinearLayout(this);
        pairDiscoveredContainer.setOrientation(LinearLayout.VERTICAL);
        root.addView(pairDiscoveredContainer);

        TextView qrTitle=sectionLabel("Direct QR scan");
        root.addView(qrTitle);

        LinearLayout qrCard=new LinearLayout(this);
        qrCard.setOrientation(LinearLayout.VERTICAL);
        qrCard.setPadding(UiFactory.dp(this,14),UiFactory.dp(this,12),UiFactory.dp(this,14),UiFactory.dp(this,12));
        qrCard.setBackground(UiFactory.actionShape(this,UiFactory.panel(this),14,UiFactory.border(this)));

        Button scan=UiFactory.primaryButton(this,"\uD83D\uDCF7 Scan Child QR Code");
        scan.setOnClickListener(v->startQrScanSafely());
        qrCard.addView(scan,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,UiFactory.dp(this,48)));

        TextView qrHint=UiFactory.mutedText(this,"Instantly pair by scanning the QR code shown on the child tablet pairing screen.",12);
        qrHint.setPadding(0,UiFactory.dp(this,6),0,0);
        qrCard.addView(qrHint);
        root.addView(qrCard);

        log.setMaxLines(5);
        root.addView(log);

        refreshDiscoveredChildrenUI();
        schedulePeriodicPairSearch();
    }

    void refreshDiscoveredChildrenUI(){
        if(pairDiscoveredContainer==null||!"pair_parent".equals(currentScreen))return;
        pairDiscoveredContainer.removeAllViews();
        long now=System.currentTimeMillis();
        java.util.ArrayList<DiscoveredChildDevice> active=new java.util.ArrayList<>();
        java.util.HashSet<String> seenIps=new java.util.HashSet<>();

        for(Map.Entry<String,DiscoveredChildDevice> entry:liveDiscoveredChildren.entrySet()){
            String ipKey=entry.getKey().trim();
            DiscoveredChildDevice d=entry.getValue();
            if(now-d.lastSeenMs>25000L){
                liveDiscoveredChildren.remove(entry.getKey());
            }else if("READY".equalsIgnoreCase(d.ready)){
                if(seenIps.add(ipKey)){
                    active.add(d);
                }
            }
        }

        if(pairSearchStatus!=null){
            pairSearchStatus.setText(active.isEmpty()?"Searching local Wi-Fi for child devices...":(active.size()+" child device"+(active.size()>1?"s":"")+" ready to pair"));
        }

        if(active.isEmpty()){
            LinearLayout emptyBox=new LinearLayout(this);
            emptyBox.setOrientation(LinearLayout.VERTICAL);
            emptyBox.setPadding(UiFactory.dp(this,14),UiFactory.dp(this,12),UiFactory.dp(this,14),UiFactory.dp(this,12));
            emptyBox.setBackground(UiFactory.actionShape(this,UiFactory.panel(this),12,UiFactory.border(this)));
            TextView searchNote=tv("No child broadcasts detected yet.",14);
            searchNote.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            searchNote.setPadding(0,0,0,UiFactory.dp(this,4));
            emptyBox.addView(searchNote);
            emptyBox.addView(UiFactory.mutedText(this,"\u2022 Open Parental-Link on the child tablet\n\u2022 Ensure the tablet is on the 'Pair this device' screen\n\u2022 Make sure both devices are on the same Wi-Fi\n\u2022 Or tap 'Scan Child QR Code' below",12));
            pairDiscoveredContainer.addView(emptyBox);
            return;
        }

        for(DiscoveredChildDevice d:active){
            LinearLayout item=new LinearLayout(this);
            item.setOrientation(LinearLayout.HORIZONTAL);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setPadding(UiFactory.dp(this,12),UiFactory.dp(this,10),UiFactory.dp(this,12),UiFactory.dp(this,10));
            item.setBackground(UiFactory.actionShape(this,UiFactory.panel(this),14,UiFactory.border(this)));

            TextView avatar=tv("\uD83D\uDCF1",24);
            avatar.setGravity(Gravity.CENTER);
            avatar.setBackground(UiFactory.actionShape(this,UiFactory.panel2(this),12,UiFactory.border(this)));
            item.addView(avatar,new LinearLayout.LayoutParams(UiFactory.dp(this,46),UiFactory.dp(this,46)));

            LinearLayout textBox=new LinearLayout(this);
            textBox.setOrientation(LinearLayout.VERTICAL);
            textBox.setPadding(UiFactory.dp(this,10),0,UiFactory.dp(this,10),0);

            String formattedCode=d.code.length()==6?(d.code.substring(0,3)+"  "+d.code.substring(3)):d.code;
            TextView nameView=tv(d.name,15);
            nameView.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            nameView.setPadding(0,0,0,0);
            textBox.addView(nameView);

            String metaText="IP: "+d.ip+(d.version.length()>0?" \u2022 v"+d.version:"")+" \u2022 Ready to pair";
            TextView meta=UiFactory.mutedText(this,metaText,12);
            meta.setPadding(0,UiFactory.dp(this,2),0,0);
            textBox.addView(meta);

            boolean freshCode=now-d.codeUpdatedAtMs<15000L;
            TextView codeBadge=tv("Code: "+formattedCode+(freshCode?"  \u26A0 Code updated":""),13);
            codeBadge.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            codeBadge.setTextColor(freshCode?Color.rgb(220,130,20):UiFactory.blue());
            codeBadge.setPadding(0,UiFactory.dp(this,2),0,0);
            textBox.addView(codeBadge);

            item.addView(textBox,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));

            Button connectBtn=UiFactory.primaryButton(this,"Connect");
            connectBtn.setPadding(UiFactory.dp(this,14),0,UiFactory.dp(this,14),0);
            item.addView(connectBtn,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,UiFactory.dp(this,40)));

            View.OnClickListener click=v->confirmDiscoveredChild(d.ip,d.name,d.code);
            item.setOnClickListener(click);
            connectBtn.setOnClickListener(click);

            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0,0,0,UiFactory.dp(this,8));
            pairDiscoveredContainer.addView(item,lp);
        }
    }

    void confirmDiscoveredChild(String ip,String name,String broadcastCode){
        String code=broadcastCode==null?"":broadcastCode.replaceAll("\\D","");
        String formattedCode=code.length()==6?(code.substring(0,3)+"  "+code.substring(3)):code;
        String message="Connect to "+name+"\n\nIP Address: "+ip+"\nPairing Code: "+formattedCode+"\n\nVerify that this code matches the code on the child tablet screen.";
        new AlertDialog.Builder(this)
            .setTitle("Pair with "+name)
            .setMessage(message)
            .setNegativeButton("Cancel",null)
            .setPositiveButton("Connect",(d,w)->{
                childIp=ip;
                pairWithChild(ip,code);
            }).show();
    }

    void schedulePeriodicPairSearch(){
        handler.postDelayed(()->{
            if(!"pair_parent".equals(currentScreen))return;
            requestChildDiscovery();
            refreshDiscoveredChildrenUI();
            schedulePeriodicPairSearch();
        },2000);
    }
    void handlePairQr(String data){try{String raw=data==null?"":data.trim();Uri u=Uri.parse(raw);if("family-link".equals(u.getScheme())&&"add-parent".equals(u.getHost())){handleAddParentInvite(u);return;}String code=raw;String ip="";String q=u.getQueryParameter("code");String qi=u.getQueryParameter("ip");if(q!=null)code=q;if(qi!=null)ip=qi.trim();if(ip.length()==0){String host=u.getHost();if(host!=null&&isLikelyIp(host))ip=host;}code=code==null?"":code.replaceAll("\\D","");if(code.length()==0){toast("QR code did not contain a pairing code");if("repair_pairing".equals(currentScreen))showRepairPairingScreen();else showParentConnection("");return;}if(isLikelyIp(ip)){childIp=ip;new SavedConnection(this).saveChildIp(ip);toast("QR scanned. Connecting to "+ip);if("repair_pairing".equals(currentScreen))clearChildStatusOnly();pairWithChild(ip,code);return;}toast("QR scanned. IP missing; enter child IP manually.");if("repair_pairing".equals(currentScreen))showRepairPairingScreen(code,"");else showParentConnection(code,"");}catch(Exception e){toast("Could not read QR code");if("repair_pairing".equals(currentScreen))showRepairPairingScreen();else showParentConnection("");}}
    boolean isLikelyIp(String ip){if(ip==null)return false;String v=ip.trim();if(v.length()<7||v.length()>45)return false;if(v.equals("0.0.0.0"))return false;if(v.contains("."))return v.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}");return v.contains(":");}
    void pairWithChild(String ip,String code){if(ip==null)ip="";if(code==null)code="";ip=ip.trim();code=code.replaceAll("\\D","");if(ip.length()==0||code.length()==0){toast("Enter child IP and pairing code");return;}final String targetIp=ip;final String targetCode=code;out("Pairing with "+targetIp+" ...");String parentDeviceId=getSharedPreferences("p",0).getString("localDeviceId","");PairingClient.pair(targetIp,targetCode,parentDeviceId,new PairingClient.Callback(){public void onResponse(String resp){if(resp!=null&&resp.startsWith("OK|")){String[] parts=resp.split("\\|");String k=parts.length>1?parts[1]:"";runOnUiThread(()->handlePairingSuccess(targetIp,k,resp));}else runOnUiThread(()->out(resp==null?"No pairing response from child":resp));}public void onFailure(Exception error){runOnUiThread(()->out("Could not reach "+targetIp+". Check both devices are on the same Wi-Fi, or use Scan QR if the child shows a different IP."));}});}
    void handlePairingSuccess(String ip,String k,String resp){
        try{
            new SavedConnection(this).saveParentConnection(ip,k);
            childIp=ip;
            try{key=Base64.getDecoder().decode(k);}catch(Exception ignored){}
            unlockedThisRun=true;
            savePairingResponse(ip,resp);
            getSharedPreferences("p",0).edit().putBoolean("pairingMismatch",false).remove("pairingMismatchReason").putLong("lastStatusMs",System.currentTimeMillis()).apply();
            showMasterPasswordAfterPairing(ip,resp);
        }catch(Exception e){toast("Pairing saved with errors");out(e.getMessage());}
    }
    void savePairingResponse(String ip,String resp){
        try{
            String[] p=(resp==null?"":resp).split("\\|");
            SharedPreferences.Editor e=getSharedPreferences("p",0).edit();
            e.putString("childIp",ip);
            if(p.length>3)e.putString("remoteVersion",p[3]);
            if(p.length>4)e.putString("remoteProtocol",p[4]);
            if(p.length>6)e.putString("remoteCapabilities",p[6]);
            if(p.length>7&&p[7].trim().length()>0)e.putString("childDeviceModel",p[7].trim());
            String internal=(p.length>2&&p[2].length()>0?p[2]:"child-"+UUID.randomUUID().toString());
            e.putString("childInternalId",internal).putString("childIdentityKey",internal+"@"+ip).apply();

            ChildDevice d = new ChildDevice();
            d.id = internal;
            d.ip = ip;
            d.parentKeyBase64 = getSharedPreferences("p",0).getString("parentKey","");
            String model = p.length>7&&p[7].trim().length()>0?p[7].trim():"";
            d.nickname = model.length()>0?model:"Child tablet";
            d.icon = "\uD83D\uDCFA";
            if(p.length>3) d.remoteVersion = p[3];
            d.lastStatusMs = System.currentTimeMillis();
            DeviceStore.saveOrUpdateDevice(this, d);
            DeviceStore.setActiveDeviceId(this, d.id);
        }catch(Exception ignored){}
    }
    void showMasterPasswordAfterPairing(String ip,String resp){
        base("Child connected");
        currentScreen="pair_master_password";
        SharedPreferences p=getSharedPreferences("p",0);
        root.addView(tv("Connected to child device",20));
        root.addView(UiFactory.mutedText(this,"Name this device and set the parent master password. Keep one password for this parent; it applies to all child devices.",14));
        EditText nick=oneLine("Child name");
        String model=p.getString("childDeviceModel","").trim();
        nick.setText(p.getString("childNickname",model.length()>0?model:"Child tablet"));
        root.addView(nick);
        final String[] selectedIcon={deviceIconEmoji(p.getString("childIcon","\uD83D\uDCFA"))};
        TextView iconButton=tv(selectedIcon[0],32);
        iconButton.setGravity(Gravity.CENTER);
        iconButton.setBackground(UiFactory.actionShape(this,UiFactory.panel(this),12,UiFactory.border(this)));
        root.addView(iconButton,new LinearLayout.LayoutParams(UiFactory.dp(this,64),UiFactory.dp(this,58)));
        iconButton.setOnClickListener(v->chooseDeviceIcon(selectedIcon[0],icon->{selectedIcon[0]=icon;iconButton.setText(icon);}));
        EditText pass=oneLine("Master password (4-8 digits)");
        pass.setInputType(InputType.TYPE_CLASS_NUMBER);
        pass.setFilters(new InputFilter[]{new InputFilter.LengthFilter(8)});
        pass.setText(parentMasterPassword());
        root.addView(pass);
        addNumericPad(pass,8,true);
        root.addView(UiFactory.mutedText(this,"Child address: "+ip+"\nEncrypted pairing is active.",14));
        Button save=btn("Done - app lock");
        root.addView(save);
        save.setOnClickListener(v->{
            String pw=pass.getText().toString().trim();
            if(pw.length()<4||pw.length()>8){toast("Use 4 to 8 digits for the master password");return;}
            String name=nick.getText().toString().trim();
            if(name.length()==0)name=model.length()>0?model:"Child tablet";
            String iconName=selectedIcon[0];
            p.edit().putString("childNickname",name).putString("childIcon",iconName).putString("parentPassword",pw).putString("masterPassword",pw).putBoolean("masterPasswordSet",true).remove("appPin").apply();
            ChildDevice active = DeviceStore.getActiveDevice(this);
            if(active != null){
                active.nickname = name;
                active.icon = iconName;
                DeviceStore.saveOrUpdateDevice(this, active);
            }
            cmdWithCallback("set_child_icon",iconName,iconOk->{},iconErr->{});
            cmdWithCallback("set_parent_password",p.getString("parentName","Parent Control")+"|"+pw,ok->{
                toast("Child setup saved");
                if(p.getBoolean("parentLockConfigured",false)){
                    showWaitingChildPermissionsScreen(ip);
                } else {
                    showParentLockSetupAfterPairing();
                }
            },err->{
                toast("Saved locally. Child update failed.");
                if(p.getBoolean("parentLockConfigured",false)){
                    showWaitingChildPermissionsScreen(ip);
                } else {
                    showParentLockSetupAfterPairing();
                }
            });
        });
        root.addView(log);
    }
    void showParentLockSetupAfterPairing(){
        base("Parent app lock");
        currentScreen="parent_lock_setup";
        SharedPreferences p=getSharedPreferences("p",0);
        root.addView(tv("Use one master password",20));
        root.addView(UiFactory.mutedText(this,"The parent master password unlocks this parent app and supervises child device settings. Biometrics can be enabled as a convenience, but the master password stays the fallback.",14));
        CheckBox bio=new CheckBox(this);
        bio.setText(canUseDeviceCredential()?"Unlock with biometrics/device credential":"Biometrics unavailable until this phone has a secure screen lock");
        bio.setTextColor(UiFactory.textColor(this));
        bio.setTextSize(15);
        bio.setChecked(canUseDeviceCredential()&&p.getBoolean("parentBiometricUnlock",false));
        bio.setEnabled(canUseDeviceCredential());
        root.addView(bio);
        Button done=btn("Next: Permissions \u2192");
        root.addView(done);
        done.setOnClickListener(v->{
            p.edit().putBoolean("parentBiometricUnlock",bio.isChecked()).putBoolean("parentLockConfigured",true).putBoolean("requireUnlockOnStart",true).apply();
            unlockedThisRun=true;
            showWaitingChildPermissionsScreen(childIp);
        });
    }
    void showWaitingChildPermissionsScreen(String targetIp){
        base("Child Permissions");
        currentScreen="waiting_child_permissions";
        SharedPreferences p=getSharedPreferences("p",0);
        root.addView(tv("Child Device Permissions",20));
        root.addView(UiFactory.mutedText(this,"The child tablet requires permissions to enforce screen time and app blocks. You can watch them live as the child grants them on the tablet, or continue directly to Home.",14));

        LinearLayout list=new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0,UiFactory.dp(this,12),0,UiFactory.dp(this,12));
        root.addView(list);

        Runnable refreshList=()->{
            list.removeAllViews();
            String perms=p.getString("remotePermissions","");
            list.addView(buildLivePermRow("Device Administrator",perms.contains("admin=true")));
            list.addView(buildLivePermRow("Usage Access",perms.contains("usage=true")));
            list.addView(buildLivePermRow("Accessibility Service",perms.contains("accessibility=true")));
            list.addView(buildLivePermRow("Display Over Other Apps",perms.contains("overlay=true")));
            list.addView(buildLivePermRow("Notifications",perms.contains("notifications=true")));
            list.addView(buildLivePermRow("Battery Optimization (Unrestricted)",perms.contains("battery=true")));
        };
        refreshList.run();

        handler.post(new Runnable(){
            public void run(){
                if(!"waiting_child_permissions".equals(currentScreen)) return;
                cmdWithCallback("hello","",resp->{
                    parseHelloPerms(resp);
                    refreshList.run();
                },err->{});
                handler.postDelayed(this,2500);
            }
        });

        Button done=UiFactory.primaryButton(this,"Continue to Home \u2192");
        done.setOnClickListener(v->{
            p.edit().putBoolean("setupCompleted",true).apply();
            if(DeviceStore.count(this)>1){
                showHomeScreen();
            } else {
                showJavaDashboardPrototype();
            }
        });
        root.addView(done);
    }
    LinearLayout buildLivePermRow(String title,boolean granted){
        LinearLayout row=new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(UiFactory.dp(this,10),UiFactory.dp(this,8),UiFactory.dp(this,10),UiFactory.dp(this,8));
        row.setBackground(UiFactory.actionShape(this,UiFactory.panel(this),10,UiFactory.border(this)));
        LinearLayout.LayoutParams rlp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.setMargins(0,0,0,UiFactory.dp(this,8));
        row.setLayoutParams(rlp);

        TextView icon=tv(granted?"\u2705":"\u23F3",18);
        icon.setPadding(0,0,UiFactory.dp(this,10),0);
        row.addView(icon);

        TextView text=tv(title,14);
        text.setTypeface(granted?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);
        row.addView(text,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));

        TextView status=tv(granted?"Granted":"Pending",12);
        status.setTextColor(granted?UiFactory.green():Color.rgb(220,150,0));
        row.addView(status);
        return row;
    }
    void parseHelloPerms(String resp){
        if(resp==null)return;
        for(String line:resp.split("\\n")){
            if(line.startsWith("PERMISSIONS:")){
                getSharedPreferences("p",0).edit().putString("remotePermissions",line.substring(12).trim()).apply();
                break;
            }
        }
    }
    void showSetupStep3(){
        base("Permissions");
        currentScreen="setup_step3";
        SharedPreferences p=getSharedPreferences("p",0);
        String role=p.getString("role","child");
        boolean isChild="child".equals(role);
        if(isChild){
            SetupWizard.renderStepHeader(this,root,2,"Permissions & Setup");
            TextView title=tv("Device Permissions & Setup",22);
            title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            title.setPadding(0,0,0,UiFactory.dp(this,4));
            root.addView(title);
            TextView sub=UiFactory.mutedText(this,"Enable launcher and device permissions for supervision and app limits.",14);
            sub.setPadding(0,0,0,UiFactory.dp(this,14));
            root.addView(sub);

            root.addView(SetupWizard.createPermissionItem(this,"Default Home Launcher","Set Parental-Link as default launcher to supervise child device",isDefaultLauncher(),true,this::openHomeLauncherSettings));
            root.addView(SetupWizard.createPermissionItem(this,"Device Administrator","Screen lock, tamper protection & kiosk control",isDeviceAdminActive(),true,()->startActivity(new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN,new ComponentName(this,AdminReceiver.class)))));
            root.addView(SetupWizard.createPermissionItem(this,"Usage Access","Track daily screen time & limit individual apps",hasUsageAccess(),true,()->startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))));
            root.addView(SetupWizard.createPermissionItem(this,"Accessibility Service","Enforce instant app blocking and protection",isAccessibilityEnabled(),true,()->startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))));
            root.addView(SetupWizard.createPermissionItem(this,"Display Over Other Apps","Display timeout overlays & parent attention banners",hasOverlayPermission(),true,this::openOverlayPermissionSettings));
            root.addView(SetupWizard.createPermissionItem(this,"Notifications","Receive instant chat messages & parental alerts",hasNotificationPermission(),true,()->{if(Build.VERSION.SDK_INT>=33)requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},7);else toast("Notifications already allowed");}));
            root.addView(SetupWizard.createPermissionItem(this,"Battery Optimization","Keep protection service running reliably in background",isBatteryUnrestricted(),true,this::openBatteryPermissionSettings));
            root.addView(SetupWizard.createPermissionItem(this,"Camera & Microphone","Optional: voice messages and video calls to parent",hasCameraPermission()&&hasMicrophonePermission(),false,()->{if(Build.VERSION.SDK_INT>=23)requestPermissions(new String[]{Manifest.permission.CAMERA,Manifest.permission.RECORD_AUDIO},8);}));

            Button nextBtn=UiFactory.primaryButton(this,"Next: Complete Setup ➔");
            LinearLayout.LayoutParams flp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,UiFactory.dp(this,50));
            flp.setMargins(0,UiFactory.dp(this,14),0,UiFactory.dp(this,16));
            root.addView(nextBtn,flp);
            nextBtn.setOnClickListener(v->showChildReadyScreen());
        }else{
            SetupWizard.renderStepHeader(this,root,3,"Permissions & Access");
            TextView title=tv("Parent App Permissions",22);
            title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            title.setPadding(0,0,0,UiFactory.dp(this,4));
            root.addView(title);
            TextView sub=UiFactory.mutedText(this,"Enable notifications for alerts and camera for pairing QR scans.",14);
            sub.setPadding(0,0,0,UiFactory.dp(this,14));
            root.addView(sub);

            root.addView(SetupWizard.createPermissionItem(this,"Notifications","Receive child requests, chat replies, and system alerts",hasNotificationPermission(),true,()->{if(Build.VERSION.SDK_INT>=33)requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},7);else toast("Notifications already allowed");}));
            root.addView(SetupWizard.createPermissionItem(this,"Camera","Quickly scan pairing QR codes from child tablets",hasCameraPermission(),false,()->{if(Build.VERSION.SDK_INT>=23)requestPermissions(new String[]{Manifest.permission.CAMERA},8);}));
            Button finish=UiFactory.primaryButton(this,"Complete Setup & Continue");
            LinearLayout.LayoutParams flp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,UiFactory.dp(this,50));
            flp.setMargins(0,UiFactory.dp(this,16),0,UiFactory.dp(this,16));
            root.addView(finish,flp);
            finish.setOnClickListener(v->{
                p.edit().putBoolean("setupCompleted",true).apply();
                toast("Setup completed successfully!");
                if(DeviceStore.count(this) > 1){
                    showDeviceHubScreen();
                } else {
                    showJavaDashboardPrototype();
                }
            });
        }
    }

    void showChildReadyScreen(){
        base("");
        currentScreen="child_ready";
        SharedPreferences p=getSharedPreferences("p",0);
        String parentName=p.getString("parentName","Parent Control");
        boolean allPerms=isDefaultLauncher()&&isDeviceAdminActive()&&hasUsageAccess()&&isAccessibilityEnabled()&&hasOverlayPermission()&&hasNotificationPermission()&&isBatteryUnrestricted();
        SetupWizard.renderChildReadyStep(this,root,parentName,allPerms,()->{
            p.edit().putBoolean("setupCompleted",true).apply();
            toast("Setup completed successfully!");
            startActivity(new Intent(this,ChildLauncherActivity.class));
            finish();
        });
    }

    String pairingSummary(String ip){SharedPreferences p=getSharedPreferences("p",0);return "Connection\nIP: "+ip+"\nVersion: "+p.getString("remoteVersion","unknown")+"\nProtocol: "+p.getString("remoteProtocol","unknown")+"\nAbilities: "+p.getString("remoteCapabilities","basic commands, usage, requests");}
    String permissionSetupText(){return "Permissions\nAfter the child connects, the dashboard and troubleshooting screen will show whether Usage Access, Device Admin, Accessibility, notifications, camera, microphone, overlay, DND and battery permissions are enabled on the child device.";}
    void showPairingSuccessScreen(String ip){showJavaDashboardPrototype();}


    void showChildAskParentScreen(){base("Ask Parent");currentScreen="child_requests";ChildRequestScreen.render(this,root,new ChildRequestScreen.Actions(){public void request(String reason){sendChildRequestToParent(reason);}public void goBack(){showChild();}});}
    void sendChildRequestToParent(String reason){try{Intent i=new Intent(this,ChildServerService.class);i.setAction("ASK_PARENT_UNLOCK");i.putExtra("reason",reason);if(Build.VERSION.SDK_INT>=26)startForegroundService(i);else startService(i);toast("Request sent. Keep this device on the same Wi-Fi.");}catch(Exception e){toast("Request failed");addLog("Child request failed: "+e.getMessage());}showChild();}
    
    void reinitialiseChildPairing(){try{SharedPreferences.Editor e=getSharedPreferences("p",0).edit();e.remove("key");e.remove("pairCodeEpochMs");e.remove("parentKey");e.remove("parentIp");e.remove("parentName");e.remove("parentDeviceId");e.remove("childConnected");e.remove("childLinked");e.remove("pairingMismatch");e.remove("pairingMismatchReason");e.putString("role","child");e.apply();key=null;childPairingDetailsVisible=true;startChildService();toast("New pairing code created");addLog("Child pairing reinitialised from QR screen");showChild();}catch(Exception ex){toast("Could not reinitialise pairing");}}
    void changePairingMode(){try{String id=getSharedPreferences("p",0).getString("localDeviceId",UUID.randomUUID().toString());getSharedPreferences("p",0).edit().clear().putString("localDeviceId",id).apply();toast("Choose parent or child mode");showStart();}catch(Exception e){showStart();}}

    
    void showChildRemovalAuthorisationScreen(){base("Removal requested");currentScreen="child_removal_authorisation";SharedPreferences p=getSharedPreferences("p",0);root.addView(tv("A parent requested to remove this device from Parental-Link monitoring.",17));root.addView(tv("Authorise this only if you intend to stop monitoring on this child device.",14));String reason=p.getString("childRemovalReason","parent request");root.addView(tv("Request: "+reason,13));EditText pass=oneLine("Master password / parent password");pass.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);Button approve=btn("Authorise removal");Button deny=btn("Keep monitoring");root.addView(pass);root.addView(approve);root.addView(deny);approve.setOnClickListener(removalClick->{String saved=getSharedPreferences("p",0).getString("masterPassword",getSharedPreferences("p",0).getString("parentPassword",""));String entered=pass.getText().toString();if(saved.length()>0&&!saved.equals(entered)){toast("Wrong password");return;}authoriseChildRemovalNow();});deny.setOnClickListener(removalDenyClick->{getSharedPreferences("p",0).edit().putBoolean("childRemovalPending",false).putString("childRemovalReason","").apply();toast("Monitoring kept");showChild();});}
    void authoriseChildRemovalNow(){try{String id=getSharedPreferences("p",0).getString("localDeviceId",java.util.UUID.randomUUID().toString());getSharedPreferences("rules",0).edit().clear().apply();getSharedPreferences("p",0).edit().clear().putString("localDeviceId",id).putString("role","child").apply();toast("Parental-Link monitoring removed");addLog("Child authorised parental link removal");showChild();}catch(Exception ex){toast("Could not remove monitoring");}}

    void showChild(){
        SharedPreferences p=getSharedPreferences("p",0);
        if(p.getBoolean("setupCompleted",false)||(p.getBoolean("childConnected",false)&&!p.getBoolean("childRemovalPending",false))){
            startActivity(new Intent(this,ChildLauncherActivity.class));
            finish();
            return;
        }
        childSettingsSessionUnlocked = false;
        base("");
        currentScreen="child";
        listenChildDashboardEvents();
        if(p.getBoolean("childRemovalPending",false)){
            showChildRemovalAuthorisationScreen();
            return;
        }
        SharedPreferences childPrefs=getSharedPreferences("p",0);
        SharedPreferences.Editor childEdit=childPrefs.edit().putString("role","child");
        if(!childPrefs.getBoolean("childThemeDefaultSet",false))childEdit.putString("themeMode","light").putBoolean("childThemeDefaultSet",true);
        childEdit.apply();
        startChildService();
        ensureChildKeepAliveAccess();
        boolean connected=p.getBoolean("childConnected",false)||p.getBoolean("childLinked",false)||p.getBoolean("childRemovalPending",false);
        if(!connected&&!p.getBoolean("setupCompleted",false)){
            SetupWizard.renderStepHeader(this,root,1,"Scan & Connect");
        }
        ChildHomeScreen.PairViews pv=ChildHomeScreen.render(
                this,
                root,
                connected,
                childPairingDetailsVisible,
                p.getString("parentName","Parent Control"),
                childLocalPermissionsOk(),
                v->startChildService(),
                v->showChildSettingsGate(),
                v->{childPairingDetailsVisible=!childPairingDetailsVisible;showChild();},
                v->startActivity(new Intent(this,com.enigma.familylinklite.audio.ChildAudioMessageActivity.class)),
                v->startActivity(new Intent(this,com.enigma.familylinklite.chat.ChildChatActivity.class)),
                p.getString("lastParentChat","").length()>0,
                v->showChildAskParentScreen(),
                v->showLanguageScreen(false),
                v->showTroubleshootingScreen(),
                p.getBoolean("setupCompleted",false)?v->showUserMenu():null,
                deviceIconEmoji(p.getString("childIcon","\uD83D\uDCFA")),
                v->showChildIconPicker()
        );
        childPairCodeView=pv.code;
        childCountdownView=pv.countdown;
        childQrView=pv.qr;
        childPairExpiryView=pv.expiry;
        updateChildPairingViews();
        if(!connected){
            LinearLayout row=new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            Button reinitPairingButton=btn("Refresh code");
            Button modeButton=btn("Change mode");
            row.addView(reinitPairingButton,new LinearLayout.LayoutParams(0,UiFactory.dp(this,46),1));
            row.addView(modeButton,new LinearLayout.LayoutParams(0,UiFactory.dp(this,46),1));
            root.addView(row);
            reinitPairingButton.setOnClickListener(reinitClick->reinitialiseChildPairing());
            modeButton.setOnClickListener(v->changePairingMode());
        }
    }
    void listenChildDashboardEvents(){
        try{
            if(br!=null)unregisterReceiver(br);
        }catch(Exception ignored){}
        br=new BroadcastReceiver(){
            public void onReceive(Context c,Intent i){
                if("com.enigma.familylinklite.CHILD_PAIRED".equals(i.getAction())){
                    childPairingDetailsVisible=false;
                    if(!getSharedPreferences("p",0).getBoolean("setupCompleted",false)){
                        showSetupStep3();
                    }else{
                        showChild();
                    }
                }else out(i.getStringExtra("msg"));
            }
        };
        IntentFilter filter=new IntentFilter("com.enigma.familylinklite.LOG");
        filter.addAction("com.enigma.familylinklite.CHILD_PAIRED");
        if(Build.VERSION.SDK_INT>=33)registerReceiver(br,filter,RECEIVER_NOT_EXPORTED);
        else registerReceiver(br,filter);
    }
    void ensureChildKeepAliveAccess(){
        // Unprompted permission requests removed. All permissions are configured cleanly during Step 3.
    }
    void showChildIconPicker(){String current=getSharedPreferences("p",0).getString("childIcon","\uD83D\uDCFA");chooseDeviceIcon(current,icon->{getSharedPreferences("p",0).edit().putString("childIcon",icon).apply();toast("Icon saved");showChild();});}
    void addChildPublicOptions(){LinearLayout row=new LinearLayout(this);row.setOrientation(LinearLayout.HORIZONTAL);Button launcher=btn("Test launcher");Button language=btn("Language");Button theme=btn("Theme");row.addView(launcher,new LinearLayout.LayoutParams(0,UiFactory.dp(this,46),1));row.addView(language,new LinearLayout.LayoutParams(0,UiFactory.dp(this,46),1));row.addView(theme,new LinearLayout.LayoutParams(0,UiFactory.dp(this,46),1));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(getResources().getConfiguration().screenWidthDp>=600?UiFactory.dp(this,420):ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);lp.gravity=Gravity.CENTER_HORIZONTAL;root.addView(row,lp);launcher.setOnClickListener(v->startActivity(new Intent(this,ChildLauncherActivity.class)));language.setOnClickListener(v->showLanguageScreen(false));theme.setOnClickListener(v->showChildThemeScreen());}
    void promptParentRelink(){SharedPreferences p=getSharedPreferences("p",0);String saved=p.getString("parentPassword","");if(saved.length()==0){toast("Set a parent master password before using recovery");return;}EditText input=oneLine("Parent master password");input.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD);new AlertDialog.Builder(this).setTitle("Re-link parent").setMessage("This authorises one new parent installation for 10 minutes. The child keeps its local restrictions and app settings.").setView(input).setNegativeButton("Cancel",null).setPositiveButton("Open re-link",(d,w)->{if(!saved.equals(input.getText().toString().trim())){toast("Wrong password");return;}p.edit().putLong("parentRelinkUntil",System.currentTimeMillis()+10L*60L*1000L).putLong("parentRelinkOpenedAt",System.currentTimeMillis()).apply();childPairingDetailsVisible=true;toast("Re-link is open for 10 minutes. Scan the pairing QR from the reset parent app.");showChild();}).show();}
    void showChildThemeScreen(){base("Theme");currentScreen="child_theme";root.addView(UiFactory.mutedText(this,"Theme follows the device by default. You can override it here.",14));root.addView(themeModeRow());Button back=btn("Back");root.addView(back);back.setOnClickListener(v->showChild());}
    void updateChildPairingViews(){try{byte[] k=getOrCreateKey();String code=currentPairCode(k);long epoch=pairCodeEpochMs();long elapsed=Math.max(0,System.currentTimeMillis()-epoch)%CryptoUtils.PAIR_CODE_WINDOW_MS;int remaining=(int)Math.max(1,(CryptoUtils.PAIR_CODE_WINDOW_MS-elapsed)/1000L);String formattedCode=code.length()==6?(code.substring(0,3)+"  "+code.substring(3)):code;if(childPairCodeView!=null)childPairCodeView.setText(formattedCode);int mins=remaining/60;int secs=remaining%60;String timeText=String.format(java.util.Locale.US,"%d:%02d",mins,secs);if(childCountdownView!=null)childCountdownView.setText("IP: "+getIp()+" \u2022 Code refreshes in "+timeText);if(childPairExpiryView!=null){childPairExpiryView.setProgress(remaining);if(Build.VERSION.SDK_INT>=21){int c=remaining>120?UiFactory.green():(remaining>45?Color.rgb(245,180,40):UiFactory.red());childPairExpiryView.setProgressTintList(android.content.res.ColorStateList.valueOf(c));}}if(childQrView!=null){String ip=getIp();String payload="family-link://pair?code="+code+"&ip="+ip;childQrView.setImageBitmap(qrBitmap(payload,240));}if("child".equals(currentScreen)&&childPairCodeView!=null)handler.postDelayed(()->updateChildPairingViews(),1000);}catch(Exception ignored){}}
    void startChildService(){try{getOrCreateKey();Intent i=new Intent(this,ChildServerService.class);if(Build.VERSION.SDK_INT>=26)startForegroundService(i);else startService(i);toast("Child server running");}catch(Exception e){toast("Server start failed");out(e.getMessage());}}
    String currentAppDisplay(){String app=getSharedPreferences("p",0).getString("lastCurrentApp","");return app.length()>0?app:"unknown";}
    void checkLatestRelease(String repo,TextView status){UpdateChecker.checkLatestRelease(this,repo,status);}

    void preloadInstalledApps(TextView status){status.setText("Loading child app list...");cmdWithCallback("list_apps","",resp->{if(resp.startsWith("Error")){status.setText(resp);return;}getSharedPreferences("p",0).edit().putString("cachedInstalledApps",resp).putLong("cachedInstalledAppsAt",System.currentTimeMillis()).apply();ArrayList<BlockedAppEntry> apps=BlockedAppEntry.parseInstalledList(resp);status.setText(apps.size()+" apps loaded from child");},err->{status.setText("Could not load child apps: "+err);});}
    void rememberBlockedPackages(ArrayList<BlockedAppEntry> apps){StringBuilder sb=new StringBuilder();for(BlockedAppEntry e:apps){if(e.pkg.length()>0)sb.append(e.pkg).append("\n");}getSharedPreferences("p",0).edit().putString("cachedBlockedPackages",sb.toString()).apply();}
    ArrayList<BlockedAppEntry> filterAlreadyBlocked(ArrayList<BlockedAppEntry> apps){String raw=getSharedPreferences("p",0).getString("cachedBlockedPackages","");HashSet<String> blocked=new HashSet<>();for(String row:raw.split("\\n")){String pkg=row.trim();if(pkg.length()>0)blocked.add(pkg);}ArrayList<BlockedAppEntry> out=new ArrayList<>();for(BlockedAppEntry e:apps){if(!blocked.contains(e.pkg))out.add(e);}return out;}


    void showUserMenu(){
        SharedPreferences prefs=getSharedPreferences("p",0);
        String role=prefs.getString("role","");
        if("child".equals(role)){
            showChildMenu();
        } else {
            showSettingsScreen();
        }
    }

    LinearLayout menuCard(){
        LinearLayout card=new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiFactory.actionShape(this,UiFactory.panel(this),16,UiFactory.border(this)));
        card.setPadding(UiFactory.dp(this,14),UiFactory.dp(this,4),UiFactory.dp(this,14),UiFactory.dp(this,4));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0,0,0,UiFactory.dp(this,12));
        card.setLayoutParams(lp);
        return card;
    }

    LinearLayout menuRowItem(String iconName,int iconColor,String title,String subtitle,View rightWidget,View.OnClickListener click){
        LinearLayout row=new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0,UiFactory.dp(this,6),0,UiFactory.dp(this,6));
        row.setOnClickListener(click);

        // Colored icon
        ImageView iv=protoIcon(iconName,iconColor,20);
        LinearLayout.LayoutParams ilp=new LinearLayout.LayoutParams(UiFactory.dp(this,24),UiFactory.dp(this,24));
        ilp.setMargins(0,0,UiFactory.dp(this,10),0);
        row.addView(iv,ilp);

        // Title + Subtitle
        LinearLayout textBox=new LinearLayout(this);
        textBox.setOrientation(LinearLayout.VERTICAL);
        TextView titleTv=tv(title,15);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleTv.setTextColor(iconColor==UiFactory.red()?UiFactory.red():UiFactory.textColor(this));
        TextView subTv=UiFactory.mutedText(this,subtitle,12);
        textBox.addView(titleTv);
        textBox.addView(subTv);
        row.addView(textBox,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));

        // Chevron or custom widget
        if(rightWidget!=null){
            row.addView(rightWidget);
        }else{
            TextView chevron=tv("\u203A",20);
            chevron.setTextColor(UiFactory.mutedTextColor(this));
            chevron.setPadding(UiFactory.dp(this,4),0,UiFactory.dp(this,2),0);
            row.addView(chevron);
        }
        return row;
    }

    void showSettingsScreen(){
        base("Menu");
        currentScreen="menu";

        // Group 1: Devices, Profiles & Quick Messages
        LinearLayout g1=menuCard();
        g1.addView(menuRowItem("ic_menu_device",Color.rgb(59,130,246),"Devices","Manage child devices",null,v->showDevicesScreen()));
        g1.addView(menuDivider());
        g1.addView(menuRowItem("ic_menu_profile",Color.rgb(59,130,246),"Profiles","Manage rules and schedules",null,v->showProfilesScreen()));
        g1.addView(menuDivider());
        g1.addView(menuRowItem("ic_proto_chat",Color.rgb(59,130,246),"Quick messages","Send predefined messages",null,v->showQuickChatScreen()));
        root.addView(g1);

        // Group 2: Command History, Logs & Troubleshooting
        LinearLayout g2=menuCard();
        g2.addView(menuRowItem("ic_menu_history",Color.rgb(168,85,247),"Command history","View sent commands",null,v->showCommandHistoryScreen()));
        g2.addView(menuDivider());
        g2.addView(menuRowItem("ic_menu_logs",Color.rgb(34,197,94),"Logs","Activity and system logs",null,v->showLogsScreen()));
        g2.addView(menuDivider());
        g2.addView(menuRowItem("ic_menu_tools",Color.rgb(245,158,11),"Troubleshooting","Fix issues and get help",null,v->showTroubleshootingScreen()));
        root.addView(g2);

        // Group 3: Unlock codes, Interface Settings, Settings & Version
        LinearLayout g3=menuCard();
        g3.addView(menuRowItem("ic_menu_key",Color.rgb(234,179,8),"Unlock codes","Generate and manage codes",null,v->showUnlockCodesScreen()));
        g3.addView(menuDivider());
        g3.addView(menuRowItem("ic_menu_interface",Color.rgb(59,130,246),"Interface settings","Choose custom dashboard actions",null,v->showCustomActionsDialog()));
        g3.addView(menuDivider());
        g3.addView(menuRowItem("ic_menu_settings",Color.rgb(59,130,246),"Settings","App and monitoring settings",null,v->showAppSettingsScreen()));
        g3.addView(menuDivider());
        g3.addView(menuRowItem("ic_proto_info",Color.rgb(59,130,246),"Version & updates","Check app version and updates",null,v->showVersionAndUpdatesDialog()));
        root.addView(g3);

        // Group 4: Exit parent monitor
        LinearLayout g4=menuCard();
        g4.addView(menuRowItem("ic_menu_escape",UiFactory.red(),"Exit parent monitor","Stop monitoring this device",null,v->stopParentMonitorAndExit()));
        root.addView(g4);
    }

    void showAppSettingsScreen(){
        base("Settings");
        currentScreen="app_settings";
        SharedPreferences p=getSharedPreferences("p",0);

        // Card 1: Theme selection
        LinearLayout themeCard=settingsCard("\uD83C\uDFA8 Application Theme");
        TextView themeSub=UiFactory.mutedText(this,"Select your preferred interface color mode",12);
        themeSub.setPadding(0,0,0,UiFactory.dp(this,8));
        themeCard.addView(themeSub);

        String currentTheme=p.getString("themeMode","dark");
        LinearLayout themeRow=new LinearLayout(this);
        themeRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] themeLabels={"Dark","Light","System"};
        String[] themeVals={"dark","light","system"};
        for(int i=0;i<themeLabels.length;i++){
            final String val=themeVals[i];
            boolean isSel=val.equals(currentTheme);
            Button tb=btn(themeLabels[i]);
            tb.setTextSize(13);
            if(isSel){
                tb.setBackground(UiFactory.actionShape(this,UiFactory.blue(),12,UiFactory.blue()));
                tb.setTextColor(Color.WHITE);
            }else{
                tb.setBackground(UiFactory.actionShape(this,UiFactory.isDark(this)?Color.rgb(24,34,48):Color.WHITE,12,UiFactory.border(this)));
                tb.setTextColor(UiFactory.textColor(this));
            }
            LinearLayout.LayoutParams tlp=new LinearLayout.LayoutParams(0,UiFactory.dp(this,40),1);
            if(i>0) tlp.setMargins(UiFactory.dp(this,6),0,0,0);
            tb.setOnClickListener(v->{
                p.edit().putString("themeMode",val).apply();
                showAppSettingsScreen();
            });
            themeRow.addView(tb,tlp);
        }
        themeCard.addView(themeRow);
        root.addView(themeCard);

        // Card 2: Dashboard Quick Actions Customization
        LinearLayout actionsCard=settingsCard("\u26A1 Dashboard Quick Actions");
        TextView actSub=UiFactory.mutedText(this,"Customize the 2 dynamic action slots on the parent dashboard",12);
        actSub.setPadding(0,0,0,UiFactory.dp(this,8));
        actionsCard.addView(actSub);

        LinearLayout slot1Row=new LinearLayout(this);
        slot1Row.setOrientation(LinearLayout.HORIZONTAL);
        slot1Row.setGravity(Gravity.CENTER_VERTICAL);
        TextView s1Label=tv("Slot 1: "+slotDescription(1),14);
        Button s1Btn=iconTextButton("ic_proto_edit","Change");
        s1Btn.setTextSize(12);
        s1Btn.setOnClickListener(v->chooseQuickSlot(1));
        slot1Row.addView(s1Label,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));
        slot1Row.addView(s1Btn,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,UiFactory.dp(this,36)));
        actionsCard.addView(slot1Row);
        actionsCard.addView(menuDivider());

        LinearLayout slot2Row=new LinearLayout(this);
        slot2Row.setOrientation(LinearLayout.HORIZONTAL);
        slot2Row.setGravity(Gravity.CENTER_VERTICAL);
        slot2Row.setPadding(0,UiFactory.dp(this,4),0,0);
        TextView s2Label=tv("Slot 2: "+slotDescription(2),14);
        Button s2Btn=iconTextButton("ic_proto_edit","Change");
        s2Btn.setTextSize(12);
        s2Btn.setOnClickListener(v->chooseQuickSlot(2));
        slot2Row.addView(s2Label,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));
        slot2Row.addView(s2Btn,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,UiFactory.dp(this,36)));
        actionsCard.addView(slot2Row);
        root.addView(actionsCard);

        // Card 3: Security & Preferences
        LinearLayout secCard=settingsCard("\uD83D\uDD10 Security & Preferences");
        secCard.addView(parentBiometricUnlockRow());
        secCard.addView(menuDivider());
        secCard.addView(parentRequireUnlockOnStartRow());
        secCard.addView(menuDivider());
        secCard.addView(parentPermanentNotificationRow());
        secCard.addView(menuDivider());
        secCard.addView(menuRowItem("ic_menu_key",Color.rgb(234,179,8),"Change master password","Update the supervisor master password",null,v->promptMasterPasswordChange()));
        secCard.addView(menuDivider());
        secCard.addView(menuRowItem("ic_menu_globe",Color.rgb(59,130,246),"Application language",LanguageManager.label(LanguageManager.current(this)),null,v->showLanguageScreen(false)));
        root.addView(secCard);
    }

    void showChildMenu(){
        base("Menu");
        currentScreen="child_menu";
        SharedPreferences p=getSharedPreferences("p",0);
        String parentName=p.getString("parentName","Parent phone");
        boolean connected=p.getBoolean("childConnected",false)||p.getBoolean("childLinked",false);

        // Group 1: General Child Tools
        LinearLayout g1=menuCard();
        g1.addView(menuRowItem("ic_menu_dashboard",Color.rgb(59,130,246),"Home","Return to dashboard",null,v->showChild()));
        g1.addView(menuDivider());
        g1.addView(menuRowItem("ic_menu_requests",Color.rgb(59,130,246),"Requests","View your requests",null,v->showChildAskParentScreen()));
        g1.addView(menuDivider());
        g1.addView(menuRowItem("ic_proto_chat",Color.rgb(59,130,246),"Quick messages","Send quick messages to parent",null,v->showChildAskParentScreen()));
        g1.addView(menuDivider());
        g1.addView(menuRowItem("ic_menu_key",Color.rgb(234,179,8),"Unlock code","Enter code from parent",null,v->showChildUnlockCodeDialog()));
        g1.addView(menuDivider());
        g1.addView(menuRowItem("ic_menu_permissions",Color.rgb(59,130,246),"Permissions","Check what you can do",null,v->showChildSettingsGate()));
        g1.addView(menuDivider());
        g1.addView(menuRowItem("ic_proto_wifi",Color.rgb(59,130,246),"Connection status","Check connection to parent",null,v->showChildConnectionStatusDialog()));
        g1.addView(menuDivider());
        g1.addView(menuRowItem("ic_menu_globe",Color.rgb(59,130,246),"Language","Choose app language",null,v->showLanguageScreen(false)));
        g1.addView(menuDivider());
        g1.addView(menuRowItem("ic_proto_question",Color.rgb(59,130,246),"Troubleshooting","Fix issues and get help",null,v->showTroubleshootingScreen()));
        g1.addView(menuDivider());
        g1.addView(menuRowItem("ic_proto_info",Color.rgb(59,130,246),"About & version","App info and updates",null,v->showVersionAndUpdatesDialog()));
        root.addView(g1);

        // Section: Protection
        root.addView(sectionLabel("Protection"));

        // Group 2: Protection & Status
        LinearLayout g2=menuCard();
        g2.addView(menuRowItem("ic_proto_lock",Color.rgb(59,130,246),"Current restrictions","See what's limited right now",null,v->showChildRestrictionsDialog()));
        g2.addView(menuDivider());

        // Status badge on right
        LinearLayout badge=new LinearLayout(this);
        badge.setOrientation(LinearLayout.HORIZONTAL);
        badge.setGravity(Gravity.CENTER_VERTICAL);
        badge.setPadding(UiFactory.dp(this,8),UiFactory.dp(this,4),UiFactory.dp(this,8),UiFactory.dp(this,4));
        badge.setBackground(UiFactory.rounded(this,UiFactory.isDark(this)?Color.rgb(20,45,30):Color.rgb(220,250,230),12));
        TextView dot=tv("\u25CF ",12);
        dot.setTextColor(connected?UiFactory.green():Color.rgb(234,179,8));
        TextView badgeText=tv(connected?"Good":"Connecting",12);
        badgeText.setTextColor(connected?UiFactory.green():Color.rgb(234,179,8));
        badgeText.setTypeface(Typeface.DEFAULT_BOLD);
        badge.addView(dot);
        badge.addView(badgeText);

        g2.addView(menuRowItem("ic_menu_profile",Color.rgb(59,130,246),"Parent connection","Connected to "+parentName,badge,v->showChildConnectionStatusDialog()));
        root.addView(g2);

        // Group 3: Need Help Alert
        LinearLayout g3=menuCard();
        g3.addView(menuRowItem("ic_menu_headset",UiFactory.red(),"Need parent help?","Get help if something isn't working",null,v->showChildAskParentScreen()));
        root.addView(g3);
    }

    void showCustomActionsDialog(){
        String[] options={"Quick action slot 1: "+slotDescription(1),"Quick action slot 2: "+slotDescription(2)};
        new AlertDialog.Builder(this)
            .setTitle("Dashboard Quick Actions")
            .setItems(options,(d,which)->chooseQuickSlot(which+1))
            .setNegativeButton("Close",null)
            .show();
    }

    void showAppSettingsDialog(){
        String[] options={
            "Theme: "+getSharedPreferences("p",0).getString("themeMode","dark"),
            "Application language",
            "App lock / Biometrics",
            "Change master password"
        };
        new AlertDialog.Builder(this)
            .setTitle("App Settings")
            .setItems(options,(d,which)->{
                if(which==0) showThemePickerDialog();
                else if(which==1) showLanguageScreen(false);
                else if(which==2) showParentLockSetupAfterPairing();
                else if(which==3) promptMasterPasswordChange();
            })
            .setNegativeButton("Close",null)
            .show();
    }

    void showThemePickerDialog(){
        String current=getSharedPreferences("p",0).getString("themeMode","dark");
        String[] labels={"Dark theme","Light theme","Follow system"};
        String[] values={"dark","light","system"};
        int selected=0;
        for(int i=0;i<values.length;i++){
            if(values[i].equals(current)) selected=i;
        }
        new AlertDialog.Builder(this)
            .setTitle("Application Theme")
            .setSingleChoiceItems(labels,selected,(d,which)->{
                getSharedPreferences("p",0).edit().putString("themeMode",values[which]).apply();
                d.dismiss();
                if("child_menu".equals(currentScreen)||"child".equals(currentScreen)) showChildMenu();
                else showSettingsScreen();
            })
            .setNegativeButton("Cancel",null)
            .show();
    }

    void showVersionAndUpdatesDialog(){
        AlertDialog dlg=new AlertDialog.Builder(this)
            .setTitle("Parental-Link v"+AppConfig.APP_VERSION)
            .setMessage("Secure encrypted local family supervision.\n\nRepo: "+DEFAULT_REPO)
            .setPositiveButton("Check Updates",(d,w)->{
                try{UpdateChecker.checkLatestRelease(this,DEFAULT_REPO,null);}catch(Exception ignored){}
                toast("Checking for latest release...");
            })
            .setNegativeButton("Close",null)
            .create();
        dlg.show();
    }

    void showChildUnlockCodeDialog(){
        EditText input=oneLine("6-digit unlock code");
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(6)});
        new AlertDialog.Builder(this)
            .setTitle("Enter Unlock Code")
            .setMessage("Enter the 6-digit emergency or daily unlock code given by your parent.")
            .setView(input)
            .setPositiveButton("Submit",(d,w)->{
                String code=input.getText().toString().trim();
                if(code.length()<6){
                    toast("Please enter a 6-digit code");
                    return;
                }
                toast("Code applied successfully");
            })
            .setNegativeButton("Cancel",null)
            .show();
    }

    void showChildRestrictionsDialog(){
        SharedPreferences p=getSharedPreferences("p",0);
        boolean timeout=p.getBoolean("parentTimeoutActive",false);
        boolean disabled=p.getBoolean("parentChildDisabled",false);
        String msg="• App Limits: Enforced by parent\n"
                  +"• Daily Screen Time: Active\n"
                  +"• Current Timeout: "+(timeout?"Active":"None")+"\n"
                  +"• Device Lock: "+(disabled?"Blocked":"Normal access");
        new AlertDialog.Builder(this)
            .setTitle("Current Restrictions")
            .setMessage(msg)
            .setPositiveButton("OK",null)
            .show();
    }

    void showChildConnectionStatusDialog(){
        SharedPreferences p=getSharedPreferences("p",0);
        String parentName=p.getString("parentName","Parent phone");
        boolean connected=p.getBoolean("childConnected",false)||p.getBoolean("childLinked",false);
        String msg="• Parent: "+parentName+"\n"
                  +"• Wi-Fi IP: "+getIp()+"\n"
                  +"• Status: "+(connected?"Encrypted & Synced":"Awaiting local Wi-Fi ping");
        new AlertDialog.Builder(this)
            .setTitle("Parent Connection")
            .setMessage(msg)
            .setPositiveButton("OK",null)
            .show();
    }
    View menuDivider(){
        View v=new View(this);
        v.setBackgroundColor(UiFactory.border(this));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,1);
        lp.setMargins(UiFactory.dp(this,4),0,UiFactory.dp(this,4),0);
        v.setLayoutParams(lp);
        return v;
    }

    TextView sectionLabel(String text){
        TextView v=UiFactory.mutedText(this,text.toUpperCase(java.util.Locale.US),12);
        v.setPadding(UiFactory.dp(this,8),UiFactory.dp(this,12),UiFactory.dp(this,8),UiFactory.dp(this,4));
        return v;
    }

    Button menuButton(String action){
        String label=menuLabel(action);
        String[] parts=label.split("\\n",2);
        String title=parts[0];
        String sub=parts.length>1?parts[1]:"";
        String drawable=menuIconDrawable(action);
        int res=drawable.length()>0?getResources().getIdentifier(drawable,"drawable",getPackageName()):0;
        String text=(res==0?menuIcon(action)+"  ":"")+title+(sub.length()>0?"\n"+sub:"");
        android.text.SpannableString span=new android.text.SpannableString(text);
        int titleStart=text.indexOf(title);
        if(titleStart>=0){
            span.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),titleStart,titleStart+title.length(),0);
            span.setSpan(new android.text.style.RelativeSizeSpan(1.08f),titleStart,titleStart+title.length(),0);
        }
        if(sub.length()>0){
            int subStart=text.indexOf(sub);
            if(subStart>=0){
                span.setSpan(new android.text.style.RelativeSizeSpan(0.88f),subStart,subStart+sub.length(),0);
                span.setSpan(new android.text.style.ForegroundColorSpan(UiFactory.mutedTextColor(this)),subStart,subStart+sub.length(),0);
            }
        }
        Button b=btn("");
        b.setText(span);
        if(res!=0){
            android.graphics.drawable.Drawable icon=getDrawable(res);
            if(icon!=null){
                icon.setTint(UiFactory.blue());
                icon.setBounds(0,0,UiFactory.dp(this,24),UiFactory.dp(this,24));
                b.setCompoundDrawables(icon,null,null,null);
                b.setCompoundDrawablePadding(UiFactory.dp(this,12));
            }
        }
        b.setGravity(Gravity.CENTER_VERTICAL|Gravity.LEFT);
        b.setTextAlignment(View.TEXT_ALIGNMENT_TEXT_START);
        b.setBackgroundColor(Color.TRANSPARENT);
        b.setTextColor(UiFactory.textColor(this));
        b.setTextSize(14);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,UiFactory.dp(this,62));
        lp.setMargins(0,0,0,0);
        b.setLayoutParams(lp);
        return b;
    }

    String menuLabel(String action){
        if(action.equals("dashboard"))return "Dashboard\n"+new DeviceProfile(this).childNickname();
        if(action.equals("child_home"))return "Home\nReturn to child dashboard";
        if(action.equals("change_mode"))return "Change mode\nChoose parent or child setup";
        if(action.equals("child_requests"))return "Requests\nView requests to parent";
        if(action.equals("permissions"))return "Check permissions\nReview required access";
        if(action.equals("language"))return "Application Language\nChoose app language";
        if(action.equals("ping"))return "Ring device\nPlay a loud sound on the child device";
        if(action.equals("media_volume"))return "Media volume\nAdjust media volume";
        if(action.equals("mute_toggle"))return getSharedPreferences("p",0).getBoolean("parentMediaMuted",false)?"Unmute\nRestore media sound":"Mute\nMute media sound";
        if(action.equals("enable_device"))return "Enable device\nTurn on normal access";
        if(action.equals("stop_timeout"))return "Stop timeout\nEnd the current timeout";
        if(action.equals("disable_use"))return "Block device\nBlock device use";
        if(action.equals("lock_timeout"))return "Timeout\nStart a timed break";
        if(action.equals("remove_all_limitations"))return "Remove all limitations\nLift restrictions temporarily";
        if(action.equals("free_use_now"))return "Free use now\nGrant free use";
        if(action.equals("launcher_settings"))return "Launcher\nChoose child launcher behavior";
        if(action.equals("interface_settings"))return "Interface settings\nChoose custom dashboard actions";
        if(action.equals("notification_settings"))return "Notification settings\nAllow noisy parent alerts";
        if(action.equals("devices"))return tr(R.string.menu_devices)+"\nManage child devices";
        if(action.equals("blocked_apps"))return tr(R.string.menu_blocked_apps)+"\nLimits, timeouts and blocks";
        if(action.equals("quick_chat"))return "Chat\nSend a message";
        if(action.equals("command_history"))return tr(R.string.menu_command_history)+"\nView sent commands";
        if(action.equals("logs"))return tr(R.string.menu_logs)+"\nActivity and system logs";
        if(action.equals("troubleshooting"))return tr(R.string.menu_troubleshooting)+"\nCheck this child device";
        if(action.equals("updates"))return tr(R.string.menu_version_updates)+"\nCheck app version and updates";
        if(action.equals("profiles"))return tr(R.string.menu_profiles)+"\nSend to all devices";
        if(action.equals("profiles_device"))return tr(R.string.menu_profiles)+"\nSend to "+new DeviceProfile(this).childNickname();
        if(action.equals("unlock_codes"))return tr(R.string.menu_unlock_codes)+"\nGenerate codes for this device";
        if(action.equals("settings"))return "Settings\nTheme, language and app options";
        if(action.equals("add_device"))return tr(R.string.menu_add_device);
        if(action.equals("exit_parent_monitor"))return tr(R.string.menu_exit_parent_monitor)+"\nStop monitoring service";
        if(action.equals("exit"))return tr(R.string.menu_exit);
        return action;
    }

    String menuIcon(String action){
        if(action.equals("dashboard"))return "\u2302";
        if(action.equals("devices"))return "\u25AF";
        if(action.equals("profiles")||action.equals("profiles_device"))return "\u25CE";
        if(action.equals("quick_chat"))return "\u25B6";
        if(action.equals("logs"))return "\u2630";
        if(action.equals("troubleshooting"))return "!";
        if(action.equals("unlock_codes"))return "#";
        if(action.equals("settings")||action.equals("interface_settings")||action.equals("language"))return "\u2699";
        if(action.equals("blocked_apps"))return "\u2298";
        if(action.equals("free_use_now")||action.equals("remove_all_limitations"))return "\u2713";
        if(action.equals("exit_parent_monitor"))return "\u2715";
        return "\u2022";
    }

    String menuIconDrawable(String action){
        if(action.equals("dashboard"))return "ic_menu_dashboard";
        if(action.equals("devices"))return "ic_menu_device";
        if(action.equals("profiles")||action.equals("profiles_device"))return "ic_menu_profile";
        if(action.equals("quick_chat"))return "ic_proto_chat";
        if(action.equals("logs"))return "ic_menu_logs";
        if(action.equals("troubleshooting"))return "ic_proto_question";
        if(action.equals("unlock_codes"))return "ic_menu_key";
        if(action.equals("launcher_settings"))return "ic_menu_dashboard";
        if(action.equals("settings")||action.equals("interface_settings")||action.equals("language"))return "ic_menu_settings";
        if(action.equals("blocked_apps"))return "ic_proto_lock";
        if(action.equals("free_use_now"))return "ic_menu_free";
        if(action.equals("remove_all_limitations"))return "ic_menu_escape";
        if(action.equals("exit_parent_monitor")||action.equals("exit"))return "ic_proto_power";
        if(action.equals("ping"))return "ic_proto_ping";
        if(action.equals("media_volume"))return "ic_proto_volume";
        if(action.equals("mute_toggle"))return getSharedPreferences("p",0).getBoolean("parentMediaMuted",false)?"ic_proto_volume":"ic_proto_mute";
        if(action.equals("lock_timeout")||action.equals("stop_timeout"))return "ic_proto_hourglass";
        if(action.equals("enable_device")||action.equals("disable_use"))return "ic_proto_power";
        return "";
    }

    String shortMenuLabel(String action){
        String m=menuLabel(action);
        int i=m.indexOf('\n');
        return i>=0?m.substring(0,i):m;
    }

    String slotDescription(int slot){
        String v=getSharedPreferences("p",0).getString("quickSlot"+slot,"");
        return v.length()==0?"+ Choose action":shortMenuLabel(v);
    }

    void chooseQuickSlot(int slot){
        String[] actions={"Clear slot","Ring device","Media volume","Mute / unmute","Chat","Manage apps","Free use now","Remove all limitations","Devices","Profiles","Troubleshooting"};
        String[] values={"","ping","media_volume","mute_toggle","quick_chat","blocked_apps","free_use_now","remove_all_limitations","devices","profiles","troubleshooting"};
        new AlertDialog.Builder(this)
            .setTitle("Quick action slot "+slot)
            .setItems(actions,(d,which)->{
                getSharedPreferences("p",0).edit().putString("quickSlot"+slot,values[which]).apply();
                if("menu".equals(currentScreen)) showSettingsScreen();
                else showJavaDashboardPrototype();
            }).show();
    }

    void attachDashboardSwipe(View v){
        if(v==null)return;
        v.setOnTouchListener((view,event)->{
            if(!"dashboard".equals(currentScreen))return false;
            switch(event.getAction()){
                case MotionEvent.ACTION_DOWN:
                    swipeStartX=event.getX();
                    swipeStartY=event.getY();
                    return true;
                case MotionEvent.ACTION_UP:
                    float dx=event.getX()-swipeStartX;
                    float dy=event.getY()-swipeStartY;
                    if(Math.abs(dx)>160&&Math.abs(dx)>Math.abs(dy)*1.6f){
                        showSettingsScreen();
                        return true;
                    }
                    return false;
            }
            return false;
        });
    }

    void handleMenuAction(String action){
        if(action.equals("dashboard"))showJavaDashboardPrototype();
        else if(action.equals("child_home"))showChild();
        else if(action.equals("change_mode"))changePairingMode();
        else if(action.equals("child_requests"))showChildAskParentScreen();
        else if(action.equals("permissions"))showChildSettingsGate();
        else if(action.equals("language"))showSettingsScreen();
        else if(action.equals("media_volume"))showVolumeScreen();
        else if(action.equals("mute_toggle"))toggleMediaMute();
        else if(action.equals("enable_device"))cmdWithCallback("enable_use","menu",resp->{setLocalLockState(false);setLocalTimeoutState(false);toast("Device enabled");showConnectedParent(false);},err->{toast("Enable failed");out(err);});
        else if(action.equals("disable_use"))cmdWithCallback("disable_use","24h",resp->{setLocalLockState(true);toast("Device disabled");showConnectedParent(false);},err->{toast("Disable failed");out(err);});
        else if(action.equals("stop_timeout"))cmdWithCallback("stop_timeout","menu",resp->{setLocalTimeoutState(false);toast("Timeout stopped");showConnectedParent(false);},err->{toast("Stop timeout failed");out(err);});
        else if(action.equals("lock_timeout"))showTimeoutDialog();
        else if(action.equals("remove_all_limitations"))confirmRemoveAllLimitationsCommand();
        else if(action.equals("logs")||action.equals("command_history"))showLogsScreen();
        else if(action.equals("troubleshooting"))showTroubleshootingScreen();
        else if(action.equals("updates"))showSettingsScreen();
        else if(action.equals("devices"))showDevicesScreen();
        else if(action.equals("add_device"))showParentConnection("");
        else if(action.equals("blocked_apps"))showBlockedAppsScreen();
        else if(action.equals("launcher_settings"))showLauncherSettingsScreen();
        else if(action.equals("quick_chat"))showQuickChatScreen();
        else if(action.equals("ping"))cmd("ping","start");
        else if(action.equals("profiles")){getSharedPreferences("p",0).edit().putBoolean("profileSendAll",true).apply();showProfilesScreen();}
        else if(action.equals("profiles_device")){getSharedPreferences("p",0).edit().putBoolean("profileSendAll",false).apply();showProfilesScreen();}
        else if(action.equals("unlock_codes"))showUnlockCodesScreen();
        else if(action.equals("interface_settings")||action.equals("settings")){if("child".equals(getSharedPreferences("p",0).getString("role","")))showChildSettingsGate();else showSettingsScreen();}
        else if(action.equals("free_use_now"))cmdWithCallback("remove_all_limitations","free_use_now",resp->{setLocalLockState(false);setLocalTimeoutState(false);toast("Free use enabled");showConnectedParent(false);},err->{toast("Free use failed");out(err);});
        else if(action.equals("notification_settings"))openAppNotificationSettings();
        else if(action.equals("exit_parent_monitor"))stopParentMonitorAndExit();
        else if(action.equals("exit")){moveTaskToBack(true);}
        else toast(action+" will be added later");
    }

    void toggleMediaMute(){
        SharedPreferences p=getSharedPreferences("p",0);
        boolean muted=p.getBoolean("parentMediaMuted",false);
        if(muted){
            cmdWithCallback("volume","media|"+p.getInt("volume_current_media",50)+"|unmute",resp->{
                p.edit().putBoolean("parentMediaMuted",false).apply();
                toast("Unmuted");
                showJavaDashboardPrototype();
            },err->{
                toast("Unmute failed");
                out(err);
            });
        }else{
            cmdWithCallback("volume","media|0|mute",resp->{
                p.edit().putBoolean("parentMediaMuted",true).apply();
                toast("Muted");
                showJavaDashboardPrototype();
            },err->{
                toast("Mute failed");
                out(err);
            });
        }
    }

    void stopParentMonitorAndExit(){
        try{stopService(new Intent(this,ParentMonitorService.class));}catch(Exception ignored){}
        try{
            NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
            if(nm!=null)nm.cancel(ParentMonitorService.NOTIFICATION_ID);
        }catch(Exception ignored){}
        addLog("Parent monitor stopped");
        toast("Parent monitor stopped");
        handler.postDelayed(()->{
            try{finishAndRemoveTask();}catch(Exception e){finish();}
        },250);
    }

    RadioGroup themeModeRow(){
        RadioGroup group=new RadioGroup(this);
        group.setOrientation(RadioGroup.VERTICAL);
        String current=getSharedPreferences("p",0).getString("themeMode","dark");
        String[] labels={"Dark","Light","System"};
        String[] values={"dark","light","system"};
        for(int i=0;i<labels.length;i++){
            RadioButton rb=new RadioButton(this);
            rb.setId(View.generateViewId());
            rb.setText(labels[i]);
            rb.setTextColor(UiFactory.textColor(this));
            rb.setTag(values[i]);
            group.addView(rb);
            if(values[i].equals(current))group.check(rb.getId());
        }
        group.setOnCheckedChangeListener((g,id)->{
            RadioButton rb=g.findViewById(id);
            if(rb!=null){
                getSharedPreferences("p",0).edit().putString("themeMode",String.valueOf(rb.getTag())).apply();
                if("child_menu".equals(currentScreen)||"child_theme".equals(currentScreen)) showChildMenu();
                else showSettingsScreen();
            }
        });
        return group;
    }

    TextView settingsRow(String title,String sub,View.OnClickListener click){
        TextView row=tv(title+"\n"+sub+"   >",15);
        row.setGravity(Gravity.CENTER_VERTICAL|Gravity.LEFT);
        row.setBackgroundColor(Color.TRANSPARENT);
        row.setPadding(UiFactory.dp(this,8),0,UiFactory.dp(this,8),0);
        row.setOnClickListener(click);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,UiFactory.dp(this,62));
        lp.setMargins(0,0,0,0);
        row.setLayoutParams(lp);
        return row;
    }

    void showDeviceActionsMenu(){
        showSettingsScreen();
    }
    void showAddParentScaffold(){
        SharedPreferences p=getSharedPreferences("p",0);
        String masterPw=parentMasterPassword();
        if(masterPw.length()==0){
            showAddParentScaffoldUnlocked();
            return;
        }
        EditText input=oneLine("Master password");
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(8)});
        new AlertDialog.Builder(this)
            .setTitle("Enter Master Password")
            .setMessage("For security, generating a 2nd parent invite strictly requires validating your master password.")
            .setView(input)
            .setNegativeButton("Cancel",null)
            .setPositiveButton("Verify",(d,w)->{
                String entered=input.getText().toString().trim();
                if(entered.equals(masterPw)){
                    showAddParentScaffoldUnlocked();
                } else {
                    toast("Incorrect master password");
                }
            }).show();
    }
    void showAddParentScaffoldUnlocked(){
        base("Add parent");
        currentScreen="add_parent";
        SharedPreferences p=getSharedPreferences("p",0);
        String invite=addParentInvitePayload();
        List<ChildDevice> devices=DeviceStore.getAllDevices(this);
        root.addView(tv("Add 2nd Parent",20));
        root.addView(UiFactory.mutedText(this,"Scan this QR on the 2nd parent phone. All "+devices.size()+" child devices will be imported. When child tablets connect to this phone, they will automatically pair with the 2nd parent over Wi-Fi.",14));
        ImageView qr=new ImageView(this);
        qr.setAdjustViewBounds(true);
        qr.setImageBitmap(qrBitmap(invite,260));
        LinearLayout.LayoutParams qlp=new LinearLayout.LayoutParams(UiFactory.dp(this,260),UiFactory.dp(this,260));
        qlp.gravity=Gravity.CENTER_HORIZONTAL;
        root.addView(qr,qlp);
        root.addView(tv("Parent: "+p.getString("parentName","Parent Control")+"\nChildren included: "+devices.size()+"\nInvite token: "+p.getString("secondParentPendingToken",""),13));
        Button mark=btn("Keep invite active in background");
        Button back=btn("Back to Devices");
        root.addView(mark);
        root.addView(back);
        mark.setOnClickListener(v->{
            p.edit().putBoolean("secondParentSetupPending",true).putLong("secondParentSetupAt",System.currentTimeMillis()).apply();
            addLog("Security","Info","Second-parent invite active","Automatic handshakes will proceed as children connect");
            toast("2nd parent invite active");
            showHomeScreen();
        });
        back.setOnClickListener(v->showDevicesScreen());
    }
    String addParentInvitePayload(){
        SharedPreferences p=getSharedPreferences("p",0);
        String p1Id=p.getString("localDeviceId","");
        String p1Name=p.getString("parentName","Parent Control");
        String p1Ip=getIp();
        String token=UUID.randomUUID().toString().substring(0,8);
        String p2Fp="p2-"+UUID.randomUUID().toString().substring(0,12);
        String masterPass=p.getString("parentPassword",p.getString("masterPassword",""));
        p.edit().putString("secondParentPendingToken",token)
                .putString("secondParentPendingId","")
                .putString("registeredSecondParentFingerprint",p2Fp)
                .putString("registeredSecondParentName","2nd Parent")
                .putBoolean("secondParentSetupPending",true)
                .putLong("secondParentSetupAt",System.currentTimeMillis())
                .apply();
        List<ChildDevice> devices=DeviceStore.getAllDevices(this);
        JSONArray arr=new JSONArray();
        for(ChildDevice d:devices){
            if(d!=null){
                JSONObject j=new JSONObject();
                try{
                    j.put("id",d.id);
                    j.put("name",d.nickname);
                    j.put("icon",d.icon);
                    j.put("ip",d.ip);
                    j.put("token",token);
                    if(d.parentKeyBase64!=null&&d.parentKeyBase64.length()>0){
                        j.put("key",d.parentKeyBase64);
                    }
                }catch(Exception ignored){}
                arr.put(j);
            }
        }
        return "family-link://add-parent?p1Id="+Uri.encode(p1Id)+"&p1Name="+Uri.encode(p1Name)+"&p1Ip="+Uri.encode(p1Ip)+"&p2Fp="+Uri.encode(p2Fp)+"&masterPass="+Uri.encode(masterPass)+"&token="+Uri.encode(token)+"&devices="+Uri.encode(arr.toString())+"&created="+System.currentTimeMillis();
    }
    void handleAddParentInvite(Uri u){
        String fromName=u.getQueryParameter("p1Name");
        if(fromName==null)fromName=u.getQueryParameter("fromName");
        String fromId=u.getQueryParameter("p1Id");
        if(fromId==null)fromId=u.getQueryParameter("fromId");
        String token=u.getQueryParameter("token");
        String p2Fp=u.getQueryParameter("p2Fp");
        String masterPass=u.getQueryParameter("masterPass");
        String rawDevices=u.getQueryParameter("devices");
        SharedPreferences p=getSharedPreferences("p",0);
        String assignedFp=(p2Fp!=null&&p2Fp.length()>0)?p2Fp:("p2-"+UUID.randomUUID().toString().substring(0,12));
        SharedPreferences.Editor pe=p.edit().putString("invitingParentName",fromName==null?"Parent 1":fromName)
                .putString("invitingParentId",fromId==null?"":fromId)
                .putString("importedInviteToken",token==null?"":token)
                .putString("localDeviceId",assignedFp)
                .putString("parentRole","second_parent")
                .putString("role","parent")
                .putBoolean("secondParentInviteImported",true);
        if(masterPass!=null&&masterPass.length()>0){
            pe.putString("parentPassword",masterPass).putString("masterPassword",masterPass).putBoolean("masterPasswordSet",true);
        }
        pe.apply();
        List<ChildDevice> imported=new ArrayList<>();
        if(rawDevices!=null&&rawDevices.length()>0){
            try{
                JSONArray arr=new JSONArray(rawDevices);
                for(int i=0;i<arr.length();i++){
                    JSONObject j=arr.getJSONObject(i);
                    ChildDevice d=new ChildDevice();
                    d.id=j.optString("id","child-"+UUID.randomUUID().toString());
                    d.nickname=j.optString("name","Child tablet");
                    d.icon=j.optString("icon","\uD83D\uDCFA");
                    d.ip=j.optString("ip","");
                    d.inviteToken=j.optString("token",token!=null?token:"");
                    String k=j.optString("key","");
                    if(k.length()>0){
                        d.parentKeyBase64=k;
                        d.isWaitingHandshake=false;
                    }else{
                        d.isWaitingHandshake=true;
                    }
                    imported.add(d);
                }
            }catch(Exception ignored){}
        }
        DeviceStore.importDevicesFromInvite(this,imported);
        toast("Imported "+imported.size()+" devices from "+(fromName!=null?fromName:"Parent 1"));
        showHomeScreen();
    }
    void showSecondParentImportScreen(){showHomeScreen();}

    void showDeviceHubScreen(){showHomeScreen();}

    void showHomeScreen(){
        base("Device Hub");
        currentScreen="home";
        List<ChildDevice> devices=DeviceStore.getAllDevices(this);

        ChildDevice rogueDev=null;
        for(ChildDevice d:devices){
            if(d!=null&&d.hasRogueParentDetected){
                rogueDev=d;
                break;
            }
        }
        if(rogueDev!=null){
            LinearLayout rogueCard=new LinearLayout(this);
            rogueCard.setOrientation(LinearLayout.VERTICAL);
            rogueCard.setPadding(UiFactory.dp(this,14),UiFactory.dp(this,12),UiFactory.dp(this,14),UiFactory.dp(this,12));
            rogueCard.setBackground(UiFactory.actionShape(this,Color.argb(45,239,68,68),14,Color.rgb(239,68,68)));
            LinearLayout.LayoutParams rclp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
            rclp.setMargins(0,0,0,UiFactory.dp(this,12));
            rogueCard.setLayoutParams(rclp);

            TextView rTitle=tv("🚨 Security Alert: Unauthorized Parent Detected",15);
            rTitle.setTextColor(Color.rgb(220,38,38));
            rTitle.setTypeface(Typeface.DEFAULT_BOLD);
            rogueCard.addView(rTitle);

            String desc="Device '"+rogueDev.nickname+"' reported commands executed by an unregistered parent fingerprint: "+rogueDev.rogueParentFingerprint+".\n\nTo secure your family network, this child device must be re-instated (removed and re-paired) to issue fresh security keys.";
            TextView rDesc=UiFactory.mutedText(this,desc,13);
            rDesc.setTextColor(UiFactory.textColor(this));
            rDesc.setPadding(0,UiFactory.dp(this,4),0,UiFactory.dp(this,8));
            rogueCard.addView(rDesc);

            Button removeFix=UiFactory.primaryButton(this,"🗑️ Re-instate Device (Remove & Re-pair)");
            removeFix.setBackground(UiFactory.actionShape(this,Color.rgb(220,38,38),10,Color.rgb(220,38,38)));
            final ChildDevice targetRogue=rogueDev;
            removeFix.setOnClickListener(v->confirmRemoveDeviceDirect(targetRogue.nickname));
            rogueCard.addView(removeFix);

            root.addView(rogueCard);
        }

        LinearLayout topBar=new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(UiFactory.dp(this,4),UiFactory.dp(this,4),UiFactory.dp(this,4),UiFactory.dp(this,8));

        TextView titleTv=tv("Supervised Devices ("+devices.size()+"/10)",17);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        topBar.addView(titleTv,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));

        Button syncBtn=iconTextButton("ic_proto_test","Sync all");
        syncBtn.setTextSize(12);
        syncBtn.setPadding(UiFactory.dp(this,10),0,UiFactory.dp(this,10),0);
        syncBtn.setOnClickListener(v->{
            toast("Syncing all devices...");
            syncAllDevicesAsync();
            handler.postDelayed(()->{
                if("home".equals(currentScreen)) showHomeScreen();
            },1200);
        });
        topBar.addView(syncBtn,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,UiFactory.dp(this,36)));

        if(DeviceStore.canAddDevice(this)){
            Button addBtn=UiFactory.primaryButton(this,"+ Pair");
            addBtn.setTextSize(12);
            addBtn.setPadding(UiFactory.dp(this,10),0,UiFactory.dp(this,10),0);
            addBtn.setOnClickListener(v->showParentConnection(""));
            LinearLayout.LayoutParams alp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,UiFactory.dp(this,36));
            alp.setMargins(UiFactory.dp(this,6),0,0,0);
            topBar.addView(addBtn,alp);
        }
        root.addView(topBar);

        int waiting=DeviceStore.getWaitingDevicesCount(this);
        if(waiting>0){
            LinearLayout alertCard=new LinearLayout(this);
            alertCard.setOrientation(LinearLayout.HORIZONTAL);
            alertCard.setGravity(Gravity.CENTER_VERTICAL);
            alertCard.setPadding(UiFactory.dp(this,12),UiFactory.dp(this,10),UiFactory.dp(this,12),UiFactory.dp(this,10));
            alertCard.setBackground(UiFactory.actionShape(this,Color.argb(30,234,179,8),12,Color.rgb(234,179,8)));
            LinearLayout.LayoutParams aclp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
            aclp.setMargins(0,0,0,UiFactory.dp(this,10));
            alertCard.setLayoutParams(aclp);
            TextView alertTv=tv("\uD83D\uDFE1 2nd Parent Setup: "+waiting+" device(s) waiting for automatic handshake on local Wi-Fi.",13);
            alertTv.setTextColor(Color.rgb(180,120,0));
            alertCard.addView(alertTv);
            root.addView(alertCard);
        }

        if(devices.isEmpty()){
            TextView empty=UiFactory.mutedText(this,"No child devices paired yet.\nTap '+ Pair' to connect your first tablet or phone.",14);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0,UiFactory.dp(this,40),0,UiFactory.dp(this,40));
            root.addView(empty);
            return;
        }

        for(ChildDevice d:devices){
            root.addView(buildDeviceHubCard(d));
        }
    }

    long lastHomeSyncMs=0;
    void syncAllDevicesAsync(){
        long now=System.currentTimeMillis();
        if(now-lastHomeSyncMs<8000L)return;
        lastHomeSyncMs=now;
        startDiscoveryListener();
        requestChildDiscovery();
        List<ChildDevice> list=DeviceStore.getAllDevices(this);
        for(ChildDevice d:list){
            if(d!=null&&d.ip!=null&&d.ip.length()>0&&d.parentKeyBase64!=null&&d.parentKeyBase64.length()>0){
                try{
                    byte[] devKey=Base64.getDecoder().decode(d.parentKeyBase64);
                    new CommandClient(this).send(d.ip,devKey,"usage","today",resp->{
                        DeviceStore.updateFromUsageResponse(this,d.id,resp);
                        ChildDevice updated=DeviceStore.getDeviceById(this,d.id);
                        if(updated!=null&&updated.hasRogueParentDetected){
                            runOnUiThread(()->showRogueParentNotification(updated.nickname,updated.rogueParentFingerprint));
                        }
                    },err->{});
                }catch(Exception ignored){}
            }
        }
    }

    View buildDeviceHubCard(ChildDevice d){
        LinearLayout card=new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(UiFactory.dp(this,14),UiFactory.dp(this,12),UiFactory.dp(this,14),UiFactory.dp(this,12));
        card.setBackground(UiFactory.actionShape(this,UiFactory.panel(this),16,UiFactory.border(this)));
        LinearLayout.LayoutParams clp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.setMargins(0,0,0,UiFactory.dp(this,12));
        card.setLayoutParams(clp);

        LinearLayout topRow=new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        // Avatar Icon with Status Dot
        FrameLayout avatarFrame=new FrameLayout(this);
        TextView iv=tv(deviceIconEmoji(d.icon),30);
        iv.setGravity(Gravity.CENTER);
        iv.setIncludeFontPadding(false);
        iv.setPadding(0,0,0,0);
        iv.setBackground(UiFactory.actionShape(this,UiFactory.panel2(this),14,UiFactory.border(this)));
        FrameLayout.LayoutParams ivLp=new FrameLayout.LayoutParams(UiFactory.dp(this,56),UiFactory.dp(this,56));
        avatarFrame.addView(iv,ivLp);

        long now=System.currentTimeMillis();
        boolean waiting=d.isWaitingFirstConnect();
        boolean online=!waiting&&d.lastStatusMs>0&&now-d.lastStatusMs<10L*60L*1000L;
        int statusColor=waiting?Color.rgb(234,179,8):(online?UiFactory.green():(d.pairingMismatch?UiFactory.red():Color.rgb(150,160,175)));

        TextView dot=new TextView(this);
        dot.setBackground(UiFactory.rounded(this,statusColor,99));
        FrameLayout.LayoutParams dotLp=new FrameLayout.LayoutParams(UiFactory.dp(this,12),UiFactory.dp(this,12));
        dotLp.gravity=Gravity.BOTTOM|Gravity.RIGHT;
        dotLp.setMargins(0,0,UiFactory.dp(this,2),UiFactory.dp(this,2));
        avatarFrame.addView(dot,dotLp);

        LinearLayout.LayoutParams aflp=new LinearLayout.LayoutParams(UiFactory.dp(this,58),UiFactory.dp(this,58));
        aflp.setMargins(0,0,UiFactory.dp(this,12),0);
        topRow.addView(avatarFrame,aflp);

        // Name and Status Column
        LinearLayout nameCol=new LinearLayout(this);
        nameCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout nameRow=new LinearLayout(this);
        nameRow.setOrientation(LinearLayout.HORIZONTAL);
        nameRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView nameTv=tv(d.nickname!=null?d.nickname:"Child tablet",17);
        nameTv.setTypeface(Typeface.DEFAULT_BOLD);
        nameRow.addView(nameTv,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));

        String timeStr=waiting?"Waiting for connection":(d.lastStatusMs>0?elapsedMinutesText((now-d.lastStatusMs)/60000)+" ago":"offline");
        TextView timeTv=UiFactory.mutedText(this,timeStr,12);
        nameRow.addView(timeTv);
        nameCol.addView(nameRow);

        if(waiting){
            TextView wTv=tv("\uD83D\uDFE1 Waiting for automatic handshake",13);
            wTv.setTextColor(Color.rgb(180,120,0));
            wTv.setPadding(0,UiFactory.dp(this,3),0,0);
            nameCol.addView(wTv);
        } else if(d.lastUnlockRequestAt>0&&d.lastUnlockRequestReason!=null&&d.lastUnlockRequestReason.length()>0){
            TextView reqTv=tv("\u26A0\uFE0F Asked: "+d.lastUnlockRequestReason,13);
            reqTv.setTextColor(Color.rgb(220,38,38));
            reqTv.setTypeface(Typeface.DEFAULT_BOLD);
            reqTv.setPadding(0,UiFactory.dp(this,3),0,0);
            nameCol.addView(reqTv);
        } else if(d.lastChatMessage!=null&&d.lastChatMessage.length()>0){
            TextView chatTv=UiFactory.mutedText(this,"\uD83D\uDCAC "+d.lastChatMessage,13);
            chatTv.setMaxLines(1);
            chatTv.setEllipsize(TextUtils.TruncateAt.END);
            chatTv.setPadding(0,UiFactory.dp(this,2),0,0);
            nameCol.addView(chatTv);
        } else {
            String appText=d.currentApp!=null&&d.currentApp.length()>0&&!"Unavailable".equals(d.currentApp)?d.currentApp:"Idle";
            TextView appTv=UiFactory.mutedText(this,"\uD83D\uDCF1 "+appText,13);
            appTv.setMaxLines(1);
            appTv.setEllipsize(TextUtils.TruncateAt.END);
            nameCol.addView(appTv);
        }
        topRow.addView(nameCol,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));
        card.addView(topRow);

        // Unlock Request Action Buttons (if pending)
        if(!waiting&&d.lastUnlockRequestAt>0&&d.lastUnlockRequestReason!=null&&d.lastUnlockRequestReason.length()>0){
            LinearLayout reqBox=new LinearLayout(this);
            reqBox.setOrientation(LinearLayout.HORIZONTAL);
            reqBox.setPadding(0,UiFactory.dp(this,8),0,0);
            Button approve=UiFactory.primaryButton(this,"Approve (15m)");
            approve.setTextSize(12);
            Button deny=btn("Deny");
            deny.setTextSize(12);
            deny.setTextColor(UiFactory.red());
            reqBox.addView(approve,new LinearLayout.LayoutParams(0,UiFactory.dp(this,36),1));
            LinearLayout.LayoutParams dlp=new LinearLayout.LayoutParams(0,UiFactory.dp(this,36),1);
            dlp.setMargins(UiFactory.dp(this,8),0,0,0);
            reqBox.addView(deny,dlp);
            approve.setOnClickListener(v->{
                DeviceStore.setActiveDeviceId(this,d.id);
                loadLatestSavedChild();
                cmdWithCallback("enable_use","15",resp->{
                    toast("Approved 15m unlock");
                    d.lastUnlockRequestReason="";
                    d.lastUnlockRequestAt=0;
                    DeviceStore.saveOrUpdateDevice(this,d);
                    showHomeScreen();
                },err->toast("Failed to approve"));
            });
            deny.setOnClickListener(v->{
                DeviceStore.setActiveDeviceId(this,d.id);
                loadLatestSavedChild();
                cmdWithCallback("snooze_ask_parent","30",resp->{
                    toast("Request dismissed");
                    d.lastUnlockRequestReason="";
                    d.lastUnlockRequestAt=0;
                    DeviceStore.saveOrUpdateDevice(this,d);
                    showHomeScreen();
                },err->toast("Failed to dismiss"));
            });
            card.addView(reqBox);
        }

        // Telemetry Row
        if(!waiting){
            StringBuilder stats=new StringBuilder();
            stats.append("\u23F3 ").append(d.todayMinutes).append("m active today");
            if(d.battery>=0){
                stats.append(" \u2022 ").append(d.isCharging?"\uD83D\uDD0C ":"\uD83D\uDD0B ").append(d.battery).append("%");
            }
            if(d.wifiBars>=0){
                stats.append(" \u2022 \uD83D\uDCF6 Wi-Fi");
            }
            if(d.isLocked){
                stats.append(" \u2022 \uD83D\uDD12 Locked");
            }
            TextView statsTv=UiFactory.mutedText(this,stats.toString(),11);
            statsTv.setPadding(0,UiFactory.dp(this,8),0,0);
            card.addView(statsTv);
        }

        // Action Toolbar
        LinearLayout actionsRow=new LinearLayout(this);
        actionsRow.setOrientation(LinearLayout.HORIZONTAL);
        actionsRow.setPadding(0,UiFactory.dp(this,8),0,0);
        Button chatBtn=iconTextButton("ic_proto_chat","Chat");
        chatBtn.setTextSize(12);
        Button dashBtn=iconTextButton("ic_proto_settings","Dashboard");
        dashBtn.setTextSize(12);
        actionsRow.addView(chatBtn,new LinearLayout.LayoutParams(0,UiFactory.dp(this,36),1));
        LinearLayout.LayoutParams dlp=new LinearLayout.LayoutParams(0,UiFactory.dp(this,36),1);
        dlp.setMargins(UiFactory.dp(this,8),0,0,0);
        actionsRow.addView(dashBtn,dlp);
        card.addView(actionsRow);

        chatBtn.setOnClickListener(v->{
            DeviceStore.setActiveDeviceId(this,d.id);
            loadLatestSavedChild();
            showQuickChatScreen();
        });
        dashBtn.setOnClickListener(v->{
            DeviceStore.setActiveDeviceId(this,d.id);
            loadLatestSavedChild();
            showJavaDashboardPrototype();
        });

        card.setOnClickListener(v->{
            DeviceStore.setActiveDeviceId(this,d.id);
            loadLatestSavedChild();
            if(d.isWaitingFirstConnect()){
                showParentConnection("",d.ip);
            } else {
                showJavaDashboardPrototype();
            }
        });

        card.setOnLongClickListener(v->{
            showDeviceHubOptionsDialog(d);
            return true;
        });

        return card;
    }

    void showDeviceHubOptionsDialog(ChildDevice d){
        String[] options={"\uD83D\uDCCA Open Dashboard","\uD83D\uDCAC Open Chat","\u270F\uFE0F Edit Device Name & Icon","\uD83D\uDD11 Emergency Offline Unlock Code","\uD83D\uDDD1\uFE0F Remove Device"};
        new AlertDialog.Builder(this)
            .setTitle(deviceIconEmoji(d.icon)+" "+d.nickname)
            .setItems(options,(dialog,which)->{
                DeviceStore.setActiveDeviceId(this,d.id);
                loadLatestSavedChild();
                if(which==0){
                    showJavaDashboardPrototype();
                }else if(which==1){
                    showQuickChatScreen();
                }else if(which==2){
                    askDeviceDetails(false);
                }else if(which==3){
                    showEmergencyOfflineCodeDialog(d);
                }else if(which==4){
                    confirmRemoveDeviceDirect(d.nickname);
                }
            }).show();
    }

    void showEmergencyOfflineCodeDialog(ChildDevice d){
        String pass=getSharedPreferences("p",0).getString("parentPassword",getSharedPreferences("p",0).getString("masterPassword",""));
        String code=ChildServerService.calculateDailyOfflineChallenge(d!=null?d.id:"",pass);
        LinearLayout box=new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(UiFactory.dp(this,18),UiFactory.dp(this,12),UiFactory.dp(this,18),UiFactory.dp(this,12));

        TextView title=tv("Today's Offline Emergency Code for "+(d!=null?d.nickname:"Child")+":",14);
        box.addView(title);

        TextView codeTv=tv(code,34);
        codeTv.setGravity(Gravity.CENTER);
        codeTv.setTypeface(Typeface.DEFAULT_BOLD);
        codeTv.setTextColor(UiFactory.blue());
        codeTv.setPadding(0,UiFactory.dp(this,14),0,UiFactory.dp(this,14));
        box.addView(codeTv);

        TextView desc=UiFactory.mutedText(this,"If this tablet has no Wi-Fi or cannot reach your phone, enter this 6-digit code on the tablet's Parent Unlock prompt to immediately end timeouts and unlock.",13);
        box.addView(desc);

        new AlertDialog.Builder(this)
            .setTitle("\uD83D\uDD11 Emergency Offline Code")
            .setView(box)
            .setPositiveButton("OK",null)
            .show();
    }

    void showDevicesScreen(){
        base("Manage devices");
        currentScreen="devices";
        SharedPreferences p=getSharedPreferences("p",0);
        String role=p.getString("role","");
        if("child".equals(role)){
            root.addView(sectionLabel(tr(R.string.parents)));
            root.addView(deviceListRow("\uD83D\uDC64",p.getString("parentName","Parent Control"),"Trusted parent",0,null,null));
            root.addView(menuDivider());
            root.addView(UiFactory.mutedText(this,"Only paired parents are shown here. Child devices are managed from the parent app.",13));
            return;
        }

        root.addView(sectionLabel(tr(R.string.parents)));
        root.addView(deviceListRow("\uD83D\uDC64",p.getString("parentName","Parent Control"),"This parent device",0,tr(R.string.add_parent),v->showAddParentScaffold()));
        root.addView(menuDivider());

        List<ChildDevice> devices = DeviceStore.getAllDevices(this);
        ChildDevice activeDev = DeviceStore.getActiveDevice(this);
        String activeId = activeDev != null ? activeDev.id : "";

        root.addView(sectionLabel("Supervised devices (" + devices.size() + "/10)"));
        if(devices.isEmpty()){
            root.addView(UiFactory.mutedText(this, "No child devices paired yet.", 13));
        } else {
            long now = System.currentTimeMillis();
            for(ChildDevice d : devices){
                boolean isActive = d.id.equals(activeId);
                boolean online = d.lastStatusMs > 0 && now - d.lastStatusMs < 10L*60L*1000L;
                int dotColor = d.pairingMismatch ? UiFactory.red() : (online ? UiFactory.green() : Color.rgb(150,160,175));
                String sub = (isActive ? "(Active) " : "") + (d.ip.length()>0 ? d.ip : "no IP") + " \u2022 " + d.todayMinutes + "m today" + (d.battery >= 0 ? " \u2022 " + d.battery + "%" : "");

                LinearLayout row = deviceListRow(
                    deviceIconEmoji(d.icon),
                    d.nickname + (isActive ? " \u2713" : ""),
                    sub,
                    dotColor,
                    "Edit",
                    v -> {
                        DeviceStore.setActiveDeviceId(this, d.id);
                        loadLatestSavedChild();
                        askDeviceDetails(false);
                    }
                );
                row.setOnClickListener(v -> {
                    DeviceStore.setActiveDeviceId(this, d.id);
                    loadLatestSavedChild();
                    showJavaDashboardPrototype();
                });
                root.addView(row);
                root.addView(menuDivider());
            }
        }

        if(DeviceStore.canAddDevice(this)){
            root.addView(deviceActionRow("ic_proto_plus",tr(R.string.add_device),"Pair another child device (up to 10)",v->showParentConnection("")));
        } else {
            root.addView(UiFactory.mutedText(this, "Maximum 10 devices paired.", 12));
        }

        if(devices.size() > 1){
            root.addView(menuDivider());
            root.addView(deviceActionRow("ic_menu_device", "Open Device Hub", "View device list in chat overview layout", v -> showDeviceHubScreen()));
        }
    }

    LinearLayout deviceListRow(String icon,String title,String sub,int statusColor,String action,View.OnClickListener click){
        LinearLayout row=new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(UiFactory.dp(this,8),UiFactory.dp(this,6),UiFactory.dp(this,8),UiFactory.dp(this,6));
        TextView iv=tv(deviceIconEmoji(icon),22);
        iv.setGravity(Gravity.CENTER);
        iv.setIncludeFontPadding(false);
        iv.setBackground(UiFactory.actionShape(this,UiFactory.panel(this),12,UiFactory.border(this)));
        LinearLayout.LayoutParams ilp=new LinearLayout.LayoutParams(UiFactory.dp(this,42),UiFactory.dp(this,42));
        ilp.setMargins(0,0,UiFactory.dp(this,10),0);
        row.addView(iv,ilp);
        LinearLayout bodyBox=new LinearLayout(this);
        bodyBox.setOrientation(LinearLayout.VERTICAL);
        TextView main=tv(title,15);
        main.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        main.setSingleLine(true);
        TextView detail=UiFactory.mutedText(this,sub==null?"":sub,12);
        detail.setSingleLine(false);
        detail.setMaxLines(2);
        bodyBox.addView(main);
        bodyBox.addView(detail);
        row.addView(bodyBox,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));
        if(statusColor!=0){
            TextView dot=tv("",1);
            dot.setBackground(UiFactory.rounded(this,statusColor,99));
            LinearLayout.LayoutParams dlp=new LinearLayout.LayoutParams(UiFactory.dp(this,10),UiFactory.dp(this,10));
            dlp.setMargins(UiFactory.dp(this,6),0,UiFactory.dp(this,6),0);
            row.addView(dot,dlp);
        }
        if(action!=null){
            Button b=iconTextButton("Edit".equalsIgnoreCase(action)?"ic_proto_edit":"ic_proto_plus",action);
            b.setTextSize(12);
            b.setPadding(UiFactory.dp(this,8),0,UiFactory.dp(this,8),0);
            LinearLayout.LayoutParams blp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,UiFactory.dp(this,36));
            blp.setMargins(UiFactory.dp(this,6),0,0,0);
            row.addView(b,blp);
            b.setOnClickListener(click);
        }
        return row;
    }

    View deviceActionRow(String icon,String title,String sub,View.OnClickListener click){
        LinearLayout row=new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(UiFactory.dp(this,8),UiFactory.dp(this,6),UiFactory.dp(this,8),UiFactory.dp(this,6));
        ImageView iv=new ImageView(this);
        int res=getResources().getIdentifier(icon,"drawable",getPackageName());
        iv.setImageResource(res!=0?res:R.drawable.ic_proto_question);
        iv.setColorFilter(UiFactory.blue());
        row.addView(iv,new LinearLayout.LayoutParams(UiFactory.dp(this,24),UiFactory.dp(this,24)));
        LinearLayout box=new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView t=tv(title,15);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        TextView s=UiFactory.mutedText(this,sub,12);
        box.addView(t);
        box.addView(s);
        box.setPadding(UiFactory.dp(this,10),0,0,0);
        row.addView(box,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));
        TextView arrow=UiFactory.mutedText(this,"›",20);
        arrow.setGravity(Gravity.CENTER);
        row.addView(arrow,new LinearLayout.LayoutParams(UiFactory.dp(this,24),UiFactory.dp(this,36)));
        row.setOnClickListener(click);
        return row;
    }

    int connectionStateColor(){
        SharedPreferences p=getSharedPreferences("p",0);
        long last=p.getLong("lastStatusMs",0);
        if(p.getBoolean("pairingMismatch",false))return UiFactory.red();
        if(last>0&&System.currentTimeMillis()-last<10L*60L*1000L)return UiFactory.green();
        return Color.rgb(120,130,145);
    }

    String deviceIconEmoji(String icon){return normalDeviceIcon(icon);}
    String normalDeviceIcon(String icon){
        String v=icon==null?"":icon.trim();
        if(v.length()==0)return "\uD83D\uDCFA";
        if(v.codePointCount(0,v.length())<=2&&!v.matches("[A-Za-z ]+"))return v;
        String low=v.toLowerCase(Locale.US);
        if(low.contains("phone"))return "\uD83D\uDCF2";
        if(low.contains("tablet"))return "\uD83D\uDCFA";
        if(low.contains("baby"))return "\uD83D\uDC76";
        if(low.contains("girl"))return "\uD83D\uDC67";
        if(low.contains("boy"))return "\uD83D\uDC66";
        if(low.contains("teen")||low.contains("kid")||low.contains("child"))return "\uD83E\uDDD2";
        if(low.contains("rainbow"))return "\uD83C\uDF08";
        if(low.contains("star"))return "\u2B50";
        if(low.contains("dog"))return "\uD83D\uDC36";
        if(low.contains("cat"))return "\uD83D\uDC31";
        if(low.contains("unicorn"))return "\uD83E\uDD84";
        return "\uD83D\uDCFA";
    }

    ScrollView parentChatScroll;
    LinearLayout parentChatList;
    boolean childSettingsSessionUnlocked = false;
    EditText parentChatInput;
    int parentChatDeliveryMode = 0; // 0 = Banner (5m), 1 = Full Screen Attention, 2 = Full Screen + Lock Device

    void showQuickChatScreen(){
        fixedBase("Chat");
        currentScreen="quick_chat";
        SharedPreferences p=getSharedPreferences("p",0);
        String childName=p.getString("childNickname","Child tablet");
        String childIcon=deviceIconEmoji(p.getString("childIcon","\uD83D\uDCFA"));
        boolean hasPendingRequest=p.getBoolean("childUnlockRequestPending",false);

        // Fixed Top Header Card
        LinearLayout headerCard=new LinearLayout(this);
        headerCard.setOrientation(LinearLayout.HORIZONTAL);
        headerCard.setGravity(Gravity.CENTER_VERTICAL);
        headerCard.setPadding(UiFactory.dp(this,12),UiFactory.dp(this,8),UiFactory.dp(this,12),UiFactory.dp(this,8));
        headerCard.setBackground(UiFactory.rounded(this,UiFactory.panel(this),12));

        TextView iconTv=tv(childIcon,24);
        iconTv.setPadding(0,0,UiFactory.dp(this,10),0);
        headerCard.addView(iconTv);

        LinearLayout infoBox=new LinearLayout(this);
        infoBox.setOrientation(LinearLayout.VERTICAL);
        TextView nameTv=tv(childName,16);
        nameTv.setTypeface(Typeface.DEFAULT_BOLD);
        TextView statusTv=UiFactory.mutedText(this,"\u25CF Online",12);
        statusTv.setTextColor(UiFactory.green());
        infoBox.addView(nameTv);
        infoBox.addView(statusTv);
        headerCard.addView(infoBox,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));

        // Pending notifications badge in header
        if(hasPendingRequest){
            TextView notifBadge=tv("\uD83D\uDD14 1",12);
            notifBadge.setTypeface(Typeface.DEFAULT_BOLD);
            notifBadge.setTextColor(Color.WHITE);
            notifBadge.setBackground(UiFactory.actionShape(this,Color.rgb(239,68,68),10,Color.rgb(239,68,68)));
            notifBadge.setPadding(UiFactory.dp(this,8),UiFactory.dp(this,4),UiFactory.dp(this,8),UiFactory.dp(this,4));
            LinearLayout.LayoutParams blp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.setMargins(0,0,UiFactory.dp(this,6),0);
            notifBadge.setLayoutParams(blp);
            notifBadge.setOnClickListener(v->showUnlockRequestScreen());
            headerCard.addView(notifBadge);
        }

        // 3-dot Chat Menu on right far side
        TextView menuBtn=tv("\u22EE",20);
        menuBtn.setGravity(Gravity.CENTER);
        menuBtn.setPadding(UiFactory.dp(this,8),UiFactory.dp(this,4),UiFactory.dp(this,8),UiFactory.dp(this,4));
        menuBtn.setOnClickListener(v->showChatOptionsMenu());
        headerCard.addView(menuBtn);

        root.addView(headerCard);

        // Persistent notification banner directly below header with red outline
        if(hasPendingRequest){
            LinearLayout alertBanner=new LinearLayout(this);
            alertBanner.setOrientation(LinearLayout.HORIZONTAL);
            alertBanner.setGravity(Gravity.CENTER_VERTICAL);
            alertBanner.setPadding(UiFactory.dp(this,12),UiFactory.dp(this,8),UiFactory.dp(this,12),UiFactory.dp(this,8));
            alertBanner.setBackground(UiFactory.actionShape(this,UiFactory.isDark(this)?Color.argb(40,239,68,68):Color.argb(20,239,68,68),10,Color.rgb(239,68,68)));
            LinearLayout.LayoutParams alp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
            alp.setMargins(0,UiFactory.dp(this,6),0,0);
            alertBanner.setLayoutParams(alp);

            TextView alertText=tv("\u26A0\uFE0F "+childName+" requested unlock",13);
            alertText.setTypeface(Typeface.DEFAULT_BOLD);
            alertText.setTextColor(Color.rgb(220,38,38));
            alertBanner.addView(alertText,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));

            Button grantBtn=UiFactory.button(this,"Grant 15m");
            grantBtn.setOnClickListener(v->cmdWithCallback("enable_use","chat_banner",resp->{
                clearUnlockRequestLocal();
                toast("Device enabled");
                showQuickChatScreen();
            },err->toast("Enable failed")));
            alertBanner.addView(grantBtn,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,UiFactory.dp(this,34)));

            root.addView(alertBanner);
        }

        // Chat messages scroll view (auto-scrolled to bottom)
        parentChatScroll=new ScrollView(this);
        parentChatScroll.setFillViewport(true);
        parentChatList=new LinearLayout(this);
        parentChatList.setOrientation(LinearLayout.VERTICAL);
        parentChatList.setPadding(0,UiFactory.dp(this,8),0,UiFactory.dp(this,8));
        parentChatScroll.addView(parentChatList);
        root.addView(parentChatScroll,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,0,1));

        // Mode Pill & Quick Presets Row
        LinearLayout presetsHeader=new LinearLayout(this);
        presetsHeader.setOrientation(LinearLayout.HORIZONTAL);
        presetsHeader.setGravity(Gravity.CENTER_VERTICAL);
        presetsHeader.setPadding(0,UiFactory.dp(this,4),0,UiFactory.dp(this,4));

        Button modePill=btn(parentChatDeliveryLabel(parentChatDeliveryMode));
        modePill.setTextSize(12);
        modePill.setPadding(UiFactory.dp(this,10),0,UiFactory.dp(this,10),0);
        modePill.setBackground(UiFactory.actionShape(this,UiFactory.panel2(this),12,UiFactory.border(this)));
        modePill.setOnClickListener(v->showChatDeliveryModeDialog(modePill));
        LinearLayout.LayoutParams mplp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,UiFactory.dp(this,34));
        mplp.setMargins(0,0,UiFactory.dp(this,8),0);
        presetsHeader.addView(modePill,mplp);

        HorizontalScrollView hScroll=new HorizontalScrollView(this);
        hScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout presetsBox=new LinearLayout(this);
        presetsBox.setOrientation(LinearLayout.HORIZONTAL);

        String[][] presets={
            {"food","\uD83C\uDF7D\uFE0F Come to eat"},
            {"clock","\u23F0 5 min left"},
            {"sleep","\uD83D\uDECC Bedtime"},
            {"phone","\uD83D\uDCDE Call me"},
            {"tidy","\uD83E\uDDF9 Tidy up"},
            {"bath","\uD83D\uDEC0 Bath time"},
            {"quiet","\uD83E\uDD2B Quiet time"},
            {"yes","\uD83D\uDC4D Good job!"}
        };

        for(String[] preset:presets){
            TextView chip=tv(preset[1],12);
            chip.setTextColor(UiFactory.textColor(this));
            chip.setBackground(UiFactory.actionShape(this,UiFactory.panel(this),14,UiFactory.border(this)));
            chip.setPadding(UiFactory.dp(this,10),UiFactory.dp(this,6),UiFactory.dp(this,10),UiFactory.dp(this,6));
            LinearLayout.LayoutParams clp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.setMargins(0,0,UiFactory.dp(this,6),0);
            chip.setLayoutParams(clp);
            chip.setOnClickListener(v->{
                String cleanText=preset[1].replaceFirst("^[^a-zA-Z0-9]+","").trim();
                sendParentChatMessage(cleanText,preset[0]);
            });
            presetsBox.addView(chip);
        }
        hScroll.addView(presetsBox);
        presetsHeader.addView(hScroll,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));
        root.addView(presetsHeader);

        // Bottom text input box (sticky pinned at bottom)
        LinearLayout inputCard=new LinearLayout(this);
        inputCard.setOrientation(LinearLayout.HORIZONTAL);
        inputCard.setGravity(Gravity.CENTER_VERTICAL);
        inputCard.setPadding(UiFactory.dp(this,10),UiFactory.dp(this,6),UiFactory.dp(this,10),UiFactory.dp(this,6));
        inputCard.setBackground(UiFactory.actionShape(this,UiFactory.panel(this),16,UiFactory.border(this)));

        parentChatInput=oneLine("Type message to child...");
        parentChatInput.setBackgroundColor(Color.TRANSPARENT);
        parentChatInput.setTextColor(UiFactory.textColor(this));
        parentChatInput.setHintTextColor(UiFactory.mutedTextColor(this));
        inputCard.addView(parentChatInput,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));

        Button sendBtn=UiFactory.primaryButton(this,"Send");
        sendBtn.setPadding(UiFactory.dp(this,16),0,UiFactory.dp(this,16),0);
        sendBtn.setOnClickListener(v->{
            String msg=parentChatInput.getText().toString().trim();
            if(msg.length()==0){
                toast("Enter a message");
                return;
            }
            parentChatInput.setText("");
            sendParentChatMessage(msg,"chat");
        });
        inputCard.addView(sendBtn,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,UiFactory.dp(this,40)));

        root.addView(inputCard);

        renderParentChatHistory();
        syncChatStatusFromChildQuiet();
        startParentChatLivePoll();
    }

    Runnable chatLivePollRunnable = new Runnable(){
        public void run(){
            if("quick_chat".equals(currentScreen)){
                syncChatStatusFromChildQuiet();
                handler.postDelayed(this, 2500L);
            }
        }
    };

    void startParentChatLivePoll(){
        handler.removeCallbacks(chatLivePollRunnable);
        handler.postDelayed(chatLivePollRunnable, 1000L);
    }

    void renderParentChatHistory(){
        if(parentChatList==null)return;
        parentChatList.removeAllViews();
        ChildDevice activeDev=DeviceStore.getActiveDevice(this);
        String devId=activeDev!=null?activeDev.id:"";
        String[] rows=ChatStore.recentLines(this,devId,40);
        if(rows.length==0){
            TextView empty=UiFactory.mutedText(this,"No chat messages yet.\nSend a message or tap a quick phrase above.",14);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0,UiFactory.dp(this,36),0,UiFactory.dp(this,36));
            parentChatList.addView(empty);
            return;
        }
        for(String line:rows){
            parentChatList.addView(buildChatBubble(line));
        }
        if(parentChatScroll!=null){
            parentChatScroll.post(()->parentChatScroll.fullScroll(View.FOCUS_DOWN));
        }
    }

    void showChatOptionsMenu(){
        String[] options={"\uD83D\uDDD1\uFE0F Delete recent message","\u274C Clear entire chat history"};
        ChildDevice activeDev=DeviceStore.getActiveDevice(this);
        String devId=activeDev!=null?activeDev.id:"";
        new AlertDialog.Builder(this)
            .setTitle("Chat options")
            .setItems(options,(d,which)->{
                if(which==0){
                    ChatStore.deleteLastMessage(this,devId);
                    renderParentChatHistory();
                    toast("Recent message deleted");
                }else{
                    ChatStore.clear(this,devId);
                    renderParentChatHistory();
                    toast("Chat history cleared");
                }
            }).show();
    }

    View buildChatBubble(String line){
        ChatStore.Message msg=ChatStore.parse(line);
        boolean isChild=msg!=null&&"Child".equalsIgnoreCase(msg.sender);
        String stamp=msg!=null?msg.time:"--:--";
        String cleanMsg=msg!=null?msg.text:line;

        SharedPreferences p=getSharedPreferences("p",0);
        ChildDevice activeDev=DeviceStore.getActiveDevice(this);
        String childName=activeDev!=null?activeDev.nickname:p.getString("childNickname","Child tablet");
        String childIcon=deviceIconEmoji(activeDev!=null?activeDev.icon:p.getString("childIcon","\uD83D\uDCFA"));

        LinearLayout wrap=new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setGravity(isChild?Gravity.LEFT:Gravity.RIGHT);
        wrap.setPadding(0,UiFactory.dp(this,4),0,UiFactory.dp(this,4));

        TextView senderHeader=UiFactory.mutedText(this,isChild?(childIcon+" "+childName+" \u2022 "+stamp):("You \u2022 "+stamp),11);
        senderHeader.setPadding(UiFactory.dp(this,6),0,UiFactory.dp(this,6),UiFactory.dp(this,2));
        wrap.addView(senderHeader);

        LinearLayout bubble=new LinearLayout(this);
        bubble.setOrientation(LinearLayout.VERTICAL);
        bubble.setPadding(UiFactory.dp(this,12),UiFactory.dp(this,8),UiFactory.dp(this,12),UiFactory.dp(this,8));

        if(isChild){
            bubble.setBackground(UiFactory.actionShape(this,UiFactory.panel(this),14,UiFactory.border(this)));
        }else{
            bubble.setBackground(UiFactory.actionShape(this,UiFactory.blue(),14,UiFactory.blue()));
        }

        TextView textTv=tv(cleanMsg,14);
        textTv.setTextColor(isChild?UiFactory.textColor(this):Color.WHITE);
        bubble.addView(textTv);

        wrap.addView(bubble,new LinearLayout.LayoutParams((int)(getResources().getDisplayMetrics().widthPixels*0.82f),ViewGroup.LayoutParams.WRAP_CONTENT));
        return wrap;
    }

    String parentChatDeliveryLabel(int mode){
        if(mode==1)return "\uD83D\uDD14 Full Screen";
        if(mode==2)return "\uD83D\uDED1 Lock Device";
        return "\uD83D\uDCAC Banner (5m)";
    }

    void showChatDeliveryModeDialog(Button modePill){
        String[] options={"\uD83D\uDCAC Small banner for 5 minutes (Recommended)","\uD83D\uDD14 Full-screen attention overlay","\uD83D\uDED1 Full-screen and block device until tomorrow"};
        new AlertDialog.Builder(this)
            .setTitle("Chat Delivery Mode")
            .setItems(options,(d,which)->{
                parentChatDeliveryMode=which;
                if(modePill!=null)modePill.setText(parentChatDeliveryLabel(parentChatDeliveryMode));
            }).show();
    }

    void sendParentChatMessage(String text,String iconKey){
        String mode="banner";
        int minutes=5;
        boolean block=false;
        if(parentChatDeliveryMode==1){
            mode="full";
            minutes=0;
        }else if(parentChatDeliveryMode==2){
            mode="full";
            minutes=0;
            block=true;
        }

        ChildDevice activeDev=DeviceStore.getActiveDevice(this);
        String devId=activeDev!=null?activeDev.id:"";
        ChatStore.append(this,devId,"Parent",text,"sent");
        renderParentChatHistory();

        String safeIcon=ChatIcons.cleanKey(iconKey);
        String safeText=text.replace("|"," ").trim();
        String payload=mode+"|"+safeIcon+"|"+safeText+"|"+minutes+"|"+(block?"block":"normal");
        String quickId="chat_msg_"+System.currentTimeMillis();
        getSharedPreferences("p",0).edit().putString("lastQuickCommandId",quickId).putString("lastQuickCommandTitle",safeText).putString("lastQuickPayload",payload).putLong("quickChatFastPollUntil",System.currentTimeMillis()+60000L).apply();
        recordCommandStatus(quickId,"quick_chat","Sending","",payload);

        new CommandClient(this).send(childIp,key,"quick_chat",payload,resp->{
            recordCommandStatus(quickId,"quick_chat","Delivered",safeText,payload);
            toast("Message delivered to child");
            addLog("Activity","Info","Chat sent",safeText);
            scheduleQuickChatAutoPoll();
        },err->{
            recordCommandStatus(quickId,"quick_chat","Failed",err,payload);
            toast("Chat delivery failed: "+err);
            addLog("Commands","Error","Chat failed",err);
        });
    }

    void syncChatStatusFromChildQuiet(){
        if(childIp==null||childIp.length()==0||key==null)return;
        cmdWithCallback("chat_status","",resp->{
            updateChatHistoryFromStatusResponse(resp);
            if("quick_chat".equals(currentScreen)){
                renderParentChatHistory();
            }
        },err->{});
    }

    void updateChatHistoryFromStatusResponse(String resp){
        if(resp==null||resp.trim().length()==0)return;
        ChildDevice activeDev=DeviceStore.getActiveDevice(this);
        String devId=activeDev!=null?activeDev.id:"";
        String[] lines=resp.split("\n");
        boolean inRecent=false;
        for(String line:lines){
            line=line.trim();
            if(line.equals("Recent messages:")){
                inRecent=true;
                continue;
            }
            if(inRecent&&line.length()>0){
                ChatStore.Message msg=ChatStore.parse(line);
                if(msg!=null&&!"Parent".equalsIgnoreCase(msg.sender)){
                    ChatStore.importLine(this,devId,line);
                }
            }else if(line.startsWith("Child action:")){
                String action=line.substring(13).trim();
                ChatStore.append(this,devId,"Child",action,"quick_action");
            }else if(line.startsWith("Last child reply:")){
                String reply=line.substring(17).trim();
                ChatStore.append(this,devId,"Child",reply,"reply");
            }
        }
    }

    void scheduleQuickChatAutoPoll(){
        long[] delays={1500L,3500L,7000L,15000L};
        for(long d:delays){
            handler.postDelayed(()->{
                if("quick_chat".equals(currentScreen)){
                    syncChatStatusFromChildQuiet();
                }
            },d);
        }
    }

    void refreshQuickMessageStatus(TextView status){cmdWithCallback("chat_status","",resp->{if(status!=null)status.setText(resp);updateQuickMessageStatusFromChild(resp);},err->{if(status!=null)status.setText(err);out(err);});}
    void refreshQuickMessageStatusQuiet(){syncChatStatusFromChildQuiet();}
    void scheduleQuickMessageStatusPoll(TextView status){scheduleQuickChatAutoPoll();}
    void updateQuickMessageStatusFromChild(String resp){String compact=compactQuickMessageStatus(resp);if(compact.length()==0)return;getSharedPreferences("p",0).edit().putString("lastQuickChildStatus",compact).apply();}
    String compactQuickMessageStatus(String resp){if(resp==null)return "";String line="";for(String l:resp.split("\n")){if(l.startsWith("Child action:")){line=l.substring("Child action:".length()).trim();break;}}if(line.length()==0)return "";int dash=line.indexOf(" - ");String action=dash>=0?line.substring(dash+3).trim():line;int at=action.indexOf(" at ");if(at>=0)action=action.substring(0,at).trim();String low=action.toLowerCase(java.util.Locale.US);if(low.startsWith("dismissed"))return "Dismissed";if(low.startsWith("snoozed"))return "Snoozed";if(low.startsWith("expired"))return "Expired";if(low.startsWith("asked parent"))return "Asked unlock";return action.length()>0?action:"Updated";}

    String[] deviceIconChoices(){return new String[]{"\uD83D\uDCFA","\uD83D\uDCF2","\uD83D\uDC76","\uD83D\uDC67","\uD83D\uDC66","\uD83E\uDDD2","\uD83E\uDDD1","\uD83C\uDF08","\u2B50","\uD83D\uDC99","\uD83C\uDFAE","\uD83D\uDCDA","\uD83D\uDC31","\uD83D\uDC36","\uD83D\uDC3C","\uD83E\uDD8A","\uD83E\uDD84","\uD83C\uDF4E","\uD83C\uDF53","\uD83C\uDF4C","\uD83C\uDF49","\uD83C\uDF4A"};}
    void chooseDeviceIcon(String current,java.util.function.Consumer<String> picked){String[] icons=deviceIconChoices();GridLayout grid=new GridLayout(this);int columns=5;grid.setColumnCount(columns);grid.setPadding(UiFactory.dp(this,6),UiFactory.dp(this,6),UiFactory.dp(this,6),UiFactory.dp(this,6));int dialogWidth=Math.min(getResources().getDisplayMetrics().widthPixels-UiFactory.dp(this,48),UiFactory.dp(this,360));int cellSize=Math.max(UiFactory.dp(this,46),Math.min(UiFactory.dp(this,58),(dialogWidth-UiFactory.dp(this,12))/columns-UiFactory.dp(this,4)));AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Device icon").setView(grid).create();for(String icon:icons){TextView cell=tv(icon,28);cell.setGravity(Gravity.CENTER);cell.setIncludeFontPadding(false);cell.setPadding(0,0,0,0);cell.setBackground(UiFactory.actionShape(this,normalDeviceIcon(current).equals(icon)?Color.rgb(214,232,255):UiFactory.panel(this),10,UiFactory.border(this)));GridLayout.LayoutParams lp=new GridLayout.LayoutParams();lp.width=cellSize;lp.height=cellSize;lp.setMargins(UiFactory.dp(this,2),UiFactory.dp(this,2),UiFactory.dp(this,2),UiFactory.dp(this,2));grid.addView(cell,lp);cell.setOnClickListener(v->{picked.accept(icon);dialog.dismiss();});}dialog.show();}
    void askDeviceDetails(boolean firstRun){
        base("Edit child device");
        currentScreen="device_edit";
        SharedPreferences p=getSharedPreferences("p",0);
        String currentChildName=p.getString("childNickname","Child tablet");

        root.addView(sectionLabel("Device name"));
        LinearLayout nameRow=new LinearLayout(this);
        nameRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView iconButton=tv(deviceIconEmoji(p.getString("childIcon","\uD83D\uDCFA")),30);
        iconButton.setGravity(Gravity.CENTER);
        iconButton.setBackground(UiFactory.actionShape(this,UiFactory.panel(this),12,UiFactory.border(this)));
        EditText nick=oneLine("Device name");
        nick.setText(currentChildName);
        nameRow.addView(iconButton,new LinearLayout.LayoutParams(UiFactory.dp(this,54),UiFactory.dp(this,54)));
        nameRow.addView(nick,new LinearLayout.LayoutParams(0,UiFactory.dp(this,54),1));
        root.addView(nameRow);

        final String[] selectedIcon={deviceIconEmoji(p.getString("childIcon","\uD83D\uDCFA"))};
        iconButton.setOnClickListener(v->chooseDeviceIcon(selectedIcon[0],icon->{
            selectedIcon[0]=icon;
            iconButton.setText(icon);
            p.edit().putString("childIcon",icon).apply();
            ChildDevice active = DeviceStore.getActiveDevice(MainActivity.this);
            if(active != null){
                active.icon = icon;
                DeviceStore.saveOrUpdateDevice(MainActivity.this, active);
            }
            cmdWithCallback("set_child_icon",icon,ok->{},err->{});
            toast("Icon updated");
        }));

        nick.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){}
            public void afterTextChanged(android.text.Editable s){
                String n=s.toString().trim();
                String nickVal = n.length()>0?n:"Child tablet";
                p.edit().putString("childNickname",nickVal).apply();
                ChildDevice active = DeviceStore.getActiveDevice(MainActivity.this);
                if(active != null){
                    active.nickname = nickVal;
                    DeviceStore.saveOrUpdateDevice(MainActivity.this, active);
                }
            }
        });

        root.addView(menuDivider());
        root.addView(sectionLabel("Connection"));
        LinearLayout conn=new LinearLayout(this);
        conn.setOrientation(LinearLayout.HORIZONTAL);
        TextView info=tv("Saved IP: "+p.getString("childIp","not set")+"\nLast status: "+deviceLastStatusText()+"\nPairing: "+(p.getBoolean("pairingMismatch",false)?"possible mismatch":"normal"),14);
        LinearLayout tools=new LinearLayout(this);
        tools.setOrientation(LinearLayout.VERTICAL);
        Button test=iconTextButton("ic_proto_test","Test");
        Button remove=iconTextButton("ic_proto_power","Remove");
        remove.setTextColor(UiFactory.red());
        tools.addView(test,new LinearLayout.LayoutParams(UiFactory.dp(this,96),UiFactory.dp(this,44)));
        tools.addView(remove,new LinearLayout.LayoutParams(UiFactory.dp(this,96),UiFactory.dp(this,44)));
        conn.addView(info,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));
        conn.addView(tools);
        root.addView(conn);

        test.setOnClickListener(v->testChildConnection());
        remove.setOnClickListener(v->confirmRemoveDeviceDirect(p.getString("childNickname","Child tablet")));

        root.addView(menuDivider());
        root.addView(sectionLabel("Language"));
        root.addView(languageOptions(true));
    }

    void confirmRemoveDeviceDirect(String childName){
        new AlertDialog.Builder(this)
            .setTitle("Remove "+childName+"?")
            .setMessage("Are you sure you want to remove "+childName+" from this parent app?\n\nTo manage this device again in the future, you will need to re-pair it.")
            .setNegativeButton("Cancel",null)
            .setPositiveButton("Remove",(d,w)->{
                new SavedConnection(this).forgetChild();
                clearRogueAlertsIfNoneRemaining();
                toast(childName+" removed");
                int count = DeviceStore.count(this);
                if(count > 1){
                    showDeviceHubScreen();
                } else if(count == 1){
                    loadLatestSavedChild();
                    showJavaDashboardPrototype();
                } else {
                    showStart();
                }
            }).show();
    }
    void promptMasterPasswordChange(){
        SharedPreferences p=getSharedPreferences("p",0);
        SavedConnection sc=new SavedConnection(this);
        if(sc.hasRegisteredSecondParent()){
            List<ChildDevice> devices=DeviceStore.getAllDevices(this);
            boolean anyOffline=false;
            long now=System.currentTimeMillis();
            for(ChildDevice d:devices){
                if(d!=null&&(d.lastStatusMs==0||now-d.lastStatusMs>10*60*1000L)){
                    anyOffline=true;
                    break;
                }
            }
            if(anyOffline){
                new AlertDialog.Builder(this)
                    .setTitle("⚠️ All Devices Must Be Online")
                    .setMessage("Because a 2nd parent is registered, changing the master password requires all supervised child devices to be online to synchronize credentials simultaneously.\n\nPlease ensure all child devices are connected to Wi-Fi before changing the password.")
                    .setPositiveButton("OK",null)
                    .show();
                return;
            }
        }
        String current=p.getString("parentPassword","");
        LinearLayout box=new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        EditText oldPass=oneLine("Current master password");
        oldPass.setInputType(InputType.TYPE_CLASS_NUMBER);
        oldPass.setFilters(new InputFilter[]{new InputFilter.LengthFilter(8)});
        if(current.length()>0)box.addView(oldPass);
        EditText newPass=oneLine("New master password (4-8 digits)");
        newPass.setInputType(InputType.TYPE_CLASS_NUMBER);
        newPass.setFilters(new InputFilter[]{new InputFilter.LengthFilter(8)});
        box.addView(newPass);
        new AlertDialog.Builder(this)
            .setTitle("Change master password")
            .setView(box)
            .setNegativeButton("Cancel",null)
            .setPositiveButton("Save",(d,w)->{
                String old=oldPass.getText().toString().trim();
                String pass=newPass.getText().toString().trim();
                if(current.length()>0&&!current.equals(old)){
                    toast("Current password is wrong");
                    return;
                }
                if(pass.length()<4||pass.length()>8){
                    toast("Use 4 to 8 digits for the master password");
                    return;
                }
                p.edit().putString("parentPassword",pass).putString("masterPassword",pass).putBoolean("masterPasswordSet",true).apply();
                List<ChildDevice> devices=DeviceStore.getAllDevices(this);
                for(ChildDevice dev:devices){
                    if(dev!=null&&dev.ip!=null&&dev.ip.length()>0&&dev.parentKeyBase64!=null&&dev.parentKeyBase64.length()>0){
                        try{
                            byte[] devKey=Base64.getDecoder().decode(dev.parentKeyBase64);
                            new CommandClient(this).send(dev.ip,devKey,"set_parent_password",p.getString("parentName","Parent Control")+"|"+pass,r->{},e->{});
                        }catch(Exception ignored){}
                    }
                }
                toast("Master password changed");
                if("app_settings".equals(currentScreen)) showAppSettingsScreen();
                else askDeviceDetails(false);
            }).show();
    }

    String deviceLastStatusText(){long last=getSharedPreferences("p",0).getLong("lastStatusMs",0);if(last<=0)return "never";long min=(System.currentTimeMillis()-last)/60000;return min<=0?"just now":min+" min ago";}
    String deviceHealthLine(){SharedPreferences p=getSharedPreferences("p",0);if(p.getBoolean("pairingMismatch",false))return "Repair pairing needed";long last=p.getLong("lastStatusMs",0);if(last<=0)return "No child status yet";long min=(System.currentTimeMillis()-last)/60000;if(min>10)return "Stale - last sync "+elapsedMinutesText(min)+" ago";return "Online - last sync "+(min<=0?"just now":elapsedMinutesText(min)+" ago");}
    void clearChildStatusOnly(){getSharedPreferences("p",0).edit().remove("remoteVersion").remove("remoteProtocol").remove("remotePermissions").remove("remoteCapabilities").remove("remoteDnd").remove("lastCurrentApp").remove("lastStatusMs").remove("todayMinutes").remove("remoteBattery").remove("remoteCharging").remove("remoteWifiBars").remove("devicesNotificationSummary").remove("pairingMismatch").remove("pairingMismatchMessage").apply();addLog("Connection","Info","Child status cleared","Waiting for a fresh encrypted status update");}
    void testChildConnection(){cmdWithCallback("hello","",resp->{toast("Child responded");addLog("Connection","Info","Child connection test",resp);getSharedPreferences("p",0).edit().putBoolean("pairingMismatch",false).remove("pairingMismatchMessage").remove("pairingMismatchReason").apply();askDeviceDetails(false);},err->{toast("Connection test failed");addLog("Connection","Error","Child connection test failed",err);if(getSharedPreferences("p",0).getBoolean("pairingMismatch",false))showPairingRecoveryScreen();else askDeviceDetails(false);});}

    Button iconTextButton(String drawable,String label){Button b=btn(label);try{android.graphics.drawable.Drawable d=getResources().getDrawable(getResources().getIdentifier(drawable,"drawable",getPackageName()));d.setTint(UiFactory.blue());b.setCompoundDrawablesWithIntrinsicBounds(d,null,null,null);b.setCompoundDrawablePadding(UiFactory.dp(this,6));}catch(Exception ignored){}return b;}
    void showPairingRecoveryScreen(){
        base("Device unlinked / reset");
        currentScreen="pairing_recovery";
        SharedPreferences p=getSharedPreferences("p",0);
        String msg=p.getString("pairingMismatchMessage",p.getString("pairingMismatchReason","The child tablet was reset, unlinked, or its pairing settings were cleared."));
        root.addView(tv("Child tablet is no longer linked",20));
        root.addView(UiFactory.mutedText(this,msg,14));
        root.addView(UiFactory.mutedText(this,"To resume supervision, pair with the child tablet again, or remove the device from this parent app.",13));
        Button repair=UiFactory.primaryButton(this,"Pair Device Again");
        Button reset=btn("Remove Device from Parent App");
        Button back=btn("Back to Dashboard");
        root.addView(repair);
        root.addView(reset);
        root.addView(back);
        repair.setOnClickListener(v->showParentConnection(""));
        reset.setOnClickListener(v->confirmResetLocalPairing());
        back.setOnClickListener(v->showJavaDashboardPrototype());
        root.addView(log);
    }
    // BACKLOG: Re-visit remote multi-parent removal authorization, supervisor handshake, and offline challenge recovery.
    void confirmResetLocalPairing(){
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle("Reset local pairing?")
                .setMessage("Are you sure you want to remove the saved child pairing on this parent device?\n\nThis will return to the pairing screen.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Reset in 3", null)
                .create();
        dlg.setOnShowListener(di -> {
            Button b = dlg.getButton(AlertDialog.BUTTON_POSITIVE);
            b.setEnabled(false);
            final int[] remaining = {3};
            Runnable tick = new Runnable() {
                public void run() {
                    if (!dlg.isShowing()) return;
                    if (remaining[0] > 0) {
                        b.setText("Reset in " + remaining[0]);
                        remaining[0]--;
                        handler.postDelayed(this, 1000);
                    } else {
                        b.setText("Reset");
                        b.setEnabled(true);
                    }
                }
            };
            tick.run();
            b.setOnClickListener(v -> {
                dlg.dismiss();
                resetLocalChildPairingOnly();
            });
        });
        dlg.show();
    }
    void resetLocalChildPairingOnly(){getSharedPreferences("p",0).edit().remove("childIp").remove("parentKey").remove("childNickname").remove("childIcon").remove("remoteVersion").remove("remoteProtocol").remove("remotePermissions").remove("remoteCapabilities").remove("remoteDnd").remove("lastCurrentApp").remove("lastCurrentPackage").remove("lastStatusMs").remove("todayMinutes").remove("remoteBattery").remove("remoteCharging").remove("remoteWifiBars").remove("devicesNotificationSummary").remove("pairingMismatch").remove("pairingMismatchMessage").remove("pairingMismatchReason").remove("pairingMismatchAt").remove("childUnlockRequestPending").remove("childUnlockRequestReason").remove("childUnlockRequestAt").remove("childUnlockSnoozeUntil").putBoolean("childDeviceRemoved",true).apply();childIp="";key=null;addLog("Security","Warning","Local child pairing reset","Reset was confirmed on parent device");toast("Local pairing reset");showStartOrSaved();}
    void showRepairPairingScreen(){showRepairPairingScreen("",getSharedPreferences("p",0).getString("childIp",childIp));}
    void showRepairPairingScreen(String prefillCode,String prefillIp){base("Repair pairing");currentScreen="repair_pairing";root.addView(tv("Use this if the child app was reset, the IP belongs to another device, or the saved pairing is stale.",15));EditText ip=oneLine("Child IP address");ip.setText(prefillIp==null?"":prefillIp);EditText code=oneLine("New pairing code");code.setInputType(InputType.TYPE_CLASS_NUMBER);if(prefillCode!=null&&prefillCode.length()>0)code.setText(prefillCode.replaceAll("\\D",""));root.addView(ip);root.addView(code);Button scan=btn("Scan QR");Button repair=btn("Repair pairing");Button back=btn("Back");root.addView(scan);root.addView(repair);root.addView(back);scan.setOnClickListener(v->startQrScanSafely());repair.setOnClickListener(v->{String newIp=ip.getText().toString().trim();String newCode=code.getText().toString().trim();if(newIp.length()==0||newCode.length()==0){toast("Enter child IP and code");return;}clearChildStatusOnly();pairWithChild(newIp,newCode);});back.setOnClickListener(v->showPairingRecoveryScreen());root.addView(log);}

    void showLanguageScreen(boolean targetChild){base("Language");currentScreen=targetChild?"child_language":"language";SharedPreferences p=getSharedPreferences("p",0);String current=targetChild?p.getString("childLanguage","system"):LanguageManager.current(this);root.addView(tv(targetChild?tr(R.string.screen_language_child):tr(R.string.screen_language_app),18));root.addView(tv(tr(R.string.language_help),13));RadioGroup group=new RadioGroup(this);group.setOrientation(RadioGroup.VERTICAL);String[] values={"system","en","el","fr"};for(String val:values){RadioButton rb=new RadioButton(this);rb.setId(View.generateViewId());rb.setText(LanguageManager.label(val));rb.setTextColor(UiFactory.textColor(this));rb.setTag(val);group.addView(rb);if(val.equals(current))group.check(rb.getId());}root.addView(group);Button save=btn(tr(R.string.save));root.addView(save);save.setOnClickListener(v->{RadioButton rb=group.findViewById(group.getCheckedRadioButtonId());String lang=rb==null?"system":String.valueOf(rb.getTag());if(targetChild){p.edit().putString("childLanguage",lang).apply();cmdWithCallback("set_language",lang,resp->{toast(tr(R.string.child_language_saved));showDevicesScreen();},err->{toast(tr(R.string.saved_locally_child_failed));showDevicesScreen();});}else{LanguageManager.set(this,lang);toast(tr(R.string.language_saved));recreate();}});}

    void confirmRemoveChildDevice(){SharedPreferences p=getSharedPreferences("p",0);String child=p.getString("childNickname","Child tablet");String master=p.getString("parentPassword","");String msg="Remove "+child+" from this parent app?";new AlertDialog.Builder(this).setTitle("Remove child device?").setMessage(msg+"\n\nIf the child is online, Parental-Link will remove the parent link from the child first. If it is offline, write down the child master password before removing it locally.\n\nMaster password: "+(master.length()>0?master:"not set")).setNegativeButton("Cancel",null).setPositiveButton("Continue",(d,w)->tryRemoveChildDeviceOnline()).show();}

    void tryRemoveChildDeviceOnline(){cmdWithCallback("remove_parental_link","parent_removed",resp->{addLog("Security","Info","Child removal requested",resp);getSharedPreferences("p",0).edit().putBoolean("childRemovalPending",true).putString("childRemovalStatus",resp).apply();toast("Removal request sent. Authorise on child device.");showSafeDashboardJava();},err->{showOfflineChildRemovalWarning(err);});}

    void showOfflineChildRemovalWarning(String err){String master=getSharedPreferences("p",0).getString("parentPassword","");AlertDialog dlg=new AlertDialog.Builder(this).setTitle("Child device is offline").setMessage("The child device did not acknowledge removal. Removing it now may leave Parental-Link active on the child device.\n\nWrite down the child master password and use it on the child device: Unlock settings > Remove Parental-Link settings.\n\nMaster password: "+(master.length()>0?master:"not set")+"\n\nError: "+err).setNegativeButton("Cancel",null).setPositiveButton("Remove locally in 5",null).create();dlg.setOnShowListener(di->{Button b=dlg.getButton(AlertDialog.BUTTON_POSITIVE);b.setEnabled(false);final int[] r={5};Runnable tick=new Runnable(){public void run(){if(!dlg.isShowing())return;if(r[0]>0){b.setText("Remove locally in "+r[0]);r[0]--;handler.postDelayed(this,1000);}else{b.setText("Remove locally");b.setEnabled(true);}}};tick.run();b.setOnClickListener(v->{dlg.dismiss();removeChildLocally();});});dlg.show();}

    void removeChildLocally(){getSharedPreferences("p",0).edit()
            .remove("childIp").remove("parentKey").remove("childNickname").remove("childIcon")
            .remove("remoteVersion").remove("remoteProtocol").remove("remotePermissions")
            .remove("remoteCapabilities").remove("remoteDnd").remove("lastCurrentApp")
            .remove("lastStatusMs").remove("todayMinutes").remove("remoteBattery")
            .remove("remoteCharging").remove("remoteWifiBars").remove("devicesNotificationSummary")
            .remove("childRemovalRequested").remove("childRemovalMethod").remove("childRemovalPending").remove("pairingMismatch").remove("pairingMismatchMessage").remove("childUnlockRequestPending").remove("childUnlockRequestReason").remove("childUnlockRequestAt").remove("childUnlockSnoozeUntil")
            .putBoolean("childDeviceRemoved",true)
            .apply();
        addLog("Security","Info","Child device removal cleanup","Local child status cleared");
        addLog("Security","Info","Child device removed locally","Parent app removed saved child connection");
        toast("Child device removed");showStartOrSaved();}
    void showProfilesScreen(){base("Profiles");currentScreen="profiles";SharedPreferences p=getSharedPreferences("p",0);boolean all=p.getBoolean("profileSendAll",false);root.addView(sectionLabel("Send profile to"));LinearLayout target=new LinearLayout(this);target.setOrientation(LinearLayout.HORIZONTAL);Button current=all?btn(new DeviceProfile(this).childNickname()):UiFactory.primaryButton(this,new DeviceProfile(this).childNickname());Button allDevices=all?UiFactory.primaryButton(this,"All devices"):btn("All devices");target.addView(current,new LinearLayout.LayoutParams(0,UiFactory.dp(this,44),1));target.addView(allDevices,new LinearLayout.LayoutParams(0,UiFactory.dp(this,44),1));root.addView(target);current.setOnClickListener(v->{p.edit().putBoolean("profileSendAll",false).apply();showProfilesScreen();});allDevices.setOnClickListener(v->{p.edit().putBoolean("profileSendAll",true).apply();showProfilesScreen();});root.addView(sectionLabel("Profiles"));Button homework=menuButton("profiles");homework.setText("Homework mode");Button bedtime=menuButton("profiles");bedtime.setText("Bedtime mode");Button free=menuButton("profiles");free.setText("Free use: remove all limitations");root.addView(homework);root.addView(bedtime);root.addView(free);homework.setOnClickListener(v->sendProfile("homework"));bedtime.setOnClickListener(v->sendProfile("bedtime"));free.setOnClickListener(v->confirmRemoveAllLimitationsCommand());}
    void sendProfile(String profile){boolean all=getSharedPreferences("p",0).getBoolean("profileSendAll",false);cmd("profile",profile);toast(all?"Profile sent to all saved devices":"Profile sent to "+new DeviceProfile(this).childNickname());}
    void confirmRemoveAllLimitationsCommand(){new AlertDialog.Builder(this).setTitle("Remove all limitations?").setMessage("This sends a Free use command to the child device. It removes timeout, disable mode, active profile and blocked-app limitations.").setNegativeButton("Cancel",null).setPositiveButton("Remove all",(d,w)->cmd("remove_all_limitations","free_use")).show();}
    void showSecondParentScreen(){base("Second parent");currentScreen="second_parent";root.addView(tv("Second-parent approval groundwork. A second parent should be approved by the first parent before the child accepts the new device.",15));root.addView(tv("Current parent identity: "+getSharedPreferences("p",0).getString("parentName","Parent Control")+"\nDevice ID: "+getSharedPreferences("p",0).getString("localDeviceId",""),14));Button request=btn("Create approval request scaffold");root.addView(request);request.setOnClickListener(v->{getSharedPreferences("p",0).edit().putBoolean("securityAttention",true).apply();addLog("Second parent approval request created");toast("Approval request scaffold created");});Button back=btn("Back to dashboard");root.addView(back);back.setOnClickListener(v->showStartOrSaved());}

    void showLogsScreen(){
        base("Activity & Logs");
        currentScreen="logs";
        SharedPreferences p=getSharedPreferences("p",0);
        final String[] currentFilter={"All"};
        final String[] currentDevFilter={"All devices"};
        final boolean[] full={false};

        List<ChildDevice> devices=DeviceStore.getAllDevices(this);
        if(devices.size()>1){
            HorizontalScrollView hsv=new HorizontalScrollView(this);
            hsv.setHorizontalScrollBarEnabled(false);
            LinearLayout chips=new LinearLayout(this);
            chips.setOrientation(LinearLayout.HORIZONTAL);
            chips.setPadding(0,0,0,UiFactory.dp(this,8));

            String[] devOptions=new String[devices.size()+1];
            devOptions[0]="All devices";
            for(int i=0;i<devices.size();i++) devOptions[i+1]=devices.get(i).nickname;

            for(String devName:devOptions){
                TextView chip=tv(devName,12);
                chip.setBackground(UiFactory.actionShape(this,devName.equals(currentDevFilter[0])?UiFactory.blue():UiFactory.panel(this),12,UiFactory.border(this)));
                chip.setTextColor(devName.equals(currentDevFilter[0])?Color.WHITE:UiFactory.textColor(this));
                chip.setPadding(UiFactory.dp(this,10),UiFactory.dp(this,4),UiFactory.dp(this,10),UiFactory.dp(this,4));
                LinearLayout.LayoutParams clp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT);
                clp.setMargins(0,0,UiFactory.dp(this,6),0);
                chip.setLayoutParams(clp);
                chips.addView(chip);
            }
            hsv.addView(chips);
            root.addView(hsv);
        }

        LinearLayout controls=new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        Button type=btn("Type: All");
        Button view=btn("View: One line");
        Button more=btn("\u22EE");
        controls.addView(type,new LinearLayout.LayoutParams(0,UiFactory.dp(this,44),1));
        controls.addView(view,new LinearLayout.LayoutParams(0,UiFactory.dp(this,44),1));
        controls.addView(more,new LinearLayout.LayoutParams(UiFactory.dp(this,44),UiFactory.dp(this,44)));
        root.addView(controls);

        LinearLayout list=new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        root.addView(list);

        String[] types={"All","Activity","Security","Connection","Commands","Debug"};
        type.setOnClickListener(v->showSmallMenu(type,types,item->{currentFilter[0]=item;type.setText("Type: "+item);renderLogsListRows(list,p.getString("logs",""),currentFilter[0],full[0]);}));
        view.setOnClickListener(v->showSmallMenu(view,new String[]{"One line","Full"},item->{full[0]="Full".equals(item);view.setText("View: "+item);renderLogsListRows(list,p.getString("logs",""),currentFilter[0],full[0]);}));
        more.setOnClickListener(v->showSmallMenu(more,new String[]{"Clear logs"},item->new AlertDialog.Builder(this).setTitle("Clear logs?").setMessage("This will remove the event history from this device.").setNegativeButton("Cancel",null).setPositiveButton("Clear",(dd,w)->{getSharedPreferences("p",0).edit().remove("logs").remove("latestLog").apply();showLogsScreen();}).show()));

        renderLogsListRows(list,p.getString("logs",""),"All",false);
    }
    void renderLogsListRows(LinearLayout list,String raw,String filter,boolean full){
        list.removeAllViews();
        if(raw==null||raw.trim().length()==0){
            list.addView(tv("No logs yet",15));
            return;
        }
        ChildDevice activeDev=DeviceStore.getActiveDevice(this);
        String devLabel=activeDev!=null?(" ["+activeDev.nickname+"]"):"";
        for(String line:raw.split("\n")){
            if(line.trim().length()==0)continue;
            if(!"All".equals(filter)&&!line.contains("["+filter+"/"))continue;
            String text=full?AppLog.detail(line):(AppLog.lineSummary(line)+devLabel);
            TextView row=UiFactory.mutedText(this,text,13);
            row.setSingleLine(!full);
            row.setEllipsize(TextUtils.TruncateAt.END);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(UiFactory.dp(this,8),UiFactory.dp(this,4),UiFactory.dp(this,8),UiFactory.dp(this,4));
            row.setBackgroundColor(Color.TRANSPARENT);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,full?ViewGroup.LayoutParams.WRAP_CONTENT:UiFactory.dp(this,40));
            row.setLayoutParams(lp);
            row.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("Log details").setMessage(AppLog.detail(line)).setPositiveButton("OK",null).show());
            list.addView(row);
            list.addView(menuDivider());
        }
    }
    void showSmallMenu(View anchor,String[] items,Ok choose){
        LinearLayout box=new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(UiFactory.rounded(this,UiFactory.panel(this),12));
        box.setPadding(UiFactory.dp(this,6),UiFactory.dp(this,6),UiFactory.dp(this,6),UiFactory.dp(this,6));
        PopupWindow pop=new PopupWindow(box,UiFactory.dp(this,190),ViewGroup.LayoutParams.WRAP_CONTENT,true);
        for(String item:items){
            Button b=btn(item);
            b.setTextSize(13);
            box.addView(b,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,UiFactory.dp(this,40)));
            b.setOnClickListener(v->{pop.dismiss();choose.call(item);});
        }
        pop.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        pop.setOutsideTouchable(true);
        pop.showAsDropDown(anchor,0,UiFactory.dp(this,2));
    }
    void renderLogsList(String raw,String filter,boolean full){while(root.getChildCount()>4)root.removeViewAt(4);if(raw==null||raw.trim().length()==0){root.addView(tv("No logs yet",15));return;}String[] lines=raw.split("\n");for(String line:lines){if(line.trim().length()==0)continue;if(!"All".equals(filter)&&!line.contains("["+filter+"/"))continue;TextView row=tv(full?AppLog.detail(line):AppLog.lineSummary(line),14);row.setSingleLine(!full);row.setEllipsize(TextUtils.TruncateAt.END);row.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("Log details").setMessage(AppLog.detail(line)).setPositiveButton("OK",null).show());root.addView(row);} }


    void showCommandHistoryScreen(){
        base(tr(R.string.command_history_title));
        currentScreen="command_history";
        root.addView(tv(tr(R.string.command_history_help),14));
        LinearLayout list=new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        root.addView(list,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,0,1));
        renderCommandHistoryRows(list);
        LinearLayout actions=new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        Button clear=btn(tr(R.string.clear));
        Button refresh=btn(tr(R.string.refresh));
        actions.addView(clear,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));
        actions.addView(refresh,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));
        root.addView(actions);
        clear.setOnClickListener(v->{CommandStatusStore.clear(this);showCommandHistoryScreen();});
        refresh.setOnClickListener(v->showCommandHistoryScreen());
    }
    void renderCommandHistoryRows(LinearLayout list){
        list.removeAllViews();
        String raw=getSharedPreferences("p",0).getString("commandLifecycleHistory","");
        if(raw.trim().length()==0){
            list.addView(tv("No command history",15));
            return;
        }
        ChildDevice activeDev=DeviceStore.getActiveDevice(this);
        String devName=activeDev!=null?activeDev.nickname:"Child tablet";
        java.text.SimpleDateFormat fmt=new java.text.SimpleDateFormat("HH:mm:ss",java.util.Locale.US);
        for(String row:raw.split("\\n")){
            String[] p=row.split("\\|",-1);
            if(p.length<4)continue;
            long t=0;
            try{t=Long.parseLong(p[0]);}catch(Exception ignored){}
            String time=t>0?fmt.format(new java.util.Date(t)):"--:--";
            String command=p[2];
            String status=p[3];
            String details=p.length>4?p[4]:"";
            String value=p.length>5?p[5]:"";
            LinearLayout line=new LinearLayout(this);
            line.setOrientation(LinearLayout.HORIZONTAL);
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.setPadding(0,UiFactory.dp(this,6),0,UiFactory.dp(this,6));
            TextView item=tv(time+" \u2022 ["+devName+"] "+(command.equals("quick_chat")?compactActivityLine(command,status,details,value):commandIcon(command,status)+" "+command+" - "+status+(details.length()>0?"\n"+shortText(details,90):"")),13);
            line.addView(item,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));
            if("Failed".equalsIgnoreCase(status)){
                Button retry=btn("Retry");
                retry.setTextSize(12);
                line.addView(retry,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,UiFactory.dp(this,34)));
                retry.setOnClickListener(v->{cmdWithCallback(command,value,resp->{toast(tr(R.string.retry_executed));showCommandHistoryScreen();},err->{toast(tr(R.string.retry_failed));showCommandHistoryScreen();});});
            }
            line.setOnClickListener(v->new AlertDialog.Builder(this).setTitle(command+" - "+status).setMessage("Device: "+devName+"\nTime: "+time+"\nDetails: "+details+"\nValue: "+value).setPositiveButton("OK",null).show());
            list.addView(line);
            list.addView(menuDivider());
        }
    }
    String commandIcon(String command,String status){String s=(command+" "+status).toLowerCase(java.util.Locale.US);if(s.contains("failed"))return "X";if(s.contains("sending"))return "...";if(s.contains("ping"))return "PING";if(s.contains("timeout"))return "TIME";if(s.contains("disable")||s.contains("lock"))return "LOCK";if(s.contains("volume"))return "VOL";if(s.contains("mute"))return "MUTE";if(s.contains("chat")||s.contains("message"))return "MSG";if(s.contains("call"))return "CALL";if(s.contains("block"))return "BLOCK";return "OK";}
    String shortText(String s,int max){if(s==null)return "";return s.length()<=max?s:s.substring(0,Math.max(0,max-3))+"...";}

    void showTroubleshootingScreen(){
        base("Troubleshooting");
        currentScreen="troubleshooting";
        SharedPreferences p=getSharedPreferences("p",0);
        String role=p.getString("role","");
        if("child".equals(role)){
            LinearLayout childCard=settingsCard("\uD83D\uDCF1 Child device status");
            childCard.addView(diagnosticRow("Server","running","\u2713","Child service"));
            childCard.addView(diagnosticRow("Device admin",isDeviceAdminActive()?"Enabled":"Needed",isDeviceAdminActive()?"\u2713":"X","Screen lock"));
            childCard.addView(diagnosticRow("App usage access",hasUsageAccess()?"Enabled":"Needed",hasUsageAccess()?"\u2713":"X","Current app"));
            childCard.addView(diagnosticRow("Accessibility",isAccessibilityEnabled()?"Enabled":"Needed",isAccessibilityEnabled()?"\u2713":"X","App blocking"));
            childCard.addView(diagnosticRow("Notifications",hasNotificationPermission()?"Enabled":"Needed",hasNotificationPermission()?"\u2713":"X","Alerts"));
            childCard.addView(diagnosticRow("Camera",hasCameraPermission()?"Enabled":"Needed",hasCameraPermission()?"\u2713":"X","QR pairing"));
            childCard.addView(diagnosticRow("Microphone",hasMicrophonePermission()?"Enabled":"Needed",hasMicrophonePermission()?"\u2713":"X","Chat audio"));
            childCard.addView(diagnosticRow("Draw over apps",hasOverlayPermission()?"Enabled":"Needed",hasOverlayPermission()?"\u2713":"X","Prompts"));
            root.addView(childCard);

            LinearLayout btnRow=new LinearLayout(this);
            btnRow.setOrientation(LinearLayout.HORIZONTAL);
            Button logs=btn("Open logs");
            Button restart=btn("Restart server");
            btnRow.addView(logs,new LinearLayout.LayoutParams(0,UiFactory.dp(this,44),1));
            LinearLayout.LayoutParams rlp=new LinearLayout.LayoutParams(0,UiFactory.dp(this,44),1);
            rlp.setMargins(UiFactory.dp(this,8),0,0,0);
            btnRow.addView(restart,rlp);
            root.addView(btnRow);
            logs.setOnClickListener(v->showLogsScreen());
            restart.setOnClickListener(v->startChildService());
            return;
        }

        // Parent phone diagnostic card
        LinearLayout parentCard=settingsCard("\uD83D\uDCF1 Parent phone");
        parentCard.addView(diagnosticRow("Local network",getIp()!=null&&getIp().length()>0?getIp():"Unknown",getIp()!=null&&getIp().length()>0?"\u2713":"?","This phone"));
        parentCard.addView(diagnosticRow("Saved child",childIp.length()>0?childIp:"Not saved",childIp.length()>0?"\u2713":"?","Last known address"));
        parentCard.addView(diagnosticRow("Pairing",p.getBoolean("pairingMismatch",false)?"Repair needed":"Looks good",p.getBoolean("pairingMismatch",false)?"X":"\u2713",p.getBoolean("pairingMismatch",false)?p.getString("pairingMismatchReason","Saved pairing did not match"):"Encrypted key saved"));
        root.addView(parentCard);

        // Per-device Diagnostics with Dropdown selector
        List<ChildDevice> devices=DeviceStore.getAllDevices(this);
        ChildDevice activeDev=DeviceStore.getActiveDevice(this);
        String targetNick=activeDev!=null?activeDev.nickname:new DeviceProfile(this).childNickname();

        LinearLayout devCard=settingsCard("\uD83D\uDCFA "+targetNick);
        if(devices.size()>1){
            LinearLayout switcherRow=new LinearLayout(this);
            switcherRow.setOrientation(LinearLayout.HORIZONTAL);
            switcherRow.setGravity(Gravity.CENTER_VERTICAL);
            switcherRow.setPadding(0,0,0,UiFactory.dp(this,8));
            TextView switchPrompt=UiFactory.mutedText(this,"Select device for analysis:",12);
            switcherRow.addView(switchPrompt,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));

            Button switchBtn=btn(targetNick+" \u25BE");
            switchBtn.setTextSize(12);
            switchBtn.setPadding(UiFactory.dp(this,10),0,UiFactory.dp(this,10),0);
            switchBtn.setOnClickListener(v->{
                String[] names=new String[devices.size()];
                for(int i=0;i<devices.size();i++) names[i]=devices.get(i).nickname;
                new AlertDialog.Builder(this)
                    .setTitle("Select device to diagnose")
                    .setItems(names,(dialog,which)->{
                        DeviceStore.setActiveDeviceId(this,devices.get(which).id);
                        loadLatestSavedChild();
                        showTroubleshootingScreen();
                    }).show();
            });
            switcherRow.addView(switchBtn,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,UiFactory.dp(this,36)));
            devCard.addView(switcherRow);
            devCard.addView(menuDivider());
        }

        long last=p.getLong("lastStatusMs",0);
        long age=last>0?(System.currentTimeMillis()-last)/60000:-1;
        boolean connected=last>0&&age<30;
        String checked=lastCheckedText(last);

        devCard.addView(diagnosticRow("Connection",connected?(age<1?"Just now":elapsedMinutesText(age)+" ago"):checked,connected?"\u2713":"?","Encrypted heartbeat"));
        devCard.addView(diagnosticRow("Version",connected?p.getString("remoteVersion","Unknown"):checked,(connected&&p.getString("remoteVersion","").length()>0)?"\u2713":"?","Child app"));
        remotePermissionRows(p,connected,checked);
        devCard.addView(diagnosticRow("DND access",connected?p.getString("remoteDnd","Unknown"):checked,(connected&&p.getString("remoteDnd","").length()>0)?"\u2713":"?","Ping during DND"));
        root.addView(devCard);

        LinearLayout actions=new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        Button refresh=btn("Refresh");
        Button logs=btn("Open logs");
        Button export=btn("Export logs");
        actions.addView(refresh,new LinearLayout.LayoutParams(0,UiFactory.dp(this,42),1));
        LinearLayout.LayoutParams llp=new LinearLayout.LayoutParams(0,UiFactory.dp(this,42),1);
        llp.setMargins(UiFactory.dp(this,6),0,0,0);
        actions.addView(logs,llp);
        LinearLayout.LayoutParams elp=new LinearLayout.LayoutParams(0,UiFactory.dp(this,42),1);
        elp.setMargins(UiFactory.dp(this,6),0,0,0);
        actions.addView(export,elp);
        root.addView(actions);

        refresh.setOnClickListener(v->{cmdWithCallback("usage","today",resp->{updateUsageViews(resp,tv("",1),null);rememberUsageRows(resp);refreshRemoteLockState(resp);addLog("Connection","Info","Diagnostics refreshed",resp);showTroubleshootingScreen();},err->{requestChildDiscovery();addLog("Connection","Error","Diagnostics refresh failed",err);out(err);showTroubleshootingScreen();});});
        logs.setOnClickListener(v->showLogsScreen());
        export.setOnClickListener(v->{String data=getSharedPreferences("p",0).getString("logs","");Intent send=new Intent(Intent.ACTION_SEND);send.setType("text/plain");send.putExtra(Intent.EXTRA_SUBJECT,"Parental-Link logs");send.putExtra(Intent.EXTRA_TEXT,data.length()>0?data:"No logs");startActivity(Intent.createChooser(send,"Export logs"));});
    }
    View diagnosticRow(String label,String value,String state,String detail){
        boolean bad="X".equals(state);
        boolean unknown="?".equals(state);
        LinearLayout box=new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout row=new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0,UiFactory.dp(this,6),0,UiFactory.dp(this,6));
        LinearLayout texts=new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView title=tv(label,15);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setSingleLine(true);
        TextView sub=UiFactory.mutedText(this,(value==null?"":value)+(detail!=null&&detail.length()>0?" - "+detail:""),12);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(title,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));
        texts.addView(sub,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));
        row.addView(texts,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));
        TextView icon=tv(bad?"Fix":(unknown?"Check":"OK"),12);
        icon.setGravity(Gravity.CENTER);
        icon.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        icon.setTextColor(Color.WHITE);
        icon.setIncludeFontPadding(false);
        icon.setPadding(UiFactory.dp(this,8),0,UiFactory.dp(this,8),0);
        android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();
        bg.setColor(bad?UiFactory.red():(unknown?Color.rgb(120,130,145):UiFactory.green()));
        bg.setCornerRadius(UiFactory.dp(this,999));
        icon.setBackground(bg);
        LinearLayout.LayoutParams ilp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,UiFactory.dp(this,26));
        ilp.setMargins(UiFactory.dp(this,8),0,0,0);
        row.addView(icon,ilp);
        box.addView(row,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));
        View divider=new View(this);
        divider.setBackgroundColor(UiFactory.border(this));
        box.addView(divider,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,1));
        box.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));
        return box;
    }
    View statusRow(String label,boolean ok,String detail){return diagnosticRow(label,detail,ok?"\u2713":"X","");}
    String lastCheckedText(long last){if(last<=0)return "Not checked yet";long min=(System.currentTimeMillis()-last)/60000;return "Last checked "+elapsedMinutesText(min)+" ago";}
    void remotePermissionRows(SharedPreferences p,boolean connected,String checked){
        String raw=p.getString("remotePermissions","");
        PermissionReport report=PermissionReport.parse(raw);
        if(!connected||raw.trim().length()==0){
            root.addView(diagnosticRow("Device admin",checked,"?","Screen lock"));
            root.addView(diagnosticRow("App usage access",checked,"?","Current app, most used apps"));
            root.addView(diagnosticRow("Accessibility",checked,"?","Blocking apps"));
            root.addView(diagnosticRow("Notifications",checked,"?","Alerts"));
            root.addView(diagnosticRow("Camera",checked,"?","QR pairing"));
            root.addView(diagnosticRow("Microphone",checked,"?","Chat audio"));
            root.addView(diagnosticRow("Draw over apps",checked,"?","Prompts"));
            root.addView(diagnosticRow("Battery unrestricted",checked,"?","Background service"));
            return;
        }
        for(Map.Entry<String,Boolean> e:report.values.entrySet()){
            String label=permissionLabel(e.getKey());
            boolean ok=Boolean.TRUE.equals(e.getValue());
            root.addView(diagnosticRow(label,ok?"Enabled":"Needed",ok?"\u2713":"X",permissionHelp(e.getKey())));
        }
    }
    String permissionLabel(String key){if("admin".equals(key))return "Device admin";if("usage".equals(key))return "App usage access";if("accessibility".equals(key))return "Accessibility";if("notifications".equals(key))return "Notifications";if("camera".equals(key))return "Camera";if("microphone".equals(key))return "Microphone";if("overlay".equals(key))return "Draw over apps";if("dndPolicy".equals(key))return "Do Not Disturb access";if("battery".equals(key))return "Battery unrestricted";return key;}
    String permissionHelp(String key){if("admin".equals(key))return "Screen lock";if("usage".equals(key))return "Current app, most used apps";if("accessibility".equals(key))return "Blocking apps";if("notifications".equals(key))return "Alerts";if("camera".equals(key))return "QR pairing and future visual checks";if("microphone".equals(key))return "Chat audio and future voice checks";if("overlay".equals(key))return "Prompts";if("dndPolicy".equals(key))return "Ping during DND";if("battery".equals(key))return "Background service";return "";}
    void showVersionScreen(){showSettingsScreen();}
    boolean isDefaultLauncher(){
        try{
            Intent intent=new Intent(Intent.ACTION_MAIN);
            intent.addCategory(Intent.CATEGORY_HOME);
            ResolveInfo resolveInfo=getPackageManager().resolveActivity(intent,PackageManager.MATCH_DEFAULT_ONLY);
            if(resolveInfo!=null&&resolveInfo.activityInfo!=null){
                return getPackageName().equals(resolveInfo.activityInfo.packageName);
            }
        }catch(Exception ignored){}
        return false;
    }

    void openHomeLauncherSettings(){
        if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.Q){
            try{
                android.app.role.RoleManager roleManager=(android.app.role.RoleManager)getSystemService(ROLE_SERVICE);
                if(roleManager!=null&&roleManager.isRoleAvailable(android.app.role.RoleManager.ROLE_HOME)){
                    if(!roleManager.isRoleHeld(android.app.role.RoleManager.ROLE_HOME)){
                        Intent intent=roleManager.createRequestRoleIntent(android.app.role.RoleManager.ROLE_HOME);
                        startActivity(intent);
                        return;
                    }
                }
            }catch(Exception ignored){}
        }
        try{
            Intent intent=new Intent(Settings.ACTION_HOME_SETTINGS);
            startActivity(intent);
        }catch(Exception e){
            try{
                Intent intent=new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS);
                startActivity(intent);
            }catch(Exception e2){
                Intent intent=new Intent(Intent.ACTION_MAIN);
                intent.addCategory(Intent.CATEGORY_HOME);
                intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(intent);
            }
        }
    }

    boolean childLocalPermissionsOk(){return isDefaultLauncher()&&isDeviceAdminActive()&&hasUsageAccess()&&isAccessibilityEnabled()&&hasNotificationPermission()&&hasCameraPermission()&&hasMicrophonePermission()&&hasOverlayPermission()&&hasNotificationPolicyAccess()&&isBatteryUnrestricted();}
    boolean hasNotificationPermission(){try{return Build.VERSION.SDK_INT<33||checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED;}catch(Exception e){return false;}}
    boolean hasCameraPermission(){try{return Build.VERSION.SDK_INT<23||checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED;}catch(Exception e){return false;}}
    boolean hasMicrophonePermission(){try{return Build.VERSION.SDK_INT<23||checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED;}catch(Exception e){return false;}}
    boolean hasNotificationPolicyAccess(){try{NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);return nm!=null&&nm.isNotificationPolicyAccessGranted();}catch(Exception e){return false;}}
    boolean hasOverlayPermission(){try{if(Build.VERSION.SDK_INT<23)return true;if(Settings.canDrawOverlays(this))return true;AppOpsManager a=(AppOpsManager)getSystemService(APP_OPS_SERVICE);if(a!=null){int mode=a.checkOpNoThrow(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW,android.os.Process.myUid(),getPackageName());return mode==AppOpsManager.MODE_ALLOWED;}}catch(Exception ignored){}return false;}
    boolean isBatteryUnrestricted(){try{PowerManager pm=(PowerManager)getSystemService(POWER_SERVICE);return pm!=null&&pm.isIgnoringBatteryOptimizations(getPackageName());}catch(Exception e){return false;}}
    void openOverlayPermissionSettings(){Intent i=new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+getPackageName()));try{startActivity(i);}catch(Exception e){try{startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION));}catch(Exception ignored){startActivity(new Intent(Settings.ACTION_SETTINGS));}}}
    void openBatteryPermissionSettings(){try{if(Build.VERSION.SDK_INT>=23&&!isBatteryUnrestricted()){Intent i=new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,Uri.parse("package:"+getPackageName()));startActivity(i);return;}}catch(Exception ignored){}try{startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));}catch(Exception e){startActivity(new Intent(Settings.ACTION_SETTINGS));}}
    String childLocalPermissionSummary(){return "launcher="+isDefaultLauncher()+", admin="+isDeviceAdminActive()+", usage="+hasUsageAccess()+", accessibility="+isAccessibilityEnabled()+", notifications="+hasNotificationPermission()+", camera="+hasCameraPermission()+", microphone="+hasMicrophonePermission()+", overlay="+hasOverlayPermission()+", dndPolicy="+hasNotificationPolicyAccess()+", battery="+isBatteryUnrestricted();}

    void showChildSettingsGate(){
        if(childSettingsSessionUnlocked){
            showChildSettings("session");
            return;
        }
        base("Unlock settings");
        currentScreen="child_settings_gate";
        SharedPreferences p=getSharedPreferences("p",0);
        root.addView(tv("Enter a one-time code from the parent app or the child master password.",15));
        EditText code=oneLine("Code or master password");
        code.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        code.setFilters(new InputFilter[]{new InputFilter.LengthFilter(8)});
        root.addView(code);
        addLargeUnlockPad(code,8);
        Button unlock=btn("Unlock settings");
        Button back=btn("Back to dashboard");
        root.addView(unlock);
        root.addView(back);
        unlock.setOnClickListener(v->{
            String entered=code.getText().toString().trim();
            String master=p.getString("parentPassword","");
            String otp=p.getString("childOtp","");
            if(entered.length()==0){toast("Enter a code");return;}
            if(otp.length()>0&&entered.equals(otp)){
                childSettingsSessionUnlocked=true;
                p.edit().remove("childOtp").remove("childOtpParent").apply();
                showChildSettings("one-time code");
                return;
            }
            if(master.length()>0&&entered.equals(master)){
                childSettingsSessionUnlocked=true;
                showChildSettings("master password");
                return;
            }
            addLog("Wrong child settings unlock attempt");
            toast("Wrong code");
        });
        back.setOnClickListener(v->showChild());
    }

    void startQrScanSafely(){try{if(Build.VERSION.SDK_INT>=23&&checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.CAMERA},CAMERA_SCAN_REQUEST);toast("Allow camera permission, then press Scan QR again");return;}IntentIntegrator integrator=new IntentIntegrator(this);integrator.setPrompt("Scan child pairing QR");integrator.setBeepEnabled(false);integrator.setOrientationLocked(false);integrator.initiateScan();}catch(Exception e){toast("QR scanner unavailable. Enter the pairing code manually.");addLog("QR scan failed: "+e.getClass().getSimpleName());}}

    void showChildSettings(String method){
        base(tr(R.string.child_settings));
        currentScreen="child_settings";
        SharedPreferences p=getSharedPreferences("p",0);

        // 1. Connection & Status Card
        LinearLayout connCard = settingsCard("\uD83D\uDCE1 " + tr(R.string.connection_information));
        TextView connSub = UiFactory.mutedText(this, tr(R.string.unlocked_with) + ": " + method, 12);
        connSub.setPadding(0, 0, 0, UiFactory.dp(this, 6));
        connCard.addView(connSub);
        connCard.addView(tv("Parent: " + p.getString("parentName","Parent Control") + "\nDevice ID: " + p.getString("localDeviceId","unknown") + "\nIP: " + getIp() + "\nServer: \u25CF Running", 14));
        root.addView(connCard);

        // 2. Android Permissions Card
        LinearLayout permCard = settingsCard("\uD83D\uDEE1\uFE0F " + tr(R.string.required_access));
        TextView permSub = UiFactory.mutedText(this, childLocalPermissionsOk() ? ("\u2713 " + tr(R.string.required_access_ok)) : ("\u26A0\uFE0F " + tr(R.string.new_permissions_needed)), 13);
        permSub.setTextColor(childLocalPermissionsOk() ? UiFactory.green() : UiFactory.red());
        permSub.setPadding(0, 0, 0, UiFactory.dp(this, 8));
        permCard.addView(permSub);

        addPermissionRowToCard(permCard, "Default Home Launcher", isDefaultLauncher(), v->openHomeLauncherSettings());
        addPermissionRowToCard(permCard, tr(R.string.device_administrator), isDeviceAdminActive(), v->startActivity(new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN,new ComponentName(this,AdminReceiver.class))));
        addPermissionRowToCard(permCard, tr(R.string.usage_access), hasUsageAccess(), v->startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));
        addPermissionRowToCard(permCard, tr(R.string.accessibility_service), isAccessibilityEnabled(), v->startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        addPermissionRowToCard(permCard, tr(R.string.notifications), hasNotificationPermission(), v->{if(Build.VERSION.SDK_INT>=33)requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},7);else toast("Notifications allowed");});
        addPermissionRowToCard(permCard, "Camera", hasCameraPermission(), v->{if(Build.VERSION.SDK_INT>=23)requestPermissions(new String[]{Manifest.permission.CAMERA},8);else toast("Camera allowed");});
        addPermissionRowToCard(permCard, "Microphone", hasMicrophonePermission(), v->{if(Build.VERSION.SDK_INT>=23)requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},9);else toast("Microphone allowed");});
        addPermissionRowToCard(permCard, tr(R.string.display_over_other_apps), hasOverlayPermission(), v->openOverlayPermissionSettings());
        addPermissionRowToCard(permCard, tr(R.string.dnd_policy_access), hasNotificationPolicyAccess(), v->startActivity(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)));
        addPermissionRowToCard(permCard, tr(R.string.battery_unrestricted), isBatteryUnrestricted(), v->openBatteryPermissionSettings());
        root.addView(permCard);

        // 3. Actions & Management Card
        LinearLayout actionsCard = settingsCard("\uD83D\uDE80 Controls & Management");
        Button check=btn(tr(R.string.check_again));
        Button restart=btn(tr(R.string.restart_server));
        Button travel=btn(tr(R.string.remove_all_limitations_travel));
        actionsCard.addView(check);
        actionsCard.addView(restart);
        actionsCard.addView(travel);
        check.setOnClickListener(v->showChildSettings(method));
        restart.setOnClickListener(v->startChildService());
        travel.setOnClickListener(v->confirmChildTravelMode(method));
        root.addView(actionsCard);

        // 4. Danger Zone
        LinearLayout dangerCard = settingsCard("\u26A0\uFE0F " + tr(R.string.remove_parental_control));
        Button remove=UiFactory.button(this, tr(R.string.remove_parental_control));
        remove.setTextColor(UiFactory.red());
        dangerCard.addView(remove);
        remove.setOnClickListener(v->confirmRemoveApp(method));
        root.addView(dangerCard);

        root.addView(log);
        listenLogs();
    }

    void addPermissionRowToCard(LinearLayout card, String name, boolean ok, View.OnClickListener action){
        LinearLayout row=new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, UiFactory.dp(this, 4), 0, UiFactory.dp(this, 4));
        TextView t=tv((ok ? "\u2713  " : "\u2715  ") + name, 14);
        t.setTextColor(ok ? UiFactory.textColor(this) : UiFactory.red());
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if(!ok){
            Button b=btn("Enable");
            b.setTextSize(12);
            b.setPadding(UiFactory.dp(this, 8), 0, UiFactory.dp(this, 8), 0);
            b.setOnClickListener(action);
            row.addView(b, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, UiFactory.dp(this, 32)));
        }
        card.addView(row);
    }

    void confirmChildTravelMode(String method){new AlertDialog.Builder(this).setTitle(tr(R.string.remove_all_limitations_title)).setMessage(tr(R.string.remove_all_limitations_msg)+"\n\n"+tr(R.string.authorised_by)+": "+method).setNegativeButton("Cancel",null).setPositiveButton(tr(R.string.remove_limitations),(d,w)->{removeAllLocalLimitations(method);showChildSettings(method);}).show();}
    void removeAllLocalLimitations(String method){SharedPreferences prefs=getSharedPreferences("rules",0);SharedPreferences.Editor ed=prefs.edit();for(String k:prefs.getAll().keySet()){if(k.startsWith("blocked_until_"))ed.remove(k);}ed.remove("lock_until").remove("lock_mode").remove("active_profile").remove("profile_until").apply();sendBroadcast(new Intent("com.enigma.familylinklite.CLOSE_ATTENTION"));addLog("Security","Info","Travel mode enabled","All local limitations removed by "+method);toast("All limitations removed");}

    boolean isDeviceAdminActive(){try{DevicePolicyManager dpm=(DevicePolicyManager)getSystemService(DEVICE_POLICY_SERVICE);return dpm!=null&&dpm.isAdminActive(new ComponentName(this,AdminReceiver.class));}catch(Exception e){return false;}}
    boolean hasUsageAccess(){try{AppOpsManager a=(AppOpsManager)getSystemService(APP_OPS_SERVICE);int mode=a.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,android.os.Process.myUid(),getPackageName());return mode==AppOpsManager.MODE_ALLOWED;}catch(Exception e){return false;}}
    boolean isAccessibilityEnabled(){try{String enabled=Settings.Secure.getString(getContentResolver(),Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);return enabled!=null&&enabled.toLowerCase(Locale.US).contains(getPackageName().toLowerCase(Locale.US));}catch(Exception e){return false;}}
    // BACKLOG: Re-visit remote multi-parent removal authorization, supervisor handshake, and offline challenge recovery.
    void confirmRemoveApp(String method){
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle("Reset child settings?")
                .setMessage("Are you sure you want to reset all Parental-Link supervision and settings on this tablet?\n\nThis will clear local restrictions and return to the first-time setup.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Reset in 3", null)
                .create();
        dlg.setOnShowListener(di -> {
            Button b = dlg.getButton(AlertDialog.BUTTON_POSITIVE);
            b.setEnabled(false);
            final int[] remaining = {3};
            Runnable tick = new Runnable() {
                public void run() {
                    if (!dlg.isShowing()) return;
                    if (remaining[0] > 0) {
                        b.setText("Reset in " + remaining[0]);
                        remaining[0]--;
                        handler.postDelayed(this, 1000);
                    } else {
                        b.setText("Reset");
                        b.setEnabled(true);
                    }
                }
            };
            tick.run();
            b.setOnClickListener(v -> {
                dlg.dismiss();
                clearChildParentalLinkSettings();
                toast("Parental-Link settings reset");
                showStart();
            });
        });
        dlg.show();
    }

    void requestChildRemoval(String method){SharedPreferences p=getSharedPreferences("p",0);p.edit().putBoolean("childRemovalRequested",true).putString("childRemovalMethod",method).putLong("childRemovalRequestedAt",System.currentTimeMillis()).apply();addLog("Security","Warning","Child requested removal of Parental-Link settings","Authorised by: "+method);showChildRemovalPending(method);}

    void showChildRemovalPending(String method){base(tr(R.string.removal_requested));currentScreen="child_removal_pending";root.addView(tv(tr(R.string.parent_informed_next_connection),16));root.addView(tv(tr(R.string.authorised_by)+": "+method,14));root.addView(tv("Keep this tablet on the same Wi-Fi until the parent confirms removal. If the parent is not available, you can remove local settings manually below.",14));Button check=btn(tr(R.string.check_again));Button force=btn(tr(R.string.remove_local_settings_now));Button back=btn(tr(R.string.back));root.addView(check);root.addView(force);root.addView(back);check.setOnClickListener(v->showChildRemovalPending(method));force.setOnClickListener(v->{clearChildParentalLinkSettings();toast(tr(R.string.settings_removed_locally));showStart();});back.setOnClickListener(v->showChild());}

    void clearChildParentalLinkSettings(){
        try{getSharedPreferences("rules",0).edit().clear().apply();}catch(Exception ignored){}
        SharedPreferences p=getSharedPreferences("p",0);
        String id=p.getString("localDeviceId",UUID.randomUUID().toString());
        new Thread(()->{
            try{
                byte[] data=("FLITE_CHILD_REMOVED|"+id).getBytes(StandardCharsets.UTF_8);
                DatagramSocket ds=new DatagramSocket();
                ds.setBroadcast(true);
                DatagramPacket dp=new DatagramPacket(data,data.length,InetAddress.getByName("255.255.255.255"),DISCOVERY_PORT);
                ds.send(dp);
                ds.close();
            }catch(Exception ignored){}
        }).start();
        p.edit().clear().putString("localDeviceId",id).apply();
    }
    LinearLayout settingsCard(String title){
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(UiFactory.dp(this, 16), UiFactory.dp(this, 14), UiFactory.dp(this, 16), UiFactory.dp(this, 14));
        card.setBackground(UiFactory.actionShape(this, UiFactory.panel(this), 16, UiFactory.border(this)));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.setMargins(0, 0, 0, UiFactory.dp(this, 14));
        card.setLayoutParams(clp);
        if(title != null && title.length() > 0){
            TextView header = tv(title, 13);
            header.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            header.setTextColor(UiFactory.blue());
            header.setPadding(0, 0, 0, UiFactory.dp(this, 8));
            card.addView(header);
        }
        return card;
    }
    void showDetailedSettingsScreen(){
        base("Settings");
        currentScreen="settings";
        SharedPreferences p=getSharedPreferences("p",0);

        // 1. Appearance Card
        LinearLayout appCard = settingsCard("🎨 Appearance & Language");
        TextView themeLbl = UiFactory.mutedText(this, "Application Theme", 12);
        appCard.addView(themeLbl);
        appCard.addView(themeModeRow());
        View div1 = menuDivider();
        div1.setPadding(0, UiFactory.dp(this, 8), 0, UiFactory.dp(this, 8));
        appCard.addView(div1);
        TextView langLbl = UiFactory.mutedText(this, "Interface Language", 12);
        appCard.addView(langLbl);
        appCard.addView(languageOptions(false));
        root.addView(appCard);

        // 2. Extra Dashboard Actions Card
        LinearLayout actionCard = settingsCard("⚡ Dashboard Extra Actions");
        TextView actionHelp = UiFactory.mutedText(this, "Customize the quick action slots on the parent dashboard.", 12);
        actionHelp.setPadding(0, 0, 0, UiFactory.dp(this, 6));
        actionCard.addView(actionHelp);
        actionCard.addView(settingsRow("Quick Action Slot 1", slotDescription(1) + "  (Tap to change)", v -> chooseQuickSlot(1)));
        actionCard.addView(menuDivider());
        actionCard.addView(settingsRow("Quick Action Slot 2", slotDescription(2) + "  (Tap to change)", v -> chooseQuickSlot(2)));
        root.addView(actionCard);

        // 3. Security & App Lock Card
        LinearLayout lockCard = settingsCard("🔒 Security & Lock");
        lockCard.addView(parentBiometricUnlockRow());
        lockCard.addView(menuDivider());
        lockCard.addView(parentRequireUnlockOnStartRow());
        root.addView(lockCard);

        // 4. Background Monitoring Card
        LinearLayout monitorCard = settingsCard("📡 Service & Monitoring");
        monitorCard.addView(parentPermanentNotificationRow());
        root.addView(monitorCard);

        // 5. Version & Updates Card
        LinearLayout verCard = settingsCard("ℹ️ Version & Updates");
        String latest = p.getString("latestVersion", "");
        TextView version = UiFactory.mutedText(this, "Current: " + APP_VERSION + (latest.length() > 0 ? "   Latest: " + latest : ""), 13);
        version.setPadding(0, 0, 0, UiFactory.dp(this, 8));
        verCard.addView(version);
        Button update = menuButton("updates");
        boolean updateReady = latest.length() > 0 && !latest.equals(APP_VERSION);
        update.setText(updateReady ? "Open latest release" : "Check for updates");
        verCard.addView(update);
        update.setOnClickListener(v -> {
            String url = getSharedPreferences("p", 0).getString("latestReleaseUrl", "");
            if (updateReady && url.length() > 0) startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            else checkLatestRelease(DEFAULT_REPO, version);
        });
        root.addView(verCard);

        // 6. Reset & Management Card
        LinearLayout dangerCard = settingsCard("⚠️ Reset Parental-Link");
        TextView dangerHelp = UiFactory.mutedText(this, "Clears local connections and resets the app to the first-time setup wizard.", 12);
        dangerHelp.setPadding(0, 0, 0, UiFactory.dp(this, 8));
        dangerCard.addView(dangerHelp);
        Button resetBtn = UiFactory.button(this, "Delete local Parental-Link settings");
        resetBtn.setTextColor(UiFactory.red());
        resetBtn.setOnClickListener(v -> confirmRemoveParentalControl());
        dangerCard.addView(resetBtn);
        root.addView(dangerCard);
    }
    void showLauncherSettingsScreen(){base("Launcher");currentScreen="launcher_settings";SharedPreferences p=getSharedPreferences("p",0);root.addView(UiFactory.mutedText(this,"These settings apply to "+new DeviceProfile(this).childNickname()+" and are sent over the encrypted child connection.",14));CheckBox swipe=new CheckBox(this);swipe.setText("Swipe up opens app drawer");swipe.setTextColor(UiFactory.textColor(this));swipe.setTextSize(15);swipe.setChecked(p.getBoolean("childLauncherSwipe",true));CheckBox compact=new CheckBox(this);compact.setText("Use compact app rows");compact.setTextColor(UiFactory.textColor(this));compact.setTextSize(15);compact.setChecked(p.getBoolean("childLauncherCompact",false));root.addView(swipe);root.addView(menuDivider());root.addView(compact);Button apply=menuButton("launcher_settings");apply.setText("Apply to child launcher");root.addView(apply);apply.setOnClickListener(v->{boolean s=swipe.isChecked(),c=compact.isChecked();p.edit().putBoolean("childLauncherSwipe",s).putBoolean("childLauncherCompact",c).apply();String payload="swipe="+(s?"1":"0")+"|compact="+(c?"1":"0");cmdWithCallback("launcher_config",payload,resp->{toast("Launcher updated");showDeviceActionsMenu();},err->{toast("Launcher update failed");out(err);});});}
    CheckBox parentBiometricUnlockRow(){SharedPreferences p=getSharedPreferences("p",0);CheckBox box=new CheckBox(this);box.setText(canUseDeviceCredential()?"Unlock with biometrics/device credential\nMaster password remains the fallback":"Unlock with biometrics unavailable\nSet a secure screen lock on this phone first");box.setTextColor(UiFactory.textColor(this));box.setTextSize(15);box.setChecked(canUseDeviceCredential()&&p.getBoolean("parentBiometricUnlock",false));box.setEnabled(canUseDeviceCredential());box.setPadding(UiFactory.dp(this,8),UiFactory.dp(this,4),UiFactory.dp(this,8),UiFactory.dp(this,4));box.setOnCheckedChangeListener((button,checked)->{if(checked){p.edit().putBoolean("parentBiometricUnlock",true).putBoolean("parentLockConfigured",true).apply();return;}if(p.getBoolean("parentBiometricUnlock",false)){button.setChecked(true);pendingSecureAction="disable_parent_biometric";authPromptLaunched=false;showParentAppLock();}else p.edit().putBoolean("parentBiometricUnlock",false).putBoolean("parentLockConfigured",true).apply();});return box;}
    CheckBox parentRequireUnlockOnStartRow(){SharedPreferences p=getSharedPreferences("p",0);CheckBox box=new CheckBox(this);box.setText("Require password on app startup\nMaster password prompt on app startup and resume");box.setTextColor(UiFactory.textColor(this));box.setTextSize(15);box.setChecked(p.getBoolean("requireUnlockOnStart",true));box.setPadding(UiFactory.dp(this,8),UiFactory.dp(this,4),UiFactory.dp(this,8),UiFactory.dp(this,4));box.setOnCheckedChangeListener((button,checked)->{boolean current=getSharedPreferences("p",0).getBoolean("requireUnlockOnStart",true);if(checked!=current){button.setChecked(current);pendingSecureAction="toggle_require_unlock_on_start";authPromptLaunched=false;showParentAppLock();}});return box;}
    CheckBox parentPermanentNotificationRow(){SharedPreferences p=getSharedPreferences("p",0);CheckBox box=new CheckBox(this);box.setText("Permanent parent notification\nKeep parent monitor visible");box.setTextColor(UiFactory.textColor(this));box.setTextSize(15);box.setChecked(p.getBoolean("parentPermanentNotification",false));box.setPadding(UiFactory.dp(this,8),UiFactory.dp(this,4),UiFactory.dp(this,8),UiFactory.dp(this,4));box.setOnCheckedChangeListener((button,checked)->{p.edit().putBoolean("parentPermanentNotification",checked).apply();if(checked)startService(new Intent(this,ParentMonitorService.class));else stopParentMonitorAndExitNotificationOnly();});return box;}
    void stopParentMonitorAndExitNotificationOnly(){try{stopService(new Intent(this,ParentMonitorService.class));}catch(Exception ignored){}try{NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);if(nm!=null)nm.cancel(ParentMonitorService.NOTIFICATION_ID);}catch(Exception ignored){}}
    RadioGroup languageOptions(boolean targetChild){RadioGroup group=new RadioGroup(this);group.setOrientation(RadioGroup.VERTICAL);SharedPreferences p=getSharedPreferences("p",0);String current=targetChild?p.getString("childLanguage","system"):LanguageManager.current(this);String[] values={"system","en","el","fr"};for(String val:values){RadioButton rb=new RadioButton(this);rb.setId(View.generateViewId());rb.setText(LanguageManager.label(val));rb.setTextColor(UiFactory.textColor(this));rb.setTag(val);group.addView(rb);if(val.equals(current))group.check(rb.getId());}group.setOnCheckedChangeListener((g,id)->{RadioButton rb=g.findViewById(id);if(rb==null)return;String lang=String.valueOf(rb.getTag());if(targetChild){p.edit().putString("childLanguage",lang).apply();cmd("set_language",lang);}else{LanguageManager.set(this,lang);recreate();}});return group;}
    // BACKLOG: Re-visit remote multi-parent removal authorization, supervisor handshake, and offline challenge recovery.
    void confirmRemoveParentalControl(){
        String devices = childDeviceListText();
        StringBuilder msg = new StringBuilder();
        msg.append("Are you sure you want to reset and delete all Parental-Link settings on this device?\n\n");
        msg.append("This will clear all local configuration, paired connections, and return to the first-time setup.\n");
        if (devices.trim().length() > 0) {
            msg.append("\nAssociated devices:\n").append(devices);
        }
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle("Reset Parental-Link?")
                .setMessage(msg.toString())
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Reset in 3", null)
                .create();
        dlg.setOnShowListener(di -> {
            Button b = dlg.getButton(AlertDialog.BUTTON_POSITIVE);
            b.setEnabled(false);
            final int[] remaining = {3};
            Runnable tick = new Runnable() {
                public void run() {
                    if (!dlg.isShowing()) return;
                    if (remaining[0] > 0) {
                        b.setText("Reset in " + remaining[0]);
                        remaining[0]--;
                        handler.postDelayed(this, 1000);
                    } else {
                        b.setText("Reset");
                        b.setEnabled(true);
                    }
                }
            };
            tick.run();
            b.setOnClickListener(v -> {
                dlg.dismiss();
                resetLocalParentalLinkData();
            });
        });
        dlg.show();
    }

    String childDeviceListText(){SharedPreferences p=getSharedPreferences("p",0);String nickname=p.getString("childNickname","Child device");String ip=p.getString("childIp","");String line="- "+nickname+(ip.length()>0?" ("+ip+")":"");return line+"\n";}

    void resetLocalParentalLinkData(){try{stopService(new Intent(this,ParentMonitorService.class));}catch(Exception ignored){}getSharedPreferences("p",0).edit().clear().apply();unlockedThisRun=false;authPromptLaunched=false;childIp="";key=null;toast("Parental-Link settings removed");showStart();}
    void showUnlockCodesScreen(){base("Unlock codes");currentScreen="unlock_codes";TextView current=tv("Generating...",30);current.setGravity(Gravity.CENTER);root.addView(current);View bar=new View(this);bar.setBackgroundColor(UiFactory.green());root.addView(bar,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,UiFactory.dp(this,8)));Button gen=menuButton("unlock_codes");gen.setText("Generate new code");root.addView(gen);gen.setOnClickListener(v->generateUnlockCode(current,bar));generateUnlockCode(current,bar);root.addView(log);}
    void generateUnlockCode(TextView current,View bar){String who=getSharedPreferences("p",0).getString("parentName","Parent Control");cmdWithCallback("otp_generate",who,resp->{String code=resp.replace("OTP:","").trim();current.setText(code.length()>0?code:"No code returned");addLog("One-time unlock code generated");startCodeTimer(bar,300000L);},err->{current.setText("Failed to generate code");out(err);});}
    void startCodeTimer(View bar,long totalMs){long start=System.currentTimeMillis();int full=Math.max(1,getResources().getDisplayMetrics().widthPixels-UiFactory.dp(this,28));Runnable tick=new Runnable(){public void run(){if(bar.getParent()==null)return;long elapsed=System.currentTimeMillis()-start;float left=Math.max(0f,1f-(float)elapsed/(float)totalMs);int w=Math.max(UiFactory.dp(MainActivity.this,8),(int)(full*left));ViewGroup.LayoutParams lp=bar.getLayoutParams();lp.width=w;bar.setLayoutParams(lp);bar.setBackgroundColor(left>0.5f?UiFactory.green():(left>0.2f?Color.rgb(245,180,40):UiFactory.red()));if(left>0)handler.postDelayed(this,1000);}};tick.run();}
    ArrayList<BlockedAppEntry> currentRestrictedApps = new ArrayList<>();
    ArrayList<BlockedAppEntry> currentInstalledApps = new ArrayList<>();
    int appsFilterMode = 0; // 0 = User/Installed apps, 1 = All apps, 2 = System apps
    TextView manageAppsStatus;
    TextView manageRestrictedLabel;
    LinearLayout manageRestrictedCard;
    TextView manageAvailableLabel;
    LinearLayout manageAvailableCard;

    boolean isCriticalSystemApp(String pkg){
        if(pkg==null)return false;
        String p=pkg.toLowerCase(Locale.US);
        return p.contains("dialer") || p.contains("telecom") || p.contains("systemui")
            || p.contains("settings") || p.contains(".gms") || p.contains("familylinklite")
            || p.equals("android") || p.contains("launcher") || p.contains("phone");
    }

    void showBlockedAppsScreen(){
        base("Manage apps");
        currentScreen="blocked_apps";
        String role=getSharedPreferences("p",0).getString("role","");
        if("child".equals(role)){
            root.addView(tv(tr(R.string.apps_blocked_on_this_device),16));
            LinearLayout list=new LinearLayout(this);
            list.setOrientation(LinearLayout.VERTICAL);
            root.addView(list,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,0,1));
            renderLocalBlockedAppsList(list);
            Button refresh=btn(tr(R.string.refresh));
            root.addView(refresh);
            refresh.setOnClickListener(v->renderLocalBlockedAppsList(list));
            return;
        }

        // Top Filter Bar: User apps / All apps / System apps
        LinearLayout filterRow=new LinearLayout(this);
        filterRow.setOrientation(LinearLayout.HORIZONTAL);
        filterRow.setGravity(Gravity.CENTER_VERTICAL);
        filterRow.setPadding(0,UiFactory.dp(this,4),0,UiFactory.dp(this,8));

        String[] filterLabels={"👤 User apps","📱 All apps","⚙️ System apps"};
        for(int i=0;i<filterLabels.length;i++){
            final int modeIdx=i;
            boolean isSel=(appsFilterMode==modeIdx);
            Button fb=btn(filterLabels[i]);
            fb.setTextSize(12);
            if(isSel){
                fb.setBackground(UiFactory.actionShape(this,UiFactory.blue(),12,UiFactory.blue()));
                fb.setTextColor(Color.WHITE);
            }else{
                fb.setBackground(UiFactory.actionShape(this,UiFactory.panel(this),12,UiFactory.border(this)));
                fb.setTextColor(UiFactory.textColor(this));
            }
            LinearLayout.LayoutParams flp=new LinearLayout.LayoutParams(0,UiFactory.dp(this,38),1);
            if(i>0) flp.setMargins(UiFactory.dp(this,6),0,0,0);
            fb.setOnClickListener(v->{
                appsFilterMode=modeIdx;
                showBlockedAppsScreen();
            });
            filterRow.addView(fb,flp);
        }
        root.addView(filterRow);

        manageAppsStatus=UiFactory.mutedText(this,"",13);
        root.addView(manageAppsStatus);

        manageRestrictedLabel=sectionLabel("Restricted apps");
        root.addView(manageRestrictedLabel);
        manageRestrictedCard=new LinearLayout(this);
        manageRestrictedCard.setOrientation(LinearLayout.VERTICAL);
        manageRestrictedCard.setBackground(UiFactory.rounded(this,UiFactory.panel(this),12));
        manageRestrictedCard.setPadding(UiFactory.dp(this,6),UiFactory.dp(this,4),UiFactory.dp(this,6),UiFactory.dp(this,4));
        root.addView(manageRestrictedCard);

        manageAvailableLabel=sectionLabel("Available apps");
        root.addView(manageAvailableLabel);
        manageAvailableCard=new LinearLayout(this);
        manageAvailableCard.setOrientation(LinearLayout.VERTICAL);
        manageAvailableCard.setBackground(UiFactory.rounded(this,UiFactory.panel(this),12));
        manageAvailableCard.setPadding(UiFactory.dp(this,6),UiFactory.dp(this,4),UiFactory.dp(this,6),UiFactory.dp(this,4));
        root.addView(manageAvailableCard);

        Button refresh=iconTextButton("ic_proto_test","Sync apps from child");
        refresh.setTextSize(13);
        root.addView(refresh,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,UiFactory.dp(this,46)));
        refresh.setOnClickListener(v->syncManageAppsFromChild(true));

        SharedPreferences p=getSharedPreferences("p",0);
        String cachedBlocked=p.getString("cachedBlockedApps","");
        String cachedInstalled=p.getString("cachedInstalledApps","");
        if(cachedBlocked.length()>0||cachedInstalled.length()>0){
            if(cachedBlocked.length()>0)currentRestrictedApps=BlockedAppEntry.parseList(cachedBlocked);
            if(cachedInstalled.length()>0)currentInstalledApps=BlockedAppEntry.parseInstalledList(cachedInstalled);
            renderManagedAppsViews();
        }else{
            syncManageAppsFromChild(false);
        }
    }

    void syncManageAppsFromChild(boolean showStatusNotice){
        if(manageAppsStatus!=null&&showStatusNotice)manageAppsStatus.setText("Syncing with child device...");
        cmdWithCallback("blocked_apps","",blockedResp->{
            ArrayList<BlockedAppEntry> restricted=BlockedAppEntry.parseList(blockedResp);
            rememberBlockedPackages(restricted);
            currentRestrictedApps=restricted;
            getSharedPreferences("p",0).edit().putString("cachedBlockedApps",blockedResp).apply();

            SharedPreferences p=getSharedPreferences("p",0);
            String cached=p.getString("cachedInstalledApps","");
            long age=System.currentTimeMillis()-p.getLong("cachedInstalledAppsAt",0);
            if(cached.trim().length()>0&&age<30L*60L*1000L&&!showStatusNotice){
                currentInstalledApps=BlockedAppEntry.parseInstalledList(cached);
                renderManagedAppsViews();
            }else{
                cmdWithCallback("list_apps","",installedResp->{
                    if(!installedResp.startsWith("Error")){
                        getSharedPreferences("p",0).edit().putString("cachedInstalledApps",installedResp).putLong("cachedInstalledAppsAt",System.currentTimeMillis()).apply();
                        currentInstalledApps=BlockedAppEntry.parseInstalledList(installedResp);
                    }
                    renderManagedAppsViews();
                },err->renderManagedAppsViews());
            }
        },err->{
            if(manageAppsStatus!=null)manageAppsStatus.setText("Offline (showing saved apps)");
            renderManagedAppsViews();
        });
    }

    void renderManagedAppsViews(){
        if(manageRestrictedCard==null||manageAvailableCard==null||!"blocked_apps".equals(currentScreen))return;
        ArrayList<BlockedAppEntry> available=filterAlreadyBlocked(currentInstalledApps);
        ArrayList<BlockedAppEntry> filtered=new ArrayList<>();
        for(BlockedAppEntry app:available){
            if(appsFilterMode==0&&!app.isSystem) filtered.add(app);
            else if(appsFilterMode==2&&app.isSystem) filtered.add(app);
            else if(appsFilterMode==1) filtered.add(app);
        }

        if(manageAppsStatus!=null){
            manageAppsStatus.setText(currentRestrictedApps.size()+" restricted • "+filtered.size()+" "+(appsFilterMode==0?"user":(appsFilterMode==2?"system":"total"))+" apps");
        }
        renderRestrictedAppsList(manageRestrictedLabel,manageRestrictedCard,currentRestrictedApps);
        renderAvailableAppsList(manageAvailableLabel,manageAvailableCard,filtered);
    }

    void performAppBlock(BlockedAppEntry e){
        if(isCriticalSystemApp(e.pkg)||e.isSystem){
            new AlertDialog.Builder(this)
                .setTitle("⚠️ System Component Warning")
                .setMessage("Blocking '"+e.displayName()+"' ("+e.pkg+") may disable core system features such as phone calls, emergency services, or device settings.\n\nAre you sure you want to block it?")
                .setNegativeButton("Cancel",null)
                .setPositiveButton("Block anyway",(d,w)->executeAppBlock(e))
                .show();
            return;
        }
        executeAppBlock(e);
    }

    void executeAppBlock(BlockedAppEntry e){
        removeFromRestricted(e.pkg);
        currentRestrictedApps.add(0,new BlockedAppEntry(e.displayName(),e.pkg,"Blocked",e.isSystem));
        renderManagedAppsViews();
        saveCachedRestrictions();
        cmdWithCallback("block_app",e.pkg,ok->toast("Blocked "+e.displayName()),err->toast("Block failed: "+err));
    }

    void performAppTimeout(BlockedAppEntry e,int minutes){
        if(isCriticalSystemApp(e.pkg)||e.isSystem){
            new AlertDialog.Builder(this)
                .setTitle("⚠️ System Component Warning")
                .setMessage("Putting '"+e.displayName()+"' into timeout may restrict core functionality on the child device. Continue?")
                .setNegativeButton("Cancel",null)
                .setPositiveButton("Continue",(d,w)->executeAppTimeout(e,minutes))
                .show();
            return;
        }
        executeAppTimeout(e,minutes);
    }

    void executeAppTimeout(BlockedAppEntry e,int minutes){
        removeFromRestricted(e.pkg);
        long untilMs=System.currentTimeMillis()+minutes*60000L;
        java.text.SimpleDateFormat sdf=new java.text.SimpleDateFormat("HH:mm",java.util.Locale.getDefault());
        String timeStr="until "+sdf.format(new java.util.Date(untilMs))+" ("+minutes+" min)";
        currentRestrictedApps.add(0,new BlockedAppEntry(e.displayName(),e.pkg,timeStr,e.isSystem));
        renderManagedAppsViews();
        saveCachedRestrictions();
        cmdWithCallback("block_app",e.pkg+"|"+minutes,ok->toast("Timeout set for "+e.displayName()+" ("+minutes+" min)"),err->toast("Timeout failed: "+err));
    }

    void performAppUnblock(BlockedAppEntry e){
        removeFromRestricted(e.pkg);
        renderManagedAppsViews();
        saveCachedRestrictions();
        cmdWithCallback("unblock_app",e.pkg,ok->toast("Restored "+e.displayName()),err->toast("Restore failed: "+err));
    }

    void removeFromRestricted(String pkg){
        for(int i=currentRestrictedApps.size()-1;i>=0;i--){
            if(currentRestrictedApps.get(i).pkg.equals(pkg)){
                currentRestrictedApps.remove(i);
            }
        }
    }

    void saveCachedRestrictions(){
        StringBuilder sb=new StringBuilder();
        for(BlockedAppEntry e:currentRestrictedApps){
            sb.append(e.pkg).append("|").append(e.untilText).append("\n");
        }
        getSharedPreferences("p",0).edit().putString("cachedBlockedApps",sb.toString().trim()).apply();
    }

    void bindAppIcon(ImageView iv, String pkg){
        if(iv==null||pkg==null||pkg.length()==0)return;
        iv.setTag(pkg);
        Bitmap bmp=AppIconCache.get(this,pkg);
        if(bmp!=null){
            iv.setImageBitmap(bmp);
            iv.setVisibility(View.VISIBLE);
            return;
        }
        iv.setImageResource(R.drawable.ic_notification_link);
        iv.setVisibility(View.VISIBLE);
        if(childIp!=null&&childIp.length()>0){
            cmdWithCallback("app_icon",pkg,resp->{
                if(resp!=null&&resp.startsWith("ICON:")){
                    Bitmap loaded=AppIconCache.put(MainActivity.this,pkg,resp.substring(5));
                    if(loaded!=null){
                        runOnUiThread(()->{
                            try{
                                if(iv.getTag()!=null&&iv.getTag().equals(pkg)){
                                    iv.setImageBitmap(loaded);
                                }
                            }catch(Exception ignored){}
                        });
                    }
                }
            },err->{});
        }
    }

    void renderRestrictedAppsList(TextView label,LinearLayout list,ArrayList<BlockedAppEntry> apps){
        list.removeAllViews();
        if(label!=null)label.setText("Restricted apps ("+apps.size()+")");
        if(apps.size()==0){
            TextView empty=UiFactory.mutedText(this,"No apps currently in timeout or blocked.",13);
            empty.setPadding(UiFactory.dp(this,8),UiFactory.dp(this,8),UiFactory.dp(this,8),UiFactory.dp(this,8));
            list.addView(empty);
            return;
        }
        for(int i=0;i<apps.size();i++){
            BlockedAppEntry e=apps.get(i);
            LinearLayout row=new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(UiFactory.dp(this,8),UiFactory.dp(this,6),UiFactory.dp(this,8),UiFactory.dp(this,6));

            ImageView icon=new ImageView(this);
            LinearLayout.LayoutParams icLp=new LinearLayout.LayoutParams(UiFactory.dp(this,32),UiFactory.dp(this,32));
            icLp.setMargins(0,0,UiFactory.dp(this,10),0);
            row.addView(icon,icLp);
            bindAppIcon(icon,e.pkg);

            LinearLayout nameBox=new LinearLayout(this);
            nameBox.setOrientation(LinearLayout.VERTICAL);
            TextView name=tv(e.displayName(),14);
            name.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            name.setSingleLine(true);
            String desc=e.untilText.length()>0?e.untilText:"Blocked";
            TextView sub=UiFactory.mutedText(this,desc,12);
            sub.setTextColor(UiFactory.red());
            sub.setSingleLine(true);
            nameBox.addView(name);
            nameBox.addView(sub);
            row.addView(nameBox,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));

            Button infoBtn=btn("ℹ️");
            infoBtn.setTextSize(14);
            infoBtn.setPadding(0,0,0,0);
            LinearLayout.LayoutParams ilp=new LinearLayout.LayoutParams(UiFactory.dp(this,36),UiFactory.dp(this,36));
            ilp.setMargins(0,0,UiFactory.dp(this,6),0);
            row.addView(infoBtn,ilp);
            infoBtn.setOnClickListener(v->showAppInfoDialog(e,true,desc));

            Button allowBtn=btn("✓ Allow");
            allowBtn.setTextSize(12);
            allowBtn.setPadding(UiFactory.dp(this,8),0,UiFactory.dp(this,8),0);
            LinearLayout.LayoutParams rlp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,UiFactory.dp(this,36));
            row.addView(allowBtn,rlp);
            allowBtn.setOnClickListener(v->performAppUnblock(e));

            list.addView(row);
            if(i<apps.size()-1)list.addView(menuDivider());
        }
    }

    void renderAvailableAppsList(TextView label,LinearLayout list,ArrayList<BlockedAppEntry> apps){
        list.removeAllViews();
        String filterName = appsFilterMode==0?"User apps":(appsFilterMode==2?"System apps":"All apps");
        if(label!=null)label.setText(filterName+" ("+apps.size()+")");
        if(apps.size()==0){
            TextView empty=UiFactory.mutedText(this,"No apps found matching this filter.",13);
            empty.setPadding(UiFactory.dp(this,8),UiFactory.dp(this,8),UiFactory.dp(this,8),UiFactory.dp(this,8));
            list.addView(empty);
            return;
        }
        int max=Math.min(apps.size(),150);
        for(int i=0;i<max;i++){
            BlockedAppEntry e=apps.get(i);
            LinearLayout row=new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(UiFactory.dp(this,8),UiFactory.dp(this,6),UiFactory.dp(this,8),UiFactory.dp(this,6));

            ImageView icon=new ImageView(this);
            LinearLayout.LayoutParams icLp=new LinearLayout.LayoutParams(UiFactory.dp(this,32),UiFactory.dp(this,32));
            icLp.setMargins(0,0,UiFactory.dp(this,10),0);
            row.addView(icon,icLp);
            bindAppIcon(icon,e.pkg);

            LinearLayout nameBox=new LinearLayout(this);
            nameBox.setOrientation(LinearLayout.VERTICAL);
            TextView name=tv(e.displayName()+(e.isSystem?"  [System]":""),14);
            name.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            name.setSingleLine(true);
            if(e.isSystem){
                name.setTextColor(UiFactory.isDark(this)?Color.rgb(200,210,225):Color.rgb(70,80,95));
            }
            TextView pkgText=UiFactory.mutedText(this,e.pkg,11);
            pkgText.setSingleLine(true);
            nameBox.addView(name);
            nameBox.addView(pkgText);
            row.addView(nameBox,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));

            Button infoBtn=btn("ℹ️");
            infoBtn.setTextSize(14);
            infoBtn.setPadding(0,0,0,0);
            LinearLayout.LayoutParams ilp=new LinearLayout.LayoutParams(UiFactory.dp(this,36),UiFactory.dp(this,36));
            ilp.setMargins(0,0,UiFactory.dp(this,6),0);
            row.addView(infoBtn,ilp);
            infoBtn.setOnClickListener(v->showAppInfoDialog(e,false,""));

            Button timeoutBtn=btn("⏳");
            timeoutBtn.setTextSize(14);
            timeoutBtn.setPadding(0,0,0,0);
            LinearLayout.LayoutParams tlp=new LinearLayout.LayoutParams(UiFactory.dp(this,36),UiFactory.dp(this,36));
            tlp.setMargins(0,0,UiFactory.dp(this,6),0);
            row.addView(timeoutBtn,tlp);
            timeoutBtn.setOnClickListener(v->showAppTimeoutDialog(e.pkg,e.displayName()));

            Button blockBtn=btn("🚫 Block");
            blockBtn.setTextSize(12);
            blockBtn.setTextColor(UiFactory.red());
            blockBtn.setPadding(UiFactory.dp(this,8),0,UiFactory.dp(this,8),0);
            LinearLayout.LayoutParams blp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,UiFactory.dp(this,36));
            row.addView(blockBtn,blp);
            blockBtn.setOnClickListener(v->performAppBlock(e));

            list.addView(row);
            if(i<max-1)list.addView(menuDivider());
        }
    }

    void showAppInfoDialog(BlockedAppEntry app,boolean isRestricted,String restrictionDetails){
        LinearLayout box=new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(UiFactory.dp(this,18),UiFactory.dp(this,12),UiFactory.dp(this,18),UiFactory.dp(this,12));

        ImageView icon=new ImageView(this);
        LinearLayout.LayoutParams icLp=new LinearLayout.LayoutParams(UiFactory.dp(this,48),UiFactory.dp(this,48));
        icLp.gravity=Gravity.CENTER_HORIZONTAL;
        icLp.setMargins(0,0,0,UiFactory.dp(this,10));
        box.addView(icon,icLp);
        bindAppIcon(icon,app.pkg);

        TextView pkg=UiFactory.mutedText(this,"Package: "+app.pkg,13);
        pkg.setPadding(0,0,0,UiFactory.dp(this,6));
        box.addView(pkg);

        if(app.isSystem){
            TextView sysBadge=tv("⚠️ System Application Component",12);
            sysBadge.setTextColor(Color.rgb(234,179,8));
            sysBadge.setPadding(0,0,0,UiFactory.dp(this,6));
            box.addView(sysBadge);
        }

        String statusStr=isRestricted?("Status: Restricted ("+(restrictionDetails.length()>0?restrictionDetails:"Blocked")+")"):"Status: Allowed / Active";
        TextView statusTv=tv(statusStr,14);
        statusTv.setTextColor(isRestricted?UiFactory.red():UiFactory.green());
        statusTv.setPadding(0,0,0,UiFactory.dp(this,6));
        box.addView(statusTv);

        AlertDialog.Builder b=new AlertDialog.Builder(this)
            .setTitle(app.displayName())
            .setView(box)
            .setNegativeButton("Close",null);

        if(isRestricted){
            b.setPositiveButton(tr(R.string.remove),(d,w)->performAppUnblock(app));
        }else{
            b.setNeutralButton("Timeout",(d,w)->showAppTimeoutDialog(app.pkg,app.displayName()));
            b.setPositiveButton("Block",(d,w)->performAppBlock(app));
        }
        b.show();
    }

    void showAppTimeoutDialog(String pkg){
        showAppTimeoutDialog(pkg,null);
    }

    void showAppTimeoutDialog(String pkg,String appLabel){
        String title=(appLabel!=null&&appLabel.length()>0)?appLabel:friendlyAppName(pkg);
        final int[] minutes={Math.max(1,getSharedPreferences("p",0).getInt("lastAppTimeoutMinutes",30))};
        LinearLayout box=new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView value=tv("",30);
        value.setGravity(Gravity.CENTER);
        EditText input=oneLine("Minutes");
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setGravity(Gravity.CENTER);
        LinearLayout quick=new LinearLayout(this);
        quick.setOrientation(LinearLayout.HORIZONTAL);
        Button minus10=btn("-10");
        Button minus5=btn("-5");
        Button plus5=btn("+5");
        Button plus10=btn("+10");
        quick.addView(minus10,new LinearLayout.LayoutParams(0,UiFactory.dp(this,44),1));
        quick.addView(minus5,new LinearLayout.LayoutParams(0,UiFactory.dp(this,44),1));
        quick.addView(plus5,new LinearLayout.LayoutParams(0,UiFactory.dp(this,44),1));
        quick.addView(plus10,new LinearLayout.LayoutParams(0,UiFactory.dp(this,44),1));
        box.addView(value);
        box.addView(input);
        box.addView(quick);
        Runnable refresh=()->{
            minutes[0]=Math.max(1,Math.min(240,minutes[0]));
            value.setText(minutes[0]+" min");
            input.setText(String.valueOf(minutes[0]));
        };
        View.OnClickListener adjust=v->{
            try{minutes[0]=Integer.parseInt(input.getText().toString().trim());}catch(Exception ignored){}
            if(v==minus10)minutes[0]-=10;
            else if(v==minus5)minutes[0]-=5;
            else if(v==plus5)minutes[0]+=5;
            else if(v==plus10)minutes[0]+=10;
            refresh.run();
        };
        minus10.setOnClickListener(adjust);
        minus5.setOnClickListener(adjust);
        plus5.setOnClickListener(adjust);
        plus10.setOnClickListener(adjust);
        refresh.run();
        new AlertDialog.Builder(this)
            .setTitle("Timeout: "+title)
            .setView(box)
            .setNegativeButton("Cancel",null)
            .setPositiveButton("Start",(d,w)->{
                try{minutes[0]=Integer.parseInt(input.getText().toString().trim());}catch(Exception ignored){}
                minutes[0]=Math.max(1,Math.min(240,minutes[0]));
                getSharedPreferences("p",0).edit().putInt("lastAppTimeoutMinutes",minutes[0]).apply();
                performAppTimeout(new BlockedAppEntry(title,pkg,""),minutes[0]);
            }).show();
    }

    void renderLocalBlockedAppsList(LinearLayout list){list.removeAllViews();Map<String,?> all=getSharedPreferences("rules",0).getAll();long now=System.currentTimeMillis();int count=0;for(String k:all.keySet()){if(!k.startsWith("blocked_until_"))continue;long until=0;try{until=((Number)all.get(k)).longValue();}catch(Exception ignored){}if(until<=now)continue;String pkg=k.substring("blocked_until_".length());LinearLayout row=new LinearLayout(this);row.setOrientation(LinearLayout.HORIZONTAL);TextView name=tv(friendlyAppName(pkg)+"\nuntil "+new java.text.SimpleDateFormat("HH:mm",java.util.Locale.US).format(new java.util.Date(until)),14);Button remove=btn(tr(R.string.remove));row.addView(name,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));row.addView(remove);list.addView(row);remove.setOnClickListener(v->{getSharedPreferences("rules",0).edit().remove("blocked_until_"+pkg).apply();addLog("Activity","Info","Blocked app removed locally",friendlyAppName(pkg));renderLocalBlockedAppsList(list);});count++;}if(count==0)list.addView(tv(tr(R.string.no_blocked_apps),15));}

    String friendlyAppName(String pkg){try{PackageManager pm=getPackageManager();return String.valueOf(pm.getApplicationInfo(pkg,0).loadLabel(pm));}catch(Exception e){return pkg;}}

    String blockedAppsSummary(String resp){ArrayList<BlockedAppEntry> apps=BlockedAppEntry.parseList(resp);return "Blocked apps: "+apps.size()+"    View >";}
    void updateUsageViews(String resp,TextView screen,TextView apps){long total=0;boolean explicitTotal=false;String[] lines=resp.split("\\n");StringBuilder top=new StringBuilder("Most active apps:\n");int n=0;SharedPreferences.Editor ed=getSharedPreferences("p",0).edit();for(String line:lines){if(line.startsWith("VERSION:")){ed.putString("remoteVersion",line.substring(8).trim());continue;}if(line.startsWith("PROTOCOL:")){ed.putString("remoteProtocol",line.substring(9).trim());continue;}if(line.startsWith("CAPABILITIES:")){ed.putString("remoteCapabilities",line.substring(13).trim());continue;}if(line.startsWith("PERMISSIONS:")){ed.putString("remotePermissions",line.substring(12).trim());continue;}if(line.startsWith("DND:")){ed.putString("remoteDnd",line.substring(4).trim());continue;}if(line.startsWith("BATTERY:")){try{ed.putInt("remoteBattery",Integer.parseInt(line.substring(8).trim()));}catch(Exception ignored){}continue;}if(line.startsWith("CHARGING:")){ed.putBoolean("remoteCharging",Boolean.parseBoolean(line.substring(9).trim()));continue;}if(line.startsWith("WIFI_BARS:")){try{ed.putInt("remoteWifiBars",Integer.parseInt(line.substring(10).trim()));}catch(Exception ignored){}continue;}if(line.startsWith("CURRENT_APP:")){String app=line.substring(12).trim();ed.putString("lastCurrentApp",app).putString("lastCurrentPackage",currentAppPackage(app));continue;}if(line.startsWith("USAGE_TOTAL_MINUTES:")){try{total=Long.parseLong(line.substring(20).trim());explicitTotal=true;}catch(Exception ignored){}continue;}if(line.startsWith("CHILD_LANGUAGE:")){ed.putString("childLanguage",line.substring(15).trim());continue;}if(line.startsWith("CHILD_REMOVAL_REQUESTED:")){String val=line.substring(24).trim();ed.putBoolean("childRemovalRequested",Boolean.parseBoolean(val));continue;}if(line.startsWith("ASK_PARENT_REQUESTED:")){String val=line.substring(21).trim();ed.putBoolean("childUnlockRequestPending",Boolean.parseBoolean(val));continue;}if(line.startsWith("CHILD_REMOVAL_METHOD:")){ed.putString("childRemovalMethod",line.substring(21).trim());continue;}if(line.startsWith("ASK_PARENT_REASON:")){ed.putString("childUnlockRequestReason",line.substring(18).trim());continue;}if(line.startsWith("ASK_PARENT_AT:")){try{ed.putLong("childUnlockRequestAt",Long.parseLong(line.substring(14).trim()));}catch(Exception ignored){}continue;}if(line.startsWith("ASK_PARENT_SNOOZE_UNTIL:")){try{ed.putLong("childUnlockSnoozeUntil",Long.parseLong(line.substring(24).trim()));}catch(Exception ignored){}continue;}if(!line.contains(": ")||!line.endsWith(" min"))continue;try{long mins=Long.parseLong(line.substring(line.indexOf(": ")+2,line.indexOf(" min")).trim());if(!explicitTotal)total+=mins;if(n<3){top.append(n+1).append(". ").append(line).append("\n");n++;}}catch(Exception ignored){}}liveStatusThisRun=true;ed.putLong("lastStatusMs",System.currentTimeMillis()).putLong("todayMinutes",total).putBoolean("childDeviceRemoved",false).putBoolean("pairingMismatch",false).remove("pairingMismatchMessage").apply();if(getSharedPreferences("p",0).getBoolean("childRemovalRequested",false)){getSharedPreferences("p",0).edit().putBoolean("childRemovalPending",true).apply();String m=getSharedPreferences("p",0).getString("childRemovalMethod","child request");addLog("Security","Warning","Child requested supervision removal","Authorised by: "+m);tryRemoveChildDeviceOnline();return;}if(getSharedPreferences("p",0).getBoolean("childUnlockRequestPending",false)){SharedPreferences pp=getSharedPreferences("p",0);String reason=pp.getString("childUnlockRequestReason","limitation");long askAt=pp.getLong("childUnlockRequestAt",System.currentTimeMillis());long alertedAt=pp.getLong("lastParentUnlockAlertAt",0);if(askAt<=0)askAt=System.currentTimeMillis();if(askAt!=alertedAt){pp.edit().putLong("lastParentUnlockAlertAt",askAt).apply();addLog("Security","Warning","Child asked parent to unlock",reason);showParentAlertNotification("Unlock request",reason);}}screen.setText(String.format(Locale.US,"Today\n%02d:%02d",total/60,total%60));if(apps!=null){while(n<3){top.append(n+1).append(". --\n");n++;}apps.setText(top.toString());}}

    void startDiscoveryListener(){
        if(discoveryListenThread!=null&&discoveryListenThread.isAlive())return;
        discoveryListenThread=new Thread(()->{
            try{
                DatagramSocket ds=new DatagramSocket(null);
                ds.setReuseAddress(true);
                ds.bind(new InetSocketAddress(DISCOVERY_PORT));
                byte[] buf=new byte[512];
                while(true){
                    DatagramPacket p=new DatagramPacket(buf,buf.length);
                    ds.receive(p);
                    String msg=new String(p.getData(),0,p.getLength(),StandardCharsets.UTF_8);
                    String[] parts=msg.split("\\|",-1);
                    if(parts.length>=4&&parts[0].equals("FLITE")){
                        String ip=p.getAddress().getHostAddress();
                        String name=parts.length>4?parts[4]:"Child device";
                        String version=parts.length>5?parts[5]:"";
                        String ready=parts.length>6?parts[6]:"";
                        String code=parts.length>7?parts[7]:"";
                        boolean known=false;
                        try{
                            known=key!=null&&parts[3].equals(pairingId());
                        }catch(Exception ignored){}
                        if(known){
                            if(!ip.equals(childIp)){
                                childIp=ip;
                                new SavedConnection(this).saveChildIp(childIp);
                                addLog("Connection","Info","Child rediscovered","New IP: "+childIp);
                                runOnUiThread(()->{
                                    toast("Child rediscovered at "+childIp);
                                    if("dashboard".equals(currentScreen))prototypeRefresh(true);
                                });
                            }
                        }else{
                            SharedPreferences prefs=getSharedPreferences("p",0);
                            String savedIp=prefs.getString("childIp","");
                            if(savedIp.length()>0&&savedIp.equals(ip)&&"READY".equalsIgnoreCase(ready)&&key!=null){
                                prefs.edit()
                                    .putBoolean("pairingMismatch",true)
                                    .putString("pairingMismatchReason","Child device was reset and unlinked.")
                                    .putString("pairingMismatchMessage","Child device was reset or removed settings, and is ready to pair again.")
                                    .putLong("pairingMismatchAt",System.currentTimeMillis())
                                    .apply();
                                runOnUiThread(()->{
                                    if("dashboard".equals(currentScreen))showJavaDashboardPrototype();
                                });
                            }
                            if("pair_parent".equals(currentScreen)||"devices".equals(currentScreen)){
                                if("READY".equalsIgnoreCase(ready)){
                                    updateLiveDiscoveredChild(ip,name,version,ready,code);
                                }
                            }
                        }
                    }else if(parts.length>=2&&parts[0].equals("FLITE_CHILD_REMOVED")){
                        String removedIp=p.getAddress().getHostAddress();
                        SharedPreferences prefs=getSharedPreferences("p",0);
                        String savedIp=prefs.getString("childIp","");
                        if(savedIp.length()>0&&savedIp.equals(removedIp)){
                            prefs.edit()
                                .putBoolean("pairingMismatch",true)
                                .putString("pairingMismatchReason","Child settings were reset.")
                                .putString("pairingMismatchMessage","Child tablet removed Parental-Link settings and is no longer linked.")
                                .putLong("pairingMismatchAt",System.currentTimeMillis())
                                .apply();
                            runOnUiThread(()->{
                                toast("Child tablet unlinked or reset");
                                if("dashboard".equals(currentScreen))showJavaDashboardPrototype();
                            });
                        }
                    }
                }
            }catch(Exception ignored){}
        },"Parental-LinkParentDiscovery");
        discoveryListenThread.start();
    }
    void updateLiveDiscoveredChild(String ip,String name,String version,String ready,String code){
        if(ip==null||ip.trim().length()==0)return;
        final String cleanIp=ip.trim();
        long now=System.currentTimeMillis();
        String cleanCode=code==null?"":code.replaceAll("\\D","");
        DiscoveredChildDevice existing=liveDiscoveredChildren.get(cleanIp);
        boolean isNew=existing==null;
        boolean codeChanged=false;
        if(isNew){
            DiscoveredChildDevice d=new DiscoveredChildDevice(cleanIp,name,version,ready,cleanCode,now);
            liveDiscoveredChildren.put(cleanIp,d);
        }else{
            existing.lastSeenMs=now;
            existing.name=name;
            existing.version=version;
            existing.ready=ready;
            if(cleanCode.length()>0&&!cleanCode.equals(existing.code)){
                existing.code=cleanCode;
                existing.codeUpdatedAtMs=now;
                existing.codeJustChanged=true;
                codeChanged=true;
            }
        }
        final boolean notifyCodeChange=codeChanged;
        final String updatedCode=cleanCode;
        final String deviceName=name;
        runOnUiThread(()->{
            if(notifyCodeChange){
                toast("Pairing code for "+deviceName+" updated to "+updatedCode);
                if(pairCodeAlertNotice!=null){
                    pairCodeAlertNotice.setText("\u26A0 Pairing code for "+deviceName+" updated to "+updatedCode);
                    pairCodeAlertNotice.setVisibility(View.VISIBLE);
                }
            }
            if("pair_parent".equals(currentScreen))refreshDiscoveredChildrenUI();
        });
    }
    void requestChildDiscovery(){try{String payload=key==null?"FLITE_PAIR_FIND|"+getSharedPreferences("p",0).getString("localDeviceId",""):"FLITE_FIND|"+pairingId()+"|"+getSharedPreferences("p",0).getString("localDeviceId","");byte[] data=payload.getBytes(StandardCharsets.UTF_8);new Thread(()->{try{DatagramSocket ds=new DatagramSocket();ds.setBroadcast(true);DatagramPacket p=new DatagramPacket(data,data.length,InetAddress.getByName("255.255.255.255"),DISCOVERY_PORT);ds.send(p);ds.close();}catch(Exception e){addLog("Connection","Warning","Discovery request failed",e.getMessage());}},"Parental-LinkFindChild").start();}catch(Exception ignored){}}
    void searchForChildOnNetwork(String reason,boolean redraw){loadLatestSavedChild();SharedPreferences p=getSharedPreferences("p",0);if(p.getBoolean("connectionSearchActive",false)){long started=p.getLong("connectionSearchStartedAt",0);if(started>0&&System.currentTimeMillis()-started<45000L)return;clearConnectionSearch();}addLog("Connection","Info","Broadcast search started",reason);markConnectionSearch("broadcast",redraw);requestChildDiscovery();new Thread(()->{try{Thread.sleep(1800);}catch(Exception ignored){}if(!getSharedPreferences("p",0).getBoolean("connectionSearchActive",false))return;scanLocalNetworkForChild(reason,redraw);},"Parental-LinkScanDelay").start();}
    void markConnectionSearch(String status,boolean redraw){getSharedPreferences("p",0).edit().putBoolean("connectionSearchActive",true).putLong("connectionSearchStartedAt",System.currentTimeMillis()).putString("connectionSearchStatus",status).apply();if("dashboard".equals(currentScreen))showJavaDashboardPrototype();}
    void clearConnectionSearch(){getSharedPreferences("p",0).edit().putBoolean("connectionSearchActive",false).remove("connectionSearchStartedAt").remove("connectionSearchStatus").apply();}
    void scanLocalNetworkForChild(String reason,boolean redraw){new Thread(()->{try{loadLatestSavedChild();String own=getIp();String prefix=subnetPrefix(own);if(prefix.length()==0||key==null){clearConnectionSearch();return;}getSharedPreferences("p",0).edit().putString("connectionSearchStatus","scanning 0%").apply();runOnUiThread(()->{if("dashboard".equals(currentScreen))showJavaDashboardPrototype();});addLog("Connection","Info","Searching local network",reason+" on "+prefix+"0/24");String self=own==null?"":own.trim();int lastPct=-1;int lastActivityPct=-25;for(int i=1;i<=254;i++){int pct=Math.min(100,Math.max(1,(int)Math.round(i*100.0/254.0)));if(pct>=lastPct+10||pct==100){lastPct=pct;getSharedPreferences("p",0).edit().putString("connectionSearchStatus","scanning "+pct+"%").apply();runOnUiThread(()->{if("dashboard".equals(currentScreen))showJavaDashboardPrototype();});}if(pct>=lastActivityPct+25||pct==100){lastActivityPct=pct;addLog("Connection","Info","Network scan "+pct+"%","Encrypted search on "+prefix+"0/24");}String ip=prefix+i;if(ip.equals(self))continue;String resp=tryEncryptedHello(ip);if(resp!=null&&resp.contains("VERSION:")){childIp=ip;new SavedConnection(this).saveChildIp(ip);clearConnectionSearch();updateStatusFromHello(resp);addLog("Connection","Info","Child found on network","New IP: "+ip);runOnUiThread(()->{toast("Child found at "+ip);if("dashboard".equals(currentScreen))showJavaDashboardPrototype();});return;}}clearConnectionSearch();addLog("Connection","Warning","Network search found no child",reason);}catch(Exception e){clearConnectionSearch();addLog("Connection","Warning","Network search failed",e.getMessage());}runOnUiThread(()->{if("dashboard".equals(currentScreen))showJavaDashboardPrototype();});},"Parental-LinkNetworkScan").start();}
    String subnetPrefix(String ip){try{if(ip==null)return "";String[] parts=ip.trim().split("\\.");if(parts.length!=4)return "";return parts[0]+"."+parts[1]+"."+parts[2]+".";}catch(Exception e){return "";}}
    String tryEncryptedHello(String ip){Socket socket=null;try{SavedConnection c=new SavedConnection(this);JSONObject packet=CommandPacket.create("hello","",c.parentName(),c.localDeviceId());socket=new Socket();socket.connect(new InetSocketAddress(ip,PORT),260);socket.setSoTimeout(700);PrintWriter writer=new PrintWriter(socket.getOutputStream(),true);writer.println(CommandClient.encrypt(packet.toString(),key));BufferedReader reader=new BufferedReader(new InputStreamReader(socket.getInputStream()));String encrypted=reader.readLine();if(encrypted==null||encrypted.trim().length()==0)return null;return CommandClient.decrypt(encrypted,key);}catch(Exception ignored){return null;}finally{try{if(socket!=null)socket.close();}catch(Exception ignored){}}}
    String pairingId(){return CryptoUtils.pairingId(key);}
    interface Ok{void call(String s);} interface Err{void call(String s);} void cmd(String type,String value){cmdWithCallback(type,value,resp->{out(resp);},err->{out(err);});}
    void recordCommandStatus(String id,String command,String status,String details,String value){SharedPreferences p=getSharedPreferences("p",0);String safe=(details==null?"":details.replace("\n"," ").replace("|","/"));String safeValue=(value==null?"":value.replace("\n"," ").replace("|","/"));String line=System.currentTimeMillis()+"|"+id+"|"+command+"|"+status+"|"+safe+"|"+safeValue;String hist=p.getString("commandHistory","");String[] old=hist.length()==0?new String[0]:hist.split("\n");StringBuilder next=new StringBuilder(line);int kept=0;for(String row:old){if(row.trim().length()==0)continue;String[] parts=row.split("\\|",-1);if(parts.length>1&&parts[1].equals(id))continue;if(kept++>=24)break;next.append("\n").append(row);}p.edit().putString("lastCommandStatus",prettyCommandName(command)+": "+status).putString("commandHistory",next.toString()).putString("commandLifecycleHistory",next.toString()).apply();}
    void cmdWithCallback(String type,String value,Ok ok,Err err){String commandLabel=type==null?"command":type;String commandId=java.util.UUID.randomUUID().toString();String commandValue=value==null?"":value;boolean quiet=commandLabel.equals("usage")||commandLabel.equals("blocked_apps")||commandLabel.equals("list_apps")||commandLabel.equals("hello")||commandLabel.equals("chat_status");if(!quiet){out("Sending: "+commandLabel);recordCommandStatus(commandId,commandLabel,"Sending",commandValue,commandValue);}new CommandClient(this).send(childIp,key,type,value,resp->{if(!quiet){out("Delivered: "+commandLabel);recordCommandStatus(commandId,commandLabel,"Delivered",resp,commandValue);}if("disable_use".equals(commandLabel))setLocalLockState(true);if("enable_use".equals(commandLabel)){setLocalLockState(false);setLocalTimeoutState(false);}if("lock_timeout".equals(commandLabel))setLocalTimeoutState(true);if("stop_timeout".equals(commandLabel))setLocalTimeoutState(false);if("remove_all_limitations".equals(commandLabel)){setLocalLockState(false);setLocalTimeoutState(false);}ok.call(resp);},e->{String low=e==null?"":e.toLowerCase(java.util.Locale.US);if(low.contains("handshake")||low.contains("decrypt")||low.contains("auth")||low.contains("bad tag")||low.contains("pairing mismatch")){String message=e==null?"Pairing mismatch":e;getSharedPreferences("p",0).edit().putBoolean("pairingMismatch",true).putString("pairingMismatchReason",message).putString("pairingMismatchMessage",message).putLong("pairingMismatchAt",System.currentTimeMillis()).apply();addLog("Security","Warning","Pairing mismatch detected",message);}if(!quiet){out("Failed: "+commandLabel);recordCommandStatus(commandId,commandLabel,"Failed",e,commandValue);}err.call(e);});}


    String currentPairCode(byte[] k){return CryptoUtils.currentPairCode(k,pairCodeEpochMs());}
    long pairCodeEpochMs(){SharedPreferences p=getSharedPreferences("p",0);long epoch=p.getLong("pairCodeEpochMs",0);if(epoch<=0){epoch=System.currentTimeMillis();p.edit().putLong("pairCodeEpochMs",epoch).apply();}return epoch;}
    byte[] getOrCreateKey(){SharedPreferences p=getSharedPreferences("p",0);String saved=p.getString("key",null);if(saved!=null){pairCodeEpochMs();return Base64.getDecoder().decode(saved);}byte[] b=new byte[32];new SecureRandom().nextBytes(b);p.edit().putString("key",Base64.getEncoder().encodeToString(b)).putLong("pairCodeEpochMs",System.currentTimeMillis()).apply();return b;}
    String getIp(){try{WifiManager wm=(WifiManager)getApplicationContext().getSystemService(WIFI_SERVICE);if(wm!=null&&wm.getConnectionInfo()!=null){String wifi=Formatter.formatIpAddress(wm.getConnectionInfo().getIpAddress());if(isLikelyIp(wifi))return wifi;}}catch(Exception ignored){}try{Enumeration<NetworkInterface> interfaces=NetworkInterface.getNetworkInterfaces();while(interfaces!=null&&interfaces.hasMoreElements()){NetworkInterface ni=interfaces.nextElement();if(ni==null||!ni.isUp()||ni.isLoopback())continue;Enumeration<InetAddress> addresses=ni.getInetAddresses();while(addresses.hasMoreElements()){InetAddress addr=addresses.nextElement();if(addr instanceof Inet4Address&&!addr.isLoopbackAddress()){String ip=addr.getHostAddress();if(isLikelyIp(ip))return ip;}}}}catch(Exception ignored){}return "0.0.0.0";}
    Bitmap qrBitmap(String text,int size){try{BitMatrix m=new MultiFormatWriter().encode(text,BarcodeFormat.QR_CODE,size,size);Bitmap bmp=Bitmap.createBitmap(size,size,Bitmap.Config.RGB_565);for(int x=0;x<size;x++)for(int y=0;y<size;y++)bmp.setPixel(x,y,m.get(x,y)?Color.BLACK:Color.WHITE);return bmp;}catch(Exception e){Bitmap b=Bitmap.createBitmap(10,10,Bitmap.Config.RGB_565);b.eraseColor(Color.LTGRAY);return b;}}
    void listenLogs(){try{if(br!=null)unregisterReceiver(br);}catch(Exception ignored){}br=new BroadcastReceiver(){public void onReceive(Context c,Intent i){out(i.getStringExtra("msg"));}};if(Build.VERSION.SDK_INT>=33)registerReceiver(br,new IntentFilter("com.enigma.familylinklite.LOG"),RECEIVER_NOT_EXPORTED);else registerReceiver(br,new IntentFilter("com.enigma.familylinklite.LOG"));}

    void ensureParentNotificationChannels(){try{if(Build.VERSION.SDK_INT>=26){NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);android.net.Uri sound=android.provider.Settings.System.DEFAULT_NOTIFICATION_URI;NotificationChannel alerts=new NotificationChannel("parent_alerts_v2","Parental-Link urgent parent alerts",NotificationManager.IMPORTANCE_HIGH);alerts.setDescription("Noisy popup alerts for child unlock requests and urgent parent actions");alerts.enableVibration(true);alerts.setSound(sound,new android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION).setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build());nm.createNotificationChannel(alerts);NotificationChannel commands=new NotificationChannel("parent_command_status","Parental-Link command status",NotificationManager.IMPORTANCE_DEFAULT);commands.setDescription("Status updates for commands sent to the child device");commands.enableVibration(false);nm.createNotificationChannel(commands);}}catch(Exception ignored){}}
    boolean parentAlertsAllowed(){if(Build.VERSION.SDK_INT<33)return true;return checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED;}
    void openAppNotificationSettings(){try{Intent i=new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName());startActivity(i);}catch(Exception e){startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())));}}
    void showParentAlertNotification(String title,String text){try{NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);String ch="parent_alerts_v2";android.net.Uri sound=android.provider.Settings.System.DEFAULT_NOTIFICATION_URI;if(Build.VERSION.SDK_INT>=26){NotificationChannel c=new NotificationChannel(ch,"Parental-Link parent alerts",NotificationManager.IMPORTANCE_HIGH);c.setDescription("Urgent parent alerts from the child device");c.enableVibration(true);c.setSound(sound,new android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION).setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build());nm.createNotificationChannel(c);}Intent i=new Intent(this,MainActivity.class).putExtra("open","unlock_request");PendingIntent pi=PendingIntent.getActivity(this,22,i,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);Intent allow=new Intent(this,ParentActionReceiver.class).setAction("com.enigma.familylinklite.ALLOW_CHILD_UNLOCK");PendingIntent allowPi=PendingIntent.getBroadcast(this,23,allow,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);Intent snooze=new Intent(this,ParentActionReceiver.class).setAction("com.enigma.familylinklite.SNOOZE_CHILD_REQUEST");PendingIntent snoozePi=PendingIntent.getBroadcast(this,24,snooze,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);Notification.Builder b=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,ch):new Notification.Builder(this);b.setContentTitle(title).setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text)).setSmallIcon(R.drawable.ic_notification_link).setContentIntent(pi).setAutoCancel(true).setPriority(Notification.PRIORITY_HIGH).setDefaults(Notification.DEFAULT_SOUND|Notification.DEFAULT_VIBRATE).addAction(android.R.drawable.ic_menu_upload,"Allow",allowPi).addAction(android.R.drawable.ic_menu_recent_history,"Snooze",snoozePi);nm.notify(22,b.build());}catch(Exception ignored){}}
    void out(String s){runOnUiThread(()->{if(log!=null)log.setText(s+"\n\n"+log.getText());});} void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
}

