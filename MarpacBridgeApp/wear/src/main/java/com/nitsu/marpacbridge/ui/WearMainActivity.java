package com.nitsu.marpacbridge.ui;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.ColorStateList;
import android.os.Bundle;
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
 * swipe-right & back-button navigation stack, power toggle, speed +/- (1..10), and schedule toggles.
 */
public class WearMainActivity extends AppCompatActivity {

    private static final int SCREEN_MAIN = 0;
    private static final int SCREEN_SCHEDULES = 1;

    private WatchPrefsManager prefs;
    private WearProtocol.WatchStatePayload state;

    private SwipeDismissFrameLayout swipeRoot;
    private ScrollView mainScroll;
    private View screenMain;
    private View screenSchedules;

    private TextView tvDeviceName;
    private TextView tvSummary;
    private Button btnPowerToggle;
    private TextView tvVolume;
    private Button btnSyncTime;
    private Button btnNavSchedules;
    private LinearLayout llSchedulesList;

    private final Deque<Integer> backStack = new ArrayDeque<>();
    private int currentScreen = SCREEN_MAIN;
    private GestureDetector swipeBackDetector;

    private final BroadcastReceiver syncReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            state = prefs.getState();
            applySyncedLanguageIfNeeded();
            renderScreen();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = new WatchPrefsManager(this);
        state = prefs.getState();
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
        applySyncedLanguageIfNeeded();
        WatchDataClient.requestSync(this);
        renderScreen();
    }

    @Override
    protected void onStop() {
        super.onStop();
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

        tvDeviceName = findViewById(R.id.tvWearDeviceName);
        tvSummary = findViewById(R.id.tvWearSummary);
        btnPowerToggle = findViewById(R.id.btnWearPowerToggle);
        tvVolume = findViewById(R.id.tvWearVolume);
        btnSyncTime = findViewById(R.id.btnWearSyncTime);
        btnNavSchedules = findViewById(R.id.btnWearNavSchedules);
        llSchedulesList = findViewById(R.id.llWearSchedulesList);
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

        btnSyncTime.setOnClickListener(v -> WatchDataClient.sendCommand(this, "sync_time", ""));

        btnNavSchedules.setOnClickListener(v -> navigateTo(SCREEN_SCHEDULES));
        findViewById(R.id.btnWearBackFromSchedules).setOnClickListener(v -> navigateBack());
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
        swipeRoot.setSwipeable(currentScreen == SCREEN_MAIN);

        tvDeviceName.setText(TextUtils.isEmpty(state.deviceName) ? getString(R.string.app_name) : state.deviceName);
        int clampedVol = Math.max(1, Math.min(10, state.volume));
        tvSummary.setText(getString(state.powerOn ? R.string.wear_status_on : R.string.wear_status_off, clampedVol));

        btnPowerToggle.setText(state.powerOn ? R.string.wear_power_on : R.string.wear_power_off);
        tintButton(btnPowerToggle, state.powerOn ? R.color.wear_accent : R.color.wear_surface);

        tvVolume.setText(getString(R.string.wear_spd_fmt, clampedVol));
        tintButton(btnSyncTime, R.color.wear_surface);

        int schedCount = state.schedules != null ? state.schedules.size() : 0;
        btnNavSchedules.setText(schedCount > 0
                ? getString(R.string.wear_nav_schedules_count, schedCount)
                : getString(R.string.wear_nav_schedules));

        if (currentScreen == SCREEN_SCHEDULES) {
            renderSchedulesList();
        }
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

    private void tintButton(Button btn, int colorRes) {
        int bg = ContextCompat.getColor(this, colorRes);
        btn.setBackgroundTintList(ColorStateList.valueOf(bg));
        boolean brightBg = colorRes == R.color.wear_accent || colorRes == R.color.wear_amber;
        btn.setTextColor(brightBg ? 0xFF061513 : 0xFFF8FAFC);
    }
}
