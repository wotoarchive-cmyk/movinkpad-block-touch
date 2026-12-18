package com.blocco.touch;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

public final class DaemonClient {
    public static final String HOST = "127.0.0.1";
    public static final int PORT = 27411;

    public static final class State {
        public final boolean connected;
        public final boolean locked;
        public final String deviceName;
        public final String error;

        public State(boolean connected, boolean locked, String deviceName, String error) {
            this.connected = connected;
            this.locked = locked;
            this.deviceName = deviceName;
            this.error = error;
        }
    }

    private DaemonClient() {}

    public static State status() {
        return sendCommand("STATUS");
    }

    public static State lock() {
        return sendCommand("LOCK");
    }

    public static State unlock() {
        return sendCommand("UNLOCK");
    }

    public static State toggle() {
        return sendCommand("TOGGLE");
    }

    private static State sendCommand(String cmd) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(HOST, PORT), 600);
            socket.setSoTimeout(1500);
            OutputStream out = socket.getOutputStream();
            out.write((cmd + "\n").getBytes(StandardCharsets.UTF_8));
            out.flush();

            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            String line = reader.readLine();
            if (line == null) {
                return new State(false, false, "", "Empty response from service");
            }
            line = line.trim();
            if (line.startsWith("LOCKED")) {
                String dev = line.length() > 7 ? line.substring(7).trim() : "";
                return new State(true, true, dev, null);
            } else if (line.startsWith("UNLOCKED")) {
                String dev = line.length() > 9 ? line.substring(9).trim() : "";
                return new State(true, false, dev, null);
            } else if (line.startsWith("ERROR")) {
                String err = line.length() > 6 ? line.substring(6).trim() : "Unknown error";
                return new State(true, false, "", err);
            }
            return new State(true, false, "", line);
        } catch (Exception e) {
            return new State(false, false, "", e.getMessage());
        }
    }
}
