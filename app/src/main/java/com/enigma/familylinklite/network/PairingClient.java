package com.enigma.familylinklite.network;

import com.enigma.familylinklite.core.AppConfig;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.InetSocketAddress;
import java.net.Socket;

/** Performs the unauthenticated, code-based pairing exchange with a child device. */
public final class PairingClient {
    private PairingClient() {}

    public interface Callback {
        void onResponse(String response);
        void onFailure(Exception error);
    }

    public static void pair(String childIp, String pairingCode, String parentDeviceId, Callback callback) {
        new Thread(() -> {
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(childIp, AppConfig.COMMAND_PORT), 3500);
                PrintWriter writer = new PrintWriter(socket.getOutputStream(), true);
                BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream()));
                writer.println("PAIR|" + pairingCode + "|" + parentDeviceId);
                callback.onResponse(reader.readLine());
            } catch (Exception error) {
                callback.onFailure(error);
            }
        }, "Parental-LinkPair").start();
    }
}
