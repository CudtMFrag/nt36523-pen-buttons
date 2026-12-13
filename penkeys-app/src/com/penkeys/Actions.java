package com.penkeys;

import android.content.Context;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 可映射的动作集合。每个动作对应一条通过 root 执行的 shell 命令。 */
public class Actions {

    public static class Action {
        public final String id;
        public final int nameRes;
        public final String cmd;

        Action(String id, int nameRes, String cmd) {
            this.id = id;
            this.nameRes = nameRes;
            this.cmd = cmd;
        }
    }

    public static final List<Action> ALL = new ArrayList<>();
    public static final Map<String, Action> BY_ID = new LinkedHashMap<>();

    private static void add(String id, int nameRes, String cmd) {
        Action a = new Action(id, nameRes, cmd);
        ALL.add(a);
        BY_ID.put(id, a);
    }

    static {
        add("none", R.string.action_none, null);
        add("keep", R.string.action_keep, null);

        add("undo", R.string.action_undo, "input keycombination KEYCODE_CTRL_LEFT KEYCODE_Z");
        add("redo", R.string.action_redo, "input keycombination KEYCODE_CTRL_LEFT KEYCODE_Y");
        add("copy", R.string.action_copy, "input keycombination KEYCODE_CTRL_LEFT KEYCODE_C");
        add("cut", R.string.action_cut, "input keycombination KEYCODE_CTRL_LEFT KEYCODE_X");
        add("paste", R.string.action_paste, "input keycombination KEYCODE_CTRL_LEFT KEYCODE_V");
        add("selectall", R.string.action_selectall, "input keycombination KEYCODE_CTRL_LEFT KEYCODE_A");
        add("save", R.string.action_save, "input keycombination KEYCODE_CTRL_LEFT KEYCODE_S");

        add("screenshot", R.string.action_screenshot, "input keyevent 120");
        add("back", R.string.action_back, "input keyevent 4");
        add("home", R.string.action_home, "input keyevent 3");
        add("recents", R.string.action_recents, "input keyevent 187");
        add("notifications", R.string.action_notifications, "input keyevent 83");
        add("page_down", R.string.action_page_down, "input keyevent 93");
        add("page_up", R.string.action_page_up, "input keyevent 92");

        add("vol_up", R.string.action_vol_up, "input keyevent 24");
        add("vol_down", R.string.action_vol_down, "input keyevent 25");
        add("mute", R.string.action_mute, "input keyevent 164");

        add("play_pause", R.string.action_play_pause, "input keyevent 85");
        add("next", R.string.action_next, "input keyevent 87");
        add("prev", R.string.action_prev, "input keyevent 88");

        add("wake", R.string.action_wake, "input keyevent 224");
        add("sleep", R.string.action_sleep, "input keyevent 223");

        add("custom", R.string.action_custom, "CUSTOM");
    }

    public static String[] names(Context c) {
        String[] n = new String[ALL.size()];
        for (int i = 0; i < ALL.size(); i++) n[i] = c.getString(ALL.get(i).nameRes);
        return n;
    }

    public static String name(Context c, String id) {
        return c.getString(get(id).nameRes);
    }

    public static Action get(String id) {
        Action a = BY_ID.get(id);
        return a != null ? a : BY_ID.get("none");
    }

    public static int indexOf(String id) {
        for (int i = 0; i < ALL.size(); i++) {
            if (ALL.get(i).id.equals(id)) return i;
        }
        return 0;
    }

    /** 预设方案：{名称资源, b1短按, b1长按, b1双击, b2短按, b2长按, b2双击} */
    public static final Object[][] PROFILES = {
            {R.string.profile_notes, "undo", "redo", "none", "screenshot", "none", "none"},
            {R.string.profile_draw, "keep", "keep", "none", "undo", "redo", "none"},
            {R.string.profile_read, "page_down", "screenshot", "none", "page_up", "play_pause", "none"},
            {R.string.profile_present, "page_down", "play_pause", "none", "page_up", "screenshot", "none"},
            {R.string.profile_off, "none", "none", "none", "none", "none", "none"},
    };

    public static String[] profileNames(Context c) {
        String[] n = new String[PROFILES.length];
        for (int i = 0; i < PROFILES.length; i++) n[i] = c.getString((Integer) PROFILES[i][0]);
        return n;
    }

    public static String profileName(Context c, int pos) {
        return c.getString((Integer) PROFILES[pos][0]);
    }
}
