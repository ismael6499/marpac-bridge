package com.nitsu.marpacbridge.wear;

import android.content.Context;

import com.google.android.gms.tasks.Tasks;
import com.google.android.gms.wearable.Node;
import com.google.android.gms.wearable.PutDataMapRequest;
import com.google.android.gms.wearable.PutDataRequest;
import com.google.android.gms.wearable.Wearable;
import com.google.gson.Gson;
import com.nitsu.marpacbridge.data.MarpacPrefs;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Pushes MarpacBridge persisted state and schedule list from Phone (:app) to Watch (:wear).
 */
public final class WearDataLayerManager {

    private static final ExecutorService IO_EXEC = Executors.newSingleThreadExecutor();
    private static final Gson GSON = new Gson();

    private WearDataLayerManager() {
    }

    public static void syncStateAsync(Context context) {
        final Context appCtx = context.getApplicationContext();
        IO_EXEC.execute(() -> syncStateBlocking(appCtx));
    }

    public static void syncStateBlocking(Context context) {
        try {
            MarpacPrefs prefs = new MarpacPrefs(context);
            WearProtocol.WatchStatePayload payload = buildPayload(prefs);
            String json = GSON.toJson(payload);
            byte[] bytes = json.getBytes(StandardCharsets.UTF_8);

            PutDataMapRequest dataReq = PutDataMapRequest.create(WearProtocol.PATH_STATE_DATA);
            dataReq.getDataMap().putString("state_json", json);
            dataReq.getDataMap().putLong("ts", System.currentTimeMillis());
            PutDataRequest putReq = dataReq.asPutDataRequest().setUrgent();
            Tasks.await(Wearable.getDataClient(context).putDataItem(putReq));

            List<Node> nodes = Tasks.await(Wearable.getNodeClient(context).getConnectedNodes());
            if (nodes != null) {
                for (Node node : nodes) {
                    Tasks.await(Wearable.getMessageClient(context)
                            .sendMessage(node.getId(), WearProtocol.PATH_STATE_MSG, bytes));
                }
            }
        } catch (Exception ignored) {
        }
    }

    public static WearProtocol.WatchStatePayload buildPayload(MarpacPrefs prefs) {
        WearProtocol.WatchStatePayload p = new WearProtocol.WatchStatePayload();
        p.deviceName = prefs.getDeviceName();
        p.powerOn = prefs.isPowerOn();
        p.volume = prefs.getVolume();
        p.macConfigured = prefs.isMacValid();
        p.unitNumber = prefs.isUnitQueried() ? prefs.getUnitNumber() : "";
        p.lastUpdate = prefs.getLastUpdate();
        p.languageTag = prefs.getLanguageTag();
        if (prefs.isTimerActive()) {
            p.timerEndAtMs = prefs.getTimerEndAtMs();
            p.timerAction = prefs.getTimerAction();
        } else {
            p.timerEndAtMs = 0L;
            p.timerAction = "";
        }
        p.timerPresets = prefs.getTimerPresets();
        p.timerCustomMinutes = prefs.getTimerCustomMinutes();
        p.cmdStatus = prefs.getCmdStatus();
        p.cmdErrorReason = prefs.getCmdErrorReason();
        p.cmdStatusTs = prefs.getCmdStatusTs();
        p.updatedAtMs = System.currentTimeMillis();

        try {
            JSONArray arr = new JSONArray(prefs.getSchedulesJson());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject obj = arr.getJSONObject(i);
                WearProtocol.ScheduleSummary ss = new WearProtocol.ScheduleSummary();
                ss.id = obj.optInt("id", i);
                ss.type = obj.optString("type", "hardware");
                ss.enabled = obj.optBoolean("enabled", true);
                ss.days = obj.optInt("days", 127);
                ss.onEnabled = obj.optBoolean("on_enabled", true);
                ss.onHour = obj.optInt("on_hour", 22);
                ss.onMinute = obj.optInt("on_minute", 0);
                ss.onVolume = obj.optInt("on_volume", obj.optInt("volume", 5));
                ss.offEnabled = obj.optBoolean("off_enabled", true);
                ss.offHour = obj.optInt("off_hour", 7);
                ss.offMinute = obj.optInt("off_minute", 0);
                p.schedules.add(ss);
            }
        } catch (Exception ignored) {
        }
        return p;
    }
}
