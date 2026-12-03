package com.nitsu.marpacbridge;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.text.TextUtils;
import android.util.Log;

import com.nitsu.marpacbridge.data.MarpacPrefs;
import com.nitsu.marpacbridge.engine.MarpacCommandDispatcher;

/**
 * Exported BroadcastReceiver for Tasker, MacroDroid, Automate, and ADB control.
 */
public class MarpacReceiver extends BroadcastReceiver {

    private static final String TAG = "MarpacReceiver";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        Log.d(TAG, "Intent received with action: " + action);

        if (MarpacCommandDispatcher.ACTION_CONTROL.equals(action)) {
            String command = intent.getStringExtra(MarpacCommandDispatcher.EXTRA_COMMAND);
            if (TextUtils.isEmpty(command)) {
                command = intent.getStringExtra("action");
            }
            if (TextUtils.isEmpty(command)) {
                Log.w(TAG, "Missing required string extra 'command'");
                return;
            }

            if ("get_state".equalsIgnoreCase(command)
                    || "get_volume".equalsIgnoreCase(command)
                    || "query_state".equalsIgnoreCase(command)) {
                MarpacCommandDispatcher.notifyStateChanged(context, true);
                return;
            }

            MarpacPrefs prefs = new MarpacPrefs(context);
            if (!prefs.isMacValid()) {
                Log.w(TAG, "Device MAC address is not configured yet.");
                return;
            }

            // Support legacy Tasker extras (`state`, `level`, `volume`) as well as generic `value`.
            String value = intent.getStringExtra(MarpacCommandDispatcher.EXTRA_VALUE);
            if ("power".equalsIgnoreCase(command) && intent.hasExtra("state")) {
                int st = intent.getIntExtra("state", 0);
                if (st == 1 && (intent.hasExtra("level") || intent.hasExtra("volume"))) {
                    int lvl = intent.hasExtra("level")
                            ? intent.getIntExtra("level", prefs.getVolume())
                            : intent.getIntExtra("volume", prefs.getVolume());
                    MarpacCommandDispatcher.execute(context, MarpacCommandDispatcher.CMD_POWER_ON, String.valueOf(lvl));
                    return;
                }
                value = String.valueOf(st);
            } else if (("volume".equalsIgnoreCase(command) || "level".equalsIgnoreCase(command))
                    && TextUtils.isEmpty(value)) {
                if (intent.hasExtra("level")) {
                    value = String.valueOf(intent.getIntExtra("level", prefs.getVolume()));
                } else if (intent.hasExtra("volume")) {
                    value = String.valueOf(intent.getIntExtra("volume", prefs.getVolume()));
                }
            }

            MarpacCommandDispatcher.execute(context, command, value);
        }
    }
}
