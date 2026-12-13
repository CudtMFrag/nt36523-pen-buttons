package com.penkeys;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;

import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 监听手写笔节点的原始 input_event，识别短按 / 长按 / 双击，
 * 然后通过 root shell 注入映射后的动作。
 */
public class PenKeyService extends Service {

    public static final String PREFS = "penkeys";
    public static final String ACTION_LOG = "com.penkeys.LOG";

    public static volatile boolean running = false;
    public static volatile String lastAction = "";
    public static volatile String statusText = "未启动";
    public static final List<String> logs = Collections.synchronizedList(new ArrayList<String>());

    private static final String CHANNEL = "penkeys";
    private static final int NOTIF_ID = 1001;
    private static final int BTN_STYLUS = 331;
    private static final int BTN_STYLUS2 = 332;
    private static final int EV_KEY = 1;

    private volatile boolean stop = false;
    private Thread reader;
    private volatile Process readerProc;
    private Shell shell;
    private HandlerThread ht;
    private Handler h;
    private SharedPreferences sp;

    private static class Btn {
        boolean longFired;
        boolean waitSecond;
        boolean secondTap;
        Runnable longR;
        Runnable shortR;
    }

    private final Btn b1 = new Btn();
    private final Btn b2 = new Btn();
    private final Map<Integer, Btn> btnMap = new HashMap<Integer, Btn>();

