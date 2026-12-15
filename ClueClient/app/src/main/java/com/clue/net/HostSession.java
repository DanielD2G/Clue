package com.clue.net;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * CLUE: the host's session as Rubylight's native API reports it ({@code GET /api/native/v1/session})
 * and the actions this device may run on it: End session (the game keeps running and the stream's
 * display is released), Close game, and Continue here (take the game another device is playing).
 * Implemented from Rubylight's documented contract (docs/native-api.md, "Session").
 *
 * <p>Gated on what the host lists in {@code GET /capabilities}, never on its name: {@code session}
 * for the state and End session, {@code session.close_game} for Close game and
 * {@code session.continue_here} for Continue here. Each action also has to be allowed in the
 * session's own {@code actions} list, which already accounts for this device's permissions and
 * ownership. A host without the native API (ClueHost, Sunshine) answers no capabilities, so nothing
 * here shows and those hosts keep Moonlight's {@code /cancel}.
 *
 * <p>Every call blocks: run it on a worker thread, never on a stream's hot threads.
 */
public final class HostSession {
    public static final String END = "end";
    public static final String CLOSE_GAME = "close_game";
    public static final String CONTINUE_HERE = "continue_here";

    /** What the host's {@code /capabilities} lists for sessions. */
    public static final class Features {
        public static final Features NONE = new Features(false, false, false, false);

        public final boolean session, closeGame, continueHere;
        /** This device's Host control grant, which Close game needs. */
        public final boolean hostControl;

        Features(boolean session, boolean closeGame, boolean continueHere, boolean hostControl) {
            this.session = session;
            this.closeGame = session && closeGame;
            this.continueHere = session && continueHere;
            this.hostControl = hostControl;
        }
    }

    /** idle, preparing, launching, streaming, suspended, stopping, or a state from a newer host. */
    public final String state;
    /** none, you or other_device. */
    public final String owner;
    /** The session's app id; 0 when the host does not say (another device's session, no app). */
    public final int appId;
    public final boolean gameRunning;
    /** The running game is this device's, with or without a session. */
    public final boolean ownsGame;
    /** The other device playing, as the host names it; null when nobody else plays. */
    public final String playingOn;
    /** The app id the other device plays; 0 when unknown. */
    public final int playingOnAppId;
    private final Map<String, Boolean> actions;

    HostSession(String state, String owner, int appId, boolean gameRunning, boolean ownsGame,
                String playingOn, int playingOnAppId, Map<String, Boolean> actions) {
        this.state = state;
        this.owner = owner;
        this.appId = appId;
        this.gameRunning = gameRunning;
        this.ownsGame = ownsGame;
        this.playingOn = playingOn;
        this.playingOnAppId = playingOnAppId;
        this.actions = actions;
    }

    /** Whether the host lists this action as allowed for this device. */
    public boolean allowed(String action) {
        Boolean a = actions.get(action);
        return a != null && a;
    }

    public boolean mine() {
        return "you".equals(owner);
    }

    // ---------- parsing ----------

    /** Parses a {@code /capabilities} answer. {@link Features#NONE} for null or anything unreadable. */
    public static Features features(String capabilitiesJson) {
        JsonObject root = object(capabilitiesJson);
        if (root == null) {
            return Features.NONE;
        }
        boolean session = false, closeGame = false, continueHere = false;
        JsonElement list = root.get("features");
        if (list != null && list.isJsonArray()) {
            for (JsonElement f : (JsonArray) list) {
                String s = f.isJsonPrimitive() && f.getAsJsonPrimitive().isString() ? f.getAsString() : "";
                session |= "session".equals(s);
                closeGame |= "session.close_game".equals(s);
                continueHere |= "session.continue_here".equals(s);
            }
        }
        JsonElement perms = root.get("permissions");
        boolean hostControl = perms != null && perms.isJsonObject()
                && isTrue(perms.getAsJsonObject().get("host_control"));
        return new Features(session, closeGame, continueHere, hostControl);
    }

