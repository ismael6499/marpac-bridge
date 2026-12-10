package com.nitsu.marpacbridge.shortcut;

import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

import androidx.annotation.DrawableRes;
import androidx.annotation.StringRes;
import androidx.core.content.pm.ShortcutInfoCompat;
import androidx.core.content.pm.ShortcutManagerCompat;
import androidx.core.graphics.drawable.IconCompat;

import com.nitsu.marpacbridge.R;
import com.nitsu.marpacbridge.data.MarpacPrefs;
import com.nitsu.marpacbridge.engine.MarpacCommandDispatcher;

import java.util.ArrayList;
import java.util.List;

/**
 * Creates dynamic launcher shortcuts (long-press app icon) and pins 1x1 Home Screen
 * shortcut buttons for toggling or adjusting the noise machine.
 */
public final class ShortcutHelper {

    public static final class ShortcutPreset {
        public final String key;
        public final @StringRes int titleRes;
        public final String command;
        public final String value;
        public final @DrawableRes int iconRes;

        public ShortcutPreset(String key, @StringRes int titleRes, String command, String value, @DrawableRes int iconRes) {
            this.key = key;
            this.titleRes = titleRes;
            this.command = command;
            this.value = value;
            this.iconRes = iconRes;
        }
    }

    private ShortcutHelper() {
    }

    public static List<ShortcutPreset> getAvailablePresets() {
        List<ShortcutPreset> list = new ArrayList<>();
        list.add(new ShortcutPreset("power_toggle", R.string.sc_power_toggle, MarpacCommandDispatcher.CMD_POWER_TOGGLE, "", R.drawable.ic_shortcut_power));
        list.add(new ShortcutPreset("power_on", R.string.sc_power_on, MarpacCommandDispatcher.CMD_POWER_ON, "", R.drawable.ic_shortcut_on));
        list.add(new ShortcutPreset("power_off", R.string.sc_power_off, MarpacCommandDispatcher.CMD_POWER_OFF, "", R.drawable.ic_shortcut_off));
        list.add(new ShortcutPreset("vol_up", R.string.sc_vol_up, MarpacCommandDispatcher.CMD_VOLUME_UP, "", R.drawable.ic_shortcut_vol_up));
        list.add(new ShortcutPreset("vol_down", R.string.sc_vol_down, MarpacCommandDispatcher.CMD_VOLUME_DOWN, "", R.drawable.ic_shortcut_vol_down));
        list.add(new ShortcutPreset("vol_1", R.string.sc_vol_1, MarpacCommandDispatcher.CMD_VOLUME, "1", R.drawable.ic_shortcut_speed));
        list.add(new ShortcutPreset("vol_2", R.string.sc_vol_2, MarpacCommandDispatcher.CMD_VOLUME, "2", R.drawable.ic_shortcut_speed));
        list.add(new ShortcutPreset("vol_3", R.string.sc_vol_3, MarpacCommandDispatcher.CMD_VOLUME, "3", R.drawable.ic_shortcut_speed));
        list.add(new ShortcutPreset("vol_4", R.string.sc_vol_4, MarpacCommandDispatcher.CMD_VOLUME, "4", R.drawable.ic_shortcut_speed));
        list.add(new ShortcutPreset("vol_5", R.string.sc_vol_5, MarpacCommandDispatcher.CMD_VOLUME, "5", R.drawable.ic_shortcut_speed));
        list.add(new ShortcutPreset("vol_6", R.string.sc_vol_6, MarpacCommandDispatcher.CMD_VOLUME, "6", R.drawable.ic_shortcut_speed));
        list.add(new ShortcutPreset("vol_7", R.string.sc_vol_7, MarpacCommandDispatcher.CMD_VOLUME, "7", R.drawable.ic_shortcut_speed));
        list.add(new ShortcutPreset("vol_8", R.string.sc_vol_8, MarpacCommandDispatcher.CMD_VOLUME, "8", R.drawable.ic_shortcut_speed));
        list.add(new ShortcutPreset("vol_9", R.string.sc_vol_9, MarpacCommandDispatcher.CMD_VOLUME, "9", R.drawable.ic_shortcut_speed));
        list.add(new ShortcutPreset("vol_10", R.string.sc_vol_10, MarpacCommandDispatcher.CMD_VOLUME, "10", R.drawable.ic_shortcut_speed));
        list.add(new ShortcutPreset("sync_time", R.string.sc_sync_time, MarpacCommandDispatcher.CMD_SYNC_TIME, "", R.drawable.ic_shortcut_clock));
        list.add(new ShortcutPreset("timer_30_off", R.string.sc_timer_30_off, MarpacCommandDispatcher.CMD_TIMER_SET, "off:30", R.drawable.ic_shortcut_timer));
        list.add(new ShortcutPreset("timer_60_off", R.string.sc_timer_60_off, MarpacCommandDispatcher.CMD_TIMER_SET, "off:60", R.drawable.ic_shortcut_timer));
        list.add(new ShortcutPreset("timer_90_off", R.string.sc_timer_90_off, MarpacCommandDispatcher.CMD_TIMER_SET, "off:90", R.drawable.ic_shortcut_timer));
        list.add(new ShortcutPreset("timer_cancel", R.string.sc_timer_cancel, MarpacCommandDispatcher.CMD_TIMER_CANCEL, "", R.drawable.ic_shortcut_off));
        return list;
    }

    public static void updateDynamicShortcuts(Context context) {
        try {
            List<ShortcutInfoCompat> list = new ArrayList<>();
            List<ShortcutPreset> all = getAvailablePresets();
            int count = Math.min(4, all.size());
            for (int i = 0; i < count; i++) {
                list.add(buildShortcutInfo(context, all.get(i), true, false));
            }
            ShortcutManagerCompat.setDynamicShortcuts(context, list);
        } catch (Exception ignored) {
        }
    }

    public static void pinShortcut(Context context, ShortcutPreset preset, boolean openApp) {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) {
            Toast.makeText(context, R.string.shortcut_not_supported, Toast.LENGTH_SHORT).show();
            return;
        }
        ShortcutInfoCompat info = buildShortcutInfo(context, preset, false, openApp);
        boolean requested = ShortcutManagerCompat.requestPinShortcut(context, info, null);
        if (requested) {
            Toast.makeText(context, R.string.shortcut_pin_requested, Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(context, R.string.shortcut_not_supported, Toast.LENGTH_SHORT).show();
        }
    }

    private static ShortcutInfoCompat buildShortcutInfo(
            Context context, ShortcutPreset preset, boolean dynamic, boolean openApp) {
        String actionLabel = context.getString(preset.titleRes);
        MarpacPrefs prefs = new MarpacPrefs(context);
        String deviceName = prefs.getDeviceName();
        String shortLabel = dynamic ? actionLabel : (deviceName + ": " + actionLabel);
        String id = "mp_" + preset.key + (openApp ? "_open" : "");

        Intent launch = new Intent(context, ShortcutActionActivity.class);
        launch.setAction(Intent.ACTION_VIEW);
        launch.putExtra(MarpacCommandDispatcher.EXTRA_COMMAND, preset.command);
        launch.putExtra(MarpacCommandDispatcher.EXTRA_VALUE, preset.value);
        launch.putExtra(ShortcutActionActivity.EXTRA_OPEN_APP, openApp);
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);

        return new ShortcutInfoCompat.Builder(context, id)
                .setShortLabel(actionLabel)
                .setLongLabel(shortLabel)
                .setIcon(IconCompat.createWithResource(context, preset.iconRes))
                .setIntent(launch)
                .build();
    }
}
