package com.nitsu.marpacbridge;

import android.Manifest;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.AlarmManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.animation.LinearInterpolator;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.nitsu.marpacbridge.data.MarpacPrefs;
import com.nitsu.marpacbridge.engine.MarpacCommandDispatcher;
import com.nitsu.marpacbridge.shortcut.ShortcutHelper;
import com.nitsu.marpacbridge.wear.WearDataLayerManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

/**
 * Main Phone UI modeled after SmartFan: Dark Theme default, Light/System selector,
 * EN/ES language switcher, Home Shortcuts, Schedules, BLE Setup & Logs, and Back-stack navigation.
 */
public class MainActivity extends AppCompatActivity {

    private static final int SCREEN_REMOTE = 0;
    private static final int SCREEN_DEVICE = 1;
    private static final int SCREEN_SCHEDULES = 2;
    private static final int SCREEN_SHORTCUTS = 3;
    private static final int SCREEN_SETTINGS = 4;

    private static final long SCAN_PERIOD = 10000L;

    private MarpacPrefs prefs;
    private final Deque<Integer> backStack = new ArrayDeque<>();
    private int currentScreen = SCREEN_REMOTE;
    private boolean isBindingUi = false;

    // Top bar & screen containers
    private ImageButton btnTopLeft;
    private ImageButton btnTopSchedules;
    private ImageButton btnTopShortcuts;
    private ImageButton btnTopSettings;
    private TextView tvTopTitle;
    private TextView tvTopSubtitle;
    private TextView tvStatusIcon;
    private View screenRemote;
    private View screenDevice;
    private View screenSchedules;
    private View screenShortcuts;
    private View screenSettings;

    // Remote views
    private View cardBleWarning;
    private TextView tvBleWarning;
    private View cardPairWarning;
    private View cardExactAlarmWarningRemote;
    private ImageView ivMachineHero;
    private TextView tvHeroStatus;
    private TextView tvHeroLastUpdate;
    private Button btnPowerOn;
    private Button btnPowerOff;
    private SeekBar seekVolume;
    private TextView tvVolumeVal;
    private Button btnPresetVol2;
    private Button btnPresetVol5;
    private Button btnPresetVol8;
    private Button btnPresetVol10;
    private ImageView ivTimerIcon;
    private TextView tvTimerVal;
    private Button btnTimerCancel;
    private TextView tvSchedulesSummary;

    // Device & Logs views
    private EditText etMacAddress;
    private Button btnScan;
    private Button btnQueryUnit;
    private Button btnDisconnect;
    private Button btnForget;
    private TextView tvUnitNumber;
    private ScrollView svLogs;
    private TextView tvLogs;

    // Schedules & Shortcuts views
    private View cardExactAlarmWarning;
    private TextView tvSchedulesEmpty;
    private LinearLayout llSchedulesContainer;
    private LinearLayout llShortcutsContainer;
    private SwitchMaterial swShortcutOpenApp;

    // Settings views
    private EditText etDeviceName;
    private RecyclerView rvTimerPresets;
    private TimerPresetAdapter timerPresetAdapter;
    private ItemTouchHelper timerPresetTouchHelper;
    private final List<TimerPresetItem> timerPresetItems = new ArrayList<>();
    private Button btnThemeDark;
    private Button btnThemeLight;
    private Button btnThemeSystem;
    private Button btnLangSystem;
    private Button btnLangEn;
    private Button btnLangEs;

    // Hero spin animator & BLE scanner
    private ObjectAnimator heroAnimator;
    private boolean animSpinning = false;
    private int animVol = -1;
    private BluetoothAdapter bluetoothAdapter;
    private BluetoothLeScanner bleScanner;
    private boolean isScanning = false;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Handler badgeHandler = new Handler(Looper.getMainLooper());
    private final Handler deliveryTextHandler = new Handler(Looper.getMainLooper());
    private final Handler timerTickerHandler = new Handler(Looper.getMainLooper());
    private boolean timerTickerRunning = false;
    private Runnable badgeDotRunnable;
    private int dotCount = 0;
    private long lastPhoneFeedbackTs = 0L;

    private final Runnable timerTickerRunnable = new Runnable() {
        @Override
        public void run() {
            long endAt = prefs.getTimerEndAtMs();
            if (endAt <= 0L) {
                timerTickerRunning = false;
                return;
            }
            if (System.currentTimeMillis() >= endAt) {
                timerTickerRunning = false;
                MarpacCommandDispatcher.executeTimerTrigger(MainActivity.this);
                bindTimerRow();
                return;
            }
            if (currentScreen == SCREEN_REMOTE) {
                bindTimerRow();
            }
            timerTickerHandler.postDelayed(this, 1000L);
        }
    };

