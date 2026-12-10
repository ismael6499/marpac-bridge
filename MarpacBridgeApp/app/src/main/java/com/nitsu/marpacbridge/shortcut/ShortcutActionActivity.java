package com.nitsu.marpacbridge.shortcut;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.widget.Toast;

import com.nitsu.marpacbridge.MainActivity;
import com.nitsu.marpacbridge.R;
import com.nitsu.marpacbridge.data.MarpacPrefs;
import com.nitsu.marpacbridge.engine.MarpacCommandDispatcher;

/**
 * Translucent zero-flicker activity invoked by pinned Home Screen shortcuts and dynamic launcher shortcuts.
 */
public class ShortcutActionActivity extends Activity {

    public static final String EXTRA_OPEN_APP = "open_app";

    @SuppressWarnings("deprecation")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Intent intent = getIntent();
        String command = intent != null ? intent.getStringExtra(MarpacCommandDispatcher.EXTRA_COMMAND) : null;
        String value = intent != null ? intent.getStringExtra(MarpacCommandDispatcher.EXTRA_VALUE) : null;
        boolean openApp = intent != null && intent.getBooleanExtra(EXTRA_OPEN_APP, false);

        if (!TextUtils.isEmpty(command)) {
            int ready = MarpacCommandDispatcher.checkReadiness(this);
            if (ready == MarpacCommandDispatcher.READY_NO_MAC) {
                Toast.makeText(this, R.string.err_no_mac, Toast.LENGTH_SHORT).show();
            } else if (ready == MarpacCommandDispatcher.READY_NO_BT) {
                Toast.makeText(this, R.string.err_bluetooth_off, Toast.LENGTH_SHORT).show();
            } else if (ready == MarpacCommandDispatcher.READY_NO_PERMISSION) {
                Toast.makeText(this, R.string.err_permission_denied, Toast.LENGTH_SHORT).show();
            } else {
                MarpacCommandDispatcher.execute(this, command, value);
                MarpacPrefs prefs = new MarpacPrefs(this);
                if (!MarpacPrefs.CMD_ERROR.equals(prefs.getCmdStatus())) {
                    if (MarpacCommandDispatcher.CMD_POWER_TOGGLE.equals(command)
                            || MarpacCommandDispatcher.CMD_POWER_ON.equals(command)
                            || MarpacCommandDispatcher.CMD_POWER_OFF.equals(command)) {
                        String feedback = prefs.isPowerOn()
                                ? getString(R.string.sc_feedback_on, prefs.getVolume())
                                : getString(R.string.sc_feedback_off);
                        Toast.makeText(this, feedback, Toast.LENGTH_SHORT).show();
                    } else if (MarpacCommandDispatcher.CMD_VOLUME.equals(command)
                            || MarpacCommandDispatcher.CMD_VOLUME_UP.equals(command)
                            || MarpacCommandDispatcher.CMD_VOLUME_DOWN.equals(command)) {
                        Toast.makeText(
                                this,
                                getString(R.string.sc_feedback_vol, prefs.getVolume()),
                                Toast.LENGTH_SHORT
                        ).show();
                    } else if (MarpacCommandDispatcher.CMD_SYNC_TIME.equals(command)) {
                        Toast.makeText(this, R.string.sc_sync_time, Toast.LENGTH_SHORT).show();
                    } else if (MarpacCommandDispatcher.CMD_TIMER_SET.equals(command)) {
                        Toast.makeText(this, getString(R.string.timer_started_toast, value), Toast.LENGTH_SHORT).show();
                    } else if (MarpacCommandDispatcher.CMD_TIMER_CANCEL.equals(command)) {
                        Toast.makeText(this, R.string.timer_cancelled_toast, Toast.LENGTH_SHORT).show();
                    }
                }
            }
        }

        if (openApp) {
            Intent main = new Intent(this, MainActivity.class);
            main.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(main);
        }
        finish();
        overridePendingTransition(0, 0);
    }
}
