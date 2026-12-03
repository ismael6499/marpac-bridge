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
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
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
import android.widget.NumberPicker;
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
    private Runnable badgeDotRunnable;
    private int dotCount = 0;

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
                updateStatusBadge(intent.getStringExtra(BLEService.EXTRA_CMD_STATE));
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

            if (TextUtils.isEmpty(lastUpdate)) {
                tvHeroLastUpdate.setText(R.string.last_update_placeholder);
            } else {
                tvHeroLastUpdate.setText(getString(R.string.last_update_fmt, lastUpdate));
            }

            styleTogglePair(btnPowerOn, btnPowerOff, powerOn);
            seekVolume.setProgress(vol - 1);
            tvVolumeVal.setText(String.format(Locale.US, "%02d", vol));

            stylePillButton(btnPresetVol2, vol == 2);
            stylePillButton(btnPresetVol5, vol == 5);
            stylePillButton(btnPresetVol8, vol == 8);
            stylePillButton(btnPresetVol10, vol == 10);

            updateSchedulesSummary();
        } finally {
            isBindingUi = false;
        }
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && hasLocalEnabledSchedules()) {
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
                    meta.append(" • ").append(getString(R.string.label_speed)).append(" ").append(String.format(Locale.US, "%02d", onVolume));
                }
                JSONArray onConds = obj.optJSONArray("on_conditions");
                JSONArray offConds = obj.optJSONArray("off_conditions");
                if ((onConds != null && onConds.length() > 0) || (offConds != null && offConds.length() > 0)) {
                    meta.append(" • ").append(getString(R.string.schedule_cond_if)).append(" …");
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

    private void addConditionRow(Context context, LinearLayout container, String initialOpenParen,
                                 String initialVar, String initialOp, String initialVal,
                                 String initialCloseParen, String initialLogicOp) {
        float dp = context.getResources().getDisplayMetrics().density;
        int margin4 = (int) (4 * dp);
        int pad12 = (int) (12 * dp);

        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(pad12, pad12, pad12, pad12);
        card.setBackgroundResource(R.drawable.bg_card);
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cardLp.setMargins(0, margin4 + 2, 0, margin4 + 4);
        card.setLayoutParams(cardLp);

        LinearLayout headerRow = new LinearLayout(context);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvSummary = new TextView(context);
        tvSummary.setTextColor(ContextCompat.getColor(context, R.color.mp_accent));
        tvSummary.setTextSize(13f);
        tvSummary.setTypeface(null, android.graphics.Typeface.BOLD);
        tvSummary.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        Button btnDel = new Button(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        btnDel.setText("×");
        btnDel.setPadding(0, 0, 0, 0);
        btnDel.setTextSize(14f);
        btnDel.setTextColor(ContextCompat.getColor(context, R.color.mp_danger));
        btnDel.setLayoutParams(new LinearLayout.LayoutParams((int) (34 * dp), (int) (34 * dp)));
        btnDel.setOnClickListener(v -> container.removeView(card));

        headerRow.addView(tvSummary);
        headerRow.addView(btnDel);
        card.addView(headerRow);

        Spinner spOpenParen = new Spinner(context);
        spOpenParen.setAdapter(createSpinnerAdapter(context, new String[]{"none", "(", "(("}));
        if ("(".equals(initialOpenParen)) spOpenParen.setSelection(1);
        else if ("((".equals(initialOpenParen)) spOpenParen.setSelection(2);
        else spOpenParen.setSelection(0);

        String volLabel = getString(R.string.cond_var_volume);
        String pwrLabel = getString(R.string.cond_var_power);

        Spinner spVar = new Spinner(context);
        spVar.setAdapter(createSpinnerAdapter(context, new String[]{volLabel, pwrLabel}));

        Spinner spOp = new Spinner(context);
        ArrayAdapter<String> adapterOpPower = createSpinnerAdapter(context, new String[]{"==", "!="});
        ArrayAdapter<String> adapterOpSpeed = createSpinnerAdapter(context, new String[]{"==", "!=", "<", ">", "<=", ">="});

        Spinner spValPower = new Spinner(context);
        spValPower.setAdapter(createSpinnerAdapter(context, new String[]{"ON", "OFF"}));

        Spinner spValSpeed = new Spinner(context);
        spValSpeed.setAdapter(createSpinnerAdapter(context, new String[]{"1", "2", "3", "4", "5", "6", "7", "8", "9", "10"}));

        boolean isPowerInit = "power".equalsIgnoreCase(initialVar);
        int initialOpIdx = 0;
        if (isPowerInit) {
            spOp.setAdapter(adapterOpPower);
            initialOpIdx = "!=".equals(initialOp) ? 1 : 0;
            spOp.setSelection(initialOpIdx);
            spValPower.setSelection("OFF".equalsIgnoreCase(initialVal) ? 1 : 0);
            spValPower.setVisibility(View.VISIBLE);
            spValSpeed.setVisibility(View.GONE);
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
            spValPower.setVisibility(View.GONE);
            spValSpeed.setVisibility(View.VISIBLE);
        }

        final int initialVarPos = isPowerInit ? 1 : 0;
        final int targetOpIdx = initialOpIdx;
        final int[] lastSelectedVarPos = {initialVarPos};
        spVar.setSelection(initialVarPos);

        LinearLayout row1 = new LinearLayout(context);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setGravity(Gravity.CENTER_VERTICAL);
        row1.setPadding(0, margin4, 0, margin4);
        spVar.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 3.5f));
        spOp.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 3.0f));
        LinearLayout.LayoutParams lpVal = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 3.5f);
        spValPower.setLayoutParams(lpVal);
        spValSpeed.setLayoutParams(lpVal);
        row1.addView(spVar);
        row1.addView(spOp);
        row1.addView(spValPower);
        row1.addView(spValSpeed);
        card.addView(row1);

        LinearLayout row2 = new LinearLayout(context);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setGravity(Gravity.CENTER_VERTICAL);
        row2.setPadding(0, margin4, 0, 0);

        TextView tvParen = new TextView(context);
        tvParen.setText(getString(R.string.schedule_cond_paren) + " ");
        tvParen.setTextColor(ContextCompat.getColor(context, R.color.mp_text_secondary));
        tvParen.setTextSize(12f);
        row2.addView(tvParen);
        row2.addView(spOpenParen);

        Spinner spCloseParen = new Spinner(context);
        spCloseParen.setAdapter(createSpinnerAdapter(context, new String[]{"none", ")", "))"}));
        if (")".equals(initialCloseParen)) spCloseParen.setSelection(1);
        else if ("))".equals(initialCloseParen)) spCloseParen.setSelection(2);
        else spCloseParen.setSelection(0);
        row2.addView(spCloseParen);

        TextView tvLogic = new TextView(context);
        tvLogic.setText("   " + getString(R.string.schedule_cond_logic) + " ");
        tvLogic.setTextColor(ContextCompat.getColor(context, R.color.mp_text_secondary));
        tvLogic.setTextSize(12f);
        row2.addView(tvLogic);

        Spinner spLogicOp = new Spinner(context);
        spLogicOp.setAdapter(createSpinnerAdapter(context, new String[]{"AND", "OR"}));
        spLogicOp.setSelection("OR".equalsIgnoreCase(initialLogicOp) ? 1 : 0);
        row2.addView(spLogicOp);
        card.addView(row2);

        Runnable updateSummary = () -> {
            boolean isPwr = (spVar.getSelectedItemPosition() == 1);
            String vStr = isPwr ? pwrLabel : volLabel;
            String opStr = spOp.getSelectedItem() != null ? spOp.getSelectedItem().toString() : "==";
            String valStr = isPwr
                    ? (spValPower.getSelectedItem() != null ? spValPower.getSelectedItem().toString() : "OFF")
                    : (spValSpeed.getSelectedItem() != null ? spValSpeed.getSelectedItem().toString() : "5");
            tvSummary.setText(String.format(Locale.US, "%s %s %s", vStr, opStr, valStr));
        };

        AdapterView.OnItemSelectedListener sumListener = new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                updateSummary.run();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        };

        spVar.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (position != lastSelectedVarPos[0]) {
                    lastSelectedVarPos[0] = position;
                    if (position == 1) {
                        spOp.setAdapter(adapterOpPower);
                        spOp.setSelection(0);
                        spValPower.setVisibility(View.VISIBLE);
                        spValSpeed.setVisibility(View.GONE);
                    } else {
                        spOp.setAdapter(adapterOpSpeed);
                        spOp.setSelection(0);
                        spValPower.setVisibility(View.GONE);
                        spValSpeed.setVisibility(View.VISIBLE);
                    }
                }
                updateSummary.run();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        spOp.setOnItemSelectedListener(sumListener);
        spValPower.setOnItemSelectedListener(sumListener);
        spValSpeed.setOnItemSelectedListener(sumListener);
        updateSummary.run();

        spOp.post(() -> {
            if (spVar.getSelectedItemPosition() == lastSelectedVarPos[0]) {
                spOp.setSelection(targetOpIdx);
                updateSummary.run();
            }
        });

        card.setTag(new Object[]{spOpenParen, spVar, spOp, spValPower, spValSpeed, spCloseParen, spLogicOp});
        container.addView(card);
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

        TextView tvVolLabel = new TextView(this);
        tvVolLabel.setText(R.string.schedule_vol_range);
        tvVolLabel.setTextColor(ContextCompat.getColor(this, R.color.mp_text_secondary));
        tvVolLabel.setTextSize(13f);
        layoutOnContainer.addView(tvVolLabel);

        NumberPicker npVol = new NumberPicker(this);
        npVol.setMinValue(1);
        npVol.setMaxValue(10);
        npVol.setValue(existingPlan != null ? existingPlan.optInt("on_volume", 5) : prefs.getVolume());
        npVol.setDescendantFocusability(NumberPicker.FOCUS_BLOCK_DESCENDANTS);
        layoutOnContainer.addView(npVol);

        LinearLayout layoutOnCondSection = new LinearLayout(this);
        layoutOnCondSection.setOrientation(LinearLayout.VERTICAL);
        layoutOnCondSection.setVisibility(isExistingLocal ? View.VISIBLE : View.GONE);

        TextView tvOnCondTitle = new TextView(this);
        tvOnCondTitle.setText(R.string.schedule_on_conditions);
        tvOnCondTitle.setTextColor(ContextCompat.getColor(this, R.color.mp_text_primary));
        tvOnCondTitle.setTextSize(13f);
        tvOnCondTitle.setPadding(0, pad8, 0, 4);
        layoutOnCondSection.addView(tvOnCondTitle);

        LinearLayout containerOnConds = new LinearLayout(this);
        containerOnConds.setOrientation(LinearLayout.VERTICAL);
        layoutOnCondSection.addView(containerOnConds);

        if (existingPlan != null && existingPlan.has("on_conditions")) {
            loadConditionRows(existingPlan.optJSONArray("on_conditions"), containerOnConds);
        }

        Button btnAddOnCond = new Button(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        btnAddOnCond.setText(R.string.schedule_add_on_cond);
        btnAddOnCond.setTextSize(12f);
        btnAddOnCond.setTextColor(ContextCompat.getColor(this, R.color.mp_accent));
        btnAddOnCond.setOnClickListener(v -> addConditionRow(this, containerOnConds, "", "speed", ">=", "5", "", "AND"));
        layoutOnCondSection.addView(btnAddOnCond);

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

        LinearLayout containerOffConds = new LinearLayout(this);
        containerOffConds.setOrientation(LinearLayout.VERTICAL);
        layoutOffCondSection.addView(containerOffConds);

        if (existingPlan != null && existingPlan.has("off_conditions")) {
            loadConditionRows(existingPlan.optJSONArray("off_conditions"), containerOffConds);
        }

        Button btnAddOffCond = new Button(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        btnAddOffCond.setText(R.string.schedule_add_off_cond);
        btnAddOffCond.setTextSize(12f);
        btnAddOffCond.setTextColor(ContextCompat.getColor(this, R.color.mp_accent));
        btnAddOffCond.setOnClickListener(v -> addConditionRow(this, containerOffConds, "", "speed", "<=", "3", "", "AND"));
        layoutOffCondSection.addView(btnAddOffCond);

        layoutOffContainer.addView(layoutOffCondSection);
        root.addView(layoutOffContainer);

        rgType.setOnCheckedChangeListener((group, checkedId) -> {
            boolean isLocal = (checkedId == rbLocal.getId());
            cbOn.setEnabled(isLocal);
            cbOff.setEnabled(isLocal);
            layoutOnCondSection.setVisibility(isLocal && cbOn.isChecked() ? View.VISIBLE : View.GONE);
            layoutOffCondSection.setVisibility(isLocal && cbOff.isChecked() ? View.VISIBLE : View.GONE);
            if (!isLocal) {
                cbOn.setChecked(true);
                cbOff.setChecked(true);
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
                        onTime, offTime, npVol.getValue(), dayBoxes, containerOnConds, containerOffConds))
                .setNegativeButton(R.string.btn_cancel, null)
                .create();
        dialog.show();

        Window window = dialog.getWindow();
        if (window != null) {
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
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

    private void loadConditionRows(JSONArray cArr, LinearLayout container) {
        if (cArr == null) return;
        for (int c = 0; c < cArr.length(); c++) {
            try {
                JSONObject co = cArr.getJSONObject(c);
                addConditionRow(this, container,
                        co.optString("open_paren", ""),
                        co.optString("var", "speed"),
                        co.optString("op", "=="),
                        co.optString("val", "5"),
                        co.optString("close_paren", ""),
                        co.optString("logic_op", "AND"));
            } catch (Exception ignored) {
            }
        }
    }

    private JSONArray serializeConditions(LinearLayout container) {
        JSONArray condArr = new JSONArray();
        for (int k = 0; k < container.getChildCount(); k++) {
            View r = container.getChildAt(k);
            Object[] tag = (Object[]) r.getTag();
            if (tag != null && tag.length == 7) {
                Spinner spOpenParen = (Spinner) tag[0];
                Spinner spVar = (Spinner) tag[1];
                Spinner spOp = (Spinner) tag[2];
                Spinner spValPower = (Spinner) tag[3];
                Spinner spValSpeed = (Spinner) tag[4];
                Spinner spCloseParen = (Spinner) tag[5];
                Spinner spLogicOp = (Spinner) tag[6];

                boolean isPower = (spVar.getSelectedItemPosition() == 1);
                String valStr = isPower
                        ? (spValPower.getSelectedItem() != null ? spValPower.getSelectedItem().toString() : "OFF")
                        : (spValSpeed.getSelectedItem() != null ? spValSpeed.getSelectedItem().toString() : "5");

                String openParenStr = (spOpenParen.getSelectedItem() != null && !"none".equalsIgnoreCase(spOpenParen.getSelectedItem().toString()))
                        ? spOpenParen.getSelectedItem().toString() : "";
                String closeParenStr = (spCloseParen.getSelectedItem() != null && !"none".equalsIgnoreCase(spCloseParen.getSelectedItem().toString()))
                        ? spCloseParen.getSelectedItem().toString() : "";

                try {
                    JSONObject cObj = new JSONObject();
                    cObj.put("open_paren", openParenStr);
                    cObj.put("var", isPower ? "power" : "speed");
                    cObj.put("op", spOp.getSelectedItem() != null ? spOp.getSelectedItem().toString() : "==");
                    cObj.put("val", valStr);
                    cObj.put("close_paren", closeParenStr);
                    cObj.put("logic_op", spLogicOp.getSelectedItem() != null ? spLogicOp.getSelectedItem().toString() : "AND");
                    condArr.put(cObj);
                } catch (Exception ignored) {
                }
            }
        }
        return condArr;
    }

    private void saveScheduleFromDialog(
            int editId, boolean isLocal, boolean wantsOn, boolean wantsOff,
            int[] onTime, int[] offTime, int volume, CheckBox[] dayBoxes,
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
