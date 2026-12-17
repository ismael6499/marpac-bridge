package com.nitsu.marpacbridge.ui;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.ColorStateList;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.text.TextUtils;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.content.ContextCompat;
import androidx.core.os.LocaleListCompat;
import androidx.core.view.InputDeviceCompat;
import androidx.wear.tiles.TileService;
import androidx.wear.widget.SwipeDismissFrameLayout;

import com.nitsu.marpacbridge.R;
import com.nitsu.marpacbridge.service.WatchWearListenerService;
import com.nitsu.marpacbridge.tile.MarpacWearTileService;
import com.nitsu.marpacbridge.wear.WatchDataClient;
import com.nitsu.marpacbridge.wear.WatchPrefsManager;
import com.nitsu.marpacbridge.wear.WearProtocol;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;

/**
 * Native Galaxy Watch / Wear OS controller for MarpacBridge with rotary bezel scrolling,
 * swipe-right & back-button navigation stack, power toggle, speed +/- (1..10),
 * countdown timers (30/60/90/custom ON or OFF + cancel), and schedule toggles.
 */
public class WearMainActivity extends AppCompatActivity {

    private static final int SCREEN_MAIN = 0;
    private static final int SCREEN_SCHEDULES = 1;
    private static final int SCREEN_TIMER = 2;

    private WatchPrefsManager prefs;
    private WearProtocol.WatchStatePayload state;

    private SwipeDismissFrameLayout swipeRoot;
    private ScrollView mainScroll;
    private View screenMain;
    private View screenSchedules;
    private View screenTimer;

    private TextView tvDeviceName;
    private TextView tvSummary;
    private TextView tvBleStatus;
    private Button btnPowerToggle;
    private TextView tvVolume;
    private Button btnSyncTime;
    private Button btnNavTimer;
    private Button btnNavSchedules;
    private LinearLayout llSchedulesList;

    // Timer screen views
    private TextView tvTimerStatus;
    private Button btnTimerAction;
    private LinearLayout llTimerPresets;
    private final java.util.List<Button> presetButtons = new java.util.ArrayList<>();
    private int[] renderedPresets = null;
    private TextView tvTimerCustom;
    private Button btnTimerStartCustom;
    private Button btnTimerCancel;
    private String draftTimerAction = "off";
    private int draftCustomMinutes = 45;

    private final Handler timerTickerHandler = new Handler(Looper.getMainLooper());
    private final Handler bleStatusHandler = new Handler(Looper.getMainLooper());
    private final Runnable watchCmdTimeoutRunnable = () -> {
        if (state != null && "PROGRESS".equals(state.cmdStatus)) {
            state = prefs.rollbackToConfirmed("phone_unreachable");
            renderScreen();
            triggerWearHaptic(false);
        }
    };
    private boolean timerTickerRunning = false;
    private final Runnable timerTickerRunnable = new Runnable() {
        @Override
        public void run() {
            boolean hasActiveTimer = state.timerEndAtMs > 0L;
            if (!hasActiveTimer && currentScreen != SCREEN_TIMER) {
                timerTickerRunning = false;
                return;
            }
            if (hasActiveTimer && System.currentTimeMillis() >= state.timerEndAtMs) {
                timerTickerRunning = false;
                state.powerOn = "on".equals(state.timerAction);
                state.timerEndAtMs = 0L;
                state.timerAction = "";
                prefs.saveState(state);
                WatchDataClient.requestSync(WearMainActivity.this);
                renderScreen();
                return;
            }
            renderScreen();
            timerTickerHandler.postDelayed(this, 1000L);
        }
    };

    private final Deque<Integer> backStack = new ArrayDeque<>();
    private int currentScreen = SCREEN_MAIN;
    private GestureDetector swipeBackDetector;

