package com.nitsu.marpacbridge;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import com.nitsu.marpacbridge.engine.MarpacCommandDispatcher;

/**
 * Exact background alarm receiver for one-shot ON / OFF countdown timers.
 */
public class TimerAlarmReceiver extends BroadcastReceiver {

    private static final String TAG = "MarpacTimerAlarm";
    private static final int TIMER_REQUEST_CODE = 77001;

    @Override
    public void onReceive(Context context, Intent intent) {
        PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        PowerManager.WakeLock wl = null;
        if (pm != null) {
            try {
                wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MarpacBridge:TimerWakeLock");
                wl.setReferenceCounted(false);
                wl.acquire(15_000L);
            } catch (Exception e) {
                Log.w(TAG, "Unable to acquire wake lock: " + e.getMessage());
                wl = null;
            }
        }
        try {
            Log.d(TAG, "Countdown timer fired.");
            MarpacCommandDispatcher.executeTimerTrigger(context);
        } finally {
            if (wl != null && wl.isHeld()) {
                try {
                    wl.release();
                } catch (Exception ignored) {
                }
            }
        }
    }

    public static void scheduleTimer(Context context, long endAtMs) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;

        PendingIntent pi = buildPendingIntent(context);
        long delayMs = Math.max(0L, endAtMs - System.currentTimeMillis());
        long triggerElapsed = SystemClock.elapsedRealtime() + delayMs;

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (am.canScheduleExactAlarms()) {
                    am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerElapsed, pi);
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerElapsed, pi);
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerElapsed, pi);
            } else {
                am.setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerElapsed, pi);
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed to schedule timer alarm: " + e.getMessage());
        }
    }

    public static void cancelTimer(Context context) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        PendingIntent pi = buildPendingIntent(context);
        if (am != null) {
            am.cancel(pi);
        }
        pi.cancel();
    }

    private static PendingIntent buildPendingIntent(Context context) {
        Intent intent = new Intent(context, TimerAlarmReceiver.class);
        return PendingIntent.getBroadcast(
                context,
                TIMER_REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
    }
}
