package com.nitsu.marpacbridge.wear;

import java.util.ArrayList;
import java.util.List;

/**
 * Shared JSON protocol contract over Wearable Data Layer between :app (Phone) and :wear (Watch).
 */
public final class WearProtocol {

    public static final String PATH_STATE_DATA = "/marpac/state";
    public static final String PATH_STATE_MSG = "/marpac/state_msg";
    public static final String PATH_COMMAND = "/marpac/command";
    public static final String PATH_REQUEST_STATE = "/marpac/request_state";

    private WearProtocol() {
    }

    public static final class ScheduleSummary {
        public int id;
        public String type;
        public boolean enabled;
        public int days;
        public boolean onEnabled;
        public int onHour;
        public int onMinute;
        public int onVolume;
        public boolean offEnabled;
        public int offHour;
        public int offMinute;
    }

    public static final class WatchStatePayload {
        public String deviceName = "Yogasleep Dohm";
        public boolean powerOn = false;
        public int volume = 5;
        public boolean macConfigured = false;
        public String unitNumber = "";
        public String lastUpdate = "";
        public String languageTag = "";
        public long timerEndAtMs = 0L;
        public String timerAction = "";
        public int[] timerPresets = new int[]{30, 60, 90};
        public int timerCustomMinutes = 45;
        public String cmdStatus = "";
        public String cmdErrorReason = "";
        public long cmdStatusTs = 0L;
        public long updatedAtMs;
        public List<ScheduleSummary> schedules = new ArrayList<>();
    }

    public static final class WatchCommandPayload {
        public String action;
        public String value;

        public WatchCommandPayload() {
        }

        public WatchCommandPayload(String action, String value) {
            this.action = action;
            this.value = value;
        }
    }
}
