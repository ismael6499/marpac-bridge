package com.nitsu.marpacbridge.tile;

import androidx.annotation.NonNull;
import androidx.wear.protolayout.ActionBuilders;
import androidx.wear.protolayout.ColorBuilders;
import androidx.wear.protolayout.DimensionBuilders;
import androidx.wear.protolayout.LayoutElementBuilders;
import androidx.wear.protolayout.ModifiersBuilders;
import androidx.wear.protolayout.ResourceBuilders;
import androidx.wear.protolayout.TimelineBuilders;
import androidx.wear.tiles.RequestBuilders;
import androidx.wear.tiles.TileBuilders;
import androidx.wear.tiles.TileService;

import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.nitsu.marpacbridge.R;
import com.nitsu.marpacbridge.ui.WearMainActivity;
import com.nitsu.marpacbridge.wear.WatchDataClient;
import com.nitsu.marpacbridge.wear.WatchPrefsManager;
import com.nitsu.marpacbridge.wear.WearProtocol;

/**
 * Wear OS Quick Tile for 1-tap Noise Machine power toggle and speed - / + adjustments.
 */
public class MarpacWearTileService extends TileService {

    private static final String RESOURCES_VERSION = "1";
    private static final String ID_TOGGLE_POWER = "id_toggle_power";
    private static final String ID_VOL_DOWN = "id_vol_down";
    private static final String ID_VOL_UP = "id_vol_up";

    @NonNull
    @Override
    protected ListenableFuture<TileBuilders.Tile> onTileRequest(@NonNull RequestBuilders.TileRequest requestParams) {
        WatchPrefsManager prefs = new WatchPrefsManager(this);
        WearProtocol.WatchStatePayload state = prefs.getState();

        String clicked = requestParams.getCurrentState() != null
                ? requestParams.getCurrentState().getLastClickableId()
                : "";

        if (ID_TOGGLE_POWER.equals(clicked)) {
            state.powerOn = !state.powerOn;
            state.cmdStatus = "PROGRESS";
            state.cmdErrorReason = "";
            state.cmdStatusTs = System.currentTimeMillis();
            prefs.saveState(state);
            WatchDataClient.sendCommand(this, "power_toggle", "");
        } else if (ID_VOL_DOWN.equals(clicked)) {
            int next = Math.max(1, state.volume - 1);
            state.volume = next;
            state.cmdStatus = "PROGRESS";
            state.cmdErrorReason = "";
            state.cmdStatusTs = System.currentTimeMillis();
            prefs.saveState(state);
            WatchDataClient.sendCommand(this, "volume", String.valueOf(next));
        } else if (ID_VOL_UP.equals(clicked)) {
            int next = Math.min(10, state.volume + 1);
            state.volume = next;
            state.cmdStatus = "PROGRESS";
            state.cmdErrorReason = "";
            state.cmdStatusTs = System.currentTimeMillis();
            prefs.saveState(state);
            WatchDataClient.sendCommand(this, "volume", String.valueOf(next));
        } else {
            WatchDataClient.requestSync(this);
        }

        String header = state.powerOn
                ? getString(R.string.tile_header_on, state.deviceName, state.volume)
                : getString(R.string.tile_header_off, state.deviceName);
        long remMs = state.timerEndAtMs - System.currentTimeMillis();
        if (state.timerEndAtMs > 0L && remMs > 0L) {
            int minsLeft = (int) Math.max(1L, (remMs + 59_999L) / 60_000L);
            String act = "on".equals(state.timerAction)
                    ? getString(R.string.wear_state_on)
                    : getString(R.string.wear_state_off);
            String triggerAt = java.time.Instant.ofEpochMilli(state.timerEndAtMs)
                    .atZone(java.time.ZoneId.systemDefault())
                    .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"));
            header = getString(R.string.tile_header_timer_fmt, header, act, minsLeft, triggerAt);
        }

        String statusBadge = "";
        int statusColor = 0xFF94A3B8;
        long statusAgeMs = System.currentTimeMillis() - state.cmdStatusTs;
        if ("PROGRESS".equals(state.cmdStatus) && statusAgeMs < 25000L) {
            statusBadge = " • " + getString(R.string.tile_status_sending);
            statusColor = 0xFFF59E0B;
        } else if ("OK".equals(state.cmdStatus) && statusAgeMs < 8000L) {
            statusBadge = " • " + getString(R.string.tile_status_ok);
            statusColor = 0xFF10C3A6;
        } else if ("ERROR".equals(state.cmdStatus) && statusAgeMs < 15000L) {
            statusBadge = " • " + getString(R.string.tile_status_err);
            statusColor = 0xFFEF4444;
        }

        LayoutElementBuilders.Column root = new LayoutElementBuilders.Column.Builder()
                .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
                .addContent(new LayoutElementBuilders.Text.Builder()
                        .setText(header + statusBadge)
                        .setFontStyle(new LayoutElementBuilders.FontStyle.Builder()
                                .setSize(DimensionBuilders.sp(13f))
                                .setColor(ColorBuilders.argb(!statusBadge.isEmpty()
                                        ? statusColor
                                        : (state.powerOn ? 0xFF10C3A6 : 0xFF94A3B8)))
                                .build())
                        .build())
                .addContent(spacer(8f))
                .addContent(buildTileButton(
                        ID_TOGGLE_POWER,
                        state.powerOn ? getString(R.string.tile_power_on) : getString(R.string.tile_power_off),
                        state.powerOn ? 0xFF0F766E : 0xFF263238,
                        22f))
                .addContent(spacer(8f))
                .addContent(new LayoutElementBuilders.Row.Builder()
                        .addContent(buildTileButton(ID_VOL_DOWN, getString(R.string.wear_spd_down), 0xFF1E3A5F, 18f))
                        .addContent(hSpacer(8f))
                        .addContent(new LayoutElementBuilders.Text.Builder()
                                .setText(getString(R.string.tile_spd_fmt, state.volume))
                                .setFontStyle(new LayoutElementBuilders.FontStyle.Builder()
                                        .setSize(DimensionBuilders.sp(14f))
                                        .setColor(ColorBuilders.argb(0xFFF8FAFC))
                                        .build())
                                .build())
                        .addContent(hSpacer(8f))
                        .addContent(buildTileButton(ID_VOL_UP, getString(R.string.wear_spd_up), 0xFF1E3A5F, 18f))
                        .build())
                .addContent(spacer(10f))
                .addContent(buildOpenAppChip())
                .build();

        TileBuilders.Tile tile = new TileBuilders.Tile.Builder()
                .setResourcesVersion(RESOURCES_VERSION)
                .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(root))
                .build();

        return Futures.immediateFuture(tile);
    }

    @NonNull
    @Override
    protected ListenableFuture<ResourceBuilders.Resources> onTileResourcesRequest(
            @NonNull RequestBuilders.ResourcesRequest requestParams) {
        return Futures.immediateFuture(
                new ResourceBuilders.Resources.Builder().setVersion(RESOURCES_VERSION).build());
    }

    private LayoutElementBuilders.LayoutElement buildTileButton(String id, String label, int bgColorArgb, float hPadDp) {
        ModifiersBuilders.Clickable clickable = new ModifiersBuilders.Clickable.Builder()
                .setId(id)
                .setOnClick(new ActionBuilders.LoadAction.Builder().build())
                .build();

        ModifiersBuilders.Modifiers mods = new ModifiersBuilders.Modifiers.Builder()
                .setClickable(clickable)
                .setBackground(new ModifiersBuilders.Background.Builder()
                        .setColor(ColorBuilders.argb(bgColorArgb))
                        .setCorner(new ModifiersBuilders.Corner.Builder()
                                .setRadius(DimensionBuilders.dp(18f))
                                .build())
                        .build())
                .setPadding(new ModifiersBuilders.Padding.Builder()
                        .setStart(DimensionBuilders.dp(hPadDp))
                        .setEnd(DimensionBuilders.dp(hPadDp))
                        .setTop(DimensionBuilders.dp(9f))
                        .setBottom(DimensionBuilders.dp(9f))
                        .build())
                .build();

        return new LayoutElementBuilders.Box.Builder()
                .setModifiers(mods)
                .addContent(new LayoutElementBuilders.Text.Builder()
                        .setText(label)
                        .setFontStyle(new LayoutElementBuilders.FontStyle.Builder()
                                .setSize(DimensionBuilders.sp(13f))
                                .setColor(ColorBuilders.argb(0xFFFFFFFF))
                                .build())
                        .build())
                .build();
    }

    private LayoutElementBuilders.LayoutElement buildOpenAppChip() {
        ActionBuilders.LaunchAction launchAction = new ActionBuilders.LaunchAction.Builder()
                .setAndroidActivity(new ActionBuilders.AndroidActivity.Builder()
                        .setPackageName(getPackageName())
                        .setClassName(WearMainActivity.class.getName())
                        .build())
                .build();

        ModifiersBuilders.Modifiers mods = new ModifiersBuilders.Modifiers.Builder()
                .setClickable(new ModifiersBuilders.Clickable.Builder()
                        .setId("open_app")
                        .setOnClick(launchAction)
                        .build())
                .setBackground(new ModifiersBuilders.Background.Builder()
                        .setColor(ColorBuilders.argb(0xFF1E293B))
                        .setCorner(new ModifiersBuilders.Corner.Builder()
                                .setRadius(DimensionBuilders.dp(14f))
                                .build())
                        .build())
                .setPadding(new ModifiersBuilders.Padding.Builder()
                        .setStart(DimensionBuilders.dp(16f))
                        .setEnd(DimensionBuilders.dp(16f))
                        .setTop(DimensionBuilders.dp(6f))
                        .setBottom(DimensionBuilders.dp(6f))
                        .build())
                .build();

        return new LayoutElementBuilders.Box.Builder()
                .setModifiers(mods)
                .addContent(new LayoutElementBuilders.Text.Builder()
                        .setText(getString(R.string.tile_open_app))
                        .setFontStyle(new LayoutElementBuilders.FontStyle.Builder()
                                .setSize(DimensionBuilders.sp(11f))
                                .setColor(ColorBuilders.argb(0xFF99F6E4))
                                .build())
                        .build())
                .build();
    }

    private LayoutElementBuilders.Spacer spacer(float dp) {
        return new LayoutElementBuilders.Spacer.Builder().setHeight(DimensionBuilders.dp(dp)).build();
    }

    private LayoutElementBuilders.Spacer hSpacer(float dp) {
        return new LayoutElementBuilders.Spacer.Builder().setWidth(DimensionBuilders.dp(dp)).build();
    }
}
