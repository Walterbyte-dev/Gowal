package com.visionpartage.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.util.Base64;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

final class UserProfile {
    static final String PREFS = "gowal_profile";
    static final String NAME_KEY = "name";
    static final String AVATAR_KEY = "avatar";
    private static final int AVATAR_SIZE = 144;
    private static final int MAX_AVATAR_BYTES = 24 * 1024;
    private static final int MAX_AVATAR_BASE64_LENGTH = 32 * 1024;

    private UserProfile() {}

    static String name(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(NAME_KEY, "");
    }

    static String avatar(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(AVATAR_KEY, "");
    }

    static boolean isReady(Context context) {
        return !name(context).trim().isEmpty() && !avatar(context).isEmpty();
    }

    static JSONObject toJson(Context context) {
        JSONObject profile = new JSONObject();
        try {
            profile.put("name", name(context));
            profile.put("avatar", avatar(context));
        } catch (JSONException exception) {
            throw new IllegalStateException("Profil local impossible à sérialiser", exception);
        }
        return profile;
    }

    static String encodeAvatar(Context context, Uri uri) throws Exception {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream input = context.getContentResolver().openInputStream(uri)) {
            if (input == null) throw new IllegalArgumentException("Photo inaccessible");
            BitmapFactory.decodeStream(input, null, bounds);
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw new IllegalArgumentException("Image invalide");
        }
        int sampleSize = 1;
        while (Math.max(bounds.outWidth, bounds.outHeight) / sampleSize > AVATAR_SIZE * 2) {
            sampleSize *= 2;
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sampleSize;
        Bitmap decoded;
        try (InputStream input = context.getContentResolver().openInputStream(uri)) {
            if (input == null) throw new IllegalArgumentException("Photo inaccessible");
            decoded = BitmapFactory.decodeStream(input, null, options);
        }
        if (decoded == null) throw new IllegalArgumentException("Image invalide");

        float scale = Math.min(1f, (float) AVATAR_SIZE /
            Math.max(decoded.getWidth(), decoded.getHeight()));
        Bitmap resized = Bitmap.createScaledBitmap(
            decoded,
            Math.max(1, Math.round(decoded.getWidth() * scale)),
            Math.max(1, Math.round(decoded.getHeight() * scale)),
            true);
        if (resized != decoded) decoded.recycle();

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        int quality = 82;
        do {
            output.reset();
            resized.compress(Bitmap.CompressFormat.JPEG, quality, output);
            quality -= 12;
        } while (output.size() > MAX_AVATAR_BYTES && quality > 34);
        resized.recycle();
        if (output.size() > MAX_AVATAR_BYTES) {
            throw new IllegalArgumentException("Photo trop volumineuse");
        }
        return "data:image/jpeg;base64," +
            Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP);
    }

    static Bitmap decodeAvatar(String dataUri) {
        if (dataUri == null || !dataUri.startsWith("data:image/jpeg;base64,")) return null;
        String encoded = dataUri.substring(dataUri.indexOf(',') + 1);
        if (encoded.length() > MAX_AVATAR_BASE64_LENGTH) return null;
        try {
            byte[] bytes = Base64.decode(encoded, Base64.DEFAULT);
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
            int sampleSize = 1;
            while (Math.max(bounds.outWidth, bounds.outHeight) / sampleSize > AVATAR_SIZE * 2) {
                sampleSize *= 2;
            }
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sampleSize;
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }
}
