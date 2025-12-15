package com.focusapp; // Buranin kendi paket isminle ayni oldugundan emin ol

import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import com.facebook.react.bridge.ReactApplicationContext;
import com.facebook.react.bridge.ReactContextBaseJavaModule;
import com.facebook.react.bridge.ReactMethod;
import com.facebook.react.bridge.Promise;
import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;
import com.facebook.react.bridge.ReadableArray;
import android.content.SharedPreferences;
import java.util.HashSet;
import java.util.Set;
import android.content.pm.PackageManager;
import android.content.pm.ApplicationInfo;
import com.facebook.react.bridge.WritableArray;
import com.facebook.react.bridge.WritableMap;
import com.facebook.react.bridge.Arguments;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import android.app.AppOpsManager;
import android.os.Process;
import android.net.Uri; // Overlay ayarlari icin gerekli
import android.os.Build;

public class AppUsageModule extends ReactContextBaseJavaModule {
    private final ReactApplicationContext reactContext;

    AppUsageModule(ReactApplicationContext context) {
        super(context);
        this.reactContext = context;
    }

    // React Native tarafinda bu modulu hangi isimle cagiracagiz?
    @Override
    public String getName() {
        return "AppUsage";
    }

    // React Native'den cagrilabilir bir metod (Promise yapisiyla)
    @ReactMethod
    public void getCurrentApp(Promise promise) {
        try {
            String currentApp = "Unknown";
            UsageStatsManager usm = (UsageStatsManager) reactContext.getSystemService(Context.USAGE_STATS_SERVICE);
            long time = System.currentTimeMillis();

            // Son 10 saniyedeki kullanim verilerini cekiyoruz
            List<UsageStats> appList = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, time - 1000 * 10, time);

            if (appList != null && appList.size() > 0) {
                SortedMap<Long, UsageStats> mySortedMap = new TreeMap<Long, UsageStats>();
                for (UsageStats usageStats : appList) {
                    mySortedMap.put(usageStats.getLastTimeUsed(), usageStats);
                }
                if (!mySortedMap.isEmpty()) {
                    currentApp = mySortedMap.get(mySortedMap.lastKey()).getPackageName();
                }
            }

            promise.resolve(currentApp);
        } catch (Exception e) {
            promise.reject("ERROR", e);
        }
    }

    // 1. Overlay (Ustte Gosterme) Izni Var mi?
    @ReactMethod
    public void hasOverlayPermission(Promise promise) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            promise.resolve(Settings.canDrawOverlays(reactContext));
        } else {
            // Eski surumlerde izin otomatiktir
            promise.resolve(true);
        }
    }

    // 2. Overlay Ayarlarini Ac (Direkt bizim uygulamanin sayfasini acar)
    @ReactMethod
    public void openOverlaySettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, 
                    Uri.parse("package:" + reactContext.getPackageName()));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            reactContext.startActivity(intent);
        }
    }

    // 3. Usage Access (Kullanim) Izni Var mi?
    @ReactMethod
    public void hasUsagePermission(Promise promise) {
        boolean granted = false;
        AppOpsManager appOps = (AppOpsManager) reactContext.getSystemService(Context.APP_OPS_SERVICE);
        int mode = appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, 
                android.os.Process.myUid(), reactContext.getPackageName());

        if (mode == AppOpsManager.MODE_DEFAULT) {
            granted = (reactContext.checkCallingOrSelfPermission(android.Manifest.permission.PACKAGE_USAGE_STATS) == PackageManager.PERMISSION_GRANTED);
        } else {
            granted = (mode == AppOpsManager.MODE_ALLOWED);
        }
        promise.resolve(granted);
    }


    @ReactMethod
    public void resetUsageStats() {
        SharedPreferences prefs = reactContext.getSharedPreferences("FocusAppPrefs", Context.MODE_PRIVATE);
        prefs.edit().putLong("today_usage", 0).apply();
        // Servisin anlik degiskeni guncellemesi icin servisi durdurup baslatmak en temizidir
        // Ama simdilik sadece veriyi sifirlamak yeterli, servis bir sonraki dongude veriyi tekrar okuyacak (checkCurrentApp basinda)
    }

    @ReactMethod
    public void saveTimeLimit(double limitMillis) {
        SharedPreferences prefs = reactContext.getSharedPreferences("FocusAppPrefs", Context.MODE_PRIVATE);
        // "daily_limit" anahtariyla milisaniye olarak kaydediyoruz
        prefs.edit().putLong("daily_limit", (long)limitMillis).apply();
    }

    @ReactMethod
    public void setBlockedApps(ReadableArray apps) {
        SharedPreferences prefs = reactContext.getSharedPreferences("FocusAppPrefs", Context.MODE_PRIVATE);
        SharedPreferences.Editor editor = prefs.edit();
        
        // Gelen listeyi Set formatina ceviriyoruz
        Set<String> appSet = new HashSet<>();
        for (int i = 0; i < apps.size(); i++) {
            appSet.add(apps.getString(i));
        }
        
        // 'blocked_apps' anahtariyla kaydediyoruz
        editor.putStringSet("blocked_apps", appSet);
        editor.apply();
    }

    @ReactMethod
    public void getInstalledApps(Promise promise) {
        try {
            PackageManager pm = reactContext.getPackageManager();
            List<ApplicationInfo> packages = pm.getInstalledApplications(PackageManager.GET_META_DATA);
            WritableArray appList = Arguments.createArray();

            for (ApplicationInfo appInfo : packages) {
                // Sadece kullanicinin calistirabilecegi uygulamalari alalim (Launcher'da gozukenler)
                if (pm.getLaunchIntentForPackage(appInfo.packageName) != null) {
                    // Kendi uygulamamizi listeye eklemeyelim, kendimizi kilitlemeyelim :)
                    if (!appInfo.packageName.equals(reactContext.getPackageName())) {
                        WritableMap map = Arguments.createMap();
                        map.putString("appName", appInfo.loadLabel(pm).toString());
                        map.putString("packageName", appInfo.packageName);
                        // Ikon verisini gondermek performansli degildir, simdilik isim ve paket yeterli.
                        appList.pushMap(map);
                    }
                }
            }
            
            promise.resolve(appList);
        } catch (Exception e) {
            promise.reject("ERROR", e);
        }
    }

    @ReactMethod
    public void startMonitoringService() {
        Intent serviceIntent = new Intent(reactContext, MonitorService.class);
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            reactContext.startForegroundService(serviceIntent);
        } else {
            reactContext.startService(serviceIntent);
        }
    }
    
    @ReactMethod
    public void stopMonitoringService() {
        Intent serviceIntent = new Intent(reactContext, MonitorService.class);
        reactContext.stopService(serviceIntent);
    }

    // Kullanicinin izin verip vermedigini kontrol eden metod
    @ReactMethod
    public void openUsageSettings() {
        Intent intent = new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        reactContext.startActivity(intent);
    }
}