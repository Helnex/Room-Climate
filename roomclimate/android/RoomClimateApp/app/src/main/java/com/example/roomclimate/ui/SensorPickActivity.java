package com.example.roomclimate.ui;

import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.example.roomclimate.R;
import com.example.roomclimate.network.ApiClient;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/**
 * «Выбор датчика» (макет): все датчики из базы сервера, выбрать можно только свободный.
 * Вид, показатель и единицы — из записи сервера. Возвращает EXTRA_SERIAL.
 */
public class SensorPickActivity extends AppCompatActivity {
    public static final String EXTRA_SERIAL = "serial";
    public static final String EXTRA_BOARD = "board_id";
    public static final String EXTRA_TYPE = "type";
    public static final String EXTRA_TYPE_NAME = "type_name";
    public static final String EXTRA_DEFAULT_NAME = "default_name";

    private ChoiceList list;
    private Button pick;
    private final List<JsonObject> items = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (SessionGuard.requireLogin(this)) {
            return;
        }
        setContentView(R.layout.activity_pick);
        ScreenHeader.bindSub(this, R.string.ps_title);
        SubScreenNav.bind(this);
        ((TextView) findViewById(R.id.tvPickDesc)).setText(R.string.ps_desc);
        ((TextView) findViewById(R.id.tvPickNote)).setText(R.string.ps_scanning);
        pick = findViewById(R.id.btnPick);
        list = new ChoiceList(findViewById(R.id.pickList), i -> updateButton());
        pick.setOnClickListener(v -> {
            int i = list.selected();
            if (list.isEnabled(i)) {
                JsonObject chosen = items.get(i);
                setResult(RESULT_OK, new Intent()
                        .putExtra(EXTRA_SERIAL, Api.str(chosen, "serial"))
                        .putExtra(EXTRA_TYPE, Api.str(chosen, "type"))
                        .putExtra(EXTRA_TYPE_NAME, Api.str(chosen, "type_name"))
                        .putExtra(EXTRA_DEFAULT_NAME, Api.str(chosen, "default_name")));
                finish();
            }
        });
        updateButton();
        String boardId = getIntent().getStringExtra(EXTRA_BOARD);
        String current = getIntent().getStringExtra(EXTRA_SERIAL);
        if (boardId == null || boardId.isEmpty()) {
            ((TextView) findViewById(R.id.tvPickNote)).setText(R.string.as_need_room);
            return;
        }
        new Thread(() -> {
            org.json.JSONObject board = null;
            for (org.json.JSONObject item : com.example.roomclimate.network.BoardScan.scan(2500).values()) {
                if (boardId.equals(item.optString("id"))) {
                    board = item;
                }
            }
            org.json.JSONObject found = board;
            runOnUiThread(() -> show(found, current));
        }, "sensor-scan").start();
    }

    private void show(org.json.JSONObject board, String current) {
        items.clear();
        list.clear();
        int select = -1;
        org.json.JSONArray sensors = board == null ? null : board.optJSONArray("sensors");
        int count = sensors == null ? 0 : sensors.length();
        for (int i = 0; i < count; i++) {
            org.json.JSONObject raw = sensors.optJSONObject(i);
            if (raw == null) {
                continue;
            }
            com.google.gson.JsonObject s = com.google.gson.JsonParser.parseString(raw.toString()).getAsJsonObject();
            if (Api.str(s, "serial").equals(current)) {
                select = items.size();
            }
            items.add(s);
            list.add(Api.str(s, "type_name"), "№ " + Api.str(s, "serial"), true);
        }
        ((TextView) findViewById(R.id.tvPickGroup)).setText(getString(R.string.ps_counts, items.size(), items.size()));
        ((TextView) findViewById(R.id.tvPickNote)).setText(items.isEmpty() ? R.string.ps_none : R.string.ps_note);
        list.select(select >= 0 ? select : list.firstEnabled());
        updateButton();
    }

    private void updateButton() {
        int i = list.selected();
        boolean ok = list.isEnabled(i);
        pick.setEnabled(ok);
        pick.setAlpha(ok ? 1f : 0.5f);
        pick.setText(ok ? getString(R.string.ps_button, Api.str(items.get(i), "serial")) : getString(R.string.ps_button_none));
    }
}
