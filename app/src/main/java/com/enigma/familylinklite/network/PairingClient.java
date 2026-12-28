package com.enigma.familylinklite.network;
import com.enigma.familylinklite.core.AppConfig;
import com.enigma.familylinklite.security.*;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.InetSocketAddress;
import java.net.Socket;

/** Pair with the displayed code and unwrap the response on this phone. */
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
                socket.setSoTimeout(8000);
                writer.println(
                    "PAIR|" + pairingCode + "|" + parentDeviceId + "|" + ParentIdentity.publicKey());
                String response = reader.readLine();
                if (response != null && response.startsWith("OK|")) {
                    String[] fields = response.split("\\|", -1);
                    if (fields.length < 6 || Integer.parseInt(fields[4]) < AppConfig.MIN_SUPPORTED_PROTOCOL
                        || Integer.parseInt(fields[5]) > AppConfig.PROTOCOL_VERSION)
                        throw new SecurityException("Update both devices");
                    byte[] key = ParentIdentity.unwrap(fields[1]);
                    if (key.length != 32)
                        throw new SecurityException();
                    fields[1] = ParentIdentity.encode(key);
                    response = String.join("|", fields);
                }
                callback.onResponse(response);
            } catch (Exception error) {
                callback.onFailure(error);
            }
        }, "Parental-LinkPair").start();
    }
}
