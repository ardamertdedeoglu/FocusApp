package com.focusapp;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.util.Log;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import androidx.core.app.NotificationCompat;
import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;
import com.focusapp.R;
import android.content.SharedPreferences;
import java.util.Set;
import java.util.HashSet;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.app.usage.UsageEvents; // <-- Bunu mutlaka ekle

public class MonitorService extends Service {
    private Handler handler = new Handler();
    private Runnable runnable;
    private final int CHECK_INTERVAL = 200;
    private String launcherPackageName = "";

    private WindowManager windowManager;
    private View lockView;
    private boolean isLocked = false;
    private final String BLOCKED_APP = "com.google.android.youtube";

    private long currentUsageForToday = 0; // O gunku toplam kullanim
    private long lastCheckTime = 0; // Son kontrol zamani

    private AudioManager audioManager;
    private String lastKnownApp = "";

    // --- YENİ EKLENEN SABİT DEĞİŞKENLER ---
    // Bu degiskenleri burada tanimliyoruz ki her seferinde aynisini kullanalim
    private AudioFocusRequest focusRequest;
    private AudioManager.OnAudioFocusChangeListener focusChangeListener;
    // --------------------------------------

    @Override
    public void onCreate() {
        super.onCreate();
        startForegroundServiceNotification();

        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);

        // Dinleyiciyi bir kere olusturuyoruz ve hep bunu kullaniyoruz
        focusChangeListener = new AudioManager.OnAudioFocusChangeListener() {
            @Override
            public void onAudioFocusChange(int focusChange) {
                // Burasi bos kalabilir, onemli olan objenin kendisi
            }
        };

