package com.enigma.familylinklite;
import static com.enigma.familylinklite.MainActivity.*;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.media.*;
import android.net.*;
import android.net.wifi.WifiManager;
import android.os.*;
import android.text.*;
import android.text.format.Formatter;
import android.view.*;
import android.widget.*;
import com.enigma.familylinklite.security.Credentials;
import com.enigma.familylinklite.security.*;
import com.enigma.familylinklite.security.CryptoUtils;
import com.google.zxing.*;
import com.google.zxing.common.BitMatrix;
import java.io.*;
import java.net.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import org.json.*;

final class NetworkTools {
    private final MainActivity host;

    NetworkTools(MainActivity host) {
        this.host = host;
    }

    String currentPairCode(byte[] k) {
        return CryptoUtils.currentPairCode(k, pairCodeEpochMs());
    }

    long pairCodeEpochMs() {
        SharedPreferences p = host.getSharedPreferences("p", 0);
        long epoch = p.getLong("pairCodeEpochMs", 0);
        if (epoch <= 0) {
            epoch = System.currentTimeMillis();
            p.edit().putLong("pairCodeEpochMs", epoch).apply();
        }
        return epoch;
    }

    byte[] getOrCreateKey() {
        SharedPreferences p = host.getSharedPreferences("p", 0);
        String saved = Credentials.read(p, "key");
        if (!saved.isEmpty()) {
            pairCodeEpochMs();
            return Base64.getDecoder().decode(saved);
        }
        byte[] b = new byte[32];
        new SecureRandom().nextBytes(b);
        p.edit()
            .putString("key", Credentials.seal("key", Base64.getEncoder().encodeToString(b)))
            .putLong("pairCodeEpochMs", System.currentTimeMillis())
            .apply();
        return b;
    }

    String getIp() {
        try {
            WifiManager wm = (WifiManager) host.getApplicationContext().getSystemService(WIFI_SERVICE);
            if (wm != null && wm.getConnectionInfo() != null) {
                String wifi = Formatter.formatIpAddress(wm.getConnectionInfo().getIpAddress());
                if (host.childPairing.isLikelyIp(wifi))
                    return wifi;
            }
        } catch (Exception ignored) {
        }
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces != null && interfaces.hasMoreElements()) {
                NetworkInterface ni = interfaces.nextElement();
                if (ni == null || !ni.isUp() || ni.isLoopback())
                    continue;
                Enumeration<InetAddress> addresses = ni.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    InetAddress addr = addresses.nextElement();
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                        String ip = addr.getHostAddress();
                        if (host.childPairing.isLikelyIp(ip))
                            return ip;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return "0.0.0.0";
    }

    Bitmap qrBitmap(String text, int size) {
        try {
            BitMatrix m = new MultiFormatWriter().encode(text, BarcodeFormat.QR_CODE, size, size);
            Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565);
            for (int x = 0; x < size; x++)
                for (int y = 0; y < size; y++) bmp.setPixel(x, y, m.get(x, y) ? Color.BLACK : Color.WHITE);
            return bmp;
        } catch (Exception e) {
            Bitmap b = Bitmap.createBitmap(10, 10, Bitmap.Config.RGB_565);
            b.eraseColor(Color.LTGRAY);
            return b;
        }
    }
}
