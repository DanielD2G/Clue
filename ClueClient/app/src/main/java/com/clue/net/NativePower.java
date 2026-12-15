package com.clue.net;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.EnumSet;
import java.util.Locale;

/**
 * Restart, Shut down and Hibernate PC through Rubylight's native API (docs/native-api.md "Power
 * and update" in RamazanKara/Rubylight): {@code GET /power} says which actions can run now and
 * hands a single-use token valid for 30 s; {@code POST /power/<action>} with {@code {"token"}}
 * asks for one, and 202 means accepted (not done). Sleep PC stays on the Vibepollo power actions
 * ({@link PcSleep}).
 *
 * <p>An action is offered only where {@code /capabilities} lists its feature and grants this
 * device its permission ({@code restart_shutdown} for Restart and Shut down, {@code sleep} for
 * Hibernate). ClueHost and hosts without the native API list none. Pure logic; the launcher runs
 * it off the UI thread.
 */
public final class NativePower {
    public enum Action {
        RESTART("restart", "power.restart", "restart_shutdown"),
        SHUTDOWN("shutdown", "power.shutdown", "restart_shutdown"),
        HIBERNATE("hibernate", "power.hibernate", "sleep");

        /** The key in {@code GET /power} and the last segment of the POST path. */
        public final String key;
        public final String feature;
        public final String permission;

        Action(String key, String feature, String permission) {
            this.key = key;
            this.feature = feature;
            this.permission = permission;
        }

        public String path() {
            return "power/" + key;
        }
    }

    private NativePower() {
    }

    /** The actions a {@code /capabilities} answer offers this device; empty for null or anything unreadable. */
    public static EnumSet<Action> offered(String capabilitiesJson) {
        EnumSet<Action> out = EnumSet.noneOf(Action.class);
        for (Action a : Action.values()) {
            if (NativeCapabilities.lists(capabilitiesJson, a.feature)
                    && NativeCapabilities.granted(capabilitiesJson, a.permission)) {
                out.add(a);
            }
        }
        return out;
    }

    /** A {@code GET /power} answer. */
    public static final class Status {
        private final JsonObject root;
        public final String token;
        /** A wired wake target is ready, so a magic packet can likely wake the PC after it powers off. */
        public final boolean wakeFromOff;

        Status(JsonObject root) {
            this.root = root;
            this.token = text(root.get("token"));
            JsonElement w = root.get("wake_from_off");
            this.wakeFromOff = w != null && w.isJsonPrimitive() && w.getAsJsonPrimitive().isBoolean() && w.getAsBoolean();
        }

        /** Whether {@code action} can run now and there is a token to confirm it with. */
        public boolean available(Action action) {
            JsonObject a = entry(action);
            JsonElement v = a != null ? a.get("available") : null;
            return token != null && v != null && v.isJsonPrimitive() && v.getAsJsonPrimitive().isBoolean() && v.getAsBoolean();
        }

        /** The host's sentence for why {@code action} can't run now, cleaned; null when it gave none. */
        public String reason(Action action) {
            JsonObject a = entry(action);
            return a != null ? HostUpdate.text(text(a.get("reason"))) : null;
        }

        private JsonObject entry(Action action) {
            JsonElement e = root.get(action.key);
            return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
        }
    }

    /** Parses {@code GET /power}; null when it is not one. */
    public static Status parseStatus(String json) {
        JsonObject root = NativeCapabilities.object(json);
        if (root == null || !(root.has("restart") || root.has("shutdown") || root.has("hibernate"))) {
            return null;
        }
        return new Status(root);
    }

    /** The JSON body of a POST, the token escaped. */
    public static String requestBody(String token) {
        com.google.gson.JsonObject o = new com.google.gson.JsonObject();
        o.addProperty("token", token);
        return o.toString();
    }

    public enum Outcome { ACCEPTED, NOT_ALLOWED, BUSY, TOKEN_EXPIRED, FAILED }

    /** What came of a POST. */
    public static final class Result {
        public final Outcome outcome;
        /** The host's sentence (its error {@code message}), cleaned; null when it gave none. */
        public final String message;

        Result(Outcome outcome, String message) {
            this.outcome = outcome;
            this.message = message;
        }
    }

    /** Reads a POST's answer: 202 accepted; otherwise the error's {@code code} decides. */
    public static Result result(HostUpdateFollower.Answer a) {
        if (a == null) {
            return new Result(Outcome.FAILED, null);
        }
        if (a.code == 202 || a.code == 200) {
            return new Result(Outcome.ACCEPTED, null);
        }
        JsonObject root = NativeCapabilities.object(a.body);
        JsonElement err = root != null ? root.get("error") : null;
        String code = null, message = null;
        if (err != null && err.isJsonObject()) {
            code = text(err.getAsJsonObject().get("code"));
            message = HostUpdate.text(text(err.getAsJsonObject().get("message")));
        }
        code = code != null ? code.toLowerCase(Locale.ROOT) : "";
        switch (code) {
            case "token_expired":
                return new Result(Outcome.TOKEN_EXPIRED, message);
            case "host_in_use":
            case "temporarily_unavailable":
                return new Result(Outcome.BUSY, message);
            case "permission_required":
            case "not_paired":
                return new Result(Outcome.NOT_ALLOWED, message);
            default:
                if (a.code == 403) return new Result(Outcome.NOT_ALLOWED, message);
                if (a.code == 409 || a.code == 503) return new Result(Outcome.BUSY, message);
                return new Result(Outcome.FAILED, message != null ? message : "HTTP " + a.code);
        }
    }

    private static String text(JsonElement e) {
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
    }
}