        startMonitoring();
        launcherPackageName = getLauncherPackageName();

    }

    private String getLauncherPackageName() {
        Intent intent = new Intent(Intent.ACTION_MAIN);
        intent.addCategory(Intent.CATEGORY_HOME);
        ResolveInfo resolveInfo = getPackageManager().resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
        return resolveInfo != null ? resolveInfo.activityInfo.packageName : "";
    }

    // 2. DEĞİŞİKLİK: showLockScreen METODUNU KOMPLE DEGISTIR
    private void showLockScreen() {
        try {
            if (lockView == null) {
                LayoutInflater inflater = (LayoutInflater) getSystemService(LAYOUT_INFLATER_SERVICE);
                lockView = inflater.inflate(R.layout.lock_view, null);

                // --- GERİ TUŞUNU (BACK BUTTON) ENGELLEME ---
                // View'in tuslari dinleyebilmesi icin odaklanabilir olmasi lazim
                lockView.setFocusable(true);
                lockView.setFocusableInTouchMode(true);

                lockView.setOnKeyListener((v, keyCode, event) -> {
                    // Eger basilan tus GERI tusu ise
                    if (keyCode == android.view.KeyEvent.KEYCODE_BACK) {
                        // "true" dondurmek "ben bu tusu hallettim, sistem baska bir sey yapmasin"
                        // demektir.
                        // Yani geri tusunu yutuyoruz, hicbir sey olmuyor.
                        return true;
                    }
                    return false;
                });
                // -------------------------------------------

                Button btn = lockView.findViewById(R.id.btn_emergency);
                btn.setOnClickListener(v -> {
                    hideLockScreen();
                    // Ana ekrana don

                    Intent startMain = new Intent(Intent.ACTION_MAIN);
                    startMain.addCategory(Intent.CATEGORY_HOME);
                    startMain.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(startMain);
                });
            }

            // --- NAVIGASYON BARINI GIZLEME (IMMERSIVE MODE) ---
            // Bu kod Home, Back ve Recents tuslarini ekrandan siler.
            // Kullanici parmagiyla ekrani kaydirmadan onlari goremez.
            int uiOptions = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION // Nav bar'i gizle
                    | View.SYSTEM_UI_FLAG_FULLSCREEN // Status bar'i gizle
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY; // Dokununca hemen geri kaybolsun
            lockView.setSystemUiVisibility(uiOptions);
            // --------------------------------------------------

            int layoutFlag;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                layoutFlag = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
            } else {
                layoutFlag = WindowManager.LayoutParams.TYPE_PHONE;
            }

            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    layoutFlag,
                    // FLAG_WATCH_OUTSIDE_TOUCH: Disariya dokunmayi da algilamak icin
                    // FLAG_LAYOUT_NO_LIMITS: Ekrani tam kaplasin, status bar altina da girsin
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL |
                            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN |
                            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS |
                            WindowManager.LayoutParams.FLAG_FULLSCREEN,
                    PixelFormat.TRANSLUCENT);

            params.gravity = Gravity.CENTER;

            if (!isLocked) {
                windowManager.addView(lockView, params);
                isLocked = true;
                requestAudioFocus();
            }

            // View eklendikten sonra odagi ona veriyoruz ki Geri tusunu dinleyebilsin
            lockView.requestFocus();

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void hideLockScreen() {
        try {
            if (lockView != null && isLocked) {
                windowManager.removeView(lockView);
                isLocked = false;
                abandonAudioFocus(); // Sesi geri verme metodunu cagir
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    // --- SES YÖNETİMİ İÇİN YARDIMCI METODLAR ---
    private void requestAudioFocus() {
        if (audioManager == null)
            return;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            // Android 8.0 ve ustu icin: focusRequest objesi yoksa olustur
            if (focusRequest == null) {
                AudioAttributes playbackAttributes = new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build();

                focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                        .setAudioAttributes(playbackAttributes)
                        .setAcceptsDelayedFocusGain(true)
                        .setOnAudioFocusChangeListener(focusChangeListener) // Sabit listener'i kullan
                        .build();
            }
            audioManager.requestAudioFocus(focusRequest);
        } else {
            // Eski surumler icin
            audioManager.requestAudioFocus(focusChangeListener, AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT);
        }
    }

    private void abandonAudioFocus() {
        if (audioManager == null)
            return;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            // Android 8.0 ve ustu icin: requestAudioFocus'ta kullandigimiz AYNI
            // focusRequest ile birakiyoruz
            if (focusRequest != null) {
                audioManager.abandonAudioFocusRequest(focusRequest);
            }
        } else {
            // Eski surumler icin: requestAudioFocus'ta kullandigimiz AYNI listener ile
            // birakiyoruz
            audioManager.abandonAudioFocus(focusChangeListener);
        }
    }

    // ... Diger metodlar (startForegroundServiceNotification vs) ayni kalsin ...

    private void startMonitoring() {
        runnable = new Runnable() {
            @Override
            public void run() {
                checkCurrentApp();
                handler.postDelayed(this, CHECK_INTERVAL);
            }
        };
        handler.post(runnable);
    }

    private void checkCurrentApp() {
        // --- 1. AYARLARI VE TARİHİ YUKLE (AYNI KALSIN) ---
        SharedPreferences prefs = getSharedPreferences("FocusAppPrefs", Context.MODE_PRIVATE);
        
        SimpleDateFormat sdf = new SimpleDateFormat("yyyyMMdd", Locale.getDefault());
        String todayDate = sdf.format(new Date());
        String savedDate = prefs.getString("last_usage_date", "");

        if (!todayDate.equals(savedDate)) {
            prefs.edit().putLong("today_usage", 0).putString("last_usage_date", todayDate).apply();
            currentUsageForToday = 0;
        } else {
            currentUsageForToday = prefs.getLong("today_usage", 0);
        }

        Set<String> blockedApps = prefs.getStringSet("blocked_apps", new HashSet<String>());
        long dailyLimit = prefs.getLong("daily_limit", 15 * 60 * 1000);

        if (launcherPackageName.isEmpty()) {
            launcherPackageName = getLauncherPackageName();
        }

        // --- 2. HİBRİT TESPİT SİSTEMİ (GÜNCELLENEN KISIM) ---
        UsageStatsManager usm = (UsageStatsManager) getSystemService(Context.USAGE_STATS_SERVICE);
        long now = System.currentTimeMillis();
        
        // A. Önce EVENT (Olay) tabanlı kontrol yap: "Son 2 saniyede uygulama değişti mi?"
        UsageEvents events = usm.queryEvents(now - 1000 * 2, now);
        UsageEvents.Event event = new UsageEvents.Event();
        boolean eventFound = false;

        while (events.hasNextEvent()) {
            events.getNextEvent(event);
            if (event.getEventType() == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                lastKnownApp = event.getPackageName(); // Hafizayi guncelle
                eventFound = true;
            }
        }

        // B. Eğer hiç olay yoksa ve hafızamız da boşsa (Servis yeni başladıysa),
        // ESKİ YÖNTEMLE (queryUsageStats) bir kerelik ilk durumu öğrenelim.
        if (!eventFound && lastKnownApp.isEmpty()) {
            List<UsageStats> appList = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 1000 * 60, now);
            if (appList != null && appList.size() > 0) {
                SortedMap<Long, UsageStats> mySortedMap = new TreeMap<>();
                for (UsageStats usageStats : appList) {
                    mySortedMap.put(usageStats.getLastTimeUsed(), usageStats);
                }
                if (!mySortedMap.isEmpty()) {
                    lastKnownApp = mySortedMap.get(mySortedMap.lastKey()).getPackageName();
                }
            }
        }
        
        // Artık elimizde ya yeni olaydan gelen ya da hafızada duran "lastKnownApp" var.
        String currentApp = lastKnownApp; 

        // --- 3. GUVENLIK KONTROLLERI ---
        // Launcher veya SystemUI ise kilitleme ve sayma
        if (currentApp.equals(launcherPackageName) || 
            currentApp.equals(getPackageName()) || 
            currentApp.equals("com.android.systemui")) {
            
            if (isLocked) {
                hideLockScreen();
            }
            return;
        }

        // --- 4. SAYAC VE KILIT MANTIGI ---
        if (blockedApps.contains(currentApp)) {
            
            if (currentUsageForToday <= dailyLimit) {
                 currentUsageForToday += CHECK_INTERVAL;
                 prefs.edit().putLong("today_usage", currentUsageForToday).apply();
            }

            // Log'a bakarak hafizanin calistigini gorebilirsin
            Log.d("FocusMonitor", "App: " + currentApp + " | Sure: " + (currentUsageForToday/1000));

            if (currentUsageForToday > dailyLimit) {
                if (!isLocked) showLockScreen();
            } else {
                if (isLocked) hideLockScreen();
            }
        } else {
            if (isLocked) hideLockScreen();
        }
    }

    private void startForegroundServiceNotification() {
        String CHANNEL_ID = "FocusAppChannel";
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Focus Monitor Service",
                    NotificationManager.IMPORTANCE_LOW // Ses cikarmasin, sadece dursun
            );
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
        }

        Notification notification = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("🛡️ Odak Modu Aktif") // Baslik
                .setContentText("Sosyal medya kullanımı sınırlandırılıyor.") // Aciklama
                .setSmallIcon(android.R.drawable.ic_lock_idle_lock) // Kilit ikonu (varsa)
                .setOngoing(true) // Kullanici saga sola kaydirip silemesin (Kalıcı olsun)
                .build();

        startForeground(1, notification);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        hideLockScreen();
        handler.removeCallbacks(runnable);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}