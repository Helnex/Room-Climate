package com.example.roomclimate.ui;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.example.roomclimate.R;
import com.example.roomclimate.models.CurrentTelemetryResponse;
import com.example.roomclimate.models.HistoryPoint;
import com.example.roomclimate.models.HistoryResponse;
import com.example.roomclimate.models.Reading;
import com.example.roomclimate.models.SettingsResponse;
import com.example.roomclimate.network.ApiClient;
import com.example.roomclimate.network.ApiErrors;
import com.example.roomclimate.network.AppPermissions;
import com.example.roomclimate.network.ServerConfig;
import com.example.roomclimate.network.ServerDiscovery;
import com.example.roomclimate.notify.ClimateMonitorService;
import com.example.roomclimate.notify.ThresholdChecker;
import com.example.roomclimate.update.AppUpdate;
import com.google.gson.JsonObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class DashboardActivity extends AppCompatActivity {
    private static final long POLL_MS = 10_000L;
    private static final int CHART_POINTS = 96;
    private static final long MOTION_WINDOW_MS = 15 * 60_000L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable pollTask = this::refresh;
    private List<JsonObject> rooms = new ArrayList<>();
    private List<JsonObject> sensors = new ArrayList<>();
    private Map<String, Set<String>> boundMetrics;
    private JsonObject selectedRoom;
    private String deviceId;
    private SettingsResponse settings;
    private int refreshVersion;
    private int chartHours = 24;
    private final Map<String, Call<HistoryResponse>> chartCalls = new HashMap<>();

    private TextView roomName;
    private TextView updated;
    private TextView status;
    private TextView statusDetails;
    private TextView connection;
    private LinearLayout roomChoices;
    private LinearLayout metricRows;
    private ClimateChartView chart;
    private ClimateChartView motionChart;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (SessionGuard.requireLogin(this)) {
            return;
        }
        setContentView(R.layout.activity_dashboard);
        roomName = findViewById(R.id.tvRoomName);
        updated = findViewById(R.id.tvUpdated);
        status = findViewById(R.id.tvStatus);
        statusDetails = findViewById(R.id.tvThresholds);
        connection = findViewById(R.id.tvConnection);
        roomChoices = findViewById(R.id.dashboardRoomChoices);
        metricRows = findViewById(R.id.extraMetrics);
        chart = new ClimateChartView(this);
        ((FrameLayout) findViewById(R.id.dashboardChart)).addView(chart,
                new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        motionChart = new ClimateChartView(this);
        motionChart.setAxis(0.0, 1.0);
        motionChart.setPinnedWindow(true);
        ((FrameLayout) findViewById(R.id.dashboardMotionChart)).addView(motionChart,
                new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        roomName.setOnClickListener(v -> {
            View picker = findViewById(R.id.dashboardRoomPicker);
            picker.setVisibility(picker.isShown() ? View.GONE : View.VISIBLE);
        });
        findViewById(R.id.btnDashboardNotifications).setOnClickListener(v ->
                startActivity(new Intent(this, NotificationsActivity.class)));
        findViewById(R.id.btnRefresh).setOnClickListener(v -> refresh());
        findViewById(R.id.dashboardChartPeriod).setOnClickListener(this::pickChartPeriod);
        BottomNav.bind(this, R.id.navDashboard);
        AppPermissions.request(this);
        ClimateMonitorService.start(this);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == AppPermissions.REQUEST_CODE && connection != null) {
            refresh();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (connection != null) {
            refresh();
            AppUpdate.checkIfDue(this);
        }
    }

    @Override
    protected void onPause() {
        handler.removeCallbacksAndMessages(null);
        refreshVersion++;
        for (Call<HistoryResponse> call : chartCalls.values()) {
            call.cancel();
        }
        chartCalls.clear();
        super.onPause();
    }

    private void refresh() {
        handler.removeCallbacks(pollTask);
        handler.postDelayed(pollTask, POLL_MS);
        int requestVersion = ++refreshVersion;
        if (AppPermissions.blocksServer(this)) {
            showError(getString(R.string.local_network_needed));
            return;
        }
        ActiveRoom.resolve(this, (activeDevice, availableRooms) -> {
            if (requestVersion != refreshVersion || isFinishing()) {
                return;
            }
            if (availableRooms == null) {
                showError(getString(R.string.status_offline));
                return;
            }
            rooms = Registry.list(availableRooms);
            JsonObject activeRoom = rooms.stream()
                    .filter(room -> roomDevices(room).stream().anyMatch(device -> Api.str(device, "device_id").equals(activeDevice)))
                    .findFirst().orElse(rooms.isEmpty() ? null : rooms.get(0));
            if (selectedRoom != null && deviceId == null) {
                String selectedId = Api.str(selectedRoom, "id");
                activeRoom = rooms.stream().filter(room -> Api.str(room, "id").equals(selectedId))
                        .findFirst().orElse(activeRoom);
            }
            List<JsonObject> activeDevices = roomDevices(activeRoom);
            String nextDevice = activeDevices.stream().map(device -> Api.str(device, "device_id"))
                    .filter(id -> id.equals(activeDevice)).findFirst()
                    .orElse(activeDevices.isEmpty() ? null : Api.str(activeDevices.get(0), "device_id"));
            showRoom(activeRoom, nextDevice, requestVersion);
        });
    }

    private List<JsonObject> roomDevices(JsonObject room) {
        return Registry.list(Registry.array(room, "devices"));
    }

    private void showRoom(JsonObject room, String nextDevice, int requestVersion) {
        boolean deviceChanged = !Objects.equals(deviceId, nextDevice);
        selectedRoom = room;
        deviceId = nextDevice;
        if (deviceChanged) {
            settings = null;
            updated.setText("");
            renderPrimaryMetrics(null, null);
            resetChart();
        }

        findViewById(R.id.dashboardRoomHeader).setVisibility(room == null ? View.GONE : View.VISIBLE);
        findViewById(R.id.dashboardPrimaryMetrics).setVisibility(deviceId == null ? View.GONE : View.VISIBLE);
        if (deviceChanged || deviceId == null) {
            findViewById(R.id.dashboardChartCard).setVisibility(View.GONE);
            findViewById(R.id.dashboardMotionCard).setVisibility(View.GONE);
        }
        connection.setVisibility(View.GONE);
        findViewById(R.id.btnRefresh).setVisibility(View.GONE);
        roomName.setText(room == null ? "" : Api.str(room, "name"));
        roomName.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.ic_chevron_down, 0);
        renderRoomChoices();
        renderSensors();
        if (deviceId == null) {
            setStatus(room == null ? getString(R.string.room_add) : getString(R.string.dash_no_sensors),
                    getString(room == null ? R.string.dash_add_room_details : R.string.dash_room_no_sensor), false);
            findViewById(R.id.dashboardStatusCard).setOnClickListener(room == null ? v -> addRoom() : v -> addSensor());
            renderExtras(null);
            return;
        }
        findViewById(R.id.dashboardStatusCard).setOnClickListener(null);
        if (deviceChanged || status.getText().length() == 0) {
            setStatus(getString(R.string.connection_checking_short), "", false);
            renderExtras(null);
        }
        loadSettings(deviceId, requestVersion);
    }

    private void renderRoomChoices() {
        roomChoices.removeAllViews();
        for (JsonObject room : rooms) {
            int sensorCount = sensorsInRoom(room).size();
            Rows.choice(roomChoices, R.drawable.ic_home_outline, Api.str(room, "name"),
                    getResources().getQuantityString(R.plurals.count_sensors, sensorCount, sensorCount),
                    room.equals(selectedRoom), v -> selectRoom(room));
        }
    }

    private void selectRoom(JsonObject room) {
        findViewById(R.id.dashboardRoomPicker).setVisibility(View.GONE);
        if (room.equals(selectedRoom)) {
            return;
        }
        List<JsonObject> devices = roomDevices(room);
        String roomDeviceId = devices.isEmpty() ? null : Api.str(devices.get(0), "device_id");
        if (roomDeviceId != null) {
            ServerConfig.save(this, ServerConfig.getBaseUrl(this), roomDeviceId);
        }
        showRoom(room, roomDeviceId, ++refreshVersion);
    }

    private List<JsonObject> sensorsInRoom(JsonObject room) {
        List<JsonObject> roomSensors = new ArrayList<>();
        if (room != null) {
            String roomId = Api.str(room, "id");
            for (JsonObject sensor : sensors) {
                if ("mine".equals(Api.str(sensor, "status")) && roomId.equals(Api.str(Registry.obj(sensor, "room"), "id"))) {
                    roomSensors.add(sensor);
                }
            }
        }
        return roomSensors;
    }

    private void renderSensors() {
        LinearLayout sensorRows = findViewById(R.id.dashboardSensors);
        sensorRows.removeAllViews();
        List<JsonObject> roomSensors = sensorsInRoom(selectedRoom);
        sensorRows.setVisibility(roomSensors.isEmpty() ? View.GONE : View.VISIBLE);
        for (JsonObject sensor : roomSensors) {
            Rows.add(sensorRows, Registry.icon(Api.str(sensor, "type")), Api.str(sensor, "name"),
                    Registry.metricLabel(this, sensor),
                    v -> startActivity(new Intent(this, DevicesActivity.class)));
        }
    }

    private void addRoom() {
        startActivity(new Intent(this, NewRoomActivity.class));
    }

    private void addSensor() {
        Intent intent = new Intent(this, AddSensorActivity.class);
        if (selectedRoom != null) {
            intent.putExtra(AddSensorActivity.EXTRA_ROOM_ID, selectedRoom.get("id").getAsInt());
        }
        startActivity(intent);
    }

    private void addMetric() {
        Intent intent = new Intent(this, AddMetricActivity.class);
        if (selectedRoom != null) {
            intent.putExtra(RoomPickActivity.EXTRA_ROOM_ID, selectedRoom.get("id").getAsInt());
        }
        startActivity(intent);
    }

    private void loadSettings(String requestedDevice, int requestVersion) {
        ApiClient.get(this).getSettings(requestedDevice).enqueue(new Callback<SettingsResponse>() {
            @Override
            public void onResponse(@NonNull Call<SettingsResponse> call,
                                   @NonNull Response<SettingsResponse> response) {
                if (requestVersion != refreshVersion || SessionGuard.handleUnauthorized(DashboardActivity.this, response)) {
                    return;
                }
                if (response.isSuccessful() && response.body() != null) {
                    settings = response.body();
                }
                loadSensors(requestedDevice, requestVersion);
            }

            @Override
            public void onFailure(@NonNull Call<SettingsResponse> call, @NonNull Throwable error) {
                if (requestVersion == refreshVersion) {
                    loadSensors(requestedDevice, requestVersion);
                }
            }
        });
    }

    private void loadSensors(String requestedDevice, int requestVersion) {
        ApiClient.get(this).getRegistrySensors().enqueue(new Callback<JsonObject>() {
            @Override
            public void onResponse(@NonNull Call<JsonObject> call, @NonNull Response<JsonObject> response) {
                if (requestVersion != refreshVersion || SessionGuard.handleUnauthorized(DashboardActivity.this, response)) {
                    return;
                }
                if (response.isSuccessful() && response.body() != null) {
                    sensors = Registry.list(Registry.array(response.body(), "sensors"));
                    boundMetrics = Registry.boundMetrics(sensors);
                    renderRoomChoices();
                    renderSensors();
                }
                loadMeasurements(requestedDevice, requestVersion);
            }

            @Override
            public void onFailure(@NonNull Call<JsonObject> call, @NonNull Throwable error) {
                if (requestVersion == refreshVersion) {
                    loadMeasurements(requestedDevice, requestVersion);
                }
            }
        });
    }

    private void loadMeasurements(String requestedDevice, int requestVersion) {
        boolean hasTemperature = hasBoundMetric(requestedDevice, "temperature");
        findViewById(R.id.dashboardChartCard).setVisibility(hasTemperature ? View.VISIBLE : View.GONE);
        if (hasTemperature) {
            loadChart(requestedDevice);
        } else {
            clearSeries("temperature", chart, R.id.dashboardChartSummary);
        }
        boolean showMotion = hasBoundMetric(requestedDevice, Metrics.MOTION)
                && Metrics.isOnDashboard(this, requestedDevice, Metrics.MOTION);
        findViewById(R.id.dashboardMotionCard).setVisibility(showMotion ? View.VISIBLE : View.GONE);
        if (showMotion) {
            loadSeries(requestedDevice, Metrics.MOTION, motionChart, R.id.dashboardMotionSummary, "", false, MOTION_WINDOW_MS);
        } else {
            clearSeries(Metrics.MOTION, motionChart, R.id.dashboardMotionSummary);
        }
        loadCurrent(requestedDevice, requestVersion);
    }

    private boolean hasBoundMetric(String boardId, String metricCode) {
        if (boundMetrics == null) {
            return true;
        }
        Set<String> metricCodes = boundMetrics.get(boardId);
        return metricCodes != null && metricCodes.contains(metricCode);
    }

    private void loadCurrent(String requestedDevice, int requestVersion) {
        ApiClient.get(this).getCurrent(requestedDevice).enqueue(new Callback<CurrentTelemetryResponse>() {
            @Override
            public void onResponse(@NonNull Call<CurrentTelemetryResponse> call,
                                   @NonNull Response<CurrentTelemetryResponse> response) {
                if (requestVersion != refreshVersion || SessionGuard.handleUnauthorized(DashboardActivity.this, response)) {
                    return;
                }
                if (response.code() == 404) {
                    showCurrent(null);
                } else if (response.isSuccessful() && response.body() != null) {
                    showCurrent(response.body());
                } else {
                    showError(getString(R.string.connection_http_error, response.code()));
                }
            }

            @Override
            public void onFailure(@NonNull Call<CurrentTelemetryResponse> call, @NonNull Throwable error) {
                if (requestVersion != refreshVersion) {
                    return;
                }
                showError(ApiErrors.network(error));
                ServerDiscovery.recover(DashboardActivity.this, url -> {
                    if (url != null && requestVersion == refreshVersion && !isFinishing()) {
                        refresh();
                    }
                });
            }
        });
    }

    private void showCurrent(CurrentTelemetryResponse body) {
        Reading temperature = body == null || !hasBoundMetric(deviceId, "temperature") ? null : body.reading("temperature");
        Reading humidity = body == null || !hasBoundMetric(deviceId, "humidity") ? null : body.reading("humidity");
        renderPrimaryMetrics(temperature, humidity);
        Reading latest = temperature == null ? humidity : temperature;
        Long measuredAt = latest == null ? null : Formatters.parseTimestamp(latest.measuredAt);
        updated.setText(measuredAt == null ? "" : getString(R.string.dash_updated,
                new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(measuredAt))));
        if (temperature == null && humidity == null) {
            setStatus(getString(hasBoundMetric(deviceId, "temperature") || hasBoundMetric(deviceId, "humidity")
                    ? R.string.dash_no_measurements : R.string.dash_no_sensors), "", false);
        } else if (settings == null) {
            setStatus(getString(R.string.status_unknown), "", false);
        } else {
            ThresholdChecker.Status tempStatus = ThresholdChecker.check(
                    temperature == null ? null : temperature.value, settings.tempMin, settings.tempMax);
            ThresholdChecker.Status humidityStatus = ThresholdChecker.check(
                    humidity == null ? null : humidity.value, settings.humidityMinOrDefault(), settings.humidityMaxOrDefault());
            if (ThresholdChecker.isAlarm(tempStatus)) {
                String message = tempStatus == ThresholdChecker.Status.ABOVE
                        ? getString(R.string.status_above, Units.temperature(this, settings.tempMax))
                        : getString(R.string.status_below, Units.temperature(this, settings.tempMin));
                setStatus(message, "", true);
            } else if (ThresholdChecker.isAlarm(humidityStatus)) {
                String message = humidityStatus == ThresholdChecker.Status.ABOVE
                        ? getString(R.string.status_humidity_above, settings.humidityMaxOrDefault())
                        : getString(R.string.status_humidity_below, settings.humidityMinOrDefault());
                setStatus(message, "", true);
            } else if (tempStatus == ThresholdChecker.Status.OK && humidityStatus == ThresholdChecker.Status.OK) {
                setStatus(getString(R.string.dash_status_comfort, Api.str(selectedRoom, "name")),
                        getString(R.string.dash_status_comfort_details), false);
            } else {
                setStatus(getString(R.string.status_unknown), "", false);
            }
        }
        renderExtras(body);
    }

    private void renderPrimaryMetrics(Reading temperature, Reading humidity) {
        View temperatureCard = findViewById(R.id.dashboardTemperature);
        View humidityCard = findViewById(R.id.dashboardHumidity);
        Double tempMin = settings == null ? null : settings.tempMin;
        Double tempMax = settings == null ? null : settings.tempMax;
        Double humidMin = settings == null ? null : settings.humidityMinOrDefault();
        Double humidMax = settings == null ? null : settings.humidityMaxOrDefault();
        bindMetric(temperatureCard, R.drawable.ic_nav_sensor, getString(R.string.label_temperature),
                Units.temperature(this, temperature == null ? null : temperature.value),
                tempMin == null || tempMax == null ? "" : getString(R.string.dash_comfort_range,
                        Units.temperature(this, tempMin), Units.temperature(this, tempMax)));
        bindMetric(humidityCard, R.drawable.ic_drop, getString(R.string.label_humidity),
                humidity == null ? getString(R.string.value_placeholder) : Units.format(humidity.value) + " %",
                humidMin == null ? "" : getString(R.string.dash_comfort_range, Units.format(humidMin) + " %", Units.format(humidMax) + " %"));
        bindMetricStatus(temperatureCard, temperature, tempMin, tempMax, R.string.dash_metric_ok);
        bindMetricStatus(humidityCard, humidity, humidMin, humidMax, R.string.dash_metric_humidity_ok);
    }

    private void bindMetric(View card, int icon, String label, String value, String detail) {
        TextView title = card.findViewById(R.id.dashboardMetricTitle);
        title.setText(label);
        title.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
        ((TextView) card.findViewById(R.id.dashboardMetricValue)).setText(value);
        TextView detailView = card.findViewById(R.id.dashboardMetricDetail);
        detailView.setText(detail);
        detailView.setVisibility(detail.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void bindMetricStatus(View card, Reading reading, Double min, Double max, int normalLabel) {
        ThresholdChecker.Status readingStatus = ThresholdChecker.check(reading == null ? null : reading.value, min, max);
        TextView label = card.findViewById(R.id.dashboardMetricStatus);
        ProgressBar progress = card.findViewById(R.id.dashboardMetricProgress);
        boolean known = readingStatus != ThresholdChecker.Status.UNKNOWN;
        label.setVisibility(known ? View.VISIBLE : View.GONE);
        progress.setVisibility(known ? View.VISIBLE : View.GONE);
        if (known) {
            int labelRes = readingStatus == ThresholdChecker.Status.BELOW ? R.string.dash_metric_below
                    : readingStatus == ThresholdChecker.Status.ABOVE ? R.string.dash_metric_above : normalLabel;
            label.setText(labelRes);
            label.setTextColor(ContextCompat.getColor(this, ThresholdChecker.isAlarm(readingStatus)
                    ? R.color.alert_text : R.color.green_primary));
            progress.setProgress((int) Math.round(100 * Math.max(0, Math.min(1,
                    max > min ? (reading.value - min) / (max - min) : 1))));
        }
    }

    private void renderExtras(CurrentTelemetryResponse current) {
        metricRows.removeAllViews();
        List<JsonObject> devices = roomDevices(selectedRoom);
        List<View> cards = new ArrayList<>();
        for (String entry : Metrics.onDashboard(this)) {
            String entryDevice = Metrics.deviceOf(entry);
            JsonObject owner = devices.stream().filter(device -> entryDevice.equals(Api.str(device, "device_id")))
                    .findFirst().orElse(null);
            if (owner == null) {
                continue;
            }
            String type = Metrics.typeOf(entry);
            if (Metrics.MOTION.equals(type) || !hasBoundMetric(entryDevice, type)) {
                if (!hasBoundMetric(entryDevice, type)) {
                    Metrics.remove(this, entry);
                }
                continue;
            }
            JsonObject readings = Registry.obj(owner, "readings");
            Reading live = entryDevice.equals(deviceId) && current != null ? current.reading(type) : null;
            Double value = live == null ? Registry.number(readings, type) : Double.valueOf(live.value);
            View card = getLayoutInflater().inflate(R.layout.item_dashboard_metric, metricRows, false);
            double[] band = limitsOf(type);
            String unit = Metrics.unit(type);
            String detail = band == null ? Api.str(owner, "name")
                    : getString(R.string.dash_comfort_range,
                    Units.format(band[0]) + " " + unit, Units.format(band[1]) + " " + unit);
            bindMetric(card, Metrics.icon(type), Metrics.label(this, type),
                    Metrics.value(this, type, value), detail);
            TextView valueView = card.findViewById(R.id.dashboardMetricValue);
            valueView.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 26);
            valueView.setMaxLines(2);
            ((TextView) card.findViewById(R.id.dashboardMetricTitle)).setMaxLines(2);
            ((TextView) card.findViewById(R.id.dashboardMetricDetail)).setMaxLines(3);
            if (band != null) {
                bindMetricStatus(card, live != null ? live : readingOf(value), band[0], band[1], R.string.dash_metric_ok);
            }
            card.setOnClickListener(v -> addMetric());
            cards.add(card);
        }
        TextView add = new TextView(this);
        add.setGravity(Gravity.CENTER);
        add.setBackgroundResource(R.drawable.bg_white_card);
        add.setTextColor(ContextCompat.getColor(this, R.color.green_primary));
        add.setTextSize(24);
        if (cards.isEmpty()) {
            add.setText("+");
        } else {
            SpannableString addLabel = new SpannableString("+\n" + getString(R.string.add_metric));
            addLabel.setSpan(new RelativeSizeSpan(.55f), 2, addLabel.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            add.setText(addLabel);
        }
        add.setContentDescription(getString(selectedRoom == null ? R.string.room_add
                : deviceId == null ? R.string.sensor_add_button : R.string.add_metric));
        add.setOnClickListener(v -> {
            if (selectedRoom == null) {
                addRoom();
            } else if (deviceId == null) {
                addSensor();
            } else {
                addMetric();
            }
        });
        cards.add(add);
        float density = getResources().getDisplayMetrics().density;
        int gap = Math.round(10 * density);
        add.setMinimumHeight(Math.round(108 * density));
        for (int index = 0; index < cards.size(); index += 2) {
            LinearLayout row = new LinearLayout(this);
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowParams.topMargin = gap;
            metricRows.addView(row, rowParams);
            row.addView(cards.get(index), new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            LinearLayout.LayoutParams second = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            second.setMarginStart(gap);
            row.addView(index + 1 == cards.size() ? new View(this) : cards.get(index + 1), second);
            row.post(() -> {
                int height = 0;
                for (int i = 0; i < row.getChildCount(); i++) {
                    height = Math.max(height, row.getChildAt(i).getHeight());
                }
                for (int i = 0; i < row.getChildCount(); i++) {
                    View child = row.getChildAt(i);
                    ViewGroup.LayoutParams params = child.getLayoutParams();
                    if (height > 0 && params.height != height) {
                        params.height = height;
                        child.setLayoutParams(params);
                    }
                }
            });
        }
    }

    private Reading readingOf(Double value) {
        if (value == null) {
            return null;
        }
        Reading reading = new Reading();
        reading.value = value;
        return reading;
    }

    private double[] limitsOf(String type) {
        if (settings != null && settings.extra != null) {
            java.util.List<Double> pair = settings.extra.get(type);
            if (pair != null && pair.size() == 2) {
                return new double[] {pair.get(0), pair.get(1)};
            }
        }
        if (Metrics.CO2.equals(type)) {
            return new double[] {400, 1000};
        }
        if (Metrics.LIGHT.equals(type)) {
            return new double[] {100, 500};
        }
        if (Metrics.NOISE.equals(type)) {
            return new double[] {30, 55};
        }
        return null;
    }

    private void pickChartPeriod(View anchor) {
        PopupMenu periods = new PopupMenu(this, anchor);
        periods.getMenu().add(0, 6, 0, R.string.dash_period_6);
        periods.getMenu().add(0, 12, 1, R.string.dash_period_12);
        periods.getMenu().add(0, 24, 2, R.string.dash_period_24);
        periods.setOnMenuItemClickListener(period -> {
            chartHours = period.getItemId();
            ((TextView) anchor).setText(period.getTitle());
            ((TextView) findViewById(R.id.dashboardChartTitle)).setText(chartHours == 24
                    ? getString(R.string.dash_chart_day) : getString(R.string.dash_chart_hours, chartHours));
            clearSeries("temperature", chart, R.id.dashboardChartSummary);
            if (deviceId != null) {
                loadChart(deviceId);
            }
            return true;
        });
        periods.show();
    }

    private void resetChart() {
        clearSeries("temperature", chart, R.id.dashboardChartSummary);
        clearSeries(Metrics.MOTION, motionChart, R.id.dashboardMotionSummary);
    }

    private void clearSeries(String metric, ClimateChartView view, int summaryId) {
        Call<HistoryResponse> current = chartCalls.remove(metric);
        if (current != null) {
            current.cancel();
        }
        if (view != null) {
            view.setSeries(new ArrayList<>(), 0, 0, "");
        }
        TextView summary = findViewById(summaryId);
        if (summary != null) {
            summary.setText("");
        }
    }

    private void loadChart(String requestedDevice) {
        loadSeries(requestedDevice, "temperature", chart, R.id.dashboardChartSummary,
                Units.symbol(this), true, chartHours * 3_600_000L);
    }

    private void loadSeries(String requestedDevice, String metric, ClimateChartView view, int summaryId,
                            String unit, boolean temperature, long windowMs) {
        Call<HistoryResponse> previous = chartCalls.get(metric);
        if (previous != null && !previous.isCanceled()) {
            return;
        }
        long end = System.currentTimeMillis();
        long start = end - windowMs;
        Call<HistoryResponse> request = ApiClient.get(this).getHistoryCompact(
                requestedDevice, Formatters.utc(start), metric, CHART_POINTS);
        chartCalls.put(metric, request);
        request.enqueue(new Callback<HistoryResponse>() {
            @Override
            public void onResponse(@NonNull Call<HistoryResponse> call, @NonNull Response<HistoryResponse> response) {
                if (call != chartCalls.get(metric) || call.isCanceled()) {
                    return;
                }
                chartCalls.remove(metric);
                if (SessionGuard.handleUnauthorized(DashboardActivity.this, response)) {
                    return;
                }
                HistoryResponse history = response.isSuccessful() ? response.body() : null;
                List<ClimateChartView.Point> points = new ArrayList<>();
                if (history != null && history.points != null) {
                    for (HistoryPoint point : history.points) {
                        Long timestamp = Formatters.parseTimestamp(point.measuredAt);
                        if (timestamp != null && Double.isFinite(point.value)) {
                            double shown = temperature ? Units.shown(DashboardActivity.this, point.value) : point.value;
                            points.add(new ClimateChartView.Point(timestamp, shown));
                        }
                    }
                }
                points.sort(Comparator.comparingLong(point -> point.time));
                long compactGap = 2 * (end - start) / CHART_POINTS;
                view.setSeries(points, start, end, unit, compactGap);
                TextView summary = findViewById(summaryId);
                if (Metrics.MOTION.equals(metric)) {
                    summary.setText(points.isEmpty() ? R.string.dash_no_measurements : R.string.dash_motion_window);
                } else if (points.isEmpty()) {
                    summary.setText(R.string.dash_no_measurements);
                } else {
                    double min = points.stream().mapToDouble(point -> point.value).min().getAsDouble();
                    double max = points.stream().mapToDouble(point -> point.value).max().getAsDouble();
                    String suffix = unit.isEmpty() ? "" : " " + unit;
                    summary.setText(getString(R.string.dash_chart_range,
                            Units.format(min) + suffix, Units.format(max) + suffix));
                }
            }

            @Override
            public void onFailure(@NonNull Call<HistoryResponse> call, @NonNull Throwable error) {
                if (call == chartCalls.get(metric) && !call.isCanceled()) {
                    chartCalls.remove(metric);
                }
            }
        });
    }

    private void setStatus(String title, String detail, boolean alarm) {
        status.setText(title);
        statusDetails.setText(detail);
        statusDetails.setVisibility(detail.isEmpty() ? View.GONE : View.VISIBLE);
        findViewById(R.id.dashboardStatusCard).setBackgroundResource(alarm ? R.drawable.rc_status_alert : R.drawable.rc_status_ok);
    }

    private void showError(String message) {
        connection.setText(message);
        connection.setTextColor(ContextCompat.getColor(this, R.color.alert_text));
        connection.setVisibility(View.VISIBLE);
        findViewById(R.id.btnRefresh).setVisibility(View.VISIBLE);
        setStatus(getString(R.string.status_offline), "", true);
    }
}
