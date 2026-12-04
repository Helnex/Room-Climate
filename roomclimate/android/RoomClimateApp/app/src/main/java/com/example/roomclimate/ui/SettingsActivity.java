package com.example.roomclimate.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.content.ContextCompat;

import com.example.roomclimate.R;
import com.example.roomclimate.models.HealthResponse;
import com.example.roomclimate.models.SettingsRequest;
import com.example.roomclimate.models.SettingsResponse;
import com.example.roomclimate.network.ApiClient;
import com.example.roomclimate.network.ApiErrors;
import com.example.roomclimate.network.AppPermissions;
import com.example.roomclimate.network.ServerConfig;
import com.example.roomclimate.notify.ClimateMonitorService;
import com.example.roomclimate.update.AppUpdate;
import com.google.gson.JsonObject;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class SettingsActivity extends AppCompatActivity {
    private static final double RECOMMENDED_TEMP_MIN = 20;
    private static final double RECOMMENDED_TEMP_MAX = 26;
    private static final double RECOMMENDED_HUMIDITY_MIN = 40;
    private static final double RECOMMENDED_HUMIDITY_MAX = 60;

    private List<JsonObject> rooms = new ArrayList<>();
    private List<JsonObject> sensors = new ArrayList<>();
    private Map<String, Set<String>> boundMetrics = Collections.emptyMap();
    private JsonObject selectedRoom;
    private String selectedDevice = "";
    private SettingsResponse displayedSettings;
    private Call<SettingsResponse> settingsRequest;
    private String selectedMetric = AppPrefs.TEMPERATURE;
    private final java.util.Map<String, double[]> extraLimits = new java.util.LinkedHashMap<>();
    private boolean hasTemperature;
    private boolean hasHumidity;
    private boolean displayedFahrenheit;
    private int roomLoadVersion;

    private PopupWindow roomPicker;
    private TextView roomName;
    private LinearLayout roomChoices;
    private TextView temperatureTab;
    private TextView humidityTab;
    private TextView recommendation;
    private RangeFields temperature;
    private RangeFields humidity;
    private Button saveThresholds;
    private View resetThresholds;
    private SwitchCompat thresholdAlerts;
    private EditText serverAddress;
    private EditText connectionDevice;
    private TextView connectionStatus;

    private final ActivityResultLauncher<Intent> editRoom = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == RESULT_OK) {
                    int roomId = result.getData() == null ? -1
                            : result.getData().getIntExtra(NewRoomActivity.RESULT_ROOM_ID, -1);
                    loadRooms(roomId);
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (SessionGuard.requireLogin(this)) {
            return;
        }
        setContentView(R.layout.activity_settings);
        BottomNav.bind(this, R.id.navSettings);

        View pickerContent = findViewById(R.id.settingsRoomPicker);
        ((ViewGroup) pickerContent.getParent()).removeView(pickerContent);
        pickerContent.setVisibility(View.VISIBLE);
        roomPicker = new PopupWindow(pickerContent, ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, true);
        roomPicker.setBackgroundDrawable(ContextCompat.getDrawable(this, R.drawable.bg_white_card));
        roomPicker.setOutsideTouchable(true);
        roomPicker.setElevation(8 * getResources().getDisplayMetrics().density);
        roomPicker.setOnDismissListener(() -> findViewById(R.id.settingsRoomChevron).setRotation(0f));
        roomName = findViewById(R.id.settingsRoomName);
        roomChoices = pickerContent.findViewById(R.id.settingsRoomChoices);
        temperatureTab = findViewById(R.id.settingsTempTab);
        humidityTab = findViewById(R.id.settingsHumidityTab);
        recommendation = findViewById(R.id.settingsRecommendedRange);
        temperature = new RangeFields(findViewById(R.id.settingsTemperatureRange));
        humidity = new RangeFields(findViewById(R.id.settingsHumidityRange));
        saveThresholds = findViewById(R.id.btnSaveThresholds);
        resetThresholds = findViewById(R.id.btnSettingsResetThresholds);
        thresholdAlerts = findViewById(R.id.settingsAlertSwitch);
        serverAddress = findViewById(R.id.editBaseUrl);
        connectionDevice = findViewById(R.id.editDeviceId);
        connectionStatus = findViewById(R.id.tvHealth);

        findViewById(R.id.settingsRoomSelector).setOnClickListener(v -> showRoomPicker(!roomPicker.isShowing()));
        pickerContent.findViewById(R.id.btnSettingsCloseRooms).setOnClickListener(v -> showRoomPicker(false));
        findViewById(R.id.btnSettingsAddRoom).setOnClickListener(v -> openRoomSetup());
        temperatureTab.setOnClickListener(v -> selectMetric(AppPrefs.TEMPERATURE));
        humidityTab.setOnClickListener(v -> selectMetric(AppPrefs.HUMIDITY));
        saveThresholds.setOnClickListener(v -> saveThresholds());
        resetThresholds.setOnClickListener(v -> fillRecommendedRange());
        findViewById(R.id.btnSettingsNotifications).setOnClickListener(v -> openNotifications());
        findViewById(R.id.btnSettingsAlertDetails).setOnClickListener(v -> openNotifications());
        findViewById(R.id.btnSettingsUnits).setOnClickListener(v -> startActivity(new Intent(this, UnitsActivity.class)));

        serverAddress.setText(ServerConfig.getBaseUrl(this));
        connectionDevice.setText(ServerConfig.getDeviceId(this));
        findViewById(R.id.btnSettingsConnection).setOnClickListener(v -> {
            View advanced = findViewById(R.id.settingsAdvanced);
            boolean opening = !advanced.isShown();
            advanced.setVisibility(opening ? View.VISIBLE : View.GONE);
            if (opening) {
                checkConnection();
            }
        });
        findViewById(R.id.btnSaveConnection).setOnClickListener(v -> saveConnection());
        findViewById(R.id.btnTestConnection).setOnClickListener(v -> {
            if (applyConnection()) {
                checkConnection();
                loadRooms(-1);
            }
        });
        Rows.add(findViewById(R.id.settingsSections), R.drawable.ic_widget_refresh, getString(R.string.upd_title),
                getString(R.string.upd_row_sub, AppUpdate.currentVersionName(this)),
                v -> startActivity(new Intent(this, UpdateActivity.class)));
        displayedFahrenheit = AppPrefs.fahrenheit(this);
        AppPermissions.request(this);
        loadRooms(-1);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (thresholdAlerts == null) {
            return;
        }
        boolean fahrenheit = AppPrefs.fahrenheit(this);
        if (displayedSettings != null && displayedFahrenheit != fahrenheit) {
            setThresholdValues(displayedSettings);
        }
        displayedFahrenheit = fahrenheit;
        ((TextView) findViewById(R.id.btnSettingsUnits)).setText(
                getString(R.string.settings_temperature_units, Units.symbol(this)));
        loadRooms(-1);
    }

    @Override
    protected void onDestroy() {
        if (roomPicker != null) {
            roomPicker.dismiss();
        }
        if (settingsRequest != null) {
            settingsRequest.cancel();
        }
        super.onDestroy();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == AppPermissions.REQUEST_CODE && AppPermissions.hasLocalNetwork(this) && rooms.isEmpty()) {
            loadRooms(-1);
        }
    }

    private void loadRooms(int preferredRoom) {
        int loadVersion = ++roomLoadVersion;
        ApiClient.get(this).getRooms().enqueue(Api.call(this, body -> {
            if (loadVersion != roomLoadVersion) {
                return;
            }
            rooms = Registry.list(Registry.array(body, "rooms"));
            JsonObject initialRoom = null;
            if (preferredRoom >= 0) {
                String preferredId = String.valueOf(preferredRoom);
                for (JsonObject room : rooms) {
                    if (preferredId.equals(Api.str(room, "id"))) {
                        initialRoom = room;
                        break;
                    }
                }
            }
            if (initialRoom == null && !rooms.isEmpty()) {
                String activeDevice = ServerConfig.getDeviceId(this);
                initialRoom = rooms.stream()
                        .filter(room -> Registry.list(Registry.array(room, "devices")).stream()
                                .anyMatch(board -> activeDevice.equals(Api.str(board, "device_id"))))
                        .findFirst().orElse(rooms.get(0));
            }
            if (initialRoom == null) {
                sensors.clear();
                boundMetrics = Collections.emptyMap();
                selectRoom(null);
                return;
            }
            JsonObject roomToOpen = initialRoom;
            ApiClient.get(this).getRegistrySensors().enqueue(Api.call(this, registry -> {
                if (loadVersion != roomLoadVersion) {
                    return;
                }
                sensors = Registry.list(Registry.array(registry, "sensors"));
                boundMetrics = Registry.boundMetrics(sensors);
                selectRoom(roomToOpen);
            }));
        }));
    }

    private void selectRoom(JsonObject room) {
        showRoomPicker(false);
        if (settingsRequest != null) {
            settingsRequest.cancel();
        }
        selectedRoom = room;
        JsonObject board = room == null ? null : AddSensorActivity.boardOf(room);
        selectedDevice = Api.str(board, "device_id");
        if (!selectedDevice.isEmpty()) {
            ServerConfig.save(this, ServerConfig.getBaseUrl(this), selectedDevice);
        }
        Set<String> metricCodes = boundMetrics.getOrDefault(selectedDevice, Collections.emptySet());
        hasTemperature = metricCodes.contains(AppPrefs.TEMPERATURE);
        hasHumidity = metricCodes.contains(AppPrefs.HUMIDITY);
        displayedSettings = null;

        findViewById(R.id.settingsRoomSelector).setVisibility(room == null ? View.GONE : View.VISIBLE);
        roomName.setText(Api.str(room, "name"));
        extraLimits.clear();
        rebuildMetricTabs();
        boolean hasMetrics = !metricTabs().isEmpty();
        findViewById(R.id.settingsThresholdCard).setVisibility(hasMetrics ? View.VISIBLE : View.GONE);
        findViewById(R.id.settingsEmptyCard).setVisibility(hasMetrics ? View.GONE : View.VISIBLE);
        ((TextView) findViewById(R.id.settingsEmptyTitle)).setText(
                room == null ? R.string.settings_add_room_first : R.string.settings_connect_sensor);
        ((TextView) findViewById(R.id.btnSettingsAddRoom)).setText(
                board == null ? R.string.room_add : R.string.sensor_add_button);

        temperature.minimum.setText("");
        temperature.maximum.setText("");
        humidity.minimum.setText("");
        humidity.maximum.setText("");
        selectMetric(metricTabs().isEmpty() ? AppPrefs.TEMPERATURE : metricTabs().get(0), false);
        renderAlerts();
        setThresholdsEnabled(false);
        if (!metricTabs().isEmpty()) {
            loadThresholds();
        }
    }

    private List<String> metricTabs() {
        List<String> tabs = new ArrayList<>();
        Set<String> codes = boundMetrics.getOrDefault(selectedDevice, Collections.emptySet());
        if (codes.contains(AppPrefs.TEMPERATURE)) {
            tabs.add(AppPrefs.TEMPERATURE);
        }
        if (codes.contains(AppPrefs.HUMIDITY)) {
            tabs.add(AppPrefs.HUMIDITY);
        }
        for (String extra : Metrics.EXTRA) {
            if (codes.contains(extra)) {
                tabs.add(extra);
            }
        }
        return tabs;
    }

    private void rebuildMetricTabs() {
        LinearLayout tabs = findViewById(R.id.settingsMetricTabs);
        tabs.removeAllViews();
        float density = getResources().getDisplayMetrics().density;
        for (String code : metricTabs()) {
            TextView tab = new TextView(this);
            tab.setText(metricTitle(code));
            tab.setGravity(android.view.Gravity.CENTER_VERTICAL);
            tab.setTextSize(12);
            tab.setPadding(Math.round(10 * density), 0, Math.round(10 * density), 0);
            tab.setOnClickListener(v -> selectMetric(code));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, Math.round(46 * density));
            params.setMarginEnd(Math.round(8 * density));
            tabs.addView(tab, params);
        }
    }

    private String metricTitle(String code) {
        if (AppPrefs.TEMPERATURE.equals(code)) {
            return getString(R.string.label_temperature);
        }
        if (AppPrefs.HUMIDITY.equals(code)) {
            return getString(R.string.label_humidity);
        }
        return Metrics.label(this, code);
    }

    private String metricUnit(String code) {
        if (AppPrefs.TEMPERATURE.equals(code)) {
            return Units.symbol(this);
        }
        if (AppPrefs.HUMIDITY.equals(code)) {
            return "%";
        }
        return Metrics.unit(code);
    }

    private double[] recommended(String code) {
        switch (code) {
            case AppPrefs.HUMIDITY:
                return new double[] {RECOMMENDED_HUMIDITY_MIN, RECOMMENDED_HUMIDITY_MAX};
            case Metrics.CO2:
                return new double[] {400, 1000};
            case Metrics.LIGHT:
                return new double[] {100, 500};
            case Metrics.NOISE:
                return new double[] {30, 55};
            default:
                return new double[] {Units.shown(this, RECOMMENDED_TEMP_MIN), Units.shown(this, RECOMMENDED_TEMP_MAX)};
        }
    }

    private void showRoomPicker(boolean show) {
        if (!show) {
            roomPicker.dismiss();
            return;
        }
        roomChoices.removeAllViews();
        for (JsonObject room : rooms) {
            String roomId = Api.str(room, "id");
            int count = 0;
            for (JsonObject sensor : sensors) {
                if ("mine".equals(Api.str(sensor, "status")) && roomId.equals(Api.str(Registry.obj(sensor, "room"), "id"))) {
                    count++;
                }
            }
            Rows.choice(roomChoices, R.drawable.ic_home_outline, Api.str(room, "name"),
                    getResources().getQuantityString(R.plurals.count_sensors, count, count),
                    room.equals(selectedRoom), v -> {
                        if (room.equals(selectedRoom)) {
                            showRoomPicker(false);
                        } else {
                            selectRoom(room);
                        }
                    });
        }
        View anchor = findViewById(R.id.settingsRoomSelector);
        roomPicker.setWidth(anchor.getWidth());
        roomPicker.showAsDropDown(anchor, 0, Math.round(8 * getResources().getDisplayMetrics().density));
        findViewById(R.id.settingsRoomChevron).setRotation(180f);
    }

    private void openRoomSetup() {
        if (selectedDevice.isEmpty()) {
            editRoom.launch(new Intent(this, NewRoomActivity.class));
        } else {
            editRoom.launch(new Intent(this, AddSensorActivity.class)
                    .putExtra(AddSensorActivity.EXTRA_ROOM_ID, selectedRoom.get("id").getAsInt()));
        }
    }

    private void openNotifications() {
        startActivity(new Intent(this, NotificationsActivity.class)
                .putExtra(NotificationsActivity.EXTRA_DEVICE_ID, selectedDevice));
    }

    private void selectMetric(String code) {
        selectMetric(code, true);
    }

    private void selectMetric(String code, boolean store) {
        if (store) {
            storeExtraFromFields();
        }
        List<String> tabs = metricTabs();
        if (!tabs.contains(code)) {
            code = tabs.isEmpty() ? AppPrefs.TEMPERATURE : tabs.get(0);
        }
        selectedMetric = code;
        LinearLayout tabRow = findViewById(R.id.settingsMetricTabs);
        if (tabRow.getChildCount() == tabs.size()) {
            for (int i = 0; i < tabRow.getChildCount(); i++) {
                TextView tab = (TextView) tabRow.getChildAt(i);
                boolean chosen = tabs.get(i).equals(code);
                tab.setBackgroundResource(chosen ? R.drawable.rc_choice_selected : R.drawable.rc_field);
                tab.setTextColor(ContextCompat.getColor(this, chosen ? R.color.green_primary : R.color.dark_text));
            }
        }
        boolean temperatureSelected = AppPrefs.TEMPERATURE.equals(code);
        temperature.container.setVisibility(temperatureSelected ? View.VISIBLE : View.GONE);
        humidity.container.setVisibility(temperatureSelected ? View.GONE : View.VISIBLE);
        if (temperatureSelected) {
            temperature.setUnit(Units.symbol(this));
        } else if (AppPrefs.HUMIDITY.equals(code)) {
            humidity.setUnit("%");
        } else {
            double[] pair = extraLimits.containsKey(code) ? extraLimits.get(code) : recommended(code);
            humidity.setLimits(pair[0], pair[1]);
            humidity.setUnit(metricUnit(code));
        }
        double[] hint = recommended(code);
        recommendation.setText(getString(R.string.settings_recommended_range,
                formatThreshold(hint[0]), formatThreshold(hint[1]), metricUnit(code)));
    }

    private void storeExtraFromFields() {
        if (AppPrefs.TEMPERATURE.equals(selectedMetric) || AppPrefs.HUMIDITY.equals(selectedMetric)
                || !Metrics.EXTRA.contains(selectedMetric)) {
            return;
        }
        double[] previous = extraLimits.containsKey(selectedMetric) ? extraLimits.get(selectedMetric) : recommended(selectedMetric);
        try {
            extraLimits.put(selectedMetric, new double[] {
                    readLimit(humidity.minimum, previous[0]),
                    readLimit(humidity.maximum, previous[1])
            });
        } catch (NumberFormatException ignored) {
            extraLimits.put(selectedMetric, previous);
        }
    }

    private void renderAlerts() {
        boolean hasClimate = !metricTabs().isEmpty();
        thresholdAlerts.setOnCheckedChangeListener(null);
        thresholdAlerts.setEnabled(hasClimate);
        thresholdAlerts.setChecked(hasClimate && UserPrefs.alertsEnabled(this)
                && (AppPrefs.notify(this, AppPrefs.TEMPERATURE) || AppPrefs.notify(this, AppPrefs.HUMIDITY)));
        thresholdAlerts.setOnCheckedChangeListener((button, checked) -> {
            AppPrefs.setNotify(this, AppPrefs.TEMPERATURE, checked);
            AppPrefs.setNotify(this, AppPrefs.HUMIDITY, checked);
            if (checked) {
                UserPrefs.setAlertsEnabled(this, true);
                ClimateMonitorService.start(this);
            }
        });
        ((TextView) findViewById(R.id.settingsAlertDescription)).setText(
                hasClimate ? R.string.settings_alerts_details : R.string.settings_alerts_unavailable);
        findViewById(R.id.btnSettingsAlertDetails).setVisibility(hasClimate ? View.VISIBLE : View.GONE);
    }

    private void loadThresholds() {
        settingsRequest = ApiClient.get(this).getSettings(selectedDevice);
        settingsRequest.enqueue(new Callback<SettingsResponse>() {
            @Override
            public void onResponse(@NonNull Call<SettingsResponse> call,
                                   @NonNull Response<SettingsResponse> response) {
                if (call != settingsRequest || call.isCanceled() || SessionGuard.handleUnauthorized(SettingsActivity.this, response)) {
                    return;
                }
                if (response.isSuccessful() && response.body() != null) {
                    setThresholdValues(response.body());
                    setThresholdsEnabled(true);
                } else {
                    Toast.makeText(SettingsActivity.this, ApiErrors.message(response, getString(R.string.request_failed)),
                            Toast.LENGTH_SHORT).show();
                }
            }

            @Override
            public void onFailure(@NonNull Call<SettingsResponse> call, @NonNull Throwable error) {
                if (!call.isCanceled()) {
                    Toast.makeText(SettingsActivity.this, ApiErrors.network(error), Toast.LENGTH_SHORT).show();
                }
            }
        });
    }

    private void setThresholdValues(SettingsResponse settings) {
        displayedSettings = settings;
        temperature.setLimits(Units.shown(this, settings.tempMin), Units.shown(this, settings.tempMax));
        humidity.setLimits(settings.humidityMinOrDefault(), settings.humidityMaxOrDefault());
        extraLimits.clear();
        Set<String> bound = boundMetrics.getOrDefault(selectedDevice, Collections.emptySet());
        if (settings.extra != null) {
            for (java.util.Map.Entry<String, java.util.List<Double>> entry : settings.extra.entrySet()) {
                java.util.List<Double> pair = entry.getValue();
                if (pair != null && pair.size() == 2 && bound.contains(entry.getKey())
                        && Metrics.EXTRA.contains(entry.getKey())) {
                    extraLimits.put(entry.getKey(), new double[] {pair.get(0), pair.get(1)});
                }
            }
        }
        selectMetric(selectedMetric, false);
    }

    private void fillRecommendedRange() {
        double[] pair = recommended(selectedMetric);
        if (AppPrefs.TEMPERATURE.equals(selectedMetric)) {
            temperature.setLimits(pair[0], pair[1]);
        } else {
            humidity.setLimits(pair[0], pair[1]);
            if (Metrics.EXTRA.contains(selectedMetric)) {
                extraLimits.put(selectedMetric, pair);
            }
        }
    }

    private void saveThresholds() {
        SettingsResponse current = displayedSettings;
        if (current == null) {
            return;
        }
        double tempMin;
        double tempMax;
        double humidityMin;
        double humidityMax;
        storeExtraFromFields();
        try {
            if (AppPrefs.TEMPERATURE.equals(selectedMetric)) {
                tempMin = readTemperature(temperature.minimum, current.tempMin);
                tempMax = readTemperature(temperature.maximum, current.tempMax);
            } else {
                tempMin = current.tempMin;
                tempMax = current.tempMax;
            }
            if (AppPrefs.HUMIDITY.equals(selectedMetric)) {
                humidityMin = readLimit(humidity.minimum, current.humidityMinOrDefault());
                humidityMax = readLimit(humidity.maximum, current.humidityMaxOrDefault());
            } else {
                humidityMin = current.humidityMinOrDefault();
                humidityMax = current.humidityMaxOrDefault();
            }
        } catch (NumberFormatException error) {
            Toast.makeText(this, R.string.settings_bad_numbers, Toast.LENGTH_SHORT).show();
            return;
        }
        for (double[] pair : extraLimits.values()) {
            if (pair[0] >= pair[1]) {
                Toast.makeText(this, R.string.settings_min_max, Toast.LENGTH_SHORT).show();
                return;
            }
        }
        if (tempMin >= tempMax || humidityMin >= humidityMax) {
            Toast.makeText(this, R.string.settings_min_max, Toast.LENGTH_SHORT).show();
            return;
        }
        if (tempMin < -100 || tempMax > 200 || humidityMin < 0 || humidityMax > 100) {
            Toast.makeText(this, R.string.settings_limits_out_of_range, Toast.LENGTH_SHORT).show();
            return;
        }
        setThresholdsEnabled(false);
        SettingsRequest request = new SettingsRequest(tempMin, tempMax, humidityMin, humidityMax);
        request.extra = new java.util.LinkedHashMap<>();
        Set<String> boundNow = boundMetrics.getOrDefault(selectedDevice, Collections.emptySet());
        for (java.util.Map.Entry<String, double[]> entry : extraLimits.entrySet()) {
            if (boundNow.contains(entry.getKey())) {
                request.extra.put(entry.getKey(), java.util.Arrays.asList(entry.getValue()[0], entry.getValue()[1]));
            }
        }
        settingsRequest = ApiClient.get(this).putSettings(selectedDevice, request);
        settingsRequest.enqueue(new Callback<SettingsResponse>() {
            @Override
            public void onResponse(@NonNull Call<SettingsResponse> call,
                                   @NonNull Response<SettingsResponse> response) {
                if (call != settingsRequest || call.isCanceled() || SessionGuard.handleUnauthorized(SettingsActivity.this, response)) {
                    return;
                }
                setThresholdsEnabled(true);
                if (response.isSuccessful() && response.body() != null && response.body().saved) {
                    setThresholdValues(response.body());
                    Toast.makeText(SettingsActivity.this, R.string.settings_saved, Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(SettingsActivity.this, ApiErrors.message(response, getString(R.string.settings_save_failed)),
                            Toast.LENGTH_LONG).show();
                }
            }

            @Override
            public void onFailure(@NonNull Call<SettingsResponse> call, @NonNull Throwable error) {
                if (call == settingsRequest && !call.isCanceled()) {
                    setThresholdsEnabled(true);
                    Toast.makeText(SettingsActivity.this, ApiErrors.network(error), Toast.LENGTH_LONG).show();
                }
            }
        });
    }

    private void setThresholdsEnabled(boolean enabled) {
        saveThresholds.setEnabled(enabled);
        saveThresholds.setAlpha(enabled ? 1f : .45f);
        resetThresholds.setEnabled(enabled);
        temperature.minimum.setEnabled(enabled);
        temperature.maximum.setEnabled(enabled);
        humidity.minimum.setEnabled(enabled);
        humidity.maximum.setEnabled(enabled);
    }

    private double readTemperature(EditText field, double savedCelsius) {
        double displayed = Units.shown(this, savedCelsius);
        double threshold = readLimit(field, displayed);
        return threshold == displayed ? savedCelsius : Units.celsius(this, threshold);
    }

    private static double readLimit(EditText field, double previous) {
        String text = field.getText().toString().trim();
        if (text.equals(formatThreshold(previous))) {
            return previous;
        }
        double threshold = Double.parseDouble(text.replace(',', '.'));
        if (!Double.isFinite(threshold)) {
            throw new NumberFormatException();
        }
        return threshold;
    }

    private static String formatThreshold(double threshold) {
        return new DecimalFormat("0.##", DecimalFormatSymbols.getInstance(Locale.forLanguageTag("ru-RU"))).format(threshold);
    }

    private boolean applyConnection() {
        String url = serverAddress.getText().toString().trim();
        String deviceId = connectionDevice.getText().toString().trim();
        if (url.isEmpty() || deviceId.isEmpty()) {
            Toast.makeText(this, R.string.settings_fill_connection, Toast.LENGTH_SHORT).show();
            return false;
        }
        if (!ServerConfig.isAllowedBaseUrl(url)) {
            Toast.makeText(this, R.string.settings_url_not_allowed, Toast.LENGTH_LONG).show();
            return false;
        }
        ServerConfig.save(this, url, deviceId);
        selectedRoom = null;
        return true;
    }

    private void saveConnection() {
        if (applyConnection()) {
            Toast.makeText(this, R.string.settings_connection_saved, Toast.LENGTH_SHORT).show();
            checkConnection();
            loadRooms(-1);
        }
    }

    private void checkConnection() {
        connectionStatus.setText(R.string.connection_checking_short);
        connectionStatus.setTextColor(ContextCompat.getColor(this, R.color.gray_text));
        ApiClient.get(this).getHealth().enqueue(new Callback<HealthResponse>() {
            @Override
            public void onResponse(@NonNull Call<HealthResponse> call, @NonNull Response<HealthResponse> response) {
                if (response.isSuccessful() && response.body() != null && response.body().isOk()) {
                    connectionStatus.setText(getString(R.string.health_ok, ServerConfig.getBaseUrl(SettingsActivity.this)));
                    connectionStatus.setTextColor(ContextCompat.getColor(SettingsActivity.this, R.color.green_primary));
                } else {
                    showConnectionError(getString(R.string.health_bad, response.code()));
                }
            }

            @Override
            public void onFailure(@NonNull Call<HealthResponse> call, @NonNull Throwable error) {
                showConnectionError(ApiErrors.network(error));
            }
        });
    }

    private void showConnectionError(String message) {
        connectionStatus.setText(message);
        connectionStatus.setTextColor(ContextCompat.getColor(this, R.color.alert_text));
    }

    private static final class RangeFields {
        final View container;
        final EditText minimum;
        final EditText maximum;

        RangeFields(View container) {
            this.container = container;
            minimum = container.findViewById(R.id.settingsRangeMin);
            maximum = container.findViewById(R.id.settingsRangeMax);
        }

        void setLimits(double min, double max) {
            minimum.setText(formatThreshold(min));
            maximum.setText(formatThreshold(max));
        }

        void setUnit(String unit) {
            ((TextView) container.findViewById(R.id.settingsRangeMinUnit)).setText(unit);
            ((TextView) container.findViewById(R.id.settingsRangeMaxUnit)).setText(unit);
        }
    }
}
