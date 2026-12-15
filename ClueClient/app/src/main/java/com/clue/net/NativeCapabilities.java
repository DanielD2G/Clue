package com.clue.net;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Reads Rubylight's native {@code GET /api/native/v1/capabilities} answer (docs/native-api.md):
 * which features the host lists, and which grants the calling device has. Anything missing or
 * unreadable reads as "not listed" and "not granted".
 */
public final class NativeCapabilities {
    private NativeCapabilities() {
    }

    /** Whether {@code features} lists {@code feature}. */
    public static boolean lists(String json, String feature) {
        JsonObject root = object(json);
        JsonElement features = root != null ? root.get("features") : null;
        if (features == null || !features.isJsonArray()) {
            return false;
        }
        for (JsonElement f : (JsonArray) features) {
            if (f.isJsonPrimitive() && f.getAsJsonPrimitive().isString() && feature.equals(f.getAsString())) {
                return true;
            }
        }
        return false;
    }

    /** Whether {@code permissions.<key>} is a JSON {@code true}. */
    public static boolean granted(String json, String key) {
        JsonObject root = object(json);
        JsonElement perms = root != null ? root.get("permissions") : null;
        if (perms == null || !perms.isJsonObject()) {
            return false;
        }
        JsonElement v = perms.getAsJsonObject().get(key);
        return v != null && v.isJsonPrimitive() && v.getAsJsonPrimitive().isBoolean() && v.getAsBoolean();
    }

    static JsonObject object(String json) {
        if (json == null) {
            return null;
        }
        try {
            JsonElement root = JsonParser.parseString(json);
            return root.isJsonObject() ? root.getAsJsonObject() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }
}
