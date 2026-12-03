package com.example.roomclimate.network;

import org.json.JSONObject;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** Ищет платы, которые отвечают на UDP 39001 (simulate_board.py в той же сети). */
public final class BoardScan {
    public static final int PORT = 39001;
    public static final int PORT_2 = 39002;
    private static final byte[] HELLO = "discover".getBytes(StandardCharsets.UTF_8);

    private BoardScan() {}

    public static Map<String, JSONObject> scan(long waitMs) {
        Map<String, JSONObject> found = new LinkedHashMap<>();
        DatagramSocket socket = null;
        try {
            socket = new DatagramSocket();
            socket.setBroadcast(true);
            socket.setSoTimeout(400);
            byte[] hello = HELLO;
            for (int port : new int[] {PORT, PORT_2}) {
                send(socket, hello, InetAddress.getByName("255.255.255.255"), port);
                send(socket, hello, InetAddress.getByName("10.0.2.2"), port);
            }
            long end = System.currentTimeMillis() + waitMs;
            byte[] buf = new byte[4096];
            while (System.currentTimeMillis() < end) {
                DatagramPacket packet = new DatagramPacket(buf, buf.length);
                try {
                    socket.receive(packet);
                } catch (Exception ignored) {
                    continue;
                }
                String text = new String(packet.getData(), 0, packet.getLength(), StandardCharsets.UTF_8);
                JSONObject json = new JSONObject(text);
                String id = json.optString("id", "");
                if (!id.isEmpty()) {
                    found.put(id, json);
                }
            }
        } catch (Exception ignored) {
            return found;
        } finally {
            if (socket != null) {
                socket.close();
            }
        }
        return found;
    }

    private static void send(DatagramSocket socket, byte[] hello, InetAddress address, int port) {
        try {
            socket.send(new DatagramPacket(hello, hello.length, address, port));
        } catch (Exception ignored) {
            // Широковещательный адрес может быть закрыт — пробуем следующий.
        }
    }
}
