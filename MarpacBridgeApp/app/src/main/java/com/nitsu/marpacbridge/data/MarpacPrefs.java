package com.nitsu.marpacbridge.data;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.LocaleListCompat;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

/**
 * Persistent preferences wrapper preserving backward compatibility with MarpacBridgePrefs keys.
 */
public class MarpacPrefs {

    public static final String PREF_NAME = "MarpacBridgePrefs";
    public static final String DEFAULT_MAC = "00:22:A3:05:49:33";
    public static final String UNIT_NOT_QUERIED = "Not Queried";

    public static final int THEME_DARK = 0;
    public static final int THEME_LIGHT = 1;
    public static final int THEME_SYSTEM = 2;

    public static final String LANG_SYSTEM = "";
    public static final String LANG_EN = "en";
    public static final String LANG_ES = "es";

    private static final String KEY_MAC = "mac_address";
    private static final String KEY_UNIT = "unit_number";
    private static final String KEY_POWER = "last_power_state";
    private static final String KEY_VOLUME = "last_volume";
    private static final String KEY_SCHEDULES = "schedules_json";
    private static final String KEY_DEVICE_NAME = "device_name";
    private static final String KEY_THEME_MODE = "theme_mode";
    private static final String KEY_LANGUAGE_TAG = "language_tag";
    private static final String KEY_LAST_UPDATE = "last_update_str";
    private static final String KEY_TIMER_END_MS = "timer_end_ms";
    private static final String KEY_TIMER_ACTION = "timer_action";
    private static final String KEY_TIMER_CUSTOM_MINS = "timer_custom_minutes";
    private static final String KEY_TIMER_PRESETS_LIST = "timer_presets_list";
    private static final String KEY_TIMER_PRESET_1 = "timer_preset_1";
    private static final String KEY_TIMER_PRESET_2 = "timer_preset_2";
    private static final String KEY_TIMER_PRESET_3 = "timer_preset_3";
    private static final String KEY_CONFIRMED_POWER = "confirmed_power_state";
    private static final String KEY_CONFIRMED_VOLUME = "confirmed_volume";
    private static final String KEY_CMD_STATUS = "cmd_status";
    private static final String KEY_CMD_ERROR_REASON = "cmd_error_reason";
    private static final String KEY_CMD_STATUS_TS = "cmd_status_ts";

    public static final String CMD_IDLE = "";
    public static final String CMD_PROGRESS = "PROGRESS";
    public static final String CMD_OK = "OK";
    public static final String CMD_ERROR = "ERROR";

    private final SharedPreferences prefs;

