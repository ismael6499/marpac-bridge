package com.nitsu.marpacbridge.engine;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.service.quicksettings.TileService;
import android.text.TextUtils;

import androidx.core.content.ContextCompat;

import com.nitsu.marpacbridge.BLEService;
import com.nitsu.marpacbridge.MarpacTileService;
import com.nitsu.marpacbridge.ScheduleAlarmReceiver;
import com.nitsu.marpacbridge.data.MarpacPrefs;
import com.nitsu.marpacbridge.wear.WearDataLayerManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

/**
 * Single command pipeline shared by Phone UI, Home Shortcuts, Quick Settings Tile,
 * Tasker/Broadcast API, Alarms, and Wear OS Companion.
 */
public final class MarpacCommandDispatcher {

    public static final String ACTION_CONTROL = "com.nitsu.marpacbridge.ACTION_CONTROL";
    public static final String ACTION_STATE_CHANGED = "com.nitsu.marpacbridge.ACTION_STATE_CHANGED";
    public static final String ACTION_STATE_RESPONSE = "com.nitsu.marpacbridge.ACTION_STATE_RESPONSE";

    public static final String EXTRA_COMMAND = "command";
    public static final String EXTRA_VALUE = "value";
    public static final String EXTRA_STATE = "state";
    public static final String EXTRA_LEVEL = "level";
    public static final String EXTRA_VOLUME = "volume";

    public static final String CMD_POWER_TOGGLE = "power_toggle";
    public static final String CMD_POWER_ON = "power_on";
    public static final String CMD_POWER_OFF = "power_off";
    public static final String CMD_POWER = "power";
    public static final String CMD_VOLUME = "volume";
    public static final String CMD_VOLUME_UP = "volume_up";
    public static final String CMD_VOLUME_DOWN = "volume_down";
    public static final String CMD_SYNC_TIME = "sync_time";
    public static final String CMD_SYNC_SCHEDULES = "sync_schedules";
    public static final String CMD_SCHEDULE_TOGGLE = "schedule_toggle";
    public static final String CMD_QUERY_INFO = "query_info";
    public static final String CMD_DISCONNECT = "disconnect";
    public static final String CMD_UNPAIR = "unpair";
    public static final String CMD_GET_STATE = "get_state";

    public static final int READY_OK = 0;
    public static final int READY_NO_BT = 1;
    public static final int READY_NO_PERMISSION = 2;
    public static final int READY_NO_MAC = 3;

    private MarpacCommandDispatcher() {
    }

