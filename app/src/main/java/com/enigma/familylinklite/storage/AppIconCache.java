package com.enigma.familylinklite.storage;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Base64;
import android.util.LruCache;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.FileInputStream;

public final class AppIconCache {
    private static final int MAX_MEMORY_CACHE = (int) (Runtime.getRuntime().maxMemory() / 1024) / 8;
    private static final LruCache<String, Bitmap> MEMORY_CACHE = new LruCache<String, Bitmap>(Math.max(1024, MAX_MEMORY_CACHE)) {
        @Override
        protected int sizeOf(String key, Bitmap bitmap) {
            return bitmap.getByteCount() / 1024;
        }
    };

    private AppIconCache() {}

    public static Bitmap get(Context context, String packageName) {
        if (packageName == null || packageName.isEmpty()) return null;
        synchronized (MEMORY_CACHE) {
            Bitmap cached = MEMORY_CACHE.get(packageName);
            if (cached != null) return cached;
        }
        try {
            File dir = new File(context.getCacheDir(), "app_icons");
            File file = new File(dir, sanitizePkg(packageName) + ".png");
            if (file.exists() && file.length() > 0) {
                try (InputStream is = new FileInputStream(file)) {
                    Bitmap bmp = BitmapFactory.decodeStream(is);
                    if (bmp != null) {
                        synchronized (MEMORY_CACHE) {
                            MEMORY_CACHE.put(packageName, bmp);
                        }
                        return bmp;
                    }
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    public static Bitmap put(Context context, String packageName, String base64Png) {
        if (packageName == null || packageName.isEmpty() || base64Png == null || base64Png.isEmpty()) return null;
        try {
            byte[] bytes = Base64.decode(base64Png, Base64.DEFAULT);
            Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            if (bmp != null) {
                synchronized (MEMORY_CACHE) {
                    MEMORY_CACHE.put(packageName, bmp);
                }
                File dir = new File(context.getCacheDir(), "app_icons");
                if (!dir.exists()) dir.mkdirs();
                File file = new File(dir, sanitizePkg(packageName) + ".png");
                try (FileOutputStream fos = new FileOutputStream(file)) {
                    fos.write(bytes);
                    fos.flush();
                }
                return bmp;
            }
        } catch (Exception ignored) {}
        return null;
    }

    public static String encodeBitmapToBase64(Bitmap bitmap) {
        if (bitmap == null) return "";
        try {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            bitmap.compress(Bitmap.CompressFormat.PNG, 90, baos);
            byte[] bytes = baos.toByteArray();
            return Base64.encodeToString(bytes, Base64.NO_WRAP);
        } catch (Exception e) {
            return "";
        }
    }

    private static String sanitizePkg(String pkg) {
        return pkg.replaceAll("[^a-zA-Z0-9._-]", "_");
    }
}