    public MarpacPrefs(Context context) {
        this.prefs = context.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public String getMacAddress() {
        return prefs.getString(KEY_MAC, DEFAULT_MAC);
    }

    public void setMacAddress(String mac) {
        String clean = mac == null ? "" : mac.trim().toUpperCase();
        prefs.edit().putString(KEY_MAC, clean).apply();
    }

    public boolean isMacValid() {
        String mac = getMacAddress();
        return !TextUtils.isEmpty(mac) && !"AA:BB:CC:DD:EE:FF".equalsIgnoreCase(mac);
    }

    public String getUnitNumber() {
        return prefs.getString(KEY_UNIT, UNIT_NOT_QUERIED);
    }

    public void setUnitNumber(String unitNumber) {
        prefs.edit().putString(KEY_UNIT, TextUtils.isEmpty(unitNumber) ? UNIT_NOT_QUERIED : unitNumber.trim()).apply();
    }

    public void clearUnitNumber() {
        prefs.edit().remove(KEY_UNIT).apply();
    }

    public boolean isUnitQueried() {
        String unit = getUnitNumber();
        return !TextUtils.isEmpty(unit)
                && !UNIT_NOT_QUERIED.equals(unit)
                && !"0000".equals(unit);
    }

    public boolean isPowerOn() {
        return prefs.getInt(KEY_POWER, 0) == 1;
    }

    public int getPowerStateInt() {
        return prefs.getInt(KEY_POWER, 0);
    }

    public void setPowerState(boolean on) {
        prefs.edit().putInt(KEY_POWER, on ? 1 : 0).apply();
    }

    public int getVolume() {
        return clampVolume(prefs.getInt(KEY_VOLUME, 5));
    }

    public void setVolume(int level) {
        prefs.edit().putInt(KEY_VOLUME, clampVolume(level)).apply();
    }

    public static int clampVolume(int level) {
        return Math.max(1, Math.min(10, level));
    }

    public String getSchedulesJson() {
        return prefs.getString(KEY_SCHEDULES, "[]");
    }

    public void setSchedulesJson(String json) {
        prefs.edit().putString(KEY_SCHEDULES, TextUtils.isEmpty(json) ? "[]" : json).apply();
    }

    public String getDeviceName() {
        String name = prefs.getString(KEY_DEVICE_NAME, "");
        return TextUtils.isEmpty(name) ? "Yogasleep Dohm" : name;
    }

    public void setDeviceName(String name) {
        String clean = name == null ? "" : name.trim();
        prefs.edit().putString(KEY_DEVICE_NAME, TextUtils.isEmpty(clean) ? "Yogasleep Dohm" : clean).apply();
    }

    public int getThemeMode() {
        return prefs.getInt(KEY_THEME_MODE, THEME_DARK);
    }

    public void setThemeMode(int mode) {
        prefs.edit().putInt(KEY_THEME_MODE, mode).commit();
        applyTheme(mode);
    }

    public static void applyTheme(int mode) {
        if (mode == THEME_LIGHT) {
            AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);
        } else if (mode == THEME_SYSTEM) {
            AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
        } else {
            AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES);
        }
    }

    public String getLanguageTag() {
        return prefs.getString(KEY_LANGUAGE_TAG, LANG_SYSTEM);
    }

    public void setLanguageTag(String tag) {
        String normalized = normalizeLanguageTag(tag);
        prefs.edit().putString(KEY_LANGUAGE_TAG, normalized).commit();
        applyLanguage(normalized);
    }

    public static String normalizeLanguageTag(String tag) {
        if (LANG_EN.equalsIgnoreCase(tag)) return LANG_EN;
        if (LANG_ES.equalsIgnoreCase(tag)) return LANG_ES;
        return LANG_SYSTEM;
    }

    public static void applyLanguage(String tag) {
        String normalized = normalizeLanguageTag(tag);
        LocaleListCompat desired = TextUtils.isEmpty(normalized)
                ? LocaleListCompat.getEmptyLocaleList()
                : LocaleListCompat.forLanguageTags(normalized);
        LocaleListCompat current = AppCompatDelegate.getApplicationLocales();
        if (!desired.toLanguageTags().equals(current.toLanguageTags())) {
            AppCompatDelegate.setApplicationLocales(desired);
        }
    }

    public String getLastUpdate() {
        return prefs.getString(KEY_LAST_UPDATE, "");
    }

    public String touchLastUpdate() {
        String now = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"));
        prefs.edit().putString(KEY_LAST_UPDATE, now).apply();
        return now;
    }

    public long getTimerEndAtMs() {
        return prefs.getLong(KEY_TIMER_END_MS, 0L);
    }

    public boolean isTimerActive() {
        return getTimerEndAtMs() > System.currentTimeMillis();
    }

    public String getTimerAction() {
        String act = prefs.getString(KEY_TIMER_ACTION, "");
        return "on".equalsIgnoreCase(act) ? "on" : "off";
    }

    public void setTimer(long endAtMs, String action) {
        String normAction = "on".equalsIgnoreCase(action) ? "on" : "off";
        prefs.edit()
                .putLong(KEY_TIMER_END_MS, Math.max(0L, endAtMs))
                .putString(KEY_TIMER_ACTION, normAction)
                .commit();
    }

    public void clearTimer() {
        prefs.edit()
                .putLong(KEY_TIMER_END_MS, 0L)
                .putString(KEY_TIMER_ACTION, "")
                .commit();
    }

    public static int clampTimerMinutes(int minutes) {
        return Math.max(1, Math.min(1440, minutes));
    }

    public int getTimerCustomMinutes() {
        return clampTimerMinutes(prefs.getInt(KEY_TIMER_CUSTOM_MINS, 45));
    }

    public void setTimerCustomMinutes(int minutes) {
        prefs.edit().putInt(KEY_TIMER_CUSTOM_MINS, clampTimerMinutes(minutes)).commit();
    }

    public int[] getTimerPresets() {
        if (prefs.contains(KEY_TIMER_PRESETS_LIST)) {
            String raw = prefs.getString(KEY_TIMER_PRESETS_LIST, "");
            if (TextUtils.isEmpty(raw)) {
                return new int[0];
            }
            String[] parts = raw.split(",");
            java.util.List<Integer> list = new java.util.ArrayList<>();
            for (String part : parts) {
                try {
                    int v = Integer.parseInt(part.trim());
                    if (v >= 1 && v <= 1440) {
                        list.add(v);
                    }
                } catch (Exception ignored) {
                }
            }
            int[] out = new int[list.size()];
            for (int i = 0; i < list.size(); i++) {
                out[i] = list.get(i);
            }
            return out;
        }
        return new int[]{
                clampTimerMinutes(prefs.getInt(KEY_TIMER_PRESET_1, 30)),
                clampTimerMinutes(prefs.getInt(KEY_TIMER_PRESET_2, 60)),
                clampTimerMinutes(prefs.getInt(KEY_TIMER_PRESET_3, 90))
        };
    }

    public void setTimerPresets(int[] presets) {
        if (presets == null || presets.length == 0) {
            prefs.edit().putString(KEY_TIMER_PRESETS_LIST, "").commit();
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (int p : presets) {
            int clamped = clampTimerMinutes(p);
            if (sb.length() > 0) sb.append(",");
            sb.append(clamped);
        }
        prefs.edit().putString(KEY_TIMER_PRESETS_LIST, sb.toString()).commit();
    }

    public int getConfirmedPowerStateInt() {
        return prefs.contains(KEY_CONFIRMED_POWER)
                ? prefs.getInt(KEY_CONFIRMED_POWER, 0)
                : getPowerStateInt();
    }

    public int getConfirmedVolume() {
        return prefs.contains(KEY_CONFIRMED_VOLUME)
                ? clampVolume(prefs.getInt(KEY_CONFIRMED_VOLUME, 5))
                : getVolume();
    }

    /**
     * Snapshots the last confirmed hardware state (if not already recorded) and marks a BLE command in flight.
     */
    public void beginBleCommand() {
        SharedPreferences.Editor ed = prefs.edit();
        if (!prefs.contains(KEY_CONFIRMED_POWER)) {
            ed.putInt(KEY_CONFIRMED_POWER, getPowerStateInt());
        }
        if (!prefs.contains(KEY_CONFIRMED_VOLUME)) {
            ed.putInt(KEY_CONFIRMED_VOLUME, getVolume());
        }
        ed.putString(KEY_CMD_STATUS, CMD_PROGRESS);
        ed.putString(KEY_CMD_ERROR_REASON, "");
        ed.putLong(KEY_CMD_STATUS_TS, System.currentTimeMillis());
        ed.commit();
    }

    /**
     * Promotes the current optimistic state to confirmed after GATT Write Response succeeds.
     */
    public void confirmBleCommandSuccess() {
        prefs.edit()
                .putInt(KEY_CONFIRMED_POWER, getPowerStateInt())
                .putInt(KEY_CONFIRMED_VOLUME, getVolume())
                .putString(KEY_CMD_STATUS, CMD_OK)
                .putString(KEY_CMD_ERROR_REASON, "")
                .putLong(KEY_CMD_STATUS_TS, System.currentTimeMillis())
                .commit();
    }

    /**
     * Restores the last confirmed power and volume if a BLE command fails, and records the failure reason.
     */
    public boolean rollbackBleCommandFailure(String reason) {
        int confirmedPower = getConfirmedPowerStateInt();
        int confirmedVol = getConfirmedVolume();
        boolean changed = (getPowerStateInt() != confirmedPower) || (getVolume() != confirmedVol);
        prefs.edit()
                .putInt(KEY_POWER, confirmedPower)
                .putInt(KEY_VOLUME, confirmedVol)
                .putInt(KEY_CONFIRMED_POWER, confirmedPower)
                .putInt(KEY_CONFIRMED_VOLUME, confirmedVol)
                .putString(KEY_CMD_STATUS, CMD_ERROR)
                .putString(KEY_CMD_ERROR_REASON, reason == null ? "ble_fail" : reason)
                .putLong(KEY_CMD_STATUS_TS, System.currentTimeMillis())
                .commit();
        return changed;
    }

    public void clearCmdStatus() {
        prefs.edit()
                .putString(KEY_CMD_STATUS, CMD_IDLE)
                .putString(KEY_CMD_ERROR_REASON, "")
                .putLong(KEY_CMD_STATUS_TS, System.currentTimeMillis())
                .commit();
    }

    public String getCmdStatus() {
        return prefs.getString(KEY_CMD_STATUS, CMD_IDLE);
    }

    public String getCmdErrorReason() {
        return prefs.getString(KEY_CMD_ERROR_REASON, "");
    }

    public long getCmdStatusTs() {
        return prefs.getLong(KEY_CMD_STATUS_TS, 0L);
    }
}
