package com.nitsu.marpacbridge;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import com.nitsu.marpacbridge.data.MarpacPrefs;

/**
 * Restores local schedule alarms and active countdown timers after device boot,
 * app update, or manual time/timezone changes.
 */
public class BootAndAlarmRestoreReceiver extends BroadcastReceiver {

    private static final String TAG = "MarpacBootRestore";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action)
                && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)
                && !Intent.ACTION_TIME_CHANGED.equals(action)
                && !Intent.ACTION_TIMEZONE_CHANGED.equals(action)) {
            return;
        }

        Log.d(TAG, "Restoring schedules and timer on event: " + action);
        ScheduleAlarmReceiver.rescheduleAllEnabledLocal(context);

        MarpacPrefs prefs = new MarpacPrefs(context);
        long endAtMs = prefs.getTimerEndAtMs();
        if (endAtMs > System.currentTimeMillis()) {
            TimerAlarmReceiver.scheduleTimer(context, endAtMs);
            Log.d(TAG, "Restored active countdown timer until " + endAtMs);
        } else if (endAtMs > 0L) {
            prefs.clearTimer();
        }
    }
}