    private final BroadcastReceiver syncReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            state = prefs.getState();
            syncCustomTimerFromState();
            applySyncedLanguageIfNeeded();
            renderScreen();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = new WatchPrefsManager(this);
        state = prefs.getState();
        draftCustomMinutes = prefs.getCustomTimerMinutes();
        syncCustomTimerFromState();
        applySyncedLanguageIfNeeded();
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_wear_main);

        bindViews();
        wireEvents();
        setupNavigation();

        WatchDataClient.requestSync(this);
        renderScreen();
    }

    @Override
    protected void onStart() {
        super.onStart();
        IntentFilter f = new IntentFilter(WatchWearListenerService.ACTION_WEAR_STATE_UPDATED);
        ContextCompat.registerReceiver(this, syncReceiver, f, ContextCompat.RECEIVER_NOT_EXPORTED);
        state = prefs.getState();
        syncCustomTimerFromState();
        applySyncedLanguageIfNeeded();
        WatchDataClient.requestSync(this);
        renderScreen();
    }

    @Override
    protected void onStop() {
        super.onStop();
        stopTimerTicker();
        bleStatusHandler.removeCallbacksAndMessages(null);
        try {
            unregisterReceiver(syncReceiver);
        } catch (Exception ignored) {
        }
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (swipeBackDetector != null && swipeBackDetector.onTouchEvent(ev)) {
            return true;
        }
        return super.dispatchTouchEvent(ev);
    }

    @Override
    public boolean onGenericMotionEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_SCROLL
                && event.isFromSource(InputDeviceCompat.SOURCE_ROTARY_ENCODER)) {
            float delta = -event.getAxisValue(MotionEvent.AXIS_SCROLL) * 140f;
            if (mainScroll != null) {
                mainScroll.smoothScrollBy(0, Math.round(delta));
                return true;
            }
        }
        return super.onGenericMotionEvent(event);
    }

    private void applySyncedLanguageIfNeeded() {
        String tag = state != null ? state.languageTag : "";
        LocaleListCompat desired = TextUtils.isEmpty(tag)
                ? LocaleListCompat.getEmptyLocaleList()
                : LocaleListCompat.forLanguageTags(tag);
        LocaleListCompat current = AppCompatDelegate.getApplicationLocales();
        if (!desired.toLanguageTags().equals(current.toLanguageTags())) {
            AppCompatDelegate.setApplicationLocales(desired);
        }
    }

    private void bindViews() {
        swipeRoot = findViewById(R.id.wearSwipeRoot);
        mainScroll = findViewById(R.id.wearMainScroll);
        screenMain = findViewById(R.id.wearScreenMain);
        screenSchedules = findViewById(R.id.wearScreenSchedules);
        screenTimer = findViewById(R.id.wearScreenTimer);

        tvDeviceName = findViewById(R.id.tvWearDeviceName);
        tvSummary = findViewById(R.id.tvWearSummary);
        tvBleStatus = findViewById(R.id.tvWearBleStatus);
        btnPowerToggle = findViewById(R.id.btnWearPowerToggle);
        tvVolume = findViewById(R.id.tvWearVolume);
        btnSyncTime = findViewById(R.id.btnWearSyncTime);
        btnNavTimer = findViewById(R.id.btnWearNavTimer);
        btnNavSchedules = findViewById(R.id.btnWearNavSchedules);
        llSchedulesList = findViewById(R.id.llWearSchedulesList);

        tvTimerStatus = findViewById(R.id.tvWearTimerStatus);
        btnTimerAction = findViewById(R.id.btnWearTimerAction);
        llTimerPresets = findViewById(R.id.llWearTimerPresets);
        tvTimerCustom = findViewById(R.id.tvWearTimerCustom);
        btnTimerStartCustom = findViewById(R.id.btnWearTimerStartCustom);
        btnTimerCancel = findViewById(R.id.btnWearTimerCancel);
    }

    private void wireEvents() {
        btnPowerToggle.setOnClickListener(v -> {
            state.powerOn = !state.powerOn;
            send("power_toggle", "");
        });

        findViewById(R.id.btnWearVolDown).setOnClickListener(v -> {
            int next = Math.max(1, state.volume - 1);
            state.volume = next;
            send("volume", String.valueOf(next));
        });

        findViewById(R.id.btnWearVolUp).setOnClickListener(v -> {
            int next = Math.min(10, state.volume + 1);
            state.volume = next;
            send("volume", String.valueOf(next));
        });

        btnSyncTime.setOnClickListener(v -> send("sync_time", ""));

        btnNavTimer.setOnClickListener(v -> {
            if (state.timerEndAtMs > System.currentTimeMillis()) {
                draftTimerAction = "on".equals(state.timerAction) ? "on" : "off";
            } else {
                draftTimerAction = state.powerOn ? "off" : "on";
            }
            navigateTo(SCREEN_TIMER);
        });
        btnNavSchedules.setOnClickListener(v -> navigateTo(SCREEN_SCHEDULES));
        findViewById(R.id.btnWearBackFromSchedules).setOnClickListener(v -> navigateBack());
        findViewById(R.id.btnWearBackFromTimer).setOnClickListener(v -> navigateBack());

        btnTimerAction.setOnClickListener(v -> {
            draftTimerAction = "off".equals(draftTimerAction) ? "on" : "off";
            renderTimerScreen();
        });

        findViewById(R.id.btnWearCustomMinus5).setOnClickListener(v -> adjustCustomMinutes(-5));
        findViewById(R.id.btnWearCustomMinus1).setOnClickListener(v -> adjustCustomMinutes(-1));
        findViewById(R.id.btnWearCustomPlus1).setOnClickListener(v -> adjustCustomMinutes(1));
        findViewById(R.id.btnWearCustomPlus5).setOnClickListener(v -> adjustCustomMinutes(5));
        btnTimerStartCustom.setOnClickListener(v -> startTimer(draftCustomMinutes, true));

        btnTimerCancel.setOnClickListener(v -> {
            state.timerEndAtMs = 0L;
            state.timerAction = "";
            stopTimerTicker();
            send("timer_cancel", "");
        });
    }

    private void syncCustomTimerFromState() {
        if (state != null && state.timerCustomMinutes >= 1 && state.timerCustomMinutes <= 1440) {
            int lastSynced = prefs.getLastSyncedCustomTimerMinutes();
            if (state.timerCustomMinutes != lastSynced) {
                prefs.setLastSyncedCustomTimerMinutes(state.timerCustomMinutes);
                prefs.setCustomTimerMinutes(state.timerCustomMinutes);
                draftCustomMinutes = state.timerCustomMinutes;
            }
        }
    }

    private int[] getTimerPresets() {
        if (state == null || state.timerPresets == null) {
            return new int[]{30, 60, 90};
        }
        java.util.List<Integer> list = new java.util.ArrayList<>();
        for (int val : state.timerPresets) {
            if (val >= 1 && val <= 1440) {
                list.add(val);
            }
        }
        int[] res = new int[list.size()];
        for (int i = 0; i < list.size(); i++) {
            res[i] = list.get(i);
        }
        return res;
    }

    private void adjustCustomMinutes(int delta) {
        draftCustomMinutes = WatchPrefsManager.clampTimerMinutes(draftCustomMinutes + delta);
        prefs.setCustomTimerMinutes(draftCustomMinutes);
        renderTimerScreen();
    }

    private void startTimer(int minutes, boolean isCustom) {
        int clamped = WatchPrefsManager.clampTimerMinutes(minutes);
        if (isCustom) {
            prefs.setCustomTimerMinutes(clamped);
            prefs.setLastSyncedCustomTimerMinutes(clamped);
            state.timerCustomMinutes = clamped;
        }
        state.timerEndAtMs = System.currentTimeMillis() + clamped * 60_000L;
        state.timerAction = draftTimerAction;
        send("timer_set", draftTimerAction + ":" + clamped + (isCustom ? ":custom" : ""));
    }

    private void setupNavigation() {
        swipeRoot.addCallback(new SwipeDismissFrameLayout.Callback() {
            @Override
            public void onDismissed(SwipeDismissFrameLayout layout) {
                finish();
            }
        });

        swipeBackDetector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float velocityX, float velocityY) {
                if (e1 == null || e2 == null) return false;
                float dx = e2.getX() - e1.getX();
                float dy = Math.abs(e2.getY() - e1.getY());
                if (currentScreen != SCREEN_MAIN && dx > 80f && dx > dy * 1.5f) {
                    navigateBack();
                    return true;
                }
                return false;
            }
        });

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (!navigateBack()) {
                    finish();
                }
            }
        });
    }

    private void navigateTo(int screen) {
        if (currentScreen != screen) {
            backStack.push(currentScreen);
            currentScreen = screen;
            renderScreen();
            mainScroll.post(() -> mainScroll.scrollTo(0, 0));
        }
    }

    private boolean navigateBack() {
        if (!backStack.isEmpty()) {
            currentScreen = backStack.pop();
            renderScreen();
            mainScroll.post(() -> mainScroll.scrollTo(0, 0));
            return true;
        }
        if (currentScreen != SCREEN_MAIN) {
            currentScreen = SCREEN_MAIN;
            renderScreen();
            return true;
        }
        return false;
    }

    private void send(String action, String value) {
        boolean isBleAction = "power_toggle".equals(action)
                || "volume".equals(action)
                || "sync_time".equals(action);
        if (isBleAction) {
            state.cmdStatus = "PROGRESS";
            state.cmdErrorReason = "";
            state.cmdStatusTs = System.currentTimeMillis();
            bleStatusHandler.removeCallbacks(watchCmdTimeoutRunnable);
            bleStatusHandler.postDelayed(watchCmdTimeoutRunnable, 24000L);
        }
        prefs.saveState(state);
        WatchDataClient.sendCommand(this, action, value);
        try {
            TileService.getUpdater(this).requestUpdate(MarpacWearTileService.class);
        } catch (Exception ignored) {
        }
        renderScreen();
    }

    private void renderScreen() {
        screenMain.setVisibility(currentScreen == SCREEN_MAIN ? View.VISIBLE : View.GONE);
        screenSchedules.setVisibility(currentScreen == SCREEN_SCHEDULES ? View.VISIBLE : View.GONE);
        screenTimer.setVisibility(currentScreen == SCREEN_TIMER ? View.VISIBLE : View.GONE);
        swipeRoot.setSwipeable(currentScreen == SCREEN_MAIN);

        tvDeviceName.setText(TextUtils.isEmpty(state.deviceName) ? getString(R.string.app_name) : state.deviceName);
        int clampedVol = Math.max(1, Math.min(10, state.volume));
        tvSummary.setText(getString(state.powerOn ? R.string.wear_status_on : R.string.wear_status_off, clampedVol));
        renderBleDeliveryStatus();

        btnPowerToggle.setText(state.powerOn ? R.string.wear_power_on : R.string.wear_power_off);
        tintButton(btnPowerToggle, state.powerOn ? R.color.wear_accent : R.color.wear_surface);

        tvVolume.setText(getString(R.string.wear_spd_fmt, clampedVol));
        tintButton(btnSyncTime, R.color.wear_surface);

        long remMs = state.timerEndAtMs - System.currentTimeMillis();
        if (state.timerEndAtMs > 0L && remMs > 0L) {
            String fmt = formatCountdown(remMs);
            String triggerAt = formatTriggerAtMs(state.timerEndAtMs);
            boolean isOn = "on".equals(state.timerAction);
            btnNavTimer.setText(getString(
                    isOn ? R.string.wear_nav_timer_on_fmt : R.string.wear_nav_timer_off_fmt, fmt, triggerAt));
            tintButton(btnNavTimer, isOn ? R.color.wear_accent : R.color.wear_amber);
            startTimerTicker();
        } else {
            btnNavTimer.setText(R.string.wear_nav_timer);
            tintButton(btnNavTimer, R.color.wear_surface);
            if (currentScreen != SCREEN_TIMER) {
                stopTimerTicker();
            } else {
                startTimerTicker();
            }
            if (state.timerEndAtMs > 0L) {
                state.timerEndAtMs = 0L;
                state.timerAction = "";
                prefs.saveState(state);
                WatchDataClient.requestSync(this);
            }
        }

        int schedCount = state.schedules != null ? state.schedules.size() : 0;
        btnNavSchedules.setText(schedCount > 0
                ? getString(R.string.wear_nav_schedules_count, schedCount)
                : getString(R.string.wear_nav_schedules));

        if (currentScreen == SCREEN_SCHEDULES) {
            renderSchedulesList();
        } else if (currentScreen == SCREEN_TIMER) {
            renderTimerScreen();
        }
    }

    private void renderTimerScreen() {
        long remMs = state.timerEndAtMs - System.currentTimeMillis();
        boolean active = state.timerEndAtMs > 0L && remMs > 0L;
        if (active) {
            boolean isOn = "on".equals(state.timerAction);
            tvTimerStatus.setText(getString(
                    isOn ? R.string.wear_timer_running_on_fmt : R.string.wear_timer_running_off_fmt,
                    formatCountdown(remMs),
                    formatTriggerAtMs(state.timerEndAtMs)));
            tvTimerStatus.setTextColor(ContextCompat.getColor(this, isOn ? R.color.wear_accent : R.color.wear_amber));
            btnTimerCancel.setVisibility(View.VISIBLE);
        } else {
            tvTimerStatus.setText(R.string.wear_timer_none);
            tvTimerStatus.setTextColor(ContextCompat.getColor(this, R.color.wear_sub));
            btnTimerCancel.setVisibility(View.GONE);
        }

        boolean draftOn = "on".equals(draftTimerAction);
        btnTimerAction.setText(draftOn ? R.string.wear_timer_act_on : R.string.wear_timer_act_off);
        tintButton(btnTimerAction, draftOn ? R.color.wear_accent : R.color.wear_amber);

        int[] presets = getTimerPresets();
        if (!java.util.Arrays.equals(presets, renderedPresets)) {
            rebuildPresetButtons(presets);
        }
        for (int i = 0; i < presets.length && i < presetButtons.size(); i++) {
            presetButtons.get(i).setText(
                    getString(R.string.wear_timer_preset_fmt, presets[i], formatTriggerAtFromNow(presets[i])));
        }

        String customTriggerAt = formatTriggerAtFromNow(draftCustomMinutes);
        tvTimerCustom.setText(getString(R.string.wear_timer_custom_fmt, draftCustomMinutes, customTriggerAt));
        btnTimerStartCustom.setText(getString(R.string.wear_timer_start_custom, draftCustomMinutes, customTriggerAt));
        tintButton(btnTimerStartCustom, R.color.wear_accent);
    }

    private void rebuildPresetButtons(int[] presets) {
        renderedPresets = presets.clone();
        llTimerPresets.removeAllViews();
        presetButtons.clear();
        if (presets.length == 0) {
            llTimerPresets.setVisibility(View.GONE);
            return;
        }
        llTimerPresets.setVisibility(View.VISIBLE);
        float density = getResources().getDisplayMetrics().density;
        int gap = Math.round(3 * density);
        int hPad = Math.round(2 * density);
        int btnHeight = Math.round(48 * density);
        final int cols = 3;

        LinearLayout currentRow = null;
        for (int i = 0; i < presets.length; i++) {
            if (i % cols == 0) {
                currentRow = new LinearLayout(this);
                currentRow.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                if (i > 0) {
                    rowLp.topMargin = gap;
                }
                currentRow.setLayoutParams(rowLp);
                llTimerPresets.addView(currentRow);
            }
            final int mins = presets[i];
            Button btn = new Button(this);
            btn.setAllCaps(false);
            btn.setMaxLines(2);
            btn.setTextSize(11f);
            btn.setPadding(hPad, 0, hPad, 0);
            tintButton(btn, R.color.wear_surface);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, btnHeight, 1f);
            if ((i % cols) < cols - 1 && i < presets.length - 1) {
                lp.rightMargin = gap;
            }
            btn.setLayoutParams(lp);
            btn.setOnClickListener(v -> startTimer(mins, false));
            presetButtons.add(btn);
            currentRow.addView(btn);
        }
    }

    private static String formatTriggerAtFromNow(int minutes) {
        return formatTriggerAtMs(System.currentTimeMillis() + minutes * 60_000L);
    }

    private static String formatTriggerAtMs(long epochMs) {
        return java.time.Instant.ofEpochMilli(epochMs)
                .atZone(java.time.ZoneId.systemDefault())
                .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"));
    }

    private void startTimerTicker() {
        if (!timerTickerRunning) {
            timerTickerRunning = true;
            timerTickerHandler.postDelayed(timerTickerRunnable, 1000L);
        }
    }

    private void stopTimerTicker() {
        timerTickerRunning = false;
        timerTickerHandler.removeCallbacks(timerTickerRunnable);
    }

    private static String formatCountdown(long remMs) {
        long totalSec = Math.max(1L, (remMs + 999L) / 1000L);
        long hrs = totalSec / 3600L;
        long mins = (totalSec % 3600L) / 60L;
        long secs = totalSec % 60L;
        if (hrs > 0L) {
            return String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs);
        }
        return String.format(Locale.US, "%02d:%02d", mins, secs);
    }

    private void renderSchedulesList() {
        llSchedulesList.removeAllViews();
        if (state.schedules == null || state.schedules.isEmpty()) {
            TextView tv = new TextView(this);
            tv.setText(R.string.wear_no_schedules);
            tv.setTextColor(ContextCompat.getColor(this, R.color.wear_sub));
            tv.setTextSize(12f);
            llSchedulesList.addView(tv);
            return;
        }

        float density = getResources().getDisplayMetrics().density;
        for (WearProtocol.ScheduleSummary s : state.schedules) {
            Button toggleBtn = new Button(this);
            toggleBtn.setAllCaps(false);
            toggleBtn.setTextSize(11f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = (int) (6 * density);

            String timeLabel = formatScheduleTime(s);
            String rep = formatRepeat(s.days);
            String stateTag = s.enabled ? getString(R.string.wear_state_on) : getString(R.string.wear_state_off);
            toggleBtn.setText(timeLabel + "\n" + rep + " • " + stateTag);

            tintButton(toggleBtn, s.enabled ? R.color.wear_accent : R.color.wear_surface);
            toggleBtn.setOnClickListener(v -> {
                s.enabled = !s.enabled;
                send("schedule_toggle", String.valueOf(s.id));
            });
            llSchedulesList.addView(toggleBtn, lp);
        }
    }

    private String formatScheduleTime(WearProtocol.ScheduleSummary s) {
        if (s.onEnabled && s.offEnabled) {
            return String.format(Locale.US, "%02d:%02d → %02d:%02d", s.onHour, s.onMinute, s.offHour, s.offMinute);
        }
        if (s.onEnabled) {
            return String.format(Locale.US, "%s %02d:%02d", getString(R.string.wear_state_on), s.onHour, s.onMinute);
        }
        return String.format(Locale.US, "%s %02d:%02d", getString(R.string.wear_state_off), s.offHour, s.offMinute);
    }

    private String formatRepeat(int days) {
        int mask = days & 127;
        if (mask == 127) return getString(R.string.wear_sched_daily);
        if (mask == 62) return getString(R.string.wear_sched_weekdays);
        if (mask == 0) return getString(R.string.wear_sched_once);
        return getString(R.string.wear_sched_custom);
    }

    private void renderBleDeliveryStatus() {
        if (tvBleStatus == null || state == null) return;
        bleStatusHandler.removeCallbacksAndMessages(null);
        String status = state.cmdStatus != null ? state.cmdStatus : "";
        long ageMs = System.currentTimeMillis() - state.cmdStatusTs;

        if ("PROGRESS".equals(status) && ageMs < 25000L) {
            tvBleStatus.setVisibility(View.VISIBLE);
            tvBleStatus.setText(R.string.wear_ble_sending);
            tvBleStatus.setTextColor(ContextCompat.getColor(this, R.color.wear_amber));
            bleStatusHandler.postDelayed(watchCmdTimeoutRunnable, Math.max(500L, 24000L - ageMs));
        } else if ("OK".equals(status) && ageMs < 6000L) {
            handleOneShotWearHaptic(true, state.cmdStatusTs);
            tvBleStatus.setVisibility(View.VISIBLE);
            tvBleStatus.setText(R.string.wear_ble_delivered);
            tvBleStatus.setTextColor(ContextCompat.getColor(this, R.color.wear_accent));
            bleStatusHandler.postDelayed(this::renderBleDeliveryStatus, Math.max(400L, 6000L - ageMs));
        } else if ("ERROR".equals(status) && ageMs < 12000L) {
            handleOneShotWearHaptic(false, state.cmdStatusTs);
            tvBleStatus.setVisibility(View.VISIBLE);
            tvBleStatus.setText(resolveWearErrorText(state.cmdErrorReason));
            tvBleStatus.setTextColor(ContextCompat.getColor(this, R.color.wear_danger));
            bleStatusHandler.postDelayed(this::renderBleDeliveryStatus, Math.max(400L, 12000L - ageMs));
        } else {
            tvBleStatus.setVisibility(View.GONE);
        }
    }

    private String resolveWearErrorText(String reason) {
        if ("phone_unreachable".equals(reason)) return getString(R.string.wear_ble_failed_phone);
        if ("bt_off".equals(reason)) return getString(R.string.wear_ble_failed_bt);
        if ("no_perm".equals(reason)) return getString(R.string.wear_ble_failed_perm);
        if ("no_mac".equals(reason)) return getString(R.string.wear_ble_failed_mac);
        if ("write_failed".equals(reason)) return getString(R.string.wear_ble_failed_write);
        return getString(R.string.wear_ble_failed_range);
    }

    private void handleOneShotWearHaptic(boolean success, long statusTs) {
        if (statusTs <= 0L || statusTs <= prefs.getLastHandledHapticTs()) return;
        prefs.setLastHandledHapticTs(statusTs);
        triggerWearHaptic(success);
    }

    private void triggerWearHaptic(boolean success) {
        try {
            Vibrator v = getSystemService(Vibrator.class);
            if (v == null || !v.hasVibrator()) return;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (success) {
                    v.vibrate(VibrationEffect.createOneShot(25L, VibrationEffect.DEFAULT_AMPLITUDE));
                } else {
                    v.vibrate(VibrationEffect.createWaveform(new long[]{0L, 70L, 55L, 115L}, -1));
                }
            } else {
                if (success) v.vibrate(25L);
                else v.vibrate(new long[]{0L, 70L, 55L, 115L}, -1);
            }
        } catch (Exception ignored) {
        }
    }

    private void tintButton(Button btn, int colorRes) {
        int bg = ContextCompat.getColor(this, colorRes);
        btn.setBackgroundTintList(ColorStateList.valueOf(bg));
        boolean brightBg = colorRes == R.color.wear_accent || colorRes == R.color.wear_amber;
        btn.setTextColor(brightBg ? 0xFF061513 : 0xFFF8FAFC);
    }
}
