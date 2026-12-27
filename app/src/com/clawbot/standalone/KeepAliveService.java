package com.clawbot.standalone;

import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 前台守护服务：
 *  - 低优先级常驻通知（foregroundServiceType="specialUse"）
 *  - 动态注册 ACTION_USER_PRESENT + 每 3 秒 KeyguardManager.isKeyguardLocked() 轮询兜底
 *  - 解锁 / 每 5 分钟定期检查时：rootfs 已就绪才通过 su 执行固定脚本 /data/adb/clawbot/start.sh（脚本内部幂等）
 *  - 不再检测 proot 进程；rootfs 没装好就跳过并记录「rootfs 未就绪，跳过」
 */
public class KeepAliveService extends Service {
    public static volatile boolean running = false;
    private static final String CHANNEL_ID = "clawbot_keepalive";
    private static final int NOTIF_ID = 1001;
    private static final long TICK_MS = 3000;
    private static final long WATCHDOG_MS = 300_000;

    private Handler handler;
    private KeyguardManager km;
    private BroadcastReceiver unlockReceiver;
    private final AtomicBoolean startInFlight = new AtomicBoolean(false);
    private Boolean lastLocked = null;
    private long lastWatchdogAt = 0;

    public static void start(Context c) {
        try {
            Intent i = new Intent(c, KeepAliveService.class);
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
        } catch (Exception ignored) {}
    }

    public static void stop(Context c) {
        try {
            c.stopService(new Intent(c, KeepAliveService.class));
        } catch (Exception ignored) {}
    }

    @Override
    public void onCreate() {
        super.onCreate();
        running = true;
        createChannel();
        Notification n = buildNotification();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIF_ID, n);
        }
        handler = new Handler(Looper.getMainLooper());
        km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
        unlockReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent != null && Intent.ACTION_USER_PRESENT.equals(intent.getAction())) onUnlockEvent();
            }
        };
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_USER_PRESENT);
        f.addAction(Intent.ACTION_SCREEN_ON);
        try {
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(unlockReceiver, f, Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(unlockReceiver, f);
        } catch (Exception ignored) {}
        handler.post(tick);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (handler == null) return;
            try {
                boolean locked = km != null && km.isKeyguardLocked();
                boolean newlyUnlocked = lastLocked != null && lastLocked && !locked;
                boolean firstWhileUnlocked = lastLocked == null && !locked;
                lastLocked = locked;
                long now = System.currentTimeMillis();
                boolean auto = Prefs.autoStart(KeepAliveService.this) && !Prefs.userStopped(KeepAliveService.this);
                if (!locked && auto) {
                    if (newlyUnlocked || firstWhileUnlocked) {
                        lastWatchdogAt = now;
                        triggerStart("解锁");
                    } else if (now - lastWatchdogAt > WATCHDOG_MS) {
                        lastWatchdogAt = now;
                        triggerStart("定时检查");
                    }
                }
            } catch (Exception ignored) {}
            handler.postDelayed(this, TICK_MS);
        }
    };

    private void onUnlockEvent() {
        if (km != null && km.isKeyguardLocked()) return;
        if (Prefs.autoStart(this) && !Prefs.userStopped(this)) {
            lastWatchdogAt = System.currentTimeMillis();
            triggerStart("解锁广播");
        }
    }

    private void triggerStart(final String reason) {
        if (!startInFlight.compareAndSet(false, true)) return;
        final Context app = getApplicationContext();
        Thread t = new Thread(() -> {
            String res;
            String at = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA).format(new Date());
            try {
                if (!RootfsManager.isReady(app)) {
                    Prefs.setLastAutoStart(app, at, reason + " · rootfs 未就绪，跳过");
                    return;
                }
                try { RootHelper.applyConfig(); } catch (Exception ignored) {}
                RootHelper.Result r = RootHelper.startAuto(app);
                if (r.out.contains("already running")) res = "已在运行";
                else if (r.out.contains("SKIP:")) res = "已跳过（用户已停止）";
                else if (r.code == 2 || r.code == 3 || r.out.contains("ERR:")) res = "失败：" + r.oneLine();
                else if (r.ok()) res = "已启动";
                else res = "失败(" + r.code + ")：" + r.oneLine();
            } catch (Exception e) {
                res = "异常：" + e.getMessage();
            } finally {
                startInFlight.set(false);
            }
            if (!res.equals("已在运行")) {
                Prefs.setLastAutoStart(app, at, reason + " · " + res);
            }
        }, "clawbot-autostart");
        t.setDaemon(true);
        t.start();
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "ClawBot 守护", NotificationManager.IMPORTANCE_LOW);
                ch.setDescription("保持 ClawBot 桥接守护服务常驻（低优先级通知）");
                ch.setShowBadge(false);
                ch.enableLights(false);
                ch.enableVibration(false);
                if (nm != null) nm.createNotificationChannel(ch);
            } catch (Exception ignored) {}
        }
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, flags);
        String text = Prefs.autoStart(this)
                ? "守护中 · 开机 / 解锁后自动拉起 ClawBot 桥接"
                : "守护中 · 自动启动已关闭";
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) b = new Notification.Builder(this, CHANNEL_ID);
        else b = new Notification.Builder(this);
        b.setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("ClawBot 独立版")
                .setContentText(text)
                .setContentIntent(pi)
                .setOngoing(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_SERVICE);
        return b.build();
    }

    @Override
    public void onDestroy() {
        running = false;
        if (handler != null) {
            handler.removeCallbacks(tick);
            handler = null;
        }
        if (unlockReceiver != null) {
            try { unregisterReceiver(unlockReceiver); } catch (Exception ignored) {}
            unlockReceiver = null;
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}