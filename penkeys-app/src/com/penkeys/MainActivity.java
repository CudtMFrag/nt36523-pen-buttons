package com.penkeys;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {

    private static final String[] KEYS = {
            "b1_short", "b1_long", "b1_double",
            "b2_short", "b2_long", "b2_double"
    };

    private SharedPreferences sp;
    private TextView statusTv;
    private TextView logTv;
    private Switch sw;
    private EditText etLong, etDouble, etDev, etCustom;
    private final Spinner[] spins = new Spinner[6];
    private Spinner profileSpin;
    private final Handler ui = new Handler();
    private boolean suppress = false;
    private boolean profileFirst = true;
    private volatile boolean rootOk = false;
    private volatile String rootMsg;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        rootMsg = getString(R.string.root_checking);
        sp = getSharedPreferences(PenKeyService.PREFS, Context.MODE_PRIVATE);
        setContentView(buildUi());
        checkRoot();
        if (sp.getBoolean("enabled", false)) {
            startService(); // 上次已启用则自动恢复服务
        }
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        ui.post(refresh);
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(refresh);
    }

    // ------------------------------------------------------------------ UI 构建

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private TextView tv(String s, float size, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        if (bold) t.setTypeface(null, Typeface.BOLD);
        return t;
    }

    private LinearLayout card(String title) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        box.setLayoutParams(lp);
        box.setBackgroundResource(android.R.drawable.dialog_holo_light_frame);
        TextView t = tv(title, 16f, true);
        t.setPadding(0, 0, 0, dp(8));
        box.addView(t);
        return box;
    }

    private LinearLayout row(String label, View content) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(4), 0, dp(4));
        TextView l = tv(label, 14f, false);
        l.setLayoutParams(new LinearLayout.LayoutParams(dp(84),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        r.addView(l);
        content.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        r.addView(content);
        return r;
    }

    private Spinner actionSpinner(final String key) {
        final Spinner s = new Spinner(this);
        ArrayAdapter<String> ad = new ArrayAdapter<String>(
                this, android.R.layout.simple_spinner_item, Actions.names(this));
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        s.setAdapter(ad);
        s.setSelection(Actions.indexOf(sp.getString(key, "none")));
        s.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                if (suppress) return;
                String id2 = Actions.ALL.get(pos).id;
                sp.edit().putString(key, id2).apply();
                PenKeyService.log(getString(R.string.log_set, key, getString(Actions.ALL.get(pos).nameRes)));
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
        return s;
    }

    private EditText field(final String key, String def, boolean numeric) {
        final EditText e = new EditText(this);
        if (numeric) {
            // 数值型配置用 getInt 读取，否则会 ClassCastException
            int fallback;
            try {
                fallback = Integer.parseInt(def);
            } catch (NumberFormatException ex) {
                fallback = 0;
            }
            e.setText(String.valueOf(sp.getInt(key, fallback)));
        } else {
            e.setText(sp.getString(key, def));
        }
        e.setSingleLine(true);
        if (numeric) e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                if (!hasFocus) saveField(key, e, numeric);
            }
        });
        return e;
    }

    private void saveField(String key, EditText e, boolean numeric) {
        String v = e.getText().toString().trim();
        if (numeric) {
            try {
                sp.edit().putInt(key, Integer.parseInt(v)).apply();
            } catch (NumberFormatException ex) {
                Toast.makeText(this, R.string.toast_number, Toast.LENGTH_SHORT).show();
            }
        } else {
            sp.edit().putString(key, v).apply();
        }
    }

    private View buildUi() {
        ScrollView sv = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(16), dp(16), dp(24));

        root.addView(tv(getString(R.string.ui_title), 22f, true));
        TextView sub = tv(getString(R.string.ui_subtitle), 13f, false);
        sub.setPadding(0, dp(4), 0, dp(12));
        root.addView(sub);

        statusTv = tv("", 14f, false);
        statusTv.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.bottomMargin = dp(12);
        statusTv.setLayoutParams(slp);
        statusTv.setBackgroundResource(android.R.drawable.edit_text);
        root.addView(statusTv);

        // 服务开关
        LinearLayout switchCard = card(getString(R.string.sec_service));
        sw = new Switch(this);
        sw.setText(getString(R.string.sw_enable));
        sw.setChecked(sp.getBoolean("enabled", false));
        sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton v, boolean on) {
                sp.edit().putBoolean("enabled", on).apply();
                if (on) startService();
                else stopService();
            }
        });
        switchCard.addView(sw);
        Button restart = new Button(this);
        restart.setText(getString(R.string.btn_restart));
        restart.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveAllFields();
                stopService();
                if (sp.getBoolean("enabled", false)) startService();
                Toast.makeText(MainActivity.this, R.string.toast_restarted, Toast.LENGTH_SHORT).show();
            }
        });
        switchCard.addView(restart);
        root.addView(switchCard);

        // 预设方案
        LinearLayout pc = card(getString(R.string.sec_profiles));
        profileSpin = new Spinner(this);
        ArrayAdapter<String> pad = new ArrayAdapter<String>(
                this, android.R.layout.simple_spinner_item, Actions.profileNames(this));
        pad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        profileSpin.setAdapter(pad);
        profileSpin.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                // 首次回调是初始化布局触发的，忽略，避免覆盖用户现有配置
                if (profileFirst) {
                    profileFirst = false;
                    return;
                }
                applyProfile(pos);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
        pc.addView(profileSpin);
        TextView pHint = tv(getString(R.string.profile_hint), 12f, false);
        pHint.setPadding(0, dp(6), 0, 0);
        pc.addView(pHint);
        root.addView(pc);

        // 侧键 1 / 侧键 2
        String[] labels = {getString(R.string.lbl_short), getString(R.string.lbl_long),
                getString(R.string.lbl_double)};
        for (int b = 1; b <= 2; b++) {
            LinearLayout c = card(getString(b == 1 ? R.string.sec_key1 : R.string.sec_key2));
            for (int k = 0; k < 3; k++) {
                int idx = (b - 1) * 3 + k;
                spins[idx] = actionSpinner(KEYS[idx]);
                c.addView(row(labels[k], spins[idx]));
            }
            root.addView(c);
        }

        // 高级设置
        LinearLayout adv = card(getString(R.string.sec_advanced));
        etLong = field("long_ms", "600", true);
        etDouble = field("double_ms", "280", true);
        etDev = field("dev", "/dev/input/event4", false);
        etCustom = field("custom_cmd", "", false);
        adv.addView(row(getString(R.string.lbl_long_ms), etLong));
        adv.addView(row(getString(R.string.lbl_double_ms), etDouble));
        adv.addView(row(getString(R.string.lbl_dev), etDev));
        adv.addView(row(getString(R.string.lbl_custom), etCustom));
        TextView hint = tv(getString(R.string.adv_hint), 12f, false);
        hint.setPadding(0, dp(6), 0, 0);
        adv.addView(hint);
        root.addView(adv);

        // 日志
        LinearLayout lc = card(getString(R.string.sec_log));
        logTv = tv(getString(R.string.log_empty), 12f, false);
        logTv.setTypeface(Typeface.MONOSPACE);
        lc.addView(logTv);
        Button clear = new Button(this);
        clear.setText(getString(R.string.btn_clear));
        clear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                PenKeyService.logs.clear();
            }
        });
        lc.addView(clear);
        root.addView(lc);

        TextView note = tv(getString(R.string.note), 12f, false);
        note.setPadding(dp(4), 0, dp(4), dp(8));
        root.addView(note);

        sv.addView(root);
        return sv;
    }

    private void reloadSpinners() {
        suppress = true;
        for (int i = 0; i < 6; i++) {
            if (spins[i] != null) {
                spins[i].setSelection(Actions.indexOf(sp.getString(KEYS[i], "none")));
            }
        }
        suppress = false;
    }

    private void applyProfile(int pos) {
        Object[] p = Actions.PROFILES[pos];
        SharedPreferences.Editor ed = sp.edit();
        for (int i = 0; i < 6; i++) ed.putString(KEYS[i], (String) p[i + 1]);
        ed.apply();
        reloadSpinners();
        String name = Actions.profileName(this, pos);
        PenKeyService.log(getString(R.string.log_profile, name));
        Toast.makeText(this, getString(R.string.toast_applied, name), Toast.LENGTH_SHORT).show();
    }

    private void saveAllFields() {
        if (etLong != null) saveField("long_ms", etLong, true);
        if (etDouble != null) saveField("double_ms", etDouble, true);
        if (etDev != null) saveField("dev", etDev, false);
        if (etCustom != null) saveField("custom_cmd", etCustom, false);
    }

    // ------------------------------------------------------------------ 服务控制

    private void startService() {
        Intent i = new Intent(this, PenKeyService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(i);
        } else {
            startService(i);
        }
    }

    private void stopService() {
        stopService(new Intent(this, PenKeyService.class));
    }

    // ------------------------------------------------------------------ 状态刷新

    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            StringBuilder sb = new StringBuilder();
            sb.append(getString(R.string.status_root, rootMsg)).append("\n");
            sb.append(getString(R.string.status_service,
                    getString(PenKeyService.running
                            ? R.string.service_running : R.string.service_stopped))).append("\n");
            sb.append(getString(R.string.status_device,
                    sp.getString("dev", "/dev/input/event4")));
            statusTv.setText(sb.toString());

            List<String> l;
            synchronized (PenKeyService.logs) {
                l = new ArrayList<String>(PenKeyService.logs);
            }
            if (l.isEmpty()) {
                logTv.setText(getString(R.string.log_empty));
            } else {
                StringBuilder lb = new StringBuilder();
                int from = Math.max(0, l.size() - 14);
                for (int i = from; i < l.size(); i++) lb.append(l.get(i)).append("\n");
                logTv.setText(lb.toString().trim());
            }
            ui.postDelayed(this, 1200);
        }
    };

    private void checkRoot() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Process p = new ProcessBuilder("su", "-c", "id").start();
                    BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
                    String line = r.readLine();
                    p.waitFor();
                    if (line != null && line.contains("uid=0")) {
                        rootOk = true;
                        rootMsg = getString(R.string.root_ok);
                    } else {
                        rootMsg = getString(R.string.root_denied);
                    }
                } catch (Exception e) {
                    rootMsg = getString(R.string.root_denied);
                }
            }
        }).start();
    }
}