    /** Parses a Session object ({@code GET /session} or an action's answer). Null when it is not one. */
    public static HostSession parse(String json) {
        JsonObject o = object(json);
        String state = o != null ? string(o, "state") : null;
        if (state == null) {
            return null;
        }
        Map<String, Boolean> actions = new HashMap<>();
        JsonElement list = o.get("actions");
        if (list != null && list.isJsonArray()) {
            for (JsonElement e : (JsonArray) list) {
                if (e.isJsonObject()) {
                    String id = string(e.getAsJsonObject(), "id");
                    if (id != null) {
                        actions.put(id, isTrue(e.getAsJsonObject().get("allowed")));
                    }
                }
            }
        }
        String playingOn = null;
        int playingOnAppId = 0;
        JsonObject playing = object(o, "playing_on");
        if (playing != null) {
            String device = HostUpdate.text(string(playing, "device"));
            playingOn = device != null ? device : "";
            playingOnAppId = appIdOf(object(playing, "app"));
        }
        String owner = string(o, "owner");
        return new HostSession(state.trim().toLowerCase(Locale.ROOT), owner != null ? owner : "none",
                appIdOf(object(o, "app")), isTrue(o.get("game_running")), isTrue(o.get("owns_game")),
                playingOn, playingOnAppId, actions);
    }

    /**
     * The session actions to offer on an app's page, in menu order: Continue here when another
     * device plays this app (or an app the host does not name), End session and Close game when
     * this device's session runs this app and the host allows them. Empty for anything else.
     */
    public static List<String> offersFor(Features f, HostSession s, int appId) {
        if (f == null || s == null || !f.session) {
            return Collections.emptyList();
        }
        List<String> out = new ArrayList<>();
        if (f.continueHere && s.playingOn != null && (s.playingOnAppId == 0 || s.playingOnAppId == appId)) {
            out.add(CONTINUE_HERE);
        }
        boolean thisApp = s.appId != 0 && s.appId == appId;
        if (thisApp && s.mine() && !"idle".equals(s.state) && s.allowed(END)) {
            out.add(END);
        }
        if (thisApp && (s.mine() || s.ownsGame) && f.closeGame && s.allowed(CLOSE_GAME)) {
            out.add(CLOSE_GAME);
        }
        return out;
    }

    /** The native API path of an action. */
    static String path(String action) {
        switch (action) {
            case END:
                return "session/end";
            case CLOSE_GAME:
                return "session/close-game";
            case CONTINUE_HERE:
                return "session/continue-here";
            default:
                throw new IllegalArgumentException(action);
        }
    }

    // ---------- asking the host ----------

    /** One native API request: GET, or POST with an empty body. Throws when the host could not be asked. */
    public interface Requester {
        HostUpdateFollower.Answer request(boolean post, String path) throws IOException;
    }

    /** What the host said about sessions: its features and its session, either possibly empty. */
    public static final class Snapshot {
        public final Features features;
        public final HostSession session;

        Snapshot(Features features, HostSession session) {
            this.features = features;
            this.session = session;
        }
    }

    /**
     * Asks the host for its session features and, only when it lists {@code session}, its session.
     * Never throws: a host without the native API, or one that does not answer, gives no features.
     */
    public static Snapshot read(Requester host) {
        Features f = Features.NONE;
        HostSession s = null;
        try {
            f = features(body(host.request(false, "capabilities")));
            if (f.session) {
                s = parse(body(host.request(false, "session")));
            }
        } catch (IOException | RuntimeException e) {
            // Nothing to offer
        }
        return new Snapshot(f, s);
    }

    /** An action's outcome: done, or the host's reason (null when it gave none). */
    public static final class Result {
        public final boolean done;
        public final String message;

        Result(boolean done, String message) {
            this.done = done;
            this.message = message;
        }
    }

