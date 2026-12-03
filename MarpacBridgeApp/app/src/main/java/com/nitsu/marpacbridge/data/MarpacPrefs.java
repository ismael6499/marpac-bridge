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
}
