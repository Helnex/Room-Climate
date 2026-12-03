package com.example.roomclimate.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.example.roomclimate.R;
import com.example.roomclimate.network.ApiClient;
import com.example.roomclimate.network.ServerConfig;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class AddMetricActivity extends AppCompatActivity {
    private TextView tvRoom;
    private LinearLayout list;
    private LinearLayout available;
    private View availableCard;
    private View noneBlock;
    private Button addMetricButton;
    private String selectedMetricDevice;
    private String selectedMetricType;
    private JsonArray rooms = new JsonArray();
    private JsonArray unassigned = new JsonArray();
    private int selected = -1; // индекс помещения; -1 — платы без помещения
    private Map<String, Set<String>> boundByDevice;
    private boolean initialRoomLoaded;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (SessionGuard.requireLogin(this)) {
            return;
        }
        setContentView(R.layout.activity_add_metric);
        ScreenHeader.bindSub(this, R.string.add_metric);
        BottomNav.bind(this, R.id.navDashboard);
        findViewById(R.id.navDashboard).setOnClickListener(v -> finish());
        findViewById(R.id.btnMetricNotifications).setOnClickListener(v ->
                startActivity(new Intent(this, NotificationsActivity.class)));
        tvRoom = findViewById(R.id.tvMetricRoom);
        list = findViewById(R.id.metricList);
        available = findViewById(R.id.metricAvailableList);
        availableCard = findViewById(R.id.metricAvailableCard);
        noneBlock = findViewById(R.id.metricNoneBlock);
        addMetricButton = findViewById(R.id.btnConfirmMetric);
        addMetricButton.setEnabled(false);
        addMetricButton.setOnClickListener(v -> {
            if (selectedMetricDevice != null && selectedMetricType != null) {
                Metrics.add(this, selectedMetricDevice, selectedMetricType);
                finish();
            }
        });
        tvRoom.setOnClickListener(v -> pickRoom());
        findViewById(R.id.btnMetricAddSensor).setOnClickListener(v -> addSensor());
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (list != null) {
            ApiClient.get(this).getRooms().enqueue(Api.call(this, body -> {
                rooms = Registry.array(body, "rooms");
                unassigned = Registry.array(body, "unassigned");
                if (selected >= rooms.size()) {
                    selected = -1;
                }
                if (!initialRoomLoaded && rooms.size() > 0) {
                    int requestedRoom = getIntent().getIntExtra(RoomPickActivity.EXTRA_ROOM_ID, -1);
                    String activeDevice = ServerConfig.getDeviceId(this);
                    selected = 0;
                    for (int roomIndex = 0; roomIndex < rooms.size(); roomIndex++) {
                        JsonObject room = rooms.get(roomIndex).getAsJsonObject();
                        boolean matches = requestedRoom >= 0 ? room.get("id").getAsInt() == requestedRoom
                                : Registry.list(Registry.array(room, "devices")).stream()
                                        .anyMatch(board -> activeDevice.equals(Api.str(board, "device_id")));
                        if (matches) {
                            selected = roomIndex;
                            break;
                        }
                    }
                }
                initialRoomLoaded = true;
                loadBoundAndRender();
            }));
        }
    }

    private void loadBoundAndRender() {
        ApiClient.get(this).getRegistrySensors().enqueue(Api.call(this, body -> {
            boundByDevice = Registry.boundMetrics(Registry.list(Registry.array(body, "sensors")));
            render();
        }));
    }

    private void pickRoom() {
        List<String> labels = new ArrayList<>();
        for (JsonElement e : rooms) {
            labels.add(e.getAsJsonObject().get("name").getAsString());
        }
        labels.add(getString(R.string.sensor_room_none));
        new AlertDialog.Builder(this)
                .setTitle(R.string.sensor_room_pick)
                .setItems(labels.toArray(new String[0]), (d, which) -> {
                    selected = which < rooms.size() ? which : -1;
                    selectedMetricDevice = null;
                    selectedMetricType = null;
                    render();
                })
                .show();
    }

    private void render() {
        JsonArray devices;
        String roomName;
        if (selected >= 0) {
            JsonObject room = rooms.get(selected).getAsJsonObject();
            devices = room.getAsJsonArray("devices");
            roomName = room.get("name").getAsString();
        } else {
            devices = unassigned;
            roomName = getString(R.string.sensor_room_none);
        }
        tvRoom.setText(roomName);
        ((TextView) findViewById(R.id.tvMetricNone)).setText(getString(R.string.metric_none_text_room, roomName));
        list.removeAllViews();
        available.removeAllViews();
        boolean availableSelection = false;
        for (JsonElement e : devices) {
            JsonObject d = e.getAsJsonObject();
            String deviceId = Api.str(d, "device_id");
            String board = Api.str(d, "name");
            String source = getString(R.string.metric_added_from, board);
            JsonObject readings = d.has("readings") && d.get("readings").isJsonObject()
                    ? d.getAsJsonObject("readings") : new JsonObject();
            Set<String> bound = boundByDevice.getOrDefault(deviceId, java.util.Collections.emptySet());
            if (bound.contains("temperature")) {
                Rows.choice(list, R.drawable.ic_nav_sensor, getString(R.string.metric_with_unit,
                        getString(R.string.metric_temperature), Units.symbol(this)), source, true, null);
            }
            if (bound.contains("humidity")) {
                Rows.choice(list, R.drawable.ic_drop, getString(R.string.metric_humidity), source, true, null);
            }
            for (String type : Metrics.EXTRA) {
                boolean sends = readings.has(type) && !readings.get(type).isJsonNull();
                if (!bound.contains(type)) {
                    continue;
                }
                String unit = Metrics.unit(type);
                String label = unit.isEmpty() ? Metrics.label(this, type)
                        : getString(R.string.metric_with_unit, Metrics.label(this, type), unit);
                Double value = sends ? readings.get(type).getAsDouble() : null;
                if (Metrics.isOnDashboard(this, deviceId, type)) {
                    String sub = getString(R.string.metric_on_board, Metrics.value(this, type, value), board);
                    Rows.choice(list, Metrics.icon(type), label, sub, true, v -> confirmRemove(deviceId, type, label));
                } else {
                    String sub = sends ? getString(R.string.metric_on_board, Metrics.value(this, type, value), board)
                            : getString(R.string.metric_waiting, board);
                    boolean chosen = deviceId.equals(selectedMetricDevice) && type.equals(selectedMetricType);
                    availableSelection |= chosen;
                    Rows.choice(available, Metrics.icon(type), label, sub, chosen, v -> {
                        selectedMetricDevice = deviceId;
                        selectedMetricType = type;
                        render();
                    });
                }
            }
        }
        if (devices.size() == 0) {
            Rows.add(list, R.drawable.ic_add, getString(R.string.metric_empty_room), null, v -> addSensor());
        }
        boolean any = available.getChildCount() > 0;
        availableCard.setVisibility(any ? View.VISIBLE : View.GONE);
        noneBlock.setVisibility(any ? View.GONE : View.VISIBLE);
        addMetricButton.setEnabled(availableSelection);
        addMetricButton.setAlpha(availableSelection ? 1f : .45f);
        addMetricButton.setText(availableSelection ? R.string.dash_add_metric_confirm : R.string.add_metric);
    }

    private void addSensor() {
        Intent intent = new Intent(this, AddSensorActivity.class);
        if (selected >= 0) {
            intent.putExtra(AddSensorActivity.EXTRA_ROOM_ID, rooms.get(selected).getAsJsonObject().get("id").getAsInt());
        }
        startActivity(intent);
    }

    private void confirmRemove(String deviceId, String type, String label) {
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.metric_remove_title, label))
                .setPositiveButton(R.string.metric_remove_ok, (d, w) -> {
                    Metrics.remove(this, Metrics.entry(deviceId, type));
                    render();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }
}