    /** Runs an action ({@link #END}, {@link #CLOSE_GAME}, {@link #CONTINUE_HERE}). Never throws. */
    public static Result run(Requester host, String action) {
        try {
            HostUpdateFollower.Answer a = host.request(true, path(action));
            if (a != null && a.code >= 200 && a.code < 300) {
                return new Result(true, null);
            }
            return new Result(false, a != null ? HostUpdate.errorMessage(a.body) : null);
        } catch (IOException | RuntimeException e) {
            return new Result(false, null);
        }
    }

    /**
     * Quits the running app the native way when the host allows it: Close game, which ends only
     * this device's session and game and leaves other devices' streams alone. Returns null when
     * the host does not offer it to this device (no native API, no {@code session.close_game}, no
     * Host control, or the session does not allow it), and the caller then uses Moonlight's
     * {@code /cancel} as before. Never throws.
     */
    public static Result quitNatively(Requester host) {
        Snapshot snap = read(host);
        if (!snap.features.closeGame || !snap.features.hostControl || snap.session == null
                || !snap.session.allowed(CLOSE_GAME)) {
            return null;
        }
        Result r = run(host, CLOSE_GAME);
        return r.done ? r : null;
    }

    // ---------- the host's reason for a failed stream ----------

    /**
     * The host's reason for this device's last failed stream ({@code RustHostLastFailure} in
     * /serverinfo), cleaned for display; null when the host gave none (every host but Rubylight).
     */
    public static String lastFailure(String raw) {
        return HostUpdate.text(raw);
    }

    /** The longest a failure dialog waits for the host's reason. */
    public static final long FAILURE_WAIT_MS = 1_000L;

    /**
     * Whether a serverinfo answer carries {@code RustHostLastFailure} at all (Rubylight sends it,
     * empty when there is no failure). Read from the serverinfo the stream already fetched at its
     * start, so a host without the field is never asked for a reason.
     */
    public static boolean listsLastFailure(String serverInfo) {
        return serverInfo != null && (serverInfo.contains("<RustHostLastFailure>")
                || serverInfo.contains("<RustHostLastFailure/>") || serverInfo.contains("<RustHostLastFailure />"));
    }

    /**
     * Asks for the host's reason on a daemon thread and waits for it at most {@code waitMs}: a
     * failure dialog is never held back longer than that, even when the PC does not answer. Null
     * when the host gave none, failed, or was too slow (the request then finishes in the background
     * and its answer is dropped).
     */
    public static String failureWithin(java.util.concurrent.Callable<String> ask, long waitMs) {
        java.util.concurrent.FutureTask<String> task = new java.util.concurrent.FutureTask<>(ask);
        Thread t = new Thread(task, "clue-host-failure");
        t.setDaemon(true);
        t.start();
        try {
            return task.get(waitMs, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException e) {
            return null;
        }
    }

    /**
     * The text a failure dialog adds for the host's reason, or null when there is none or it only
     * repeats what the dialog already says.
     */
    public static String failureLine(String reason, String dialogText) {
        if (reason == null || reason.isEmpty()) {
            return null;
        }
        if (dialogText != null && dialogText.contains(reason)) {
            return null;
        }
        return reason;
    }

    // ---------- JSON helpers ----------

    private static String body(HostUpdateFollower.Answer a) {
        return a != null && a.code >= 200 && a.code < 300 ? a.body : null;
    }

    private static int appIdOf(JsonObject app) {
        JsonElement e = app != null ? app.get("app_id") : null;
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
            return 0;
        }
        long v = e.getAsLong();
        return v > 0 && v <= Integer.MAX_VALUE ? (int) v : 0;
    }

    private static JsonObject object(String json) {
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

    private static JsonObject object(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
    }

    private static String string(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
    }

    private static boolean isTrue(JsonElement e) {
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean() && e.getAsBoolean();
    }
}