    @Override
    public void onCreate() {
        super.onCreate();
        sp = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        btnMap.put(BTN_STYLUS, b1);
        btnMap.put(BTN_STYLUS2, b2);
        ht = new HandlerThread("penkeys-gesture");
        ht.start();
        h = new Handler(ht.getLooper());
        createChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(NOTIF_ID, buildNotif(getString(R.string.notif_text)));
        stop = false;
        if (reader == null || !reader.isAlive()) {
            startReader();
        }
        running = true;
        statusText = "运行中";
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        stop = true;
        running = false;
        statusText = "已停止";
        Process p = readerProc;
        if (p != null) {
            try {
                p.destroyForcibly(); // 必须杀掉子进程，否则会成为孤儿继续占用设备
            } catch (Exception ignored) {
            }
        }
        if (reader != null) reader.interrupt();
        if (shell != null) shell.close();
        if (ht != null) ht.quitSafely();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // ---------------------------------------------------------------- 事件读取

    private void startReader() {
        reader = new Thread(new Runnable() {
            @Override
            public void run() {
                String dev = sp.getString("dev", "/dev/input/event4");
                while (!stop) {
                    Process p = null;
                    try {
                        p = new ProcessBuilder("su", "-c", "cat " + dev).start();
                        readerProc = p;
                        InputStream in = p.getInputStream();
                        // arm64: struct input_event = 24 字节
                        byte[] buf = new byte[24];
                        int n = 0;
                        while (!stop) {
                            int b = in.read();
                            if (b < 0) break;
                            buf[n++] = (byte) b;
                            if (n == 24) {
                                n = 0;
                                onEvent(buf);
                            }
                        }
                    } catch (Exception e) {
                        if (!stop) log(getString(R.string.log_read_fail, e.getMessage()));
                    } finally {
                        readerProc = null;
                        if (p != null) {
                            try {
                                p.destroyForcibly();
                            } catch (Exception ignored) {
                            }
                        }
                    }
                    if (!stop) {
                        try {
                            Thread.sleep(1500);
                        } catch (InterruptedException e) {
                            return;
                        }
                    }
                }
            }
        });
        reader.setDaemon(true);
        reader.start();
    }

    private void onEvent(byte[] buf) {
        int type = (buf[16] & 0xff) | ((buf[17] & 0xff) << 8);
        int code = (buf[18] & 0xff) | ((buf[19] & 0xff) << 8);
        int value = (buf[20] & 0xff) | ((buf[21] & 0xff) << 8)
                | ((buf[22] & 0xff) << 16) | ((buf[23] & 0xff) << 24);
        if (type != EV_KEY) return;
        final Btn b = btnMap.get(code);
        if (b == null) return;
        final int which = (code == BTN_STYLUS) ? 1 : 2;
        if (value == 1) onDown(which, b);
        else if (value == 0) onUp(which, b);
    }

    // ---------------------------------------------------------------- 手势识别

    private void onDown(final int which, final Btn b) {
        h.post(new Runnable() {
            @Override
            public void run() {
                if (b.waitSecond) {
                    // 间隔内第二次按下 → 双击
                    if (b.shortR != null) h.removeCallbacks(b.shortR);
                    b.waitSecond = false;
                    b.secondTap = true;
                    fire(which, "double");
                } else {
                    b.longFired = false;
                    b.secondTap = false;
                    if (b.longR != null) h.removeCallbacks(b.longR);
                    final int whichF = which;
                    b.longR = new Runnable() {
                        @Override
                        public void run() {
                            b.longFired = true;
                            fire(whichF, "long");
                        }
                    };
                    h.postDelayed(b.longR, longMs());
                }
            }
        });
    }

    private void onUp(final int which, final Btn b) {
        h.post(new Runnable() {
            @Override
            public void run() {
                if (b.longR != null) h.removeCallbacks(b.longR);
                if (b.longFired) {
                    b.longFired = false;
                    return;
                }
                if (b.secondTap) {
                    b.secondTap = false;
                    return;
                }
                if (!"none".equals(actionId(which, "double"))) {
                    // 需要等待可能的第二次按下
                    b.waitSecond = true;
                    final int whichF = which;
                    if (b.shortR != null) h.removeCallbacks(b.shortR);
                    b.shortR = new Runnable() {
                        @Override
                        public void run() {
                            if (b.waitSecond) {
                                b.waitSecond = false;
                                fire(whichF, "short");
                            }
                        }
                    };
                    h.postDelayed(b.shortR, doubleMs());
                } else {
                    fire(which, "short");
                }
            }
        });
    }

    private void fire(int which, String kind) {
        String id = actionId(which, kind);
        if ("none".equals(id)) return;
        Actions.Action a = Actions.get(id);
        String label = getString(R.string.log_fire, which, kindName(kind), getString(a.nameRes));
        log(label);
        if ("keep".equals(id)) return;
        String cmd = a.cmd;
        if ("custom".equals(id)) {
            cmd = sp.getString("custom_cmd", "");
        }
        if (cmd == null || cmd.trim().isEmpty()) return;
        exec(cmd.trim());
    }

    private void exec(String cmd) {
        try {
            if (shell == null || !shell.alive()) {
                if (shell != null) shell.close();
                shell = new Shell();
            }
            shell.exec(cmd);
        } catch (Exception e) {
            log(getString(R.string.log_exec_fail, e.getMessage()));
        }
    }

    // ---------------------------------------------------------------- 配置读取

    private String actionId(int which, String kind) {
        return sp.getString("b" + which + "_" + kind, "none");
    }

    private int longMs() {
        return sp.getInt("long_ms", 600);
    }

    private int doubleMs() {
        return sp.getInt("double_ms", 280);
    }

    private String kindName(String kind) {
        if ("short".equals(kind)) return getString(R.string.kind_short);
        if ("long".equals(kind)) return getString(R.string.kind_long);
        return getString(R.string.kind_double);
    }

    // ---------------------------------------------------------------- 日志与通知

    public static void log(String msg) {
        String ts = new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(new Date());
        String line = ts + "  " + msg;
        synchronized (logs) {
            logs.add(line);
            while (logs.size() > 60) logs.remove(0);
        }
        lastAction = line;
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null && nm.getNotificationChannel(CHANNEL) == null) {
                NotificationChannel c = new NotificationChannel(
                        CHANNEL, getString(R.string.channel_name), NotificationManager.IMPORTANCE_LOW);
                c.setShowBadge(false);
                nm.createNotificationChannel(c);
            }
        }
    }

    private Notification buildNotif(String text) {
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            b = new Notification.Builder(this, CHANNEL);
        } else {
            b = new Notification.Builder(this);
        }
        b.setContentTitle(getString(R.string.notif_title));
        b.setContentText(text);
        b.setSmallIcon(android.R.drawable.ic_menu_edit);
        b.setOngoing(true);
        return b.build();
    }
}
