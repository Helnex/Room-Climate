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
    private boolean showingHumidity;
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
        temperatureTab.setOnClickListener(v -> selectMetric(false));
        humidityTab.setOnClickListener(v -> selectMetric(true));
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
        selectMetric(showingHumidity);
        renderAlerts();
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
            String preferredId = preferredRoom < 0 ? Api.str(selectedRoom, "id") : String.valueOf(preferredRoom);
            for (JsonObject room : rooms) {
                if (preferredId.equals(Api.str(room, "id"))) {
                    initialRoom = room;
                    break;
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
        Set<String> metricCodes = boundMetrics.getOrDefault(selectedDevice, Collections.emptySet());
        hasTemperature = metricCodes.contains(AppPrefs.TEMPERATURE);
        hasHumidity = metricCodes.contains(AppPrefs.HUMIDITY);
        displayedSettings = null;

        findViewById(R.id.settingsRoomSelector).setVisibility(room == null ? View.GONE : View.VISIBLE);
        roomName.setText(Api.str(room, "name"));
        boolean hasClimate = hasTemperature || hasHumidity;
        findViewById(R.id.settingsThresholdCard).setVisibility(hasClimate ? View.VISIBLE : View.GONE);
        findViewById(R.id.settingsEmptyCard).setVisibility(hasClimate ? View.GONE : View.VISIBLE);
        ((TextView) findViewById(R.id.settingsEmptyTitle)).setText(
                room == null ? R.string.settings_add_room_first : R.string.settings_connect_sensor);
        ((TextView) findViewById(R.id.btnSettingsAddRoom)).setText(
                board == null ? R.string.room_add : R.string.sensor_add_button);

        temperature.minimum.setText("");
        temperature.maximum.setText("");
        humidity.minimum.setText("");
        humidity.maximum.setText("");
        selectMetric(hasHumidity && (showingHumidity || !hasTemperature));
        renderAlerts();
        setThresholdsEnabled(false);
        if (hasClimate) {
            loadThresholds();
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

    private void selectMetric(boolean humiditySelected) {
        showingHumidity = humiditySelected;
        temperatureTab.setText(getString(R.string.settings_metric_tab, getString(R.string.label_temperature), Units.symbol(this)));
        humidityTab.setText(getString(R.string.settings_metric_tab, getString(R.string.label_humidity), "%"));
        temperatureTab.setVisibility(hasTemperature ? View.VISIBLE : View.GONE);
        humidityTab.setVisibility(hasHumidity ? View.VISIBLE : View.GONE);
        temperatureTab.setSelected(!humiditySelected);
        humidityTab.setSelected(humiditySelected);
        temperatureTab.setBackgroundResource(humiditySelected ? R.drawable.rc_field : R.drawable.rc_choice_selected);
        humidityTab.setBackgroundResource(humiditySelected ? R.drawable.rc_choice_selected : R.drawable.rc_field);
        temperatureTab.setTextColor(ContextCompat.getColor(this, humiditySelected ? R.color.dark_text : R.color.green_primary));
        humidityTab.setTextColor(ContextCompat.getColor(this, humiditySelected ? R.color.green_primary : R.color.dark_text));
        temperature.container.setVisibility(humiditySelected ? View.GONE : View.VISIBLE);
        humidity.container.setVisibility(humiditySelected ? View.VISIBLE : View.GONE);
        temperature.setUnit(Units.symbol(this));
        humidity.setUnit("%");
        recommendation.setText(getString(R.string.settings_recommended_range,
                formatThreshold(humiditySelected ? RECOMMENDED_HUMIDITY_MIN : Units.shown(this, RECOMMENDED_TEMP_MIN)),
                formatThreshold(humiditySelected ? RECOMMENDED_HUMIDITY_MAX : Units.shown(this, RECOMMENDED_TEMP_MAX)),
                humiditySelected ? "%" : Units.symbol(this)));
    }

    private void renderAlerts() {
        boolean hasClimate = hasTemperature || hasHumidity;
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
    }

    private void fillRecommendedRange() {
        if (showingHumidity) {
            humidity.setLimits(RECOMMENDED_HUMIDITY_MIN, RECOMMENDED_HUMIDITY_MAX);
        } else {
            temperature.setLimits(Units.shown(this, RECOMMENDED_TEMP_MIN), Units.shown(this, RECOMMENDED_TEMP_MAX));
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
        try {
            tempMin = readTemperature(temperature.minimum, current.tempMin);
            tempMax = readTemperature(temperature.maximum, current.tempMax);
            humidityMin = readLimit(humidity.minimum, current.humidityMinOrDefault());
            humidityMax = readLimit(humidity.maximum, current.humidityMaxOrDefault());
        } catch (NumberFormatException error) {
            Toast.makeText(this, R.string.settings_bad_numbers, Toast.LENGTH_SHORT).show();
            return;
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
        settingsRequest = ApiClient.get(this).putSettings(selectedDevice,
                new SettingsRequest(tempMin, tempMax, humidityMin, humidityMax));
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