    private final ActivityResultLauncher<String[]> permLauncher = registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(),
            result -> {
                updateWarnings();
                boolean granted = true;
                for (Boolean ok : result.values()) {
                    if (!Boolean.TRUE.equals(ok)) {
                        granted = false;
                        break;
                    }
                }
                if (!granted) {
                    Toast.makeText(this, R.string.toast_bt_required, Toast.LENGTH_LONG).show();
                }
            });

    private final ActivityResultLauncher<Intent> btEnableLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> updateWarnings());

    private final BroadcastReceiver bleReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (BLEService.ACTION_CMD_STATE.equals(action)) {
                String cmdState = intent.getStringExtra(BLEService.EXTRA_CMD_STATE);
                String errReason = intent.getStringExtra(BLEService.EXTRA_CMD_ERROR_REASON);
                updateStatusBadge(cmdState);
                handleCmdDeliveryFeedback(cmdState, errReason);
                if (currentScreen == SCREEN_REMOTE) {
                    bindDeliveryStatusLine();
                }
            } else if (BLEService.ACTION_UNIT_NUMBER_FOUND.equals(action)) {
                String unitNum = intent.getStringExtra(BLEService.EXTRA_UNIT_NUMBER);
                if (unitNum != null) {
                    prefs.setUnitNumber(unitNum);
                    if (tvUnitNumber != null) tvUnitNumber.setText(unitNum);
                    Toast.makeText(context, getString(R.string.toast_unit_saved, unitNum), Toast.LENGTH_SHORT).show();
                    refreshActiveScreen();
                }
            } else if (BLEService.ACTION_LOG.equals(action)) {
                String logLine = intent.getStringExtra(BLEService.EXTRA_LOG_LINE);
                if (logLine != null && tvLogs != null) {
                    tvLogs.append(logLine + "\n");
                    if (svLogs != null) {
                        svLogs.post(() -> svLogs.fullScroll(View.FOCUS_DOWN));
                    }
                }
            } else if (MarpacCommandDispatcher.ACTION_STATE_CHANGED.equals(action)
                    || MarpacCommandDispatcher.ACTION_STATE_RESPONSE.equals(action)) {
                refreshActiveScreen();
            }
        }
    };

    private final BroadcastReceiver btStateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            updateWarnings();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = new MarpacPrefs(this);
        MarpacPrefs.applyTheme(prefs.getThemeMode());
        MarpacPrefs.applyLanguage(prefs.getLanguageTag());
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        bluetoothAdapter = BluetoothAdapter.getDefaultAdapter();
        bindViews();
        wireEvents();
        setupBackNavigation();
        requestBlePermissionsIfNeeded();

        ShortcutHelper.updateDynamicShortcuts(this);
        WearDataLayerManager.syncStateAsync(this);
        showScreen(SCREEN_REMOTE, true);
    }

    @Override
    protected void onStart() {
        super.onStart();
        IntentFilter filter = new IntentFilter();
        filter.addAction(BLEService.ACTION_STATUS_UPDATE);
        filter.addAction(BLEService.ACTION_UNIT_NUMBER_FOUND);
        filter.addAction(BLEService.ACTION_LOG);
        filter.addAction(BLEService.ACTION_CMD_STATE);
        filter.addAction(MarpacCommandDispatcher.ACTION_STATE_CHANGED);
        filter.addAction(MarpacCommandDispatcher.ACTION_STATE_RESPONSE);
        ContextCompat.registerReceiver(this, bleReceiver, filter, ContextCompat.RECEIVER_EXPORTED);

        IntentFilter btFilter = new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED);
        ContextCompat.registerReceiver(this, btStateReceiver, btFilter, ContextCompat.RECEIVER_EXPORTED);

        refreshActiveScreen();
        if (MarpacPrefs.CMD_PROGRESS.equals(prefs.getCmdStatus())) {
            updateStatusBadge(MarpacPrefs.CMD_PROGRESS);
        }
        updateWarnings();
    }

    @Override
    protected void onStop() {
        super.onStop();
        try {
            unregisterReceiver(bleReceiver);
        } catch (Exception ignored) {
        }
        try {
            unregisterReceiver(btStateReceiver);
        } catch (Exception ignored) {
        }
        badgeHandler.removeCallbacksAndMessages(null);
        deliveryTextHandler.removeCallbacksAndMessages(null);
        stopTimerTicker();
        stopHeroAnimation();
    }

    private void bindViews() {
        btnTopLeft = findViewById(R.id.btnTopLeft);
        btnTopSchedules = findViewById(R.id.btnTopSchedules);
        btnTopShortcuts = findViewById(R.id.btnTopShortcuts);
        btnTopSettings = findViewById(R.id.btnTopSettings);
        tvTopTitle = findViewById(R.id.tvTopTitle);
        tvTopSubtitle = findViewById(R.id.tvTopSubtitle);
        tvStatusIcon = findViewById(R.id.tvStatusIcon);
        screenRemote = findViewById(R.id.screenRemote);
        screenDevice = findViewById(R.id.screenDevice);
        screenSchedules = findViewById(R.id.screenSchedules);
        screenShortcuts = findViewById(R.id.screenShortcuts);
        screenSettings = findViewById(R.id.screenSettings);

        cardBleWarning = findViewById(R.id.cardBleWarning);
        tvBleWarning = findViewById(R.id.tvBleWarning);
        cardPairWarning = findViewById(R.id.cardPairWarning);
        cardExactAlarmWarningRemote = findViewById(R.id.cardExactAlarmWarningRemote);
        ivMachineHero = findViewById(R.id.ivMachineHero);
        tvHeroStatus = findViewById(R.id.tvHeroStatus);
        tvHeroLastUpdate = findViewById(R.id.tvHeroLastUpdate);
        btnPowerOn = findViewById(R.id.btnPowerOn);
        btnPowerOff = findViewById(R.id.btnPowerOff);
        seekVolume = findViewById(R.id.seekVolume);
        tvVolumeVal = findViewById(R.id.tvVolumeVal);
        btnPresetVol2 = findViewById(R.id.btnPresetVol2);
        btnPresetVol5 = findViewById(R.id.btnPresetVol5);
        btnPresetVol8 = findViewById(R.id.btnPresetVol8);
        btnPresetVol10 = findViewById(R.id.btnPresetVol10);
        ivTimerIcon = findViewById(R.id.ivTimerIcon);
        tvTimerVal = findViewById(R.id.tvTimerVal);
        btnTimerCancel = findViewById(R.id.btnTimerCancel);
        tvSchedulesSummary = findViewById(R.id.tvSchedulesSummary);

        etMacAddress = findViewById(R.id.etMacAddress);
        btnScan = findViewById(R.id.btnScan);
        btnQueryUnit = findViewById(R.id.btnQueryUnit);
        btnDisconnect = findViewById(R.id.btnDisconnect);
        btnForget = findViewById(R.id.btnForget);
        tvUnitNumber = findViewById(R.id.tvUnitNumber);
        svLogs = findViewById(R.id.svLogs);
        tvLogs = findViewById(R.id.tvLogs);

        cardExactAlarmWarning = findViewById(R.id.cardExactAlarmWarning);
        tvSchedulesEmpty = findViewById(R.id.tvSchedulesEmpty);
        llSchedulesContainer = findViewById(R.id.llSchedulesContainer);
        llShortcutsContainer = findViewById(R.id.llShortcutsContainer);
        swShortcutOpenApp = findViewById(R.id.swShortcutOpenApp);

        etDeviceName = findViewById(R.id.etDeviceName);
        rvTimerPresets = findViewById(R.id.rvTimerPresets);
        setupTimerPresetsRecycler();
        btnThemeDark = findViewById(R.id.btnThemeDark);
        btnThemeLight = findViewById(R.id.btnThemeLight);
        btnThemeSystem = findViewById(R.id.btnThemeSystem);
        btnLangSystem = findViewById(R.id.btnLangSystem);
        btnLangEn = findViewById(R.id.btnLangEn);
        btnLangEs = findViewById(R.id.btnLangEs);
    }

    private void wireEvents() {
        btnTopLeft.setOnClickListener(v -> {
            if (currentScreen == SCREEN_REMOTE) {
                navigateTo(SCREEN_DEVICE);
            } else {
                handleBackAction();
            }
        });
        btnTopSchedules.setOnClickListener(v -> navigateTo(SCREEN_SCHEDULES));
        btnTopShortcuts.setOnClickListener(v -> navigateTo(SCREEN_SHORTCUTS));
        btnTopSettings.setOnClickListener(v -> navigateTo(SCREEN_SETTINGS));

        findViewById(R.id.btnFixBle).setOnClickListener(v -> fixBleReadiness());
        findViewById(R.id.btnSetupPair).setOnClickListener(v -> navigateTo(SCREEN_DEVICE));
        findViewById(R.id.btnGrantExactAlarmRemote).setOnClickListener(v -> openExactAlarmSettings());
        findViewById(R.id.btnGrantExactAlarm).setOnClickListener(v -> openExactAlarmSettings());

        findViewById(R.id.btnHeroQuery).setOnClickListener(v -> checkPairingAndExecute(() -> {
            saveMacFromInputIfValid();
            MarpacCommandDispatcher.execute(this, MarpacCommandDispatcher.CMD_QUERY_INFO, null);
        }));
        findViewById(R.id.btnPairHelp).setOnClickListener(v -> showPairHelpDialog());
        findViewById(R.id.btnHeroSync).setOnClickListener(v -> checkPairingAndExecute(() -> {
            saveMacFromInputIfValid();
            MarpacCommandDispatcher.execute(this, MarpacCommandDispatcher.CMD_SYNC_TIME, null);
        }));
        findViewById(R.id.btnHeroToggle).setOnClickListener(v -> checkPairingAndExecute(() -> {
            saveMacFromInputIfValid();
            MarpacCommandDispatcher.execute(this, MarpacCommandDispatcher.CMD_POWER_TOGGLE, null);
        }));
        findViewById(R.id.btnHeroLogs).setOnClickListener(v -> navigateTo(SCREEN_DEVICE));

        View.OnClickListener heroToggleClick = v -> checkPairingAndExecute(() -> {
            saveMacFromInputIfValid();
            MarpacCommandDispatcher.execute(this, MarpacCommandDispatcher.CMD_POWER_TOGGLE, null);
        });
        ivMachineHero.setOnClickListener(heroToggleClick);
        tvHeroStatus.setOnClickListener(heroToggleClick);

        btnPowerOn.setOnClickListener(v -> checkPairingAndExecute(() -> {
            saveMacFromInputIfValid();
            MarpacCommandDispatcher.execute(this, MarpacCommandDispatcher.CMD_POWER_ON, null);
        }));
        btnPowerOff.setOnClickListener(v -> checkPairingAndExecute(() -> {
            saveMacFromInputIfValid();
            MarpacCommandDispatcher.execute(this, MarpacCommandDispatcher.CMD_POWER_OFF, null);
        }));

        findViewById(R.id.btnVolDown).setOnClickListener(v -> checkPairingAndExecute(() -> {
            saveMacFromInputIfValid();
            MarpacCommandDispatcher.execute(this, MarpacCommandDispatcher.CMD_VOLUME_DOWN, null);
        }));
        findViewById(R.id.btnVolUp).setOnClickListener(v -> checkPairingAndExecute(() -> {
            saveMacFromInputIfValid();
            MarpacCommandDispatcher.execute(this, MarpacCommandDispatcher.CMD_VOLUME_UP, null);
        }));

        seekVolume.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                tvVolumeVal.setText(String.format(Locale.US, "%02d", progress + 1));
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                if (!isBindingUi) {
                    int target = seekBar.getProgress() + 1;
                    checkPairingAndExecute(() -> {
                        saveMacFromInputIfValid();
                        MarpacCommandDispatcher.execute(MainActivity.this, MarpacCommandDispatcher.CMD_VOLUME, String.valueOf(target));
                    });
                }
            }
        });

        btnPresetVol2.setOnClickListener(v -> setVolumePreset(2));
        btnPresetVol5.setOnClickListener(v -> setVolumePreset(5));
        btnPresetVol8.setOnClickListener(v -> setVolumePreset(8));
        btnPresetVol10.setOnClickListener(v -> setVolumePreset(10));

        findViewById(R.id.rowTimer).setOnClickListener(v -> showTimerDialog());
        btnTimerCancel.setOnClickListener(v -> {
            MarpacCommandDispatcher.execute(this, MarpacCommandDispatcher.CMD_TIMER_CANCEL, null);
            Toast.makeText(this, R.string.timer_cancelled_toast, Toast.LENGTH_SHORT).show();
        });

        findViewById(R.id.rowSyncClock).setOnClickListener(v -> checkPairingAndExecute(() -> {
            saveMacFromInputIfValid();
            MarpacCommandDispatcher.execute(this, MarpacCommandDispatcher.CMD_SYNC_TIME, null);
        }));

        findViewById(R.id.cardSchedulesEntry).setOnClickListener(v -> navigateTo(SCREEN_SCHEDULES));
        findViewById(R.id.cardShortcutsEntry).setOnClickListener(v -> navigateTo(SCREEN_SHORTCUTS));

        // Device & BLE setup screen
        btnScan.setOnClickListener(v -> checkPermissionsAndScan());
        btnQueryUnit.setOnClickListener(v -> checkPairingAndExecute(() -> {
            saveMacFromInputIfValid();
            MarpacCommandDispatcher.execute(this, MarpacCommandDispatcher.CMD_QUERY_INFO, null);
        }));
        btnDisconnect.setOnClickListener(v -> new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.disconnect_title)
                .setMessage(R.string.disconnect_msg)
                .setPositiveButton(R.string.btn_disconnect, (d, w) ->
                        MarpacCommandDispatcher.execute(this, MarpacCommandDispatcher.CMD_DISCONNECT, null))
                .setNegativeButton(R.string.btn_cancel, null)
                .show());
        btnForget.setOnClickListener(v -> new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.forget_title)
                .setMessage(R.string.forget_msg)
                .setPositiveButton(R.string.btn_forget, (d, w) -> {
                    MarpacCommandDispatcher.execute(this, MarpacCommandDispatcher.CMD_UNPAIR, null);
                    tvUnitNumber.setText(R.string.unit_not_queried);
                    Toast.makeText(this, R.string.toast_forgotten, Toast.LENGTH_SHORT).show();
                    refreshActiveScreen();
                })
                .setNegativeButton(R.string.btn_cancel, null)
                .show());

        findViewById(R.id.btnCopyLogs).setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("Marpac Bridge Logs", tvLogs.getText().toString()));
                Toast.makeText(this, R.string.toast_logs_copied, Toast.LENGTH_SHORT).show();
            }
        });
        findViewById(R.id.btnClearLogs).setOnClickListener(v -> tvLogs.setText(""));

        // Schedules
        findViewById(R.id.btnAddSchedule).setOnClickListener(v -> showAddScheduleDialog(-1));

        // Settings
        findViewById(R.id.btnSaveDeviceName).setOnClickListener(v -> {
            prefs.setDeviceName(etDeviceName.getText().toString());
            ShortcutHelper.updateDynamicShortcuts(this);
            WearDataLayerManager.syncStateAsync(this);
            Toast.makeText(this, R.string.settings_name_saved, Toast.LENGTH_SHORT).show();
            refreshActiveScreen();
        });
        findViewById(R.id.btnSyncWearNow).setOnClickListener(v -> {
            WearDataLayerManager.syncStateAsync(this);
            Toast.makeText(this, R.string.settings_wear_synced, Toast.LENGTH_SHORT).show();
        });
        findViewById(R.id.btnAddTimerPreset).setOnClickListener(v -> addTimerPresetEditorRow(null, true));
        findViewById(R.id.btnSaveTimerPresets).setOnClickListener(v -> saveTimerPresetsFromUi());

        btnThemeDark.setOnClickListener(v -> {
            prefs.setThemeMode(MarpacPrefs.THEME_DARK);
            recreate();
        });
        btnThemeLight.setOnClickListener(v -> {
            prefs.setThemeMode(MarpacPrefs.THEME_LIGHT);
            recreate();
        });
        btnThemeSystem.setOnClickListener(v -> {
            prefs.setThemeMode(MarpacPrefs.THEME_SYSTEM);
            recreate();
        });

        btnLangSystem.setOnClickListener(v -> selectLanguage(MarpacPrefs.LANG_SYSTEM));
        btnLangEn.setOnClickListener(v -> selectLanguage(MarpacPrefs.LANG_EN));
        btnLangEs.setOnClickListener(v -> selectLanguage(MarpacPrefs.LANG_ES));

        findViewById(R.id.btnOpenBleSetup).setOnClickListener(v -> navigateTo(SCREEN_DEVICE));
        findViewById(R.id.btnApiDocs).setOnClickListener(v -> showApiDocsDialog());
    }

    private void selectLanguage(String tag) {
        prefs.setLanguageTag(tag);
        ShortcutHelper.updateDynamicShortcuts(this);
        WearDataLayerManager.syncStateAsync(this);
        refreshActiveScreen();
    }

    private void setupTimerPresetsRecycler() {
        if (rvTimerPresets == null) return;
        rvTimerPresets.setLayoutManager(new LinearLayoutManager(this));
        timerPresetAdapter = new TimerPresetAdapter();
        rvTimerPresets.setAdapter(timerPresetAdapter);

        final boolean[] movedDuringDrag = {false};
        timerPresetTouchHelper = new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(
                ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0) {
            @Override
            public boolean isLongPressDragEnabled() {
                return true;
            }

            @Override
            public boolean onMove(
                    @NonNull RecyclerView recyclerView,
                    @NonNull RecyclerView.ViewHolder viewHolder,
                    @NonNull RecyclerView.ViewHolder target) {
                int from = viewHolder.getAdapterPosition();
                int to = target.getAdapterPosition();
                if (from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION) {
                    return false;
                }
                java.util.Collections.swap(timerPresetItems, from, to);
                timerPresetAdapter.notifyItemMoved(from, to);
                movedDuringDrag[0] = true;
                return true;
            }

            @Override
            public void onSelectedChanged(RecyclerView.ViewHolder viewHolder, int actionState) {
                super.onSelectedChanged(viewHolder, actionState);
                if (actionState == ItemTouchHelper.ACTION_STATE_DRAG && viewHolder != null) {
                    movedDuringDrag[0] = false;
                    rvTimerPresets.requestDisallowInterceptTouchEvent(true);
                    viewHolder.itemView.setAlpha(0.92f);
                    viewHolder.itemView.setScaleX(1.02f);
                    viewHolder.itemView.setScaleY(1.02f);
                }
            }

            @Override
            public void clearView(
                    @NonNull RecyclerView recyclerView,
                    @NonNull RecyclerView.ViewHolder viewHolder) {
                super.clearView(recyclerView, viewHolder);
                viewHolder.itemView.setAlpha(1f);
                viewHolder.itemView.setScaleX(1f);
                viewHolder.itemView.setScaleY(1f);
                if (movedDuringDrag[0]) {
                    movedDuringDrag[0] = false;
                    persistTimerPresetsOrderSilently();
                }
            }

            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
            }
        });
        timerPresetTouchHelper.attachToRecyclerView(rvTimerPresets);
    }

    private void addTimerPresetEditorRow(Integer initialMinutes, boolean focusInput) {
        if (timerPresetAdapter == null) return;
        timerPresetItems.add(new TimerPresetItem(
                initialMinutes != null ? String.valueOf(initialMinutes) : "", focusInput));
        int idx = timerPresetItems.size() - 1;
        timerPresetAdapter.notifyItemInserted(idx);
    }

    private void persistTimerPresetsOrderSilently() {
        List<Integer> values = collectValidPresets(false);
        if (values == null) return;
        int[] arr = new int[values.size()];
        for (int i = 0; i < values.size(); i++) {
            arr[i] = values.get(i);
        }
        prefs.setTimerPresets(arr);
        WearDataLayerManager.syncStateAsync(this);
    }

    private List<Integer> collectValidPresets(boolean showToastOnInvalid) {
        List<Integer> values = new ArrayList<>();
        for (TimerPresetItem item : timerPresetItems) {
            String txt = item.text == null ? "" : item.text.trim();
            if (txt.isEmpty()) continue;
            int mins = -1;
            try {
                int val = Integer.parseInt(txt);
                if (val >= 1 && val <= 1440) {
                    mins = val;
                }
            } catch (Exception ignored) {
            }
            if (mins < 1) {
                if (showToastOnInvalid) {
                    Toast.makeText(this, R.string.timer_custom_invalid, Toast.LENGTH_SHORT).show();
                }
                return null;
            }
            values.add(mins);
        }
        return values;
    }

    private void saveTimerPresetsFromUi() {
        List<Integer> values = collectValidPresets(true);
        if (values == null) return;
        int[] arr = new int[values.size()];
        for (int i = 0; i < values.size(); i++) {
            arr[i] = values.get(i);
        }
        prefs.setTimerPresets(arr);
        WearDataLayerManager.syncStateAsync(this);
        Toast.makeText(this, R.string.settings_presets_saved, Toast.LENGTH_SHORT).show();
        bindSettings();
    }

    private static final class TimerPresetItem {
        String text;
        boolean focusOnBind;

        TimerPresetItem(String text, boolean focusOnBind) {
            this.text = text;
            this.focusOnBind = focusOnBind;
        }
    }

    private final class TimerPresetAdapter extends RecyclerView.Adapter<TimerPresetAdapter.VH> {
        final class VH extends RecyclerView.ViewHolder {
            final ImageView ivDragHandle;
            final EditText etMinutes;
            final ImageButton btnDelete;
            TimerPresetItem boundItem;
            boolean binding;

            VH(@NonNull View itemView) {
                super(itemView);
                ivDragHandle = itemView.findViewById(R.id.ivPresetDragHandle);
                etMinutes = itemView.findViewById(R.id.etPresetMinutes);
                btnDelete = itemView.findViewById(R.id.btnPresetDelete);

                etMinutes.addTextChangedListener(new android.text.TextWatcher() {
                    @Override
                    public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                    }

                    @Override
                    public void onTextChanged(CharSequence s, int start, int before, int count) {
                        if (!binding && boundItem != null) {
                            boundItem.text = s.toString();
                        }
                    }

                    @Override
                    public void afterTextChanged(android.text.Editable s) {
                    }
                });
            }
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_timer_preset_row, parent, false);
            return new VH(v);
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            TimerPresetItem item = timerPresetItems.get(position);
            holder.binding = true;
            holder.boundItem = item;
            holder.etMinutes.setText(item.text);
            holder.binding = false;

            if (item.focusOnBind) {
                item.focusOnBind = false;
                holder.etMinutes.post(() -> {
                    holder.etMinutes.requestFocus();
                    holder.etMinutes.setSelection(holder.etMinutes.getText().length());
                });
            }

            holder.ivDragHandle.setOnTouchListener((v, event) -> {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    holder.etMinutes.clearFocus();
                    if (rvTimerPresets != null) {
                        rvTimerPresets.requestDisallowInterceptTouchEvent(true);
                    }
                    if (timerPresetTouchHelper != null) {
                        timerPresetTouchHelper.startDrag(holder);
                    }
                    return true;
                }
                return false;
            });

            holder.btnDelete.setOnClickListener(v -> {
                int pos = holder.getAdapterPosition();
                if (pos != RecyclerView.NO_POSITION && pos < timerPresetItems.size()) {
                    timerPresetItems.remove(pos);
                    notifyItemRemoved(pos);
                    persistTimerPresetsOrderSilently();
                }
            });
        }

        @Override
        public int getItemCount() {
            return timerPresetItems.size();
        }
    }

    private int parseMinutesField(EditText field) {
        if (field == null) return -1;
        try {
            int val = Integer.parseInt(field.getText().toString().trim());
            return (val >= 1 && val <= 1440) ? val : -1;
        } catch (Exception e) {
            return -1;
        }
    }

    private void setVolumePreset(int level) {
        checkPairingAndExecute(() -> {
            saveMacFromInputIfValid();
            MarpacCommandDispatcher.execute(this, MarpacCommandDispatcher.CMD_VOLUME, String.valueOf(level));
        });
    }

    private void setupBackNavigation() {
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                handleBackAction();
            }
        });
    }

    private void handleBackAction() {
        if (!backStack.isEmpty()) {
            showScreen(backStack.pop(), false);
        } else if (currentScreen != SCREEN_REMOTE) {
            showScreen(SCREEN_REMOTE, false);
        } else {
            finish();
        }
    }

    private void navigateTo(int targetScreen) {
        if (targetScreen == currentScreen) return;
        backStack.push(currentScreen);
        showScreen(targetScreen, false);
    }

    private void showScreen(int screen, boolean clearStack) {
        if (clearStack) backStack.clear();
        currentScreen = screen;
        screenRemote.setVisibility(screen == SCREEN_REMOTE ? View.VISIBLE : View.GONE);
        screenDevice.setVisibility(screen == SCREEN_DEVICE ? View.VISIBLE : View.GONE);
        screenSchedules.setVisibility(screen == SCREEN_SCHEDULES ? View.VISIBLE : View.GONE);
        screenShortcuts.setVisibility(screen == SCREEN_SHORTCUTS ? View.VISIBLE : View.GONE);
        screenSettings.setVisibility(screen == SCREEN_SETTINGS ? View.VISIBLE : View.GONE);

        btnTopLeft.setImageResource(screen == SCREEN_REMOTE ? R.drawable.ic_bluetooth : R.drawable.ic_back);
        btnTopLeft.setContentDescription(getString(screen == SCREEN_REMOTE ? R.string.cd_device_setup : R.string.cd_back));
        refreshActiveScreen();
    }

    private void refreshActiveScreen() {
        String devName = prefs.getDeviceName();
        if (currentScreen == SCREEN_REMOTE) {
            tvTopTitle.setText(devName);
            if (prefs.isUnitQueried()) {
                tvTopSubtitle.setText(getString(R.string.subtitle_unit_fmt, prefs.getUnitNumber()));
            } else {
                tvTopSubtitle.setText(R.string.subtitle_not_paired);
            }
            tvTopSubtitle.setVisibility(View.VISIBLE);
            bindRemote();
        } else if (currentScreen == SCREEN_DEVICE) {
            tvTopTitle.setText(R.string.title_device);
            tvTopSubtitle.setText(devName);
            tvTopSubtitle.setVisibility(View.VISIBLE);
            bindDeviceScreen();
        } else if (currentScreen == SCREEN_SCHEDULES) {
            tvTopTitle.setText(R.string.title_schedules);
            tvTopSubtitle.setText(devName);
            tvTopSubtitle.setVisibility(View.VISIBLE);
            renderSchedules();
        } else if (currentScreen == SCREEN_SHORTCUTS) {
            tvTopTitle.setText(R.string.title_shortcuts);
            tvTopSubtitle.setText(devName);
            tvTopSubtitle.setVisibility(View.VISIBLE);
            bindShortcutsList();
        } else if (currentScreen == SCREEN_SETTINGS) {
            tvTopTitle.setText(R.string.title_settings);
            tvTopSubtitle.setText(devName);
            tvTopSubtitle.setVisibility(View.VISIBLE);
            bindSettings();
        }
        updateWarnings();
    }

    private void bindRemote() {
        isBindingUi = true;
        try {
            boolean powerOn = prefs.isPowerOn();
            int vol = prefs.getVolume();
            String lastUpdate = prefs.getLastUpdate();

            ivMachineHero.setColorFilter(ContextCompat.getColor(
                    this, powerOn ? R.color.mp_hero_on : R.color.mp_hero_off));
            updateHeroAnimation(powerOn, vol);

            tvHeroStatus.setText(getString(
                    powerOn ? R.string.hero_status_on : R.string.hero_status_off, vol));
            tvHeroStatus.setTextColor(ContextCompat.getColor(
                    this, powerOn ? R.color.mp_accent : R.color.mp_text_secondary));

            bindDeliveryStatusLine();

            styleTogglePair(btnPowerOn, btnPowerOff, powerOn);
            seekVolume.setProgress(vol - 1);
            tvVolumeVal.setText(String.format(Locale.US, "%02d", vol));

            stylePillButton(btnPresetVol2, vol == 2);
            stylePillButton(btnPresetVol5, vol == 5);
            stylePillButton(btnPresetVol8, vol == 8);
            stylePillButton(btnPresetVol10, vol == 10);

            bindTimerRow();
            updateSchedulesSummary();
        } finally {
            isBindingUi = false;
        }
    }

    private void bindTimerRow() {
        if (tvTimerVal == null) return;
        long endAt = prefs.getTimerEndAtMs();
        long remMs = endAt - System.currentTimeMillis();
        if (endAt > 0L && remMs > 0L) {
            String formatted = formatCountdown(remMs);
            String triggerTime = formatTriggerAtMs(endAt);
            boolean isOn = "on".equals(prefs.getTimerAction());
            tvTimerVal.setText(getString(
                    isOn ? R.string.timer_status_on_fmt : R.string.timer_status_off_fmt,
                    formatted, triggerTime));
            tvTimerVal.setTextColor(ContextCompat.getColor(this, isOn ? R.color.mp_accent : R.color.mp_amber));
            ivTimerIcon.setColorFilter(ContextCompat.getColor(this, isOn ? R.color.mp_accent : R.color.mp_amber));
            btnTimerCancel.setVisibility(View.VISIBLE);
            startTimerTicker();
        } else {
            tvTimerVal.setText(R.string.timer_off);
            tvTimerVal.setTextColor(ContextCompat.getColor(this, R.color.mp_text_secondary));
            ivTimerIcon.setColorFilter(ContextCompat.getColor(this, R.color.mp_text_secondary));
            btnTimerCancel.setVisibility(View.GONE);
            stopTimerTicker();
            if (endAt > 0L) {
                timerTickerHandler.post(() -> MarpacCommandDispatcher.executeTimerTrigger(MainActivity.this));
            }
        }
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

    private static String formatTriggerAtFromNow(int minutes) {
        return formatTriggerAtMs(System.currentTimeMillis() + minutes * 60_000L);
    }

    private static String formatTriggerAtMs(long epochMs) {
        return java.time.Instant.ofEpochMilli(epochMs)
                .atZone(java.time.ZoneId.systemDefault())
                .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"));
    }

    private void bindDeviceScreen() {
        etMacAddress.setText(prefs.getMacAddress());
        tvUnitNumber.setText(prefs.isUnitQueried()
                ? prefs.getUnitNumber()
                : getString(R.string.unit_not_queried));
    }

    private void bindShortcutsList() {
        llShortcutsContainer.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(this);
        for (ShortcutHelper.ShortcutPreset p : ShortcutHelper.getAvailablePresets()) {
            View row = inflater.inflate(R.layout.item_shortcut_card, llShortcutsContainer, false);
            ImageView iv = row.findViewById(R.id.ivShortcutItemIcon);
            TextView tv = row.findViewById(R.id.tvShortcutItemTitle);
            Button btnPin = row.findViewById(R.id.btnShortcutItemPin);

            iv.setImageResource(p.iconRes);
            tv.setText(p.titleRes);
            View.OnClickListener pinAction = v -> ShortcutHelper.pinShortcut(
                    this, p, swShortcutOpenApp != null && swShortcutOpenApp.isChecked());
            row.setOnClickListener(pinAction);
            btnPin.setOnClickListener(pinAction);
            llShortcutsContainer.addView(row);
        }
    }

    private void bindSettings() {
        isBindingUi = true;
        try {
            etDeviceName.setText(prefs.getDeviceName());
            if (timerPresetAdapter != null) {
                timerPresetItems.clear();
                for (int mins : prefs.getTimerPresets()) {
                    timerPresetItems.add(new TimerPresetItem(String.valueOf(mins), false));
                }
                timerPresetAdapter.notifyDataSetChanged();
            }

            int theme = prefs.getThemeMode();
            stylePillButton(btnThemeDark, theme == MarpacPrefs.THEME_DARK);
            stylePillButton(btnThemeLight, theme == MarpacPrefs.THEME_LIGHT);
            stylePillButton(btnThemeSystem, theme == MarpacPrefs.THEME_SYSTEM);

            String lang = prefs.getLanguageTag();
            stylePillButton(btnLangSystem, TextUtils.isEmpty(lang));
            stylePillButton(btnLangEn, MarpacPrefs.LANG_EN.equals(lang));
            stylePillButton(btnLangEs, MarpacPrefs.LANG_ES.equals(lang));
        } finally {
            isBindingUi = false;
        }
    }

    private void updateSchedulesSummary() {
        if (tvSchedulesSummary == null) return;
        try {
            JSONArray arr = new JSONArray(prefs.getSchedulesJson());
            int total = arr.length();
            if (total == 0) {
                tvSchedulesSummary.setText(R.string.schedules_summary_none);
                return;
            }
            int active = 0;
            for (int i = 0; i < total; i++) {
                if (arr.getJSONObject(i).optBoolean("enabled", true)) active++;
            }
            tvSchedulesSummary.setText(getString(R.string.schedules_summary_fmt, active, total));
        } catch (Exception e) {
            tvSchedulesSummary.setText(R.string.schedules_summary_none);
        }
    }

    private void styleTogglePair(Button onBtn, Button offBtn, boolean isOn) {
        int accent = ContextCompat.getColor(this, R.color.mp_accent);
        int danger = ContextCompat.getColor(this, R.color.mp_danger);
        int onAccent = ContextCompat.getColor(this, R.color.mp_on_accent);
        int muted = ContextCompat.getColor(this, R.color.mp_text_secondary);

        onBtn.setBackgroundTintList(ColorStateList.valueOf(isOn ? accent : Color.TRANSPARENT));
        onBtn.setTextColor(isOn ? onAccent : muted);

        offBtn.setBackgroundTintList(ColorStateList.valueOf(!isOn ? danger : Color.TRANSPARENT));
        offBtn.setTextColor(!isOn ? Color.WHITE : muted);
    }

    private void stylePillButton(Button btn, boolean active) {
        int activeBg = ContextCompat.getColor(this, R.color.mp_accent_soft);
        int idleBg = ContextCompat.getColor(this, R.color.mp_surface_alt);
        int activeTxt = ContextCompat.getColor(this, R.color.mp_accent);
        int idleTxt = ContextCompat.getColor(this, R.color.mp_text_secondary);

        btn.setBackgroundTintList(ColorStateList.valueOf(active ? activeBg : idleBg));
        btn.setTextColor(active ? activeTxt : idleTxt);
    }

    private void updateHeroAnimation(boolean powerOn, int volume) {
        int clamped = MarpacPrefs.clampVolume(volume);
        if (!powerOn) {
            stopHeroAnimation();
            return;
        }
        if (animSpinning && animVol == clamped && heroAnimator != null && heroAnimator.isRunning()) {
            return;
        }
        stopHeroAnimation();
        long durationMs = 2400L - (clamped - 1) * 200L; // vol 1 = 2400ms, vol 10 = 600ms
        heroAnimator = ObjectAnimator.ofFloat(ivMachineHero, View.ROTATION, 0f, 360f);
        heroAnimator.setDuration(Math.max(550L, durationMs));
        heroAnimator.setRepeatCount(ValueAnimator.INFINITE);
        heroAnimator.setInterpolator(new LinearInterpolator());
        heroAnimator.start();
        animSpinning = true;
        animVol = clamped;
    }

    private void stopHeroAnimation() {
        if (heroAnimator != null) {
            heroAnimator.cancel();
            heroAnimator = null;
        }
        animSpinning = false;
        animVol = -1;
    }

    private void updateWarnings() {
        boolean btOn = bluetoothAdapter != null && bluetoothAdapter.isEnabled();
        boolean hasPerms = hasRequiredBlePermissions();

        if (cardBleWarning != null) {
            if (!btOn) {
                cardBleWarning.setVisibility(View.VISIBLE);
                tvBleWarning.setText(R.string.ble_warning_bt_off);
            } else if (!hasPerms) {
                cardBleWarning.setVisibility(View.VISIBLE);
                tvBleWarning.setText(R.string.ble_warning_permission);
            } else {
                cardBleWarning.setVisibility(View.GONE);
            }
        }

        if (cardPairWarning != null) {
            boolean needsPair = !prefs.isMacValid() || !prefs.isUnitQueried();
            cardPairWarning.setVisibility(needsPair ? View.VISIBLE : View.GONE);
        }

        boolean needsExactAlarm = false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && (hasLocalEnabledSchedules() || prefs.isTimerActive())) {
            AlarmManager am = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
            needsExactAlarm = am != null && !am.canScheduleExactAlarms();
        }
        if (cardExactAlarmWarningRemote != null) {
            cardExactAlarmWarningRemote.setVisibility(needsExactAlarm ? View.VISIBLE : View.GONE);
        }
        if (cardExactAlarmWarning != null) {
            cardExactAlarmWarning.setVisibility(needsExactAlarm ? View.VISIBLE : View.GONE);
        }
    }

    private boolean hasLocalEnabledSchedules() {
        try {
            JSONArray arr = new JSONArray(prefs.getSchedulesJson());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                if (o.optBoolean("enabled", true) && "local".equals(o.optString("type", "hardware"))) {
                    return true;
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private boolean hasRequiredBlePermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
                    && ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
        }
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestBlePermissionsIfNeeded() {
        if (!hasRequiredBlePermissions()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                permLauncher.launch(new String[] {
                        Manifest.permission.BLUETOOTH_SCAN,
                        Manifest.permission.BLUETOOTH_CONNECT
                });
            } else {
                permLauncher.launch(new String[] { Manifest.permission.ACCESS_FINE_LOCATION });
            }
        }
    }

    private void fixBleReadiness() {
        if (bluetoothAdapter != null && !bluetoothAdapter.isEnabled()) {
            btEnableLauncher.launch(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE));
            return;
        }
        requestBlePermissionsIfNeeded();
    }

    private void openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                Intent intent = new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM);
                intent.setData(Uri.parse("package:" + getPackageName()));
                startActivity(intent);
            } catch (Exception e) {
                try {
                    startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM));
                } catch (Exception ignored) {
                }
            }
        }
    }

    private void saveMacFromInputIfValid() {
        if (etMacAddress != null) {
            String typed = etMacAddress.getText().toString().trim().toUpperCase(Locale.US);
            if (!TextUtils.isEmpty(typed)) {
                prefs.setMacAddress(typed);
            }
        }
    }

    private void checkPairingAndExecute(Runnable action) {
        if (!prefs.isUnitQueried()) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.pair_dialog_title)
                    .setMessage(R.string.pair_dialog_msg)
                    .setPositiveButton(R.string.btn_continue, (dialog, which) -> action.run())
                    .setNegativeButton(R.string.btn_cancel, null)
                    .show();
        } else {
            action.run();
        }
    }

    private void checkPermissionsAndScan() {
        if (!hasRequiredBlePermissions()) {
            requestBlePermissionsIfNeeded();
        } else {
            startBLEScan();
        }
    }

    private void startBLEScan() {
        if (bluetoothAdapter == null || !bluetoothAdapter.isEnabled()) {
            Toast.makeText(this, R.string.err_bluetooth_off, Toast.LENGTH_SHORT).show();
            return;
        }
        bleScanner = bluetoothAdapter.getBluetoothLeScanner();
        if (bleScanner == null || isScanning) return;

        isScanning = true;
        btnScan.setText(R.string.btn_scanning);
        btnScan.setEnabled(false);

        handler.postDelayed(() -> {
            if (isScanning) stopBLEScan();
        }, SCAN_PERIOD);

        try {
            bleScanner.startScan(scanCallback);
        } catch (SecurityException e) {
            Toast.makeText(this, R.string.err_permission_denied, Toast.LENGTH_LONG).show();
            stopBLEScan();
        }
    }

    private void stopBLEScan() {
        isScanning = false;
        if (btnScan != null) {
            btnScan.setText(R.string.btn_scan);
            btnScan.setEnabled(true);
        }
        if (bleScanner != null) {
            try {
                bleScanner.stopScan(scanCallback);
            } catch (SecurityException ignored) {
            }
        }
    }

    private final ScanCallback scanCallback = new ScanCallback() {
        @Override
        public void onScanResult(int callbackType, ScanResult result) {
            BluetoothDevice device = result.getDevice();
            try {
                String name = device.getName();
                if (name != null && (name.toLowerCase(Locale.US).contains("dohm")
                        || name.toLowerCase(Locale.US).contains("marpac")
                        || name.toLowerCase(Locale.US).contains("yogasleep"))) {
                    stopBLEScan();
                    String addr = device.getAddress();
                    prefs.setMacAddress(addr);
                    if (etMacAddress != null) etMacAddress.setText(addr);
                    Toast.makeText(MainActivity.this, getString(R.string.toast_found_device, name), Toast.LENGTH_SHORT).show();
                }
            } catch (SecurityException ignored) {
            }
        }
    };

    private void updateStatusBadge(String state) {
        if (tvStatusIcon == null || state == null) return;
        badgeHandler.removeCallbacksAndMessages(null);

        switch (state) {
            case "PROGRESS":
                tvStatusIcon.setVisibility(View.VISIBLE);
                tvStatusIcon.setTextColor(ContextCompat.getColor(this, R.color.mp_accent));
                dotCount = 0;
                badgeDotRunnable = new Runnable() {
                    @Override
                    public void run() {
                        dotCount = (dotCount + 1) % 4;
                        String[] frames = {"·", "··", "···", "····"};
                        tvStatusIcon.setText(frames[dotCount]);
                        badgeHandler.postDelayed(this, 380);
                    }
                };
                badgeHandler.post(badgeDotRunnable);
                break;

            case "OK":
                tvStatusIcon.setVisibility(View.VISIBLE);
                tvStatusIcon.setText("✓");
                tvStatusIcon.setTextColor(ContextCompat.getColor(this, R.color.mp_accent));
                badgeHandler.postDelayed(() -> tvStatusIcon.setVisibility(View.GONE), 2500);
                break;

            case "ERROR":
                tvStatusIcon.setVisibility(View.VISIBLE);
                tvStatusIcon.setText("✗");
                tvStatusIcon.setTextColor(ContextCompat.getColor(this, R.color.mp_danger));
                badgeHandler.postDelayed(() -> tvStatusIcon.setVisibility(View.GONE), 4000);
                break;

            default:
                tvStatusIcon.setVisibility(View.GONE);
                break;
        }
    }

    private void bindDeliveryStatusLine() {
        if (tvHeroLastUpdate == null) return;
        deliveryTextHandler.removeCallbacksAndMessages(null);
        String cmdStatus = prefs.getCmdStatus();
        long ageMs = System.currentTimeMillis() - prefs.getCmdStatusTs();
        String lastUpdate = prefs.getLastUpdate();

        if (MarpacPrefs.CMD_PROGRESS.equals(cmdStatus) && ageMs < 25000L) {
            tvHeroLastUpdate.setText(R.string.cmd_status_sending);
            tvHeroLastUpdate.setTextColor(ContextCompat.getColor(this, R.color.mp_amber));
        } else if (MarpacPrefs.CMD_OK.equals(cmdStatus) && ageMs < 8000L) {
            String timeTxt = TextUtils.isEmpty(lastUpdate) ? "--:--" : lastUpdate;
            tvHeroLastUpdate.setText(getString(R.string.cmd_status_delivered_fmt, timeTxt));
            tvHeroLastUpdate.setTextColor(ContextCompat.getColor(this, R.color.mp_accent));
            deliveryTextHandler.postDelayed(this::bindDeliveryStatusLine, Math.max(500L, 8000L - ageMs));
        } else if (MarpacPrefs.CMD_ERROR.equals(cmdStatus) && ageMs < 15000L) {
            tvHeroLastUpdate.setText(resolveFailureMessage(prefs.getCmdErrorReason()));
            tvHeroLastUpdate.setTextColor(ContextCompat.getColor(this, R.color.mp_danger));
            deliveryTextHandler.postDelayed(this::bindDeliveryStatusLine, Math.max(500L, 15000L - ageMs));
        } else {
            if (TextUtils.isEmpty(lastUpdate)) {
                tvHeroLastUpdate.setText(R.string.last_update_placeholder);
            } else {
                tvHeroLastUpdate.setText(getString(R.string.last_update_fmt, lastUpdate));
            }
            tvHeroLastUpdate.setTextColor(ContextCompat.getColor(this, R.color.mp_text_secondary));
        }
    }

    private String resolveFailureMessage(String reason) {
        if ("bt_off".equals(reason)) return getString(R.string.cmd_status_failed_bt);
        if ("no_perm".equals(reason)) return getString(R.string.cmd_status_failed_perm);
        if ("no_mac".equals(reason)) return getString(R.string.cmd_status_failed_mac);
        if ("write_failed".equals(reason)) return getString(R.string.cmd_status_failed_write);
        return getString(R.string.cmd_status_failed_range);
    }

    private void handleCmdDeliveryFeedback(String cmdState, String errReason) {
        long statusTs = prefs.getCmdStatusTs();
        if (statusTs <= 0L || statusTs == lastPhoneFeedbackTs) return;
        if (MarpacPrefs.CMD_OK.equals(cmdState)) {
            lastPhoneFeedbackTs = statusTs;
            triggerHaptic(true);
        } else if (MarpacPrefs.CMD_ERROR.equals(cmdState)) {
            lastPhoneFeedbackTs = statusTs;
            triggerHaptic(false);
            String msg = "write_failed".equals(errReason)
                    ? getString(R.string.toast_cmd_failed_write)
                    : ("bt_off".equals(errReason) ? getString(R.string.err_bluetooth_off)
                    : ("no_perm".equals(errReason) ? getString(R.string.err_permission_denied)
                    : ("no_mac".equals(errReason) ? getString(R.string.err_no_mac)
                    : getString(R.string.toast_cmd_failed_range))));
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
        }
    }

    private void triggerHaptic(boolean success) {
        try {
            Vibrator v = getSystemService(Vibrator.class);
            if (v == null || !v.hasVibrator()) return;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (success) {
                    v.vibrate(VibrationEffect.createOneShot(25L, VibrationEffect.DEFAULT_AMPLITUDE));
                } else {
                    v.vibrate(VibrationEffect.createWaveform(new long[]{0L, 65L, 55L, 110L}, -1));
                }
            } else {
                if (success) v.vibrate(25L);
                else v.vibrate(new long[]{0L, 65L, 55L, 110L}, -1);
            }
        } catch (Exception ignored) {
        }
    }

    private void showTimerDialog() {
        float dp = getResources().getDisplayMetrics().density;
        int pad16 = (int) (16 * dp);
        int pad12 = (int) (12 * dp);
        int pad8 = (int) (8 * dp);

        final String[] selectedAction = {
                prefs.isTimerActive() ? prefs.getTimerAction() : (prefs.isPowerOn() ? "off" : "on")
        };

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad16, pad12, pad16, pad8);

        TextView tvActionLabel = new TextView(this);
        tvActionLabel.setText(R.string.timer_action_label);
        tvActionLabel.setTextColor(ContextCompat.getColor(this, R.color.mp_text_secondary));
        tvActionLabel.setTextSize(13f);
        root.addView(tvActionLabel);

        LinearLayout actionRow = new LinearLayout(this);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams actionRowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        actionRowLp.setMargins(0, pad8, 0, pad12);
        actionRow.setLayoutParams(actionRowLp);

        Button btnActOff = new Button(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        btnActOff.setText(R.string.timer_action_off);
        LinearLayout.LayoutParams btnOffLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        btnOffLp.setMarginEnd(pad8 / 2);
        btnActOff.setLayoutParams(btnOffLp);

        Button btnActOn = new Button(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        btnActOn.setText(R.string.timer_action_on);
        LinearLayout.LayoutParams btnOnLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        btnOnLp.setMarginStart(pad8 / 2);
        btnActOn.setLayoutParams(btnOnLp);

        Runnable refreshActionButtons = () -> {
            boolean isOff = "off".equals(selectedAction[0]);
            stylePillButton(btnActOff, isOff);
            stylePillButton(btnActOn, !isOff);
        };
        refreshActionButtons.run();

        btnActOff.setOnClickListener(v -> {
            selectedAction[0] = "off";
            refreshActionButtons.run();
        });
        btnActOn.setOnClickListener(v -> {
            selectedAction[0] = "on";
            refreshActionButtons.run();
        });

        actionRow.addView(btnActOff);
        actionRow.addView(btnActOn);
        root.addView(actionRow);

        ScrollView scrollWrapper = new ScrollView(this);
        scrollWrapper.addView(root);

        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.timer_dialog_title)
                .setView(scrollWrapper)
                .setNegativeButton(R.string.btn_cancel, null);

        if (prefs.isTimerActive()) {
            builder.setNeutralButton(R.string.timer_cancel, (d, w) -> {
                MarpacCommandDispatcher.execute(this, MarpacCommandDispatcher.CMD_TIMER_CANCEL, null);
                Toast.makeText(this, R.string.timer_cancelled_toast, Toast.LENGTH_SHORT).show();
            });
        }

        final AlertDialog dialog = builder.create();

        int[] presetMins = prefs.getTimerPresets();
        Button[] presetButtons = new Button[presetMins.length];
        if (presetMins.length > 0) {
            LinearLayout presetsGrid = new LinearLayout(this);
            presetsGrid.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams gridLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            gridLp.setMargins(0, 0, 0, pad8);
            presetsGrid.setLayoutParams(gridLp);

            final int cols = 3;
            LinearLayout currentRow = null;
            for (int i = 0; i < presetMins.length; i++) {
                if (i % cols == 0) {
                    currentRow = new LinearLayout(this);
                    currentRow.setOrientation(LinearLayout.HORIZONTAL);
                    LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    rowLp.setMargins(0, 0, 0, pad8 / 2);
                    currentRow.setLayoutParams(rowLp);
                    presetsGrid.addView(currentRow);
                }
                final int mins = presetMins[i];
                Button btn = new Button(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
                btn.setText(getString(R.string.timer_preset_fmt, mins, formatTriggerAtFromNow(mins)));
                btn.setTextSize(12f);
                btn.setMaxLines(2);
                btn.setGravity(Gravity.CENTER);
                btn.setPadding(pad8 / 2, pad8, pad8 / 2, pad8);
                stylePillButton(btn, false);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                if ((i % cols) < cols - 1 && i < presetMins.length - 1) {
                    lp.setMarginEnd(pad8 / 2);
                }
                btn.setLayoutParams(lp);
                btn.setOnClickListener(v -> {
                    dialog.dismiss();
                    startCountdownTimer(selectedAction[0], mins);
                });
                presetButtons[i] = btn;
                currentRow.addView(btn);
            }
            root.addView(presetsGrid);
        }

        TextView tvCustomLabel = new TextView(this);
        tvCustomLabel.setText(R.string.timer_custom);
        tvCustomLabel.setTextColor(ContextCompat.getColor(this, R.color.mp_text_secondary));
        tvCustomLabel.setTextSize(13f);
        root.addView(tvCustomLabel);

        LinearLayout customRow = new LinearLayout(this);
        customRow.setOrientation(LinearLayout.HORIZONTAL);
        customRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams customRowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        customRowLp.setMargins(0, pad8 / 2, 0, 0);
        customRow.setLayoutParams(customRowLp);

        EditText etMinutes = new EditText(this);
        etMinutes.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        etMinutes.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(4)});
        etMinutes.setHint(R.string.timer_custom_hint);
        etMinutes.setText(String.valueOf(prefs.getTimerCustomMinutes()));
        etMinutes.setSelection(etMinutes.getText().length());
        etMinutes.setSelectAllOnFocus(true);
        etMinutes.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        etMinutes.setTextColor(ContextCompat.getColor(this, R.color.mp_text_primary));
        etMinutes.setHintTextColor(ContextCompat.getColor(this, R.color.mp_text_secondary));
        etMinutes.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        customRow.addView(etMinutes);

        Button btnStartCustom = new Button(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        btnStartCustom.setText(R.string.timer_custom_start);
        stylePillButton(btnStartCustom, true);
        LinearLayout.LayoutParams startLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        startLp.setMarginStart(pad8);
        btnStartCustom.setLayoutParams(startLp);
        customRow.addView(btnStartCustom);
        root.addView(customRow);

        TextView tvPreview = new TextView(this);
        tvPreview.setPadding(0, pad8 / 2, 0, 0);
        tvPreview.setTextSize(12f);
        root.addView(tvPreview);

        Runnable updatePreview = () -> {
            int mins = parseMinutesField(etMinutes);
            if (mins >= 1) {
                tvPreview.setText(getString(R.string.timer_custom_preview_fmt, formatTriggerAtFromNow(mins)));
                tvPreview.setTextColor(ContextCompat.getColor(this, R.color.mp_accent));
                btnStartCustom.setAlpha(1f);
            } else {
                tvPreview.setText(R.string.timer_custom_invalid);
                tvPreview.setTextColor(ContextCompat.getColor(this, R.color.mp_danger));
                btnStartCustom.setAlpha(0.55f);
            }
        };
        updatePreview.run();

        etMinutes.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                updatePreview.run();
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {
            }
        });

        Runnable submitCustom = () -> {
            int mins = parseMinutesField(etMinutes);
            if (mins < 1) {
                Toast.makeText(this, R.string.timer_custom_invalid, Toast.LENGTH_SHORT).show();
                return;
            }
            prefs.setTimerCustomMinutes(mins);
            dialog.dismiss();
            startCountdownTimer(selectedAction[0], mins);
        };
        btnStartCustom.setOnClickListener(v -> submitCustom.run());
        etMinutes.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                submitCustom.run();
                return true;
            }
            return false;
        });

        final Runnable refreshPresetTimes = new Runnable() {
            @Override
            public void run() {
                if (!dialog.isShowing()) return;
                for (int i = 0; i < presetMins.length; i++) {
                    presetButtons[i].setText(getString(R.string.timer_preset_fmt, presetMins[i], formatTriggerAtFromNow(presetMins[i])));
                }
                updatePreview.run();
                handler.postDelayed(this, 5000L);
            }
        };
        dialog.setOnDismissListener(d -> handler.removeCallbacks(refreshPresetTimes));

        dialog.show();
        handler.postDelayed(refreshPresetTimes, 5000L);
    }

    private void startCountdownTimer(String action, int minutes) {
        checkPairingAndExecute(() -> {
            saveMacFromInputIfValid();
            String payload = action + ":" + minutes;
            MarpacCommandDispatcher.execute(this, MarpacCommandDispatcher.CMD_TIMER_SET, payload);
            String label = ("on".equals(action) ? getString(R.string.timer_action_on) : getString(R.string.timer_action_off))
                    + " • " + minutes + "m (" + formatTriggerAtFromNow(minutes) + ")";
            Toast.makeText(this, getString(R.string.timer_started_toast, label), Toast.LENGTH_SHORT).show();
        });
    }

    private void showPairHelpDialog() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.pair_help_title)
                .setMessage(R.string.pair_help_body)
                .setPositiveButton(R.string.btn_ok, null)
                .show();
    }

    private void showApiDocsDialog() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.api_docs_title)
                .setMessage(R.string.api_docs_body)
                .setPositiveButton(R.string.btn_ok, null)
                .show();
    }

    // ──────────────────────────────────────────────────────────────────────────
    // Schedules Management
    // ──────────────────────────────────────────────────────────────────────────

    private void renderSchedules() {
        if (llSchedulesContainer == null) return;
        llSchedulesContainer.removeAllViews();
        try {
            JSONArray arr = new JSONArray(prefs.getSchedulesJson());
            if (arr.length() == 0) {
                tvSchedulesEmpty.setVisibility(View.VISIBLE);
                return;
            }
            tvSchedulesEmpty.setVisibility(View.GONE);

            String[] dayNames = {
                    getString(R.string.day_sun),
                    getString(R.string.day_mon),
                    getString(R.string.day_tue),
                    getString(R.string.day_wed),
                    getString(R.string.day_thu),
                    getString(R.string.day_fri),
                    getString(R.string.day_sat)
            };

            LayoutInflater inflater = LayoutInflater.from(this);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject obj = arr.getJSONObject(i);
                int id = obj.getInt("id");
                int days = obj.getInt("days");
                boolean enabled = obj.optBoolean("enabled", true);
                String type = obj.optString("type", "hardware");

                boolean onEnabled = obj.optBoolean("on_enabled", true);
                int onHour = obj.optInt("on_hour", 22);
                int onMinute = obj.optInt("on_minute", 0);
                int onVolume = obj.optInt("on_volume", obj.optInt("volume", 5));
                boolean offEnabled = obj.optBoolean("off_enabled", true);
                int offHour = obj.optInt("off_hour", 7);
                int offMinute = obj.optInt("off_minute", 0);

                View card = inflater.inflate(R.layout.item_schedule_card, llSchedulesContainer, false);
                TextView tvTime = card.findViewById(R.id.tvScheduleTime);
                TextView tvType = card.findViewById(R.id.tvScheduleType);
                TextView tvMeta = card.findViewById(R.id.tvScheduleMeta);
                SwitchMaterial sw = card.findViewById(R.id.swScheduleEnabled);
                ImageButton btnEdit = card.findViewById(R.id.btnScheduleEdit);
                ImageButton btnDel = card.findViewById(R.id.btnScheduleDelete);

                StringBuilder timeText = new StringBuilder();
                if (onEnabled && offEnabled) {
                    timeText.append(String.format(Locale.US, "%02d:%02d → %02d:%02d", onHour, onMinute, offHour, offMinute));
                } else if (onEnabled) {
                    timeText.append(String.format(Locale.US, "%s %02d:%02d", getString(R.string.btn_on), onHour, onMinute));
                } else {
                    timeText.append(String.format(Locale.US, "%s %02d:%02d", getString(R.string.btn_off), offHour, offMinute));
                }
                tvTime.setText(timeText.toString());

                boolean isLocal = "local".equals(type);
                tvType.setText(isLocal ? R.string.schedule_type_local_short : R.string.schedule_type_hw_short);

                StringBuilder meta = new StringBuilder(formatDaysLabel(days, dayNames));
                if (onEnabled) {
                    boolean setVol = obj.optBoolean("on_set_volume", true);
                    if (setVol) {
                        meta.append(" • ").append(getString(R.string.label_speed)).append(" ").append(String.format(Locale.US, "%02d", onVolume));
                    } else {
                        meta.append(" • ").append(getString(R.string.schedule_keep_speed));
                    }
                }
                JSONArray onConds = obj.optJSONArray("on_conditions");
                JSONArray offConds = obj.optJSONArray("off_conditions");
                if (onConds != null && onConds.length() > 0) {
                    meta.append("\nON ").append(getString(R.string.schedule_cond_if)).append(" ").append(formatConditionsSummary(onConds));
                }
                if (offConds != null && offConds.length() > 0) {
                    meta.append("\nOFF ").append(getString(R.string.schedule_cond_if)).append(" ").append(formatConditionsSummary(offConds));
                }
                tvMeta.setText(meta.toString());

                sw.setChecked(enabled);
                sw.setOnCheckedChangeListener((cb, isChecked) -> {
                    try {
                        JSONArray a = new JSONArray(prefs.getSchedulesJson());
                        for (int j = 0; j < a.length(); j++) {
                            JSONObject o = a.getJSONObject(j);
                            if (o.getInt("id") == id) {
                                o.put("enabled", isChecked);
                                a.put(j, o);
                                break;
                            }
                        }
                        prefs.setSchedulesJson(a.toString());
                        if (isLocal) {
                            if (isChecked) {
                                if (onEnabled) ScheduleAlarmReceiver.scheduleAlarm(this, id * 10, onHour, onMinute);
                                if (offEnabled) ScheduleAlarmReceiver.scheduleAlarm(this, id * 10 + 1, offHour, offMinute);
                            } else {
                                ScheduleAlarmReceiver.cancelAlarm(this, id * 10);
                                ScheduleAlarmReceiver.cancelAlarm(this, id * 10 + 1);
                            }
                        } else {
                            MarpacCommandDispatcher.execute(this, MarpacCommandDispatcher.CMD_SYNC_SCHEDULES, null);
                        }
                        MarpacCommandDispatcher.notifyStateChanged(this, false);
                    } catch (Exception ignored) {
                    }
                });

                btnEdit.setOnClickListener(v -> showAddScheduleDialog(id));
                card.setOnClickListener(v -> showAddScheduleDialog(id));

                btnDel.setOnClickListener(v -> new MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.schedule_delete_title)
                        .setMessage(R.string.schedule_delete_msg)
                        .setPositiveButton(R.string.schedule_delete, (d2, w) -> {
                            try {
                                if (isLocal) {
                                    ScheduleAlarmReceiver.cancelAlarm(this, id * 10);
                                    ScheduleAlarmReceiver.cancelAlarm(this, id * 10 + 1);
                                }
                                JSONArray a = new JSONArray(prefs.getSchedulesJson());
                                JSONArray newArr = new JSONArray();
                                for (int j = 0; j < a.length(); j++) {
                                    if (a.getJSONObject(j).getInt("id") != id) newArr.put(a.getJSONObject(j));
                                }
                                prefs.setSchedulesJson(newArr.toString());
                                if (!isLocal) {
                                    MarpacCommandDispatcher.execute(this, MarpacCommandDispatcher.CMD_SYNC_SCHEDULES, null);
                                }
                                MarpacCommandDispatcher.notifyStateChanged(this, false);
                                renderSchedules();
                            } catch (Exception ignored) {
                            }
                        })
                        .setNegativeButton(R.string.btn_cancel, null)
                        .show());

                llSchedulesContainer.addView(card);
            }
        } catch (Exception e) {
            Toast.makeText(this, R.string.schedule_load_err, Toast.LENGTH_SHORT).show();
        }
    }

    private String formatConditionsSummary(JSONArray conds) {
        StringBuilder sb = new StringBuilder();
        for (int k = 0; k < conds.length(); k++) {
            JSONObject c = conds.optJSONObject(k);
            if (c == null) continue;
            if (k > 0) {
                JSONObject prev = conds.optJSONObject(k - 1);
                sb.append(" ").append(prev != null ? prev.optString("logic_op", "AND") : "AND").append(" ");
            }
            String openP = c.optString("open_paren", "");
            String var = c.optString("var", "speed");
            String op = c.optString("op", "==");
            String val = c.optString("val", "");
            String closeP = c.optString("close_paren", "");
            String varLabel;
            String valLabel = val;
            if ("power".equalsIgnoreCase(var)) {
                varLabel = getString(R.string.cond_var_power);
            } else if ("timer".equalsIgnoreCase(var)) {
                varLabel = getString(R.string.cond_var_timer);
                valLabel = ("ACTIVE".equalsIgnoreCase(val) || "ON".equalsIgnoreCase(val))
                        ? getString(R.string.cond_timer_active)
                        : getString(R.string.cond_timer_inactive);
            } else {
                varLabel = getString(R.string.cond_var_volume);
            }
            sb.append(openP).append(varLabel).append(" ").append(op).append(" ").append(valLabel).append(closeP);
        }
        return sb.toString();
    }

    private String formatDaysLabel(int days, String[] dayNames) {
        int mask = days & 127;
        if (mask == 127) return getString(R.string.day_every_day);
        if (mask == 62) return getString(R.string.day_weekdays);
        StringBuilder sb = new StringBuilder();
        for (int d = 0; d < 7; d++) {
            if ((mask & (1 << d)) != 0) {
                if (sb.length() > 0) sb.append(" ");
                sb.append(dayNames[d]);
            }
        }
        return sb.toString();
    }

    private ArrayAdapter<String> createSpinnerAdapter(Context context, String[] items) {
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(context, android.R.layout.simple_spinner_item, new ArrayList<>(Arrays.asList(items))) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                View v = super.getView(position, convertView, parent);
                if (v instanceof TextView) {
                    ((TextView) v).setTextColor(ContextCompat.getColor(context, R.color.mp_text_primary));
                    ((TextView) v).setTextSize(13f);
                }
                return v;
            }

            @Override
            public View getDropDownView(int position, View convertView, ViewGroup parent) {
                View v = super.getDropDownView(position, convertView, parent);
                if (v instanceof TextView) {
                    ((TextView) v).setTextColor(ContextCompat.getColor(context, R.color.mp_text_primary));
                    ((TextView) v).setTextSize(14f);
                    v.setBackgroundColor(ContextCompat.getColor(context, R.color.mp_surface));
                }
                return v;
            }
        };
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        return adapter;
    }

    private static class ConditionItemView {
        String openParen = "";
        String closeParen = "";
        String selectedVar = "speed";
        String logicOp = "AND";
        LinearLayout connectorBar;
        Spinner spOp;
        Spinner spValPower;
        Spinner spValSpeed;
        Spinner spValTimer;
    }

    private TextView createConditionPreviewView(Context context, float dp) {
        TextView tv = new TextView(context);
        tv.setTextSize(12f);
        tv.setTextColor(ContextCompat.getColor(context, R.color.mp_accent));
        tv.setTypeface(null, android.graphics.Typeface.BOLD);
        tv.setPadding((int) (10 * dp), (int) (6 * dp), (int) (10 * dp), (int) (6 * dp));
        tv.setBackgroundResource(R.drawable.bg_card);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, (int) (4 * dp), 0, (int) (4 * dp));
        tv.setLayoutParams(lp);
        tv.setVisibility(View.GONE);
        return tv;
    }

    private String getConditionVarLabel(String varKey) {
        if ("power".equalsIgnoreCase(varKey)) return getString(R.string.cond_var_power);
        if ("timer".equalsIgnoreCase(varKey)) return getString(R.string.cond_var_timer);
        return getString(R.string.cond_var_volume);
    }

    private String getConditionValLabel(ConditionItemView item) {
        if ("power".equals(item.selectedVar)) {
            return item.spValPower.getSelectedItem() != null ? item.spValPower.getSelectedItem().toString() : "OFF";
        } else if ("timer".equals(item.selectedVar)) {
            return item.spValTimer.getSelectedItem() != null
                    ? item.spValTimer.getSelectedItem().toString()
                    : getString(R.string.cond_timer_inactive);
        } else {
            return item.spValSpeed.getSelectedItem() != null ? item.spValSpeed.getSelectedItem().toString() : "5";
        }
    }

    private void refreshConditionSection(LinearLayout container, TextView tvPreview) {
        int count = container.getChildCount();
        if (tvPreview != null) {
            tvPreview.setVisibility(count > 0 ? View.VISIBLE : View.GONE);
        }
        StringBuilder sb = new StringBuilder();
        int parenDepth = 0;
        boolean unbalanced = false;

        for (int i = 0; i < count; i++) {
            View child = container.getChildAt(i);
            Object tag = child.getTag();
            if (!(tag instanceof ConditionItemView)) continue;
            ConditionItemView item = (ConditionItemView) tag;
            if (item.connectorBar != null) {
                item.connectorBar.setVisibility(i < count - 1 ? View.VISIBLE : View.GONE);
            }
            for (int p = 0; p < item.openParen.length(); p++) {
                if (item.openParen.charAt(p) == '(') parenDepth++;
            }
            String opStr = item.spOp.getSelectedItem() != null ? item.spOp.getSelectedItem().toString() : "==";
            sb.append(item.openParen)
                    .append(getConditionVarLabel(item.selectedVar))
                    .append(" ")
                    .append(opStr)
                    .append(" ")
                    .append(getConditionValLabel(item))
                    .append(item.closeParen);
            for (int p = 0; p < item.closeParen.length(); p++) {
                if (item.closeParen.charAt(p) == ')') {
                    parenDepth--;
                    if (parenDepth < 0) unbalanced = true;
                }
            }
            if (i < count - 1) {
                sb.append(" ").append(item.logicOp).append(" ");
            }
        }
        if (parenDepth != 0) unbalanced = true;

        if (tvPreview != null && count > 0) {
            String text = getString(R.string.schedule_cond_if) + " " + sb;
            if (unbalanced) {
                text += "  " + getString(R.string.schedule_cond_paren_mismatch);
                tvPreview.setTextColor(ContextCompat.getColor(this, R.color.mp_danger));
            } else {
                tvPreview.setTextColor(ContextCompat.getColor(this, R.color.mp_accent));
            }
            tvPreview.setText(text);
        }
    }

    private void addConditionRow(Context context, LinearLayout container, TextView tvPreview, String initialOpenParen,
                                 String initialVar, String initialOp, String initialVal,
                                 String initialCloseParen, String initialLogicOp) {
        float dp = context.getResources().getDisplayMetrics().density;
        int margin4 = (int) (4 * dp);
        int margin8 = (int) (8 * dp);
        int pad12 = (int) (12 * dp);

        ConditionItemView state = new ConditionItemView();
        state.openParen = ("(".equals(initialOpenParen) || "((".equals(initialOpenParen)) ? initialOpenParen : "";
        state.closeParen = (")".equals(initialCloseParen) || "))".equals(initialCloseParen)) ? initialCloseParen : "";
        state.selectedVar = "power".equalsIgnoreCase(initialVar) ? "power"
                : ("timer".equalsIgnoreCase(initialVar) ? "timer" : "speed");
        state.logicOp = "OR".equalsIgnoreCase(initialLogicOp) ? "OR" : "AND";

        LinearLayout wrapper = new LinearLayout(context);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams wrapperLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        wrapperLp.setMargins(0, margin4, 0, 0);
        wrapper.setLayoutParams(wrapperLp);

        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(pad12, pad12, pad12, pad12);
        card.setBackgroundResource(R.drawable.bg_card);

        LinearLayout headerRow = new LinearLayout(context);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);

        Button btnOpenParen = new Button(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        btnOpenParen.setMinWidth(0);
        btnOpenParen.setMinimumWidth(0);
        btnOpenParen.setMinHeight(0);
        btnOpenParen.setMinimumHeight(0);
        btnOpenParen.setPadding(0, 0, 0, 0);
        btnOpenParen.setTextSize(13f);
        LinearLayout.LayoutParams lpOpen = new LinearLayout.LayoutParams((int) (36 * dp), (int) (30 * dp));
        lpOpen.setMarginEnd(margin8);
        btnOpenParen.setLayoutParams(lpOpen);

        TextView tvSummary = new TextView(context);
        tvSummary.setTextColor(ContextCompat.getColor(context, R.color.mp_accent));
        tvSummary.setTextSize(13f);
        tvSummary.setTypeface(null, android.graphics.Typeface.BOLD);
        tvSummary.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        Button btnCloseParen = new Button(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        btnCloseParen.setMinWidth(0);
        btnCloseParen.setMinimumWidth(0);
        btnCloseParen.setMinHeight(0);
        btnCloseParen.setMinimumHeight(0);
        btnCloseParen.setPadding(0, 0, 0, 0);
        btnCloseParen.setTextSize(13f);
        LinearLayout.LayoutParams lpClose = new LinearLayout.LayoutParams((int) (36 * dp), (int) (30 * dp));
        lpClose.setMarginStart(margin8);
        lpClose.setMarginEnd(margin4);
        btnCloseParen.setLayoutParams(lpClose);

        Button btnDel = new Button(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        btnDel.setText("×");
        btnDel.setMinWidth(0);
        btnDel.setMinimumWidth(0);
        btnDel.setMinHeight(0);
        btnDel.setMinimumHeight(0);
        btnDel.setPadding(0, 0, 0, 0);
        btnDel.setTextSize(14f);
        btnDel.setTextColor(ContextCompat.getColor(context, R.color.mp_danger));
        btnDel.setLayoutParams(new LinearLayout.LayoutParams((int) (32 * dp), (int) (30 * dp)));
        btnDel.setOnClickListener(v -> {
            container.removeView(wrapper);
            refreshConditionSection(container, tvPreview);
        });

        headerRow.addView(btnOpenParen);
        headerRow.addView(tvSummary);
        headerRow.addView(btnCloseParen);
        headerRow.addView(btnDel);
        card.addView(headerRow);

        String volLabel = getString(R.string.cond_var_volume);
        String pwrLabel = getString(R.string.cond_var_power);
        String tmrLabel = getString(R.string.cond_var_timer);

        // Variable type pills: Power (ON/OFF) | Speed (1-10) | Timer (Active/Inactive)
        LinearLayout varRow = new LinearLayout(context);
        varRow.setOrientation(LinearLayout.HORIZONTAL);
        varRow.setPadding(0, margin8, 0, margin4);

        Button btnVarPower = new Button(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        btnVarPower.setText(pwrLabel);
        btnVarPower.setTextSize(11f);
        btnVarPower.setPadding(4, 0, 4, 0);
        LinearLayout.LayoutParams lpVarBtn1 = new LinearLayout.LayoutParams(0, (int) (36 * dp), 1f);
        lpVarBtn1.setMarginEnd(margin4);
        btnVarPower.setLayoutParams(lpVarBtn1);

        Button btnVarSpeed = new Button(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        btnVarSpeed.setText(volLabel);
        btnVarSpeed.setTextSize(11f);
        btnVarSpeed.setPadding(4, 0, 4, 0);
        LinearLayout.LayoutParams lpVarBtn2 = new LinearLayout.LayoutParams(0, (int) (36 * dp), 1f);
        lpVarBtn2.setMarginEnd(margin4);
        btnVarSpeed.setLayoutParams(lpVarBtn2);

        Button btnVarTimer = new Button(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        btnVarTimer.setText(tmrLabel);
        btnVarTimer.setTextSize(11f);
        btnVarTimer.setPadding(4, 0, 4, 0);
        btnVarTimer.setLayoutParams(new LinearLayout.LayoutParams(0, (int) (36 * dp), 1f));

        varRow.addView(btnVarPower);
        varRow.addView(btnVarSpeed);
        varRow.addView(btnVarTimer);
        card.addView(varRow);

        Spinner spOp = new Spinner(context);
        ArrayAdapter<String> adapterOpBinary = createSpinnerAdapter(context, new String[]{"==", "!="});
        ArrayAdapter<String> adapterOpSpeed = createSpinnerAdapter(context, new String[]{"==", "!=", "<", ">", "<=", ">="});

        Spinner spValPower = new Spinner(context);
        spValPower.setAdapter(createSpinnerAdapter(context, new String[]{"ON", "OFF"}));

        Spinner spValSpeed = new Spinner(context);
        spValSpeed.setAdapter(createSpinnerAdapter(context, new String[]{"1", "2", "3", "4", "5", "6", "7", "8", "9", "10"}));

        Spinner spValTimer = new Spinner(context);
        spValTimer.setAdapter(createSpinnerAdapter(context, new String[]{
                getString(R.string.cond_timer_active),
                getString(R.string.cond_timer_inactive)
        }));

        state.spOp = spOp;
        state.spValPower = spValPower;
        state.spValSpeed = spValSpeed;
        state.spValTimer = spValTimer;

        int initialOpIdx = 0;
        if ("power".equals(state.selectedVar)) {
            spOp.setAdapter(adapterOpBinary);
            initialOpIdx = "!=".equals(initialOp) ? 1 : 0;
            spOp.setSelection(initialOpIdx);
            spValPower.setSelection("OFF".equalsIgnoreCase(initialVal) ? 1 : 0);
        } else if ("timer".equals(state.selectedVar)) {
            spOp.setAdapter(adapterOpBinary);
            initialOpIdx = "!=".equals(initialOp) ? 1 : 0;
            spOp.setSelection(initialOpIdx);
            boolean activeInit = "ACTIVE".equalsIgnoreCase(initialVal) || "ON".equalsIgnoreCase(initialVal);
            spValTimer.setSelection(activeInit ? 0 : 1);
        } else {
            spOp.setAdapter(adapterOpSpeed);
            String[] ops = {"==", "!=", "<", ">", "<=", ">="};
            for (int j = 0; j < ops.length; j++) {
                if (ops[j].equals(initialOp)) {
                    initialOpIdx = j;
                    break;
                }
            }
            spOp.setSelection(initialOpIdx);
            int valIdx = 4;
            try {
                valIdx = Integer.parseInt(initialVal) - 1;
            } catch (Exception ignored) {
            }
            spValSpeed.setSelection(Math.max(0, Math.min(9, valIdx)));
        }

        LinearLayout row1 = new LinearLayout(context);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setGravity(Gravity.CENTER_VERTICAL);
        row1.setPadding(0, margin4, 0, 0);
        spOp.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 4.0f));
        LinearLayout.LayoutParams lpVal = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 6.0f);
        spValPower.setLayoutParams(lpVal);
        spValSpeed.setLayoutParams(lpVal);
        spValTimer.setLayoutParams(lpVal);
        row1.addView(spOp);
        row1.addView(spValPower);
        row1.addView(spValSpeed);
        row1.addView(spValTimer);
        card.addView(row1);
        wrapper.addView(card);

        // Connector bar placed BETWEEN two condition cards (visible only when another card follows)
        LinearLayout connectorBar = new LinearLayout(context);
        connectorBar.setOrientation(LinearLayout.HORIZONTAL);
        connectorBar.setGravity(Gravity.CENTER);
        connectorBar.setPadding(0, margin8, 0, margin4);

        Button btnLogicAnd = new Button(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        btnLogicAnd.setText(R.string.schedule_cond_and);
        btnLogicAnd.setMinWidth(0);
        btnLogicAnd.setMinimumWidth(0);
        btnLogicAnd.setMinHeight(0);
        btnLogicAnd.setMinimumHeight(0);
        btnLogicAnd.setTextSize(12f);
        btnLogicAnd.setPadding((int) (14 * dp), 0, (int) (14 * dp), 0);
        LinearLayout.LayoutParams lpAnd = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, (int) (32 * dp));
        lpAnd.setMarginEnd(margin8);
        btnLogicAnd.setLayoutParams(lpAnd);

        Button btnLogicOr = new Button(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        btnLogicOr.setText(R.string.schedule_cond_or);
        btnLogicOr.setMinWidth(0);
        btnLogicOr.setMinimumWidth(0);
        btnLogicOr.setMinHeight(0);
        btnLogicOr.setMinimumHeight(0);
        btnLogicOr.setTextSize(12f);
        btnLogicOr.setPadding((int) (14 * dp), 0, (int) (14 * dp), 0);
        btnLogicOr.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, (int) (32 * dp)));

        connectorBar.addView(btnLogicAnd);
        connectorBar.addView(btnLogicOr);
        wrapper.addView(connectorBar);
        state.connectorBar = connectorBar;

        Runnable applyParenUi = () -> {
            boolean hasOpen = !state.openParen.isEmpty();
            btnOpenParen.setText(hasOpen ? state.openParen : "(");
            stylePillButton(btnOpenParen, hasOpen);
            btnOpenParen.setAlpha(hasOpen ? 1.0f : 0.55f);

            boolean hasClose = !state.closeParen.isEmpty();
            btnCloseParen.setText(hasClose ? state.closeParen : ")");
            stylePillButton(btnCloseParen, hasClose);
            btnCloseParen.setAlpha(hasClose ? 1.0f : 0.55f);
        };

        Runnable applyLogicUi = () -> {
            boolean isAnd = !"OR".equalsIgnoreCase(state.logicOp);
            stylePillButton(btnLogicAnd, isAnd);
            stylePillButton(btnLogicOr, !isAnd);
        };

        Runnable updateSummary = () -> {
            String opStr = spOp.getSelectedItem() != null ? spOp.getSelectedItem().toString() : "==";
            tvSummary.setText(String.format(Locale.US, "%s%s %s %s%s",
                    state.openParen,
                    getConditionVarLabel(state.selectedVar),
                    opStr,
                    getConditionValLabel(state),
                    state.closeParen));
            refreshConditionSection(container, tvPreview);
        };

        Runnable applyVarUi = () -> {
            String cur = state.selectedVar;
            boolean isPwr = "power".equals(cur);
            boolean isTmr = "timer".equals(cur);
            boolean isSpd = !isPwr && !isTmr;

            stylePillButton(btnVarPower, isPwr);
            stylePillButton(btnVarSpeed, isSpd);
            stylePillButton(btnVarTimer, isTmr);

            spValPower.setVisibility(isPwr ? View.VISIBLE : View.GONE);
            spValSpeed.setVisibility(isSpd ? View.VISIBLE : View.GONE);
            spValTimer.setVisibility(isTmr ? View.VISIBLE : View.GONE);
            updateSummary.run();
        };

        btnOpenParen.setOnClickListener(v -> {
            if (state.openParen.isEmpty()) state.openParen = "(";
            else if ("(".equals(state.openParen)) state.openParen = "((";
            else state.openParen = "";
            applyParenUi.run();
            updateSummary.run();
        });
        btnCloseParen.setOnClickListener(v -> {
            if (state.closeParen.isEmpty()) state.closeParen = ")";
            else if (")".equals(state.closeParen)) state.closeParen = "))";
            else state.closeParen = "";
            applyParenUi.run();
            updateSummary.run();
        });

        btnLogicAnd.setOnClickListener(v -> {
            state.logicOp = "AND";
            applyLogicUi.run();
            refreshConditionSection(container, tvPreview);
        });
        btnLogicOr.setOnClickListener(v -> {
            state.logicOp = "OR";
            applyLogicUi.run();
            refreshConditionSection(container, tvPreview);
        });

        btnVarPower.setOnClickListener(v -> {
            if (!"power".equals(state.selectedVar)) {
                state.selectedVar = "power";
                spOp.setAdapter(adapterOpBinary);
                spOp.setSelection(0);
                applyVarUi.run();
            }
        });
        btnVarSpeed.setOnClickListener(v -> {
            if (!"speed".equals(state.selectedVar)) {
                state.selectedVar = "speed";
                spOp.setAdapter(adapterOpSpeed);
                spOp.setSelection(0);
                applyVarUi.run();
            }
        });
        btnVarTimer.setOnClickListener(v -> {
            if (!"timer".equals(state.selectedVar)) {
                state.selectedVar = "timer";
                spOp.setAdapter(adapterOpBinary);
                spOp.setSelection(0);
                applyVarUi.run();
            }
        });

        AdapterView.OnItemSelectedListener sumListener = new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                updateSummary.run();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        };

        spOp.setOnItemSelectedListener(sumListener);
        spValPower.setOnItemSelectedListener(sumListener);
        spValSpeed.setOnItemSelectedListener(sumListener);
        spValTimer.setOnItemSelectedListener(sumListener);

        wrapper.setTag(state);
        container.addView(wrapper);

        applyParenUi.run();
        applyLogicUi.run();
        applyVarUi.run();

        final int targetOpIdx = initialOpIdx;
        final String initVarSnapshot = state.selectedVar;
        spOp.post(() -> {
            if (initVarSnapshot.equals(state.selectedVar)) {
                spOp.setSelection(targetOpIdx);
                updateSummary.run();
            }
        });
    }

    private void showAddScheduleDialog(int editId) {
        float dp = getResources().getDisplayMetrics().density;
        int pad16 = (int) (16 * dp);
        int pad12 = (int) (12 * dp);
        int pad8 = (int) (8 * dp);

        JSONObject existingPlan = null;
        if (editId != -1) {
            try {
                JSONArray arr = new JSONArray(prefs.getSchedulesJson());
                for (int i = 0; i < arr.length(); i++) {
                    if (arr.getJSONObject(i).getInt("id") == editId) {
                        existingPlan = arr.getJSONObject(i);
                        break;
                    }
                }
            } catch (Exception ignored) {
            }
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad16, pad12, pad16, pad8);

        TextView tvTypeLabel = new TextView(this);
        tvTypeLabel.setText(R.string.schedule_mode_label);
        tvTypeLabel.setTextColor(ContextCompat.getColor(this, R.color.mp_text_secondary));
        tvTypeLabel.setTextSize(13f);
        root.addView(tvTypeLabel);

        RadioGroup rgType = new RadioGroup(this);
        rgType.setOrientation(RadioGroup.HORIZONTAL);
        RadioButton rbHardware = new RadioButton(this);
        rbHardware.setText(R.string.schedule_mode_hw);
        rbHardware.setTextColor(ContextCompat.getColor(this, R.color.mp_text_primary));
        rbHardware.setId(View.generateViewId());

        RadioButton rbLocal = new RadioButton(this);
        rbLocal.setText(R.string.schedule_mode_local);
        rbLocal.setTextColor(ContextCompat.getColor(this, R.color.mp_text_primary));
        rbLocal.setId(View.generateViewId());

        rgType.addView(rbHardware);
        rgType.addView(rbLocal);
        root.addView(rgType);

        boolean isExistingLocal = existingPlan != null && "local".equals(existingPlan.optString("type"));
        if (isExistingLocal) rbLocal.setChecked(true);
        else rbHardware.setChecked(true);

        TextView tvHwCondHint = new TextView(this);
        tvHwCondHint.setText(R.string.schedule_hw_cond_hint);
        tvHwCondHint.setTextColor(ContextCompat.getColor(this, R.color.mp_text_secondary));
        tvHwCondHint.setTextSize(11f);
        tvHwCondHint.setPadding(0, 2, 0, pad8);
        tvHwCondHint.setVisibility(isExistingLocal ? View.GONE : View.VISIBLE);
        root.addView(tvHwCondHint);

        final int[] onTime = {
                existingPlan != null ? existingPlan.optInt("on_hour", 22) : 22,
                existingPlan != null ? existingPlan.optInt("on_minute", 0) : 0
        };
        final int[] offTime = {
                existingPlan != null ? existingPlan.optInt("off_hour", 7) : 7,
                existingPlan != null ? existingPlan.optInt("off_minute", 0) : 0
        };

        CheckBox cbOn = new CheckBox(this);
        cbOn.setText(R.string.schedule_turn_on);
        cbOn.setChecked(existingPlan != null ? existingPlan.optBoolean("on_enabled", true) : true);
        cbOn.setEnabled(isExistingLocal);
        cbOn.setTextColor(ContextCompat.getColor(this, R.color.mp_text_primary));
        cbOn.setTextSize(15f);
        root.addView(cbOn);

        LinearLayout layoutOnContainer = new LinearLayout(this);
        layoutOnContainer.setOrientation(LinearLayout.VERTICAL);
        layoutOnContainer.setPadding(pad12, 0, 0, 0);

        LinearLayout onTimeRow = new LinearLayout(this);
        onTimeRow.setOrientation(LinearLayout.HORIZONTAL);
        onTimeRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView tvOnTimeLbl = new TextView(this);
        tvOnTimeLbl.setText(getString(R.string.schedule_time_on) + " ");
        tvOnTimeLbl.setTextColor(ContextCompat.getColor(this, R.color.mp_text_secondary));
        Button btnTimeOn = new Button(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        btnTimeOn.setText(String.format(Locale.US, "%02d:%02d", onTime[0], onTime[1]));
        btnTimeOn.setTextColor(ContextCompat.getColor(this, R.color.mp_accent));
        btnTimeOn.setOnClickListener(v -> new android.app.TimePickerDialog(this, (view, h, m) -> {
            onTime[0] = h;
            onTime[1] = m;
            btnTimeOn.setText(String.format(Locale.US, "%02d:%02d", h, m));
        }, onTime[0], onTime[1], true).show());
        onTimeRow.addView(tvOnTimeLbl);
        onTimeRow.addView(btnTimeOn);
        layoutOnContainer.addView(onTimeRow);

        CheckBox cbSetVolume = new CheckBox(this);
        cbSetVolume.setText(R.string.schedule_set_volume);
        boolean existingSetVol = existingPlan == null || existingPlan.optBoolean("on_set_volume", true);
        cbSetVolume.setChecked(!isExistingLocal || existingSetVol);
        cbSetVolume.setEnabled(isExistingLocal);
        cbSetVolume.setTextColor(ContextCompat.getColor(this, R.color.mp_text_primary));
        cbSetVolume.setTextSize(13f);
        layoutOnContainer.addView(cbSetVolume);

        TextView tvVolLabel = new TextView(this);
        tvVolLabel.setText(R.string.schedule_vol_range);
        tvVolLabel.setTextColor(ContextCompat.getColor(this, R.color.mp_text_secondary));
        tvVolLabel.setTextSize(13f);
        tvVolLabel.setPadding(0, pad8 / 2, 0, pad8 / 2);
        layoutOnContainer.addView(tvVolLabel);

        final int[] selectedVol = {
                MarpacPrefs.clampVolume(existingPlan != null ? existingPlan.optInt("on_volume", 5) : prefs.getVolume())
        };

        LinearLayout layoutVolControls = new LinearLayout(this);
        layoutVolControls.setOrientation(LinearLayout.VERTICAL);
        layoutVolControls.setBackgroundResource(R.drawable.bg_card);
        layoutVolControls.setPadding(pad12, pad12, pad12, pad12);
        LinearLayout.LayoutParams volCardLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        volCardLp.setMargins(0, 0, 0, pad8);
        layoutVolControls.setLayoutParams(volCardLp);

        LinearLayout sliderRow = new LinearLayout(this);
        sliderRow.setOrientation(LinearLayout.HORIZONTAL);
        sliderRow.setGravity(Gravity.CENTER_VERTICAL);

        int accentColor = ContextCompat.getColor(this, R.color.mp_accent);

        Button btnVolMinus = new Button(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        btnVolMinus.setText(R.string.speed_down);
        btnVolMinus.setMinWidth(0);
        btnVolMinus.setMinimumWidth(0);
        btnVolMinus.setMinHeight(0);
        btnVolMinus.setMinimumHeight(0);
        btnVolMinus.setPadding(0, 0, 0, 0);
        btnVolMinus.setTextSize(16f);
        btnVolMinus.setTextColor(ContextCompat.getColor(this, R.color.mp_text_primary));
        btnVolMinus.setLayoutParams(new LinearLayout.LayoutParams((int) (38 * dp), (int) (36 * dp)));

        SeekBar seekScheduleVol = new SeekBar(this);
        seekScheduleVol.setMax(9);
        seekScheduleVol.setProgress(selectedVol[0] - 1);
        seekScheduleVol.setProgressTintList(ColorStateList.valueOf(accentColor));
        seekScheduleVol.setThumbTintList(ColorStateList.valueOf(accentColor));
        seekScheduleVol.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        Button btnVolPlus = new Button(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        btnVolPlus.setText(R.string.speed_up);
        btnVolPlus.setMinWidth(0);
        btnVolPlus.setMinimumWidth(0);
        btnVolPlus.setMinHeight(0);
        btnVolPlus.setMinimumHeight(0);
        btnVolPlus.setPadding(0, 0, 0, 0);
        btnVolPlus.setTextSize(16f);
        btnVolPlus.setTextColor(ContextCompat.getColor(this, R.color.mp_text_primary));
        btnVolPlus.setLayoutParams(new LinearLayout.LayoutParams((int) (38 * dp), (int) (36 * dp)));

        TextView tvScheduleVolVal = new TextView(this);
        tvScheduleVolVal.setText(String.format(Locale.US, "%02d", selectedVol[0]));
        tvScheduleVolVal.setTextColor(ContextCompat.getColor(this, R.color.mp_text_primary));
        tvScheduleVolVal.setTextSize(15f);
        tvScheduleVolVal.setTypeface(null, android.graphics.Typeface.BOLD);
        tvScheduleVolVal.setGravity(Gravity.END);
        tvScheduleVolVal.setLayoutParams(new LinearLayout.LayoutParams((int) (30 * dp), LinearLayout.LayoutParams.WRAP_CONTENT));

        sliderRow.addView(btnVolMinus);
        sliderRow.addView(seekScheduleVol);
        sliderRow.addView(btnVolPlus);
        sliderRow.addView(tvScheduleVolVal);
        layoutVolControls.addView(sliderRow);
        layoutOnContainer.addView(layoutVolControls);

        Runnable applyScheduleVolUi = () -> {
            int v = selectedVol[0];
            if (seekScheduleVol.getProgress() != v - 1) {
                seekScheduleVol.setProgress(v - 1);
            }
            tvScheduleVolVal.setText(String.format(Locale.US, "%02d", v));
        };
        applyScheduleVolUi.run();

        btnVolMinus.setOnClickListener(v -> {
            selectedVol[0] = MarpacPrefs.clampVolume(selectedVol[0] - 1);
            applyScheduleVolUi.run();
        });
        btnVolPlus.setOnClickListener(v -> {
            selectedVol[0] = MarpacPrefs.clampVolume(selectedVol[0] + 1);
            applyScheduleVolUi.run();
        });
        seekScheduleVol.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                selectedVol[0] = MarpacPrefs.clampVolume(progress + 1);
                tvScheduleVolVal.setText(String.format(Locale.US, "%02d", selectedVol[0]));
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });

        boolean showVolPicker = !isExistingLocal || existingSetVol;
        tvVolLabel.setVisibility(showVolPicker ? View.VISIBLE : View.GONE);
        layoutVolControls.setVisibility(showVolPicker ? View.VISIBLE : View.GONE);
        cbSetVolume.setOnCheckedChangeListener((cb, checked) -> {
            tvVolLabel.setVisibility(checked ? View.VISIBLE : View.GONE);
            layoutVolControls.setVisibility(checked ? View.VISIBLE : View.GONE);
        });

        LinearLayout layoutOnCondSection = new LinearLayout(this);
        layoutOnCondSection.setOrientation(LinearLayout.VERTICAL);
        layoutOnCondSection.setVisibility(isExistingLocal ? View.VISIBLE : View.GONE);

        TextView tvOnCondTitle = new TextView(this);
        tvOnCondTitle.setText(R.string.schedule_on_conditions);
        tvOnCondTitle.setTextColor(ContextCompat.getColor(this, R.color.mp_text_primary));
        tvOnCondTitle.setTextSize(13f);
        tvOnCondTitle.setPadding(0, pad8, 0, 4);
        layoutOnCondSection.addView(tvOnCondTitle);

        TextView tvOnCondPreview = createConditionPreviewView(this, dp);
        layoutOnCondSection.addView(tvOnCondPreview);

        LinearLayout containerOnConds = new LinearLayout(this);
        containerOnConds.setOrientation(LinearLayout.VERTICAL);
        layoutOnCondSection.addView(containerOnConds);

        if (existingPlan != null && existingPlan.has("on_conditions")) {
            loadConditionRows(existingPlan.optJSONArray("on_conditions"), containerOnConds, tvOnCondPreview);
        }

        layoutOnCondSection.addView(buildQuickAddConditionRow(containerOnConds, tvOnCondPreview, true, pad8));

        layoutOnContainer.addView(layoutOnCondSection);
        root.addView(layoutOnContainer);

        CheckBox cbOff = new CheckBox(this);
        cbOff.setText(R.string.schedule_turn_off);
        cbOff.setChecked(existingPlan != null ? existingPlan.optBoolean("off_enabled", true) : true);
        cbOff.setEnabled(isExistingLocal);
        cbOff.setTextColor(ContextCompat.getColor(this, R.color.mp_text_primary));
        cbOff.setTextSize(15f);
        LinearLayout.LayoutParams offCbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        offCbLp.setMargins(0, pad16, 0, 0);
        cbOff.setLayoutParams(offCbLp);
        root.addView(cbOff);

        LinearLayout layoutOffContainer = new LinearLayout(this);
        layoutOffContainer.setOrientation(LinearLayout.VERTICAL);
        layoutOffContainer.setPadding(pad12, 0, 0, 0);

        LinearLayout offTimeRow = new LinearLayout(this);
        offTimeRow.setOrientation(LinearLayout.HORIZONTAL);
        offTimeRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView tvOffTimeLbl = new TextView(this);
        tvOffTimeLbl.setText(getString(R.string.schedule_time_off) + " ");
        tvOffTimeLbl.setTextColor(ContextCompat.getColor(this, R.color.mp_text_secondary));
        Button btnTimeOff = new Button(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        btnTimeOff.setText(String.format(Locale.US, "%02d:%02d", offTime[0], offTime[1]));
        btnTimeOff.setTextColor(ContextCompat.getColor(this, R.color.mp_accent));
        btnTimeOff.setOnClickListener(v -> new android.app.TimePickerDialog(this, (view, h, m) -> {
            offTime[0] = h;
            offTime[1] = m;
            btnTimeOff.setText(String.format(Locale.US, "%02d:%02d", h, m));
        }, offTime[0], offTime[1], true).show());
        offTimeRow.addView(tvOffTimeLbl);
        offTimeRow.addView(btnTimeOff);
        layoutOffContainer.addView(offTimeRow);

        LinearLayout layoutOffCondSection = new LinearLayout(this);
        layoutOffCondSection.setOrientation(LinearLayout.VERTICAL);
        layoutOffCondSection.setVisibility(isExistingLocal ? View.VISIBLE : View.GONE);

        TextView tvOffCondTitle = new TextView(this);
        tvOffCondTitle.setText(R.string.schedule_off_conditions);
        tvOffCondTitle.setTextColor(ContextCompat.getColor(this, R.color.mp_text_primary));
        tvOffCondTitle.setTextSize(13f);
        tvOffCondTitle.setPadding(0, pad8, 0, 4);
        layoutOffCondSection.addView(tvOffCondTitle);

        TextView tvOffCondPreview = createConditionPreviewView(this, dp);
        layoutOffCondSection.addView(tvOffCondPreview);

        LinearLayout containerOffConds = new LinearLayout(this);
        containerOffConds.setOrientation(LinearLayout.VERTICAL);
        layoutOffCondSection.addView(containerOffConds);

        if (existingPlan != null && existingPlan.has("off_conditions")) {
            loadConditionRows(existingPlan.optJSONArray("off_conditions"), containerOffConds, tvOffCondPreview);
        }

        layoutOffCondSection.addView(buildQuickAddConditionRow(containerOffConds, tvOffCondPreview, false, pad8));

        layoutOffContainer.addView(layoutOffCondSection);
        root.addView(layoutOffContainer);

        rgType.setOnCheckedChangeListener((group, checkedId) -> {
            boolean isLocal = (checkedId == rbLocal.getId());
            tvHwCondHint.setVisibility(isLocal ? View.GONE : View.VISIBLE);
            cbOn.setEnabled(isLocal);
            cbOff.setEnabled(isLocal);
            cbSetVolume.setEnabled(isLocal);
            layoutOnCondSection.setVisibility(isLocal && cbOn.isChecked() ? View.VISIBLE : View.GONE);
            layoutOffCondSection.setVisibility(isLocal && cbOff.isChecked() ? View.VISIBLE : View.GONE);
            if (!isLocal) {
                cbOn.setChecked(true);
                cbOff.setChecked(true);
                cbSetVolume.setChecked(true);
                layoutOnContainer.setVisibility(View.VISIBLE);
                layoutOffContainer.setVisibility(View.VISIBLE);
            }
        });

        cbOn.setOnCheckedChangeListener((cb, isChecked) -> {
            layoutOnContainer.setVisibility(isChecked ? View.VISIBLE : View.GONE);
            layoutOnCondSection.setVisibility(rbLocal.isChecked() && isChecked ? View.VISIBLE : View.GONE);
        });
        cbOff.setOnCheckedChangeListener((cb, isChecked) -> {
            layoutOffContainer.setVisibility(isChecked ? View.VISIBLE : View.GONE);
            layoutOffCondSection.setVisibility(rbLocal.isChecked() && isChecked ? View.VISIBLE : View.GONE);
        });

        TextView tvDaysLabel = new TextView(this);
        tvDaysLabel.setText(R.string.schedule_repeat_on);
        tvDaysLabel.setTextColor(ContextCompat.getColor(this, R.color.mp_text_secondary));
        tvDaysLabel.setTextSize(13f);
        LinearLayout.LayoutParams daysLblLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        daysLblLp.setMargins(0, pad16, 0, pad8);
        tvDaysLabel.setLayoutParams(daysLblLp);
        root.addView(tvDaysLabel);

        int savedDays = existingPlan != null ? existingPlan.optInt("days", 127) : 127;
        String[] dayNames = {
                getString(R.string.day_sun), getString(R.string.day_mon), getString(R.string.day_tue),
                getString(R.string.day_wed), getString(R.string.day_thu), getString(R.string.day_fri),
                getString(R.string.day_sat)
        };
        CheckBox[] dayBoxes = new CheckBox[7];

        LinearLayout daysRow1 = new LinearLayout(this);
        daysRow1.setOrientation(LinearLayout.HORIZONTAL);
        for (int d = 0; d < 4; d++) {
            dayBoxes[d] = createDayCheckbox(dayNames[d], (savedDays & (1 << d)) != 0);
            daysRow1.addView(dayBoxes[d]);
        }
        root.addView(daysRow1);

        LinearLayout daysRow2 = new LinearLayout(this);
        daysRow2.setOrientation(LinearLayout.HORIZONTAL);
        for (int d = 4; d < 7; d++) {
            dayBoxes[d] = createDayCheckbox(dayNames[d], (savedDays & (1 << d)) != 0);
            daysRow2.addView(dayBoxes[d]);
        }
        View dummy = new View(this);
        dummy.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        daysRow2.addView(dummy);
        root.addView(daysRow2);

        ScrollView sv = new ScrollView(this);
        sv.addView(root);

        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(editId != -1 ? R.string.schedule_edit_title : R.string.schedule_add_title)
                .setView(sv)
                .setPositiveButton(R.string.btn_save, (dlg, which) -> saveScheduleFromDialog(
                        editId, rbLocal.isChecked(), cbOn.isChecked(), cbOff.isChecked(),
                        onTime, offTime, cbSetVolume.isChecked(), selectedVol[0], dayBoxes, containerOnConds, containerOffConds))
                .setNegativeButton(R.string.btn_cancel, null)
                .create();
        dialog.show();

        Window window = dialog.getWindow();
        if (window != null) {
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    private LinearLayout buildQuickAddConditionRow(LinearLayout targetContainer, TextView tvPreview, boolean isOnSection, int pad8) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, pad8 / 2, 0, pad8 / 2);

        Button btnPower = new Button(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        btnPower.setText(R.string.schedule_add_cond_power);
        btnPower.setTextSize(11f);
        btnPower.setTextColor(ContextCompat.getColor(this, R.color.mp_accent));
        btnPower.setPadding(4, 0, 4, 0);
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp1.setMarginEnd(pad8 / 2);
        btnPower.setLayoutParams(lp1);
        btnPower.setOnClickListener(v -> addConditionRow(
                this, targetContainer, tvPreview, "", "power", "==", isOnSection ? "OFF" : "ON", "", "AND"));

        Button btnSpeed = new Button(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        btnSpeed.setText(R.string.schedule_add_cond_speed);
        btnSpeed.setTextSize(11f);
        btnSpeed.setTextColor(ContextCompat.getColor(this, R.color.mp_accent));
        btnSpeed.setPadding(4, 0, 4, 0);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp2.setMarginEnd(pad8 / 2);
        btnSpeed.setLayoutParams(lp2);
        btnSpeed.setOnClickListener(v -> addConditionRow(
                this, targetContainer, tvPreview, "", "speed", isOnSection ? ">=" : "<=", isOnSection ? "5" : "3", "", "AND"));

        Button btnTimer = new Button(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        btnTimer.setText(R.string.schedule_add_cond_timer);
        btnTimer.setTextSize(11f);
        btnTimer.setTextColor(ContextCompat.getColor(this, R.color.mp_accent));
        btnTimer.setPadding(4, 0, 4, 0);
        btnTimer.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        btnTimer.setOnClickListener(v -> addConditionRow(
                this, targetContainer, tvPreview, "", "timer", "==", "INACTIVE", "", "AND"));

        row.addView(btnPower);
        row.addView(btnSpeed);
        row.addView(btnTimer);
        return row;
    }

    private CheckBox createDayCheckbox(String label, boolean checked) {
        CheckBox cb = new CheckBox(this);
        cb.setText(label);
        cb.setChecked(checked);
        cb.setTextColor(ContextCompat.getColor(this, R.color.mp_text_primary));
        cb.setTextSize(12f);
        cb.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        return cb;
    }

    private void loadConditionRows(JSONArray cArr, LinearLayout container, TextView tvPreview) {
        if (cArr == null) return;
        for (int c = 0; c < cArr.length(); c++) {
            try {
                JSONObject co = cArr.getJSONObject(c);
                addConditionRow(this, container, tvPreview,
                        co.optString("open_paren", ""),
                        co.optString("var", "speed"),
                        co.optString("op", "=="),
                        co.optString("val", "5"),
                        co.optString("close_paren", ""),
                        co.optString("logic_op", "AND"));
            } catch (Exception ignored) {
            }
        }
        refreshConditionSection(container, tvPreview);
    }

    private JSONArray serializeConditions(LinearLayout container) {
        JSONArray condArr = new JSONArray();
        for (int k = 0; k < container.getChildCount(); k++) {
            View r = container.getChildAt(k);
            Object tag = r.getTag();
            if (tag instanceof ConditionItemView) {
                ConditionItemView item = (ConditionItemView) tag;
                String varKey = item.selectedVar;
                String valStr;
                if ("power".equals(varKey)) {
                    valStr = item.spValPower.getSelectedItem() != null ? item.spValPower.getSelectedItem().toString() : "OFF";
                } else if ("timer".equals(varKey)) {
                    valStr = item.spValTimer.getSelectedItemPosition() == 0 ? "ACTIVE" : "INACTIVE";
                } else {
                    valStr = item.spValSpeed.getSelectedItem() != null ? item.spValSpeed.getSelectedItem().toString() : "5";
                }

                try {
                    JSONObject cObj = new JSONObject();
                    cObj.put("open_paren", item.openParen);
                    cObj.put("var", varKey);
                    cObj.put("op", item.spOp.getSelectedItem() != null ? item.spOp.getSelectedItem().toString() : "==");
                    cObj.put("val", valStr);
                    cObj.put("close_paren", item.closeParen);
                    cObj.put("logic_op", item.logicOp);
                    condArr.put(cObj);
                } catch (Exception ignored) {
                }
            }
        }
        return condArr;
    }

    private void saveScheduleFromDialog(
            int editId, boolean isLocal, boolean wantsOn, boolean wantsOff,
            int[] onTime, int[] offTime, boolean setVolume, int volume, CheckBox[] dayBoxes,
            LinearLayout containerOnConds, LinearLayout containerOffConds) {
        if (isLocal && !wantsOn && !wantsOff) {
            Toast.makeText(this, R.string.schedule_err_on_off, Toast.LENGTH_SHORT).show();
            return;
        }
        int days = 0;
        for (int d = 0; d < 7; d++) {
            if (dayBoxes[d].isChecked()) days |= (1 << d);
        }
        if (days == 0) {
            Toast.makeText(this, R.string.schedule_err_days, Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            JSONArray arr = new JSONArray(prefs.getSchedulesJson());
            if (!isLocal) {
                int hwCount = 0;
                for (int j = 0; j < arr.length(); j++) {
                    JSONObject obj = arr.getJSONObject(j);
                    if (obj.optInt("id") != editId && !"local".equals(obj.optString("type"))) {
                        hwCount++;
                    }
                }
                if (hwCount >= 3) {
                    Toast.makeText(this, R.string.schedule_err_hw_limit, Toast.LENGTH_LONG).show();
                    return;
                }
            }

            int newId = (editId != -1) ? editId : (int) (System.currentTimeMillis() % 100000);
            JSONObject plan = new JSONObject();
            plan.put("id", newId);
            plan.put("days", days);
            plan.put("enabled", true);
            plan.put("type", isLocal ? "local" : "hardware");
            plan.put("on_enabled", wantsOn);
            plan.put("on_hour", onTime[0]);
            plan.put("on_minute", onTime[1]);
            plan.put("on_set_volume", !isLocal || setVolume);
            plan.put("on_volume", volume);
            plan.put("off_enabled", wantsOff);
            plan.put("off_hour", offTime[0]);
            plan.put("off_minute", offTime[1]);

            if (isLocal) {
                plan.put("on_conditions", serializeConditions(containerOnConds));
                plan.put("off_conditions", serializeConditions(containerOffConds));
            }

            plan.put("action", wantsOn ? 1 : 0);
            plan.put("hour", wantsOn ? onTime[0] : offTime[0]);
            plan.put("minute", wantsOn ? onTime[1] : offTime[1]);
            plan.put("volume", volume);

            if (editId != -1) {
                for (int j = 0; j < arr.length(); j++) {
                    if (arr.getJSONObject(j).getInt("id") == editId) {
                        arr.put(j, plan);
                        break;
                    }
                }
            } else {
                arr.put(plan);
            }

            prefs.setSchedulesJson(arr.toString());
            if (isLocal) {
                if (wantsOn) ScheduleAlarmReceiver.scheduleAlarm(this, newId * 10, onTime[0], onTime[1]);
                if (wantsOff) ScheduleAlarmReceiver.scheduleAlarm(this, newId * 10 + 1, offTime[0], offTime[1]);
            } else {
                MarpacCommandDispatcher.execute(this, MarpacCommandDispatcher.CMD_SYNC_SCHEDULES, null);
            }
            MarpacCommandDispatcher.notifyStateChanged(this, false);
            renderSchedules();
            updateWarnings();
            Toast.makeText(this, R.string.schedule_saved, Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, R.string.schedule_save_err, Toast.LENGTH_SHORT).show();
        }
    }
}
