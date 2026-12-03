package com.example.roomclimate.ui;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.example.roomclimate.R;
import com.example.roomclimate.network.ApiClient;
import com.example.roomclimate.network.BoardScan;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * «Новое помещение» (макет): название + плата из базы сервера → POST /rooms {name, board_id}.
 * Свободные платы можно выбрать, занятые показаны для справки. Платы заводятся миграциями.
 */
public class NewRoomActivity extends AppCompatActivity {
    public static final String RESULT_ROOM_ID = "room_id";

    private EditText name;
    private Button create;
    private TextView note;
    private ChoiceList boards;
    private final List<JsonObject> items = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (SessionGuard.requireLogin(this)) {
            return;
        }
        setContentView(R.layout.activity_new_room);
        ScreenHeader.bindSub(this, R.string.room_new_title);
        SubScreenNav.bind(this);
        name = findViewById(R.id.editRoomName);
        create = findViewById(R.id.btnCreateRoom);
        note = findViewById(R.id.tvCreateNote);
        boards = new ChoiceList(findViewById(R.id.boardsList), i -> updateNote());
        name.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                updateNote();
            }
        });
        create.setOnClickListener(v -> save());
        ((TextView) findViewById(R.id.tvBoardsGroup)).setText(getString(R.string.nr_boards_group, 0));
        ((TextView) findViewById(R.id.tvBoardsNote)).setText(R.string.nr_searching);
        loadBoards();
    }

    private void loadBoards() {
        new Thread(() -> {
            Map<String, JSONObject> found = BoardScan.scan(2500);
            runOnUiThread(() -> showBoards(found));
        }, "board-scan").start();
    }

    private void showBoards(java.util.Map<String, JSONObject> found) {
        ApiClient.get(this).getRooms().enqueue(Api.call(this, body -> {
            java.util.Map<String, String> taken = new java.util.HashMap<>();
            for (JsonObject room : Registry.list(Registry.array(body, "rooms"))) {
                for (JsonObject device : Registry.list(Registry.array(room, "devices"))) {
                    taken.put(Api.str(device, "device_id"), Api.str(room, "name"));
                }
            }
            items.clear();
            boards.clear();
            boolean anyTaken = false;
            for (JSONObject raw : found.values()) {
                JsonObject b = JsonParser.parseString(raw.toString()).getAsJsonObject();
                items.add(b);
                String roomName = taken.get(Api.str(b, "id"));
                if (roomName != null) {
                    anyTaken = true;
                    boards.add(Registry.nb(Api.str(b, "title")), getString(R.string.board_taken_room, roomName), false);
                } else {
                    boards.add(Registry.nb(Api.str(b, "title")), getString(R.string.board_free), true);
                }
            }
            ((TextView) findViewById(R.id.tvBoardsGroup)).setText(getString(R.string.nr_boards_group, items.size()));
            boards.select(-1);
            int note = items.isEmpty() ? R.string.nr_no_air : (anyTaken ? R.string.nr_taken_note : R.string.nr_pick_board);
            ((TextView) findViewById(R.id.tvBoardsNote)).setText(note);
            updateNote();
        }));
    }

    private JsonObject selectedBoard() {
        int i = boards.selected();
        return boards.isEnabled(i) ? items.get(i) : null;
    }

    private void updateNote() {
        JsonObject board = selectedBoard();
        String value = name.getText().toString().trim();
        create.setEnabled(board != null);
        create.setAlpha(board != null ? 1f : 0.5f);
        if (board == null) {
            note.setText(R.string.nr_pick_board);
        } else if (value.isEmpty()) {
            note.setText(R.string.nr_note_no_name);
        } else {
            note.setText(getString(R.string.nr_note, Registry.nb(Api.str(board, "title")), value));
        }
    }

    private void save() {
        String value = name.getText().toString().trim();
        if (value.isEmpty()) {
            name.requestFocus();
            name.setError(getString(R.string.room_name_empty));
            Toast.makeText(this, R.string.room_name_empty, Toast.LENGTH_SHORT).show();
            return;
        }
        JsonObject board = selectedBoard();
        if (board == null) {
            Toast.makeText(this, R.string.nr_pick_board, Toast.LENGTH_LONG).show();
            return;
        }
        create.setEnabled(false);
        JsonObject body = new JsonObject();
        body.addProperty("name", value);
        body.addProperty("board_id", Api.str(board, "id"));
        ApiClient.get(this).createRoom(body).enqueue(Api.call(this, room -> {
            Toast.makeText(this, getString(R.string.nr_created, value), Toast.LENGTH_SHORT).show();
            setResult(RESULT_OK, getIntent().putExtra(RESULT_ROOM_ID,
                    room.has("id") ? room.get("id").getAsInt() : 0));
            finish();
        }));
        create.postDelayed(() -> create.setEnabled(selectedBoard() != null), 1500);
    }
}