    public static int checkReadiness(Context context) {
        MarpacPrefs prefs = new MarpacPrefs(context);
        if (!prefs.isMacValid()) {
            return READY_NO_MAC;
        }
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null || !adapter.isEnabled()) {
            return READY_NO_BT;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                && ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) {
            return READY_NO_PERMISSION;
        }
        return READY_OK;
    }

    public static synchronized void execute(Context context, String action, String value) {
        Context appCtx = context.getApplicationContext();
        MarpacPrefs prefs = new MarpacPrefs(appCtx);

        if (TextUtils.isEmpty(action)
                || CMD_GET_STATE.equalsIgnoreCase(action)
                || "get_volume".equalsIgnoreCase(action)
                || "query_state".equalsIgnoreCase(action)) {
            notifyStateChanged(appCtx, false);
            return;
        }

        String act = action.trim().toLowerCase(Locale.US);

        if (CMD_SCHEDULE_TOGGLE.equals(act)) {
            toggleSchedule(appCtx, prefs, value);
            return;
        }

        if ("toggle".equals(act) || CMD_POWER_TOGGLE.equals(act)) {
            boolean nextPower = !prefs.isPowerOn();
            prefs.setPowerState(nextPower);
            Integer optVol = parseOptionalVolume(value);
            if (optVol != null) {
                prefs.setVolume(optVol);
            }
            notifyStateChanged(appCtx, true);
            dispatchPowerToBle(appCtx, prefs, nextPower ? 1 : 0, optVol);
            return;
        }

        if (CMD_POWER_ON.equals(act)) {
            prefs.setPowerState(true);
            Integer optVol = parseOptionalVolume(value);
            if (optVol != null) {
                prefs.setVolume(optVol);
            }
            notifyStateChanged(appCtx, true);
            dispatchPowerToBle(appCtx, prefs, 1, optVol);
            return;
        }

        if (CMD_POWER_OFF.equals(act)) {
            prefs.setPowerState(false);
            notifyStateChanged(appCtx, true);
            dispatchPowerToBle(appCtx, prefs, 0, null);
            return;
        }

        if (CMD_POWER.equals(act)) {
            boolean nextPower = parsePowerArg(value, !prefs.isPowerOn());
            prefs.setPowerState(nextPower);
            notifyStateChanged(appCtx, true);
            dispatchPowerToBle(appCtx, prefs, nextPower ? 1 : 0, null);
            return;
        }

        if (CMD_VOLUME.equals(act) || "level".equals(act)) {
            int nextVol = MarpacPrefs.clampVolume(parseIntOrDefault(value, prefs.getVolume()));
            prefs.setVolume(nextVol);
            notifyStateChanged(appCtx, true);
            dispatchVolumeToBle(appCtx, prefs, nextVol);
            return;
        }

        if (CMD_VOLUME_UP.equals(act) || "vol_up".equals(act)) {
            int nextVol = MarpacPrefs.clampVolume(prefs.getVolume() + 1);
            prefs.setVolume(nextVol);
            notifyStateChanged(appCtx, true);
            dispatchVolumeToBle(appCtx, prefs, nextVol);
            return;
        }

        if (CMD_VOLUME_DOWN.equals(act) || "vol_down".equals(act)) {
            int nextVol = MarpacPrefs.clampVolume(prefs.getVolume() - 1);
            prefs.setVolume(nextVol);
            notifyStateChanged(appCtx, true);
            dispatchVolumeToBle(appCtx, prefs, nextVol);
            return;
        }

        if (CMD_SYNC_TIME.equals(act)) {
            startBleCommand(appCtx, prefs, "sync_time", null, null);
            return;
        }

        if (CMD_SYNC_SCHEDULES.equals(act)) {
            startBleCommand(appCtx, prefs, "sync_schedules", null, null);
            return;
        }

        if (CMD_QUERY_INFO.equals(act)) {
            startBleCommand(appCtx, prefs, "query_info", null, null);
            return;
        }

        if (CMD_DISCONNECT.equals(act)) {
            startBleCommand(appCtx, prefs, "disconnect", null, null);
            return;
        }

        if (CMD_UNPAIR.equals(act)) {
            startBleCommand(appCtx, prefs, "unpair", null, null);
            prefs.clearUnitNumber();
            notifyStateChanged(appCtx, true);
        }
    }

    private static void toggleSchedule(Context appCtx, MarpacPrefs prefs, String rawId) {
        int targetId;
        try {
            targetId = Integer.parseInt(rawId.trim());
        } catch (Exception e) {
            return;
        }

        try {
            JSONArray arr = new JSONArray(prefs.getSchedulesJson());
            boolean found = false;
            boolean hasHardwareChange = false;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                if (o.optInt("id", -1) == targetId) {
                    boolean nextEnabled = !o.optBoolean("enabled", true);
                    o.put("enabled", nextEnabled);
                    arr.put(i, o);
                    found = true;

                    String type = o.optString("type", "hardware");
                    if ("local".equals(type)) {
                        boolean onEnabled = o.optBoolean("on_enabled", true);
                        int onHour = o.optInt("on_hour", 22);
                        int onMin = o.optInt("on_minute", 0);
                        boolean offEnabled = o.optBoolean("off_enabled", true);
                        int offHour = o.optInt("off_hour", 7);
                        int offMin = o.optInt("off_minute", 0);
                        if (nextEnabled) {
                            if (onEnabled) ScheduleAlarmReceiver.scheduleAlarm(appCtx, targetId * 10, onHour, onMin);
                            if (offEnabled) ScheduleAlarmReceiver.scheduleAlarm(appCtx, targetId * 10 + 1, offHour, offMin);
                        } else {
                            ScheduleAlarmReceiver.cancelAlarm(appCtx, targetId * 10);
                            ScheduleAlarmReceiver.cancelAlarm(appCtx, targetId * 10 + 1);
                        }
                    } else {
                        hasHardwareChange = true;
                    }
                    break;
                }
            }
            if (found) {
                prefs.setSchedulesJson(arr.toString());
                if (hasHardwareChange) {
                    startBleCommand(appCtx, prefs, "sync_schedules", null, null);
                }
                notifyStateChanged(appCtx, true);
            }
        } catch (Exception ignored) {
        }
    }

    public static void dispatchPowerToBle(Context context, MarpacPrefs prefs, int state, Integer optionalLevel) {
        startBleCommand(context, prefs, "power", state, optionalLevel);
    }

    public static void dispatchVolumeToBle(Context context, MarpacPrefs prefs, int level) {
        startBleCommand(context, prefs, "volume", null, level);
    }

    public static void startBleCommand(
            Context context, MarpacPrefs prefs, String command, Integer state, Integer level) {
        if (!prefs.isMacValid()) {
            return;
        }
        Intent serviceIntent = new Intent(context, BLEService.class);
        serviceIntent.setAction(BLEService.ACTION_EXECUTE);
        serviceIntent.putExtra("command", command);
        serviceIntent.putExtra("mac_address", prefs.getMacAddress());
        serviceIntent.putExtra("unit_number", prefs.getUnitNumber());
        if (state != null) {
            serviceIntent.putExtra("state", state);
        }
        if (level != null) {
            serviceIntent.putExtra("level", MarpacPrefs.clampVolume(level));
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(serviceIntent);
            } else {
                context.startService(serviceIntent);
            }
        } catch (Exception e) {
            try {
                context.startService(serviceIntent);
            } catch (Exception ignored) {
            }
        }
    }

    public static void notifyStateChanged(Context context, boolean includeResponse) {
        Context appCtx = context.getApplicationContext();
        MarpacPrefs prefs = new MarpacPrefs(appCtx);
        int curPower = prefs.getPowerStateInt();
        int curVol = prefs.getVolume();
        String timeStr = prefs.touchLastUpdate();

        Intent stateIntent = new Intent(ACTION_STATE_CHANGED);
        stateIntent.putExtra("power", curPower);
        stateIntent.putExtra("power_text", curPower == 1 ? "ON" : "OFF");
        stateIntent.putExtra("volume", curVol);
        stateIntent.putExtra("last_update", timeStr);
        appCtx.sendBroadcast(stateIntent);

        if (includeResponse) {
            Intent responseIntent = new Intent(ACTION_STATE_RESPONSE);
            responseIntent.putExtra("power", curPower);
            responseIntent.putExtra("power_text", curPower == 1 ? "ON" : "OFF");
            responseIntent.putExtra("volume", curVol);
            responseIntent.putExtra("last_update", timeStr);
            appCtx.sendBroadcast(responseIntent);
        }

        try {
            TileService.requestListeningState(appCtx, new ComponentName(appCtx, MarpacTileService.class));
        } catch (Exception ignored) {
        }

        WearDataLayerManager.syncStateAsync(appCtx);
    }

    private static Integer parseOptionalVolume(String value) {
        if (TextUtils.isEmpty(value)) {
            return null;
        }
        try {
            return MarpacPrefs.clampVolume(Integer.parseInt(value.trim()));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static int parseIntOrDefault(String value, int def) {
        if (TextUtils.isEmpty(value)) {
            return def;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static boolean parsePowerArg(String value, boolean fallback) {
        if (TextUtils.isEmpty(value) || "toggle".equalsIgnoreCase(value.trim())) {
            return fallback;
        }
        String v = value.trim().toLowerCase(Locale.US);
        return "1".equals(v) || "on".equals(v) || "true".equals(v);
    }
}
