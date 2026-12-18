package ac.grim.grimac.checks.impl.misc;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.latency.CompensatedWorld;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.nbt.NBTCompound;
import com.github.retrooper.packetevents.protocol.nbt.NBTList;
import com.github.retrooper.packetevents.protocol.nbt.NBTString;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.packettype.PacketTypeCommon;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.world.blockentity.BlockEntityTypes;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.protocol.world.states.type.StateTypes;
import com.github.retrooper.packetevents.util.Vector3i;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientUpdateSign;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockChange;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockEntityData;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerCloseWindow;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerOpenSignEditor;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@CheckData(name = "Freecam", stableKey = "grim.client.freecam", setback = 0,
        description = "Client has a freecam mod translation key (translation-key probe)")
public class Freecam extends Check implements PacketReceiveListener {

    private static final double UNCONFIRMED_SCORE_FACTOR = 0.4;
    private static final int EXPECTED_MATCH_TOLERANCE = 1;
    private static final String DEFAULT_FALLBACK_TEXT = "fullb";
    private static final String DEFAULT_MIN_CLIENT_VERSION = "1.13";
    private static final int DEFAULT_PROBE_DISTANCE = 16;
    private static final int MIN_PROBE_DISTANCE = 8;
    private static final int MAX_PROBE_DISTANCE = 64;
    private static final int MIN_WORLD_HEIGHT = 8;
    // Directions tried in order for the hidden probe position; the probe sits at the bottom of the
    // world, one chunk or more away from the player, so it is never in their field of view.
    private static final int[][] PROBE_DIRECTIONS = {
            {1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {-1, -1}, {1, -1}, {-1, 1}
    };

    private volatile Settings settings;

    private final Deque<FreecamProbe> probeQueue = new ArrayDeque<>();
    private final Map<String, GroupScore> scores = new HashMap<>();
    private final Set<String> notifiedGroups = new HashSet<>();
    private final Set<String> detectedGroups = new HashSet<>();
    private final Set<String> retriedProbes = new HashSet<>();
    private PendingProbe pending;
    private boolean sessionStarted;

    public Freecam(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onReload(@NotNull ConfigManager config) {
        boolean enabled = config.getBooleanElse("Freecam.enabled", false);
        int delayTicks = Math.max(0, config.getIntElse("Freecam.delay-ticks", 20));
        int closeGuiTicks = Math.max(1, config.getIntElse("Freecam.close-gui-ticks", 10));
        int repeatDelayTicks = Math.max(1, config.getIntElse("Freecam.repeat-delay-ticks", 40));
        int timeoutTicks = Math.max(1, config.getIntElse("Freecam.timeout-ticks", 30));
        String fallbackText = config.getStringElse("Freecam.fallback-text", DEFAULT_FALLBACK_TEXT);
        if (fallbackText == null || fallbackText.isBlank()) {
            fallbackText = DEFAULT_FALLBACK_TEXT;
        }
        int noiseTolerance = Math.max(0, config.getIntElse("Freecam.noise-tolerance", 2));
        int probeDistance = Math.max(MIN_PROBE_DISTANCE,
                Math.min(MAX_PROBE_DISTANCE, config.getIntElse("Freecam.probe-distance", DEFAULT_PROBE_DISTANCE)));
        String minClientVersion = config.getStringElse("Freecam.min-client-version", DEFAULT_MIN_CLIENT_VERSION);
        if (minClientVersion == null || minClientVersion.isBlank() || parseVersionParts(minClientVersion) == null) {
            minClientVersion = DEFAULT_MIN_CLIENT_VERSION;
        }
        List<FreecamProbe> probes = readProbes(config);
        this.settings = new Settings(enabled, delayTicks, closeGuiTicks, repeatDelayTicks, timeoutTicks,
                fallbackText, noiseTolerance, probeDistance, minClientVersion.trim(), probes);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        PacketTypeCommon packetType = event.getPacketType();
        if (packetType == PacketType.Play.Client.UPDATE_SIGN) {
            handleUpdateSign(event);
            return;
        }
        if (!sessionStarted && (isTickPacket(packetType) || packetType == PacketType.Play.Client.PLAYER_LOADED)) {
            if (!canProbe()) {
                return;
            }
            Settings current = settings;
            if (current == null) {
                return;
            }
            sessionStarted = true;
            schedule(current.delayTicks() * 50L, this::beginProbes);
        }
    }

    private void beginProbes() {
        if (!canProbe() || !isPlayerAvailable() || pending != null || !probeQueue.isEmpty()) {
            return;
        }
        Settings current = settings;
        if (current == null) {
            return;
        }
        probeQueue.addAll(current.probes());
        sendNextProbe();
    }

    private void sendNextProbe() {
        if (!canProbe() || !isPlayerAvailable() || pending != null) {
            return;
        }
        Settings current = settings;
        if (current == null) {
            return;
        }
        FreecamProbe probe = probeQueue.pollFirst();
        if (probe == null) {
            return;
        }
        long gapMs = probeGapMs(current);
        if (player.hasInventoryOpen) {
            schedule(gapMs, this::sendNextProbe);
            return;
        }
        Vector3i position = findProbePosition(player.compensatedWorld,
                (int) Math.floor(player.x), (int) Math.floor(player.y), (int) Math.floor(player.z),
                current.probeDistance());
        if (position == null) {
            schedule(gapMs, this::sendNextProbe);
            return;
        }
        CompensatedWorld world = player.compensatedWorld;
        WrappedBlockState originalState = world == null ? null : world.getBlock(position.x, position.y, position.z);
        PendingProbe probeState = new PendingProbe(probe, position, originalState);
        pending = probeState;

        ClientVersion clientVersion = player.getClientVersion();
        sendSilently(new WrapperPlayServerBlockChange(position,
                WrappedBlockState.getDefaultState(clientVersion, StateTypes.OAK_SIGN)));
        sendSilently(new WrapperPlayServerBlockEntityData(position, BlockEntityTypes.SIGN,
                buildSignNbt(clientVersion, probe.key(), current.fallbackText())));
        sendSilently(new WrapperPlayServerOpenSignEditor(position, true));

        schedule(current.closeGuiTicks() * 50L, () -> closePending(probeState));
        schedule((current.closeGuiTicks() + current.timeoutTicks()) * 50L, () -> timeoutPending(probeState));
    }

    private void closePending(PendingProbe probeState) {
        if (pending != probeState) {
            return;
        }
        if (!isPlayerAvailable()) {
            pending = null;
            return;
        }
        sendSilently(new WrapperPlayServerCloseWindow(0));
        restoreBlock(probeState);
    }

    private void timeoutPending(PendingProbe probeState) {
        if (pending != probeState) {
            return;
        }
        pending = null;
        restoreBlock(probeState);
        retryOrContinue(probeState.probe());
    }

    private void handleUpdateSign(PacketReceiveEvent event) {
        PendingProbe probeState = pending;
        if (probeState == null) {
            return;
        }
        WrapperPlayClientUpdateSign packet = new WrapperPlayClientUpdateSign(event);
        if (!probeState.position().equals(packet.getBlockPosition())) {
            return;
        }
        if (shouldModifyPackets()) {
            event.setCancelled(true);
        }
        String[] lines = packet.getTextLines();
        String rawAnswer = lines != null && lines.length > 0 && lines[0] != null ? lines[0] : "";
        completePending(probeState, extractPlainText(rawAnswer));
    }

    void completePending(PendingProbe probeState, String answer) {
        if (pending == probeState) {
            pending = null;
        }
        restoreBlock(probeState);
        Settings current = settings;
        if (current == null) {
            return;
        }
        AnswerResult result = processAnswer(probeState.probe(), answer);
        if (result == AnswerResult.NOISE && retriedProbes.add(probeState.probe().key())) {
            probeQueue.addFirst(probeState.probe());
            schedule(current.repeatDelayTicks() * 50L, this::sendNextProbe);
            return;
        }
        schedule(probeGapMs(current), this::sendNextProbe);
    }

    private void retryOrContinue(FreecamProbe probe) {
        Settings current = settings;
        if (current == null) {
            return;
        }
        if (retriedProbes.add(probe.key())) {
            probeQueue.addFirst(probe);
            schedule(current.repeatDelayTicks() * 50L, this::sendNextProbe);
            return;
        }
        schedule(probeGapMs(current), this::sendNextProbe);
    }

    AnswerResult processAnswer(FreecamProbe probe, String answer) {
        Settings current = settings;
        if (current == null) {
            return AnswerResult.IGNORED;
        }
        String normalizedAnswer = normalize(answer);
        if (normalizedAnswer.isEmpty()) {
            return AnswerResult.EMPTY;
        }
        String normalizedFallback = normalize(current.fallbackText());
        boolean exactFallback = normalizedAnswer.equals(normalizedFallback);
        boolean noisyFallback = !exactFallback && current.noiseTolerance() > 0
                && withinDistance(normalizedAnswer, normalizedFallback, current.noiseTolerance());
        if (exactFallback || noisyFallback) {
            return AnswerResult.NOISE;
        }
        String normalizedKey = normalize(probe.key());
        boolean rawKeyResponse = (!normalizedKey.isEmpty() && normalizedAnswer.contains(normalizedKey))
                || normalizedAnswer.contains("translate");
        if (rawKeyResponse) {
            addScore(probe, answer, false);
            return AnswerResult.UNCONFIRMED;
        }
        if (probe.mode() == ProbeMode.EXPECTED) {
            if (!fuzzyListMatch(probe.expected(), normalizedAnswer, EXPECTED_MATCH_TOLERANCE)) {
                return AnswerResult.IGNORED;
            }
            addScore(probe, answer, true);
            return AnswerResult.CONFIRMED;
        }
        addScore(probe, answer, true);
        return AnswerResult.CONFIRMED;
    }

    private void addScore(FreecamProbe probe, String answer, boolean confident) {
        if (detectedGroups.contains(probe.group())) {
            return;
        }
        GroupScore score = scores.computeIfAbsent(probe.group(), ignored -> new GroupScore());
        int amount = confident ? probe.score() : Math.max(1, (int) Math.round(probe.score() * UNCONFIRMED_SCORE_FACTOR));
        score.add(amount, probe.name() + "=" + answer, confident);
        String evidence = score.evidenceText();

        if (score.total() >= probe.threshold()) {
            if (score.confirmed()) {
                detectedGroups.add(probe.group());
                scores.remove(probe.group());
                if (probe.autoPunish()) {
                    flag(evidence);
                } else if (notifiedGroups.add(probe.group())) {
                    alert(evidence);
                }
                return;
            }
            if (notifiedGroups.add(probe.group())) {
                alert(evidence);
            }
            return;
        }
        if (score.total() >= probe.notifyThreshold() && notifiedGroups.add(probe.group())) {
            alert(evidence);
        }
    }

    private void restoreBlock(PendingProbe probeState) {
        if (probeState.restored()) {
            return;
        }
        probeState.markRestored();
        CompensatedWorld world = player.compensatedWorld;
        Vector3i position = probeState.position();
        WrappedBlockState state = world == null ? null : world.getBlock(position.x, position.y, position.z);
        if (state == null) {
            state = probeState.originalState();
        }
        if (state != null) {
            sendSilently(new WrapperPlayServerBlockChange(position, state));
        }
    }

    private void sendSilently(PacketWrapper<?> packet) {
        if (player.user == null) {
            return;
        }
        // Internal probe packets must not run through AntiCheat's own outgoing packet listeners:
        // they are client-only and must not mutate compensatedWorld.
        player.user.sendPacketSilently(packet);
    }

    private void schedule(long delayMs, Runnable task) {
        player.runNettyTaskInMs(task, (int) Math.min(Integer.MAX_VALUE, Math.max(0L, delayMs)));
    }

    private long probeGapMs(Settings current) {
        return Math.max(6, current.closeGuiTicks() + 4) * 50L;
    }

    private boolean canProbe() {
        Settings current = settings;
        if (current == null || !current.enabled()) {
            return false;
        }
        if (player.disableGrim || !shouldModifyPackets()) {
            return false;
        }
        return meetsMinClientVersion(player.getClientVersion(), current.minClientVersion());
    }

    private boolean isPlayerAvailable() {
        return player.platformPlayer == null || player.platformPlayer.isOnline();
    }

    PendingProbe pendingProbe() {
        return pending;
    }

    static List<FreecamProbe> readProbes(ConfigManager config) {
        List<?> rawProbes = config.getStringListElse("Freecam.probes", null);
        if (rawProbes == null || rawProbes.isEmpty()) {
            return defaultProbes();
        }
        List<FreecamProbe> parsed = new ArrayList<>();
        for (Object entry : rawProbes) {
            if (!(entry instanceof Map<?, ?> map)) {
                continue;
            }
            FreecamProbe probe = parseProbe(map);
            if (probe != null) {
                parsed.add(probe);
            }
        }
        return parsed.isEmpty() ? defaultProbes() : List.copyOf(parsed);
    }

    private static FreecamProbe parseProbe(Map<?, ?> map) {
        if (!booleanValue(map, "enabled", true)) {
            return null;
        }
        String key = stringValue(map, "key", "").trim();
        if (key.isEmpty()) {
            return null;
        }
        String name = stringValue(map, "name", key).trim();
        if (name.isEmpty()) {
            name = key;
        }
        String group = stringValue(map, "group", name).trim();
        if (group.isEmpty()) {
            group = name;
        }
        String modeValue = stringValue(map, "mode", "non-fallback").trim().toLowerCase(Locale.ROOT);
        ProbeMode mode = switch (modeValue) {
            case "expected", "expected-only", "strict" -> ProbeMode.EXPECTED;
            default -> ProbeMode.NON_FALLBACK;
        };
        int score = Math.max(1, intValue(map, "score", 50));
        int threshold = Math.max(1, intValue(map, "threshold", 50));
        int notifyThreshold = Math.max(1, intValue(map, "notify-threshold", Math.min(score, threshold)));
        boolean autoPunish = booleanValue(map, "auto-punish", true);
        List<String> expected = stringListValue(map, "expected");
        return new FreecamProbe(name, key, group, mode, score, threshold, notifyThreshold, autoPunish, expected);
    }

    static List<FreecamProbe> defaultProbes() {
        return List.of(
                new FreecamProbe("Freecam", "key.freecam.toggle", "Freecam", ProbeMode.NON_FALLBACK,
                        100, 100, 100, true,
                        List.of("Toggle Freecam", "Toggle Free Cam", "Freecam", "Free Cam")),
                new FreecamProbe("Meteor GUI", "key.meteor-client.open-gui", "Meteor", ProbeMode.NON_FALLBACK,
                        20, 60, 20, true, List.of("Open GUI")),
                new FreecamProbe("Meteor Commands", "key.meteor-client.open-commands", "Meteor", ProbeMode.NON_FALLBACK,
                        20, 60, 20, true, List.of("Open Commands")),
                new FreecamProbe("Meteor Category", "key.category.meteor-client.meteor-client", "Meteor",
                        ProbeMode.NON_FALLBACK, 20, 60, 20, true, List.of("Meteor Client"))
        );
    }

    private static String stringValue(Map<?, ?> map, String key, String defaultValue) {
        Object value = map.get(key);
        return value == null ? defaultValue : String.valueOf(value);
    }

    private static int intValue(Map<?, ?> map, String key, int defaultValue) {
        Object value = map.get(key);
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value == null) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(String.valueOf(value).trim());
        } catch (NumberFormatException ignored) {
            return defaultValue;
        }
    }

    private static boolean booleanValue(Map<?, ?> map, String key, boolean defaultValue) {
        Object value = map.get(key);
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value == null) {
            return defaultValue;
        }
        return Boolean.parseBoolean(String.valueOf(value).trim());
    }

    private static List<String> stringListValue(Map<?, ?> map, String key) {
        Object value = map.get(key);
        List<String> result = new ArrayList<>();
        if (value instanceof List<?> list) {
            for (Object entry : list) {
                if (entry == null) {
                    continue;
                }
                String text = String.valueOf(entry).trim();
                if (!text.isEmpty()) {
                    result.add(text);
                }
            }
        } else if (value != null) {
            String text = String.valueOf(value).trim();
            if (!text.isEmpty()) {
                result.add(text);
            }
        }
        return List.copyOf(result);
    }

    static String normalize(String input) {
        if (input == null) {
            return "";
        }
        return input.replaceAll("§.", "").replace("§", "").trim().toLowerCase(Locale.ROOT);
    }

    static int levenshtein(String a, String b) {
        int[] previous = new int[b.length() + 1];
        int[] current = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            previous[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            current[0] = i;
            char charA = a.charAt(i - 1);
            for (int j = 1; j <= b.length(); j++) {
                int cost = charA == b.charAt(j - 1) ? 0 : 1;
                current[j] = Math.min(Math.min(current[j - 1] + 1, previous[j] + 1), previous[j - 1] + cost);
            }
            int[] swap = previous;
            previous = current;
            current = swap;
        }
        return previous[b.length()];
    }

    static boolean withinDistance(String a, String b, int tolerance) {
        if (Math.abs(a.length() - b.length()) > tolerance) {
            return false;
        }
        return levenshtein(a, b) <= tolerance;
    }

    static boolean fuzzyListMatch(List<String> options, String normalizedAnswer, int tolerance) {
        for (String option : options) {
            String normalizedOption = normalize(option);
            if (normalizedOption.equals(normalizedAnswer)) {
                return true;
            }
            if (tolerance > 0 && withinDistance(normalizedAnswer, normalizedOption, tolerance)) {
                return true;
            }
        }
        return false;
    }

    static NBTCompound buildSignNbt(ClientVersion clientVersion, String key, String fallbackText) {
        String firstLine = "{\"translate\":\"" + escapeJson(key) + "\",\"fallback\":\"" + escapeJson(fallbackText) + "\"}";
        String emptyLine = "{\"text\":\"\"}";
        NBTCompound root = new NBTCompound();
        if (clientVersion.isNewerThanOrEquals(ClientVersion.V_1_20)) {
            NBTCompound frontText = new NBTCompound();
            NBTList<NBTString> messages = NBTList.createStringList();
            messages.addTag(new NBTString(firstLine));
            messages.addTag(new NBTString(emptyLine));
            messages.addTag(new NBTString(emptyLine));
            messages.addTag(new NBTString(emptyLine));
            frontText.setTag("messages", messages);
            root.setTag("front_text", frontText);
        } else {
            root.setTag("Text1", new NBTString(firstLine));
            root.setTag("Text2", new NBTString(emptyLine));
            root.setTag("Text3", new NBTString(emptyLine));
            root.setTag("Text4", new NBTString(emptyLine));
        }
        return root;
    }

    static String escapeJson(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.toString();
    }

    @SuppressWarnings("deprecation")
    static String extractPlainText(String rawLine) {
        if (rawLine == null) {
            return "";
        }
        String trimmed = rawLine.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        if (trimmed.startsWith("{") || trimmed.startsWith("[") || trimmed.startsWith("\"")) {
            try {
                JsonElement element = new JsonParser().parse(trimmed);
                String flattened = flattenJsonComponent(element);
                if (flattened != null) {
                    return flattened;
                }
            } catch (JsonParseException | IllegalStateException ignored) {
                // Not a JSON text component; treat the line as plain text.
            }
        }
        return rawLine;
    }

    private static String flattenJsonComponent(JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return "";
        }
        if (element.isJsonPrimitive()) {
            JsonPrimitive primitive = element.getAsJsonPrimitive();
            return primitive.isString() ? primitive.getAsString() : primitive.toString();
        }
        if (element.isJsonArray()) {
            StringBuilder out = new StringBuilder();
            for (JsonElement child : element.getAsJsonArray()) {
                String part = flattenJsonComponent(child);
                if (part != null) {
                    out.append(part);
                }
            }
            return out.toString();
        }
        if (element.isJsonObject()) {
            JsonObject object = element.getAsJsonObject();
            if (object.has("translate")) {
                return null;
            }
            StringBuilder out = new StringBuilder();
            if (object.has("text")) {
                String part = flattenJsonComponent(object.get("text"));
                if (part != null) {
                    out.append(part);
                }
            }
            if (object.has("extra") && object.get("extra").isJsonArray()) {
                for (JsonElement child : object.getAsJsonArray("extra")) {
                    String part = flattenJsonComponent(child);
                    if (part != null) {
                        out.append(part);
                    }
                }
            }
            return out.toString();
        }
        return null;
    }

    /**
     * Picks a hidden probe position: {@code distance} blocks away horizontally (one chunk or more,
     * still within the chunks the client has loaded) and close to the bottom of the world. The
     * client-only fake sign is placed there so it is never in the player's field of view, and the
     * block is restored right after the editor closes.
     */
    static Vector3i findProbePosition(CompensatedWorld world, int playerX, int playerY, int playerZ, int distance) {
        if (world == null) {
            return null;
        }
        int minY = world.getMinHeight();
        int maxY = world.getMaxHeight();
        if (maxY - minY < MIN_WORLD_HEIGHT) {
            return null;
        }
        int y = minY + 2;
        int offset = Math.max(MIN_PROBE_DISTANCE, Math.min(MAX_PROBE_DISTANCE, distance));
        for (int[] direction : PROBE_DIRECTIONS) {
            int x = playerX + direction[0] * offset;
            int z = playerZ + direction[1] * offset;
            if (!world.isChunkLoaded(x >> 4, z >> 4)) {
                continue;
            }
            return new Vector3i(x, y, z);
        }
        return null;
    }

    static boolean meetsMinClientVersion(ClientVersion clientVersion, String minVersion) {
        if (clientVersion == null) {
            return false;
        }
        int[] minParts = parseVersionParts(minVersion);
        if (minParts == null) {
            minParts = parseVersionParts(DEFAULT_MIN_CLIENT_VERSION);
        }
        int[] clientParts = parseVersionParts(clientVersion.getReleaseName());
        if (clientParts == null) {
            return false;
        }
        return compareVersionParts(clientParts, minParts) >= 0;
    }

    private static int[] parseVersionParts(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.startsWith("V_") || trimmed.startsWith("v_")) {
            trimmed = trimmed.substring(2);
        }
        String[] segments = trimmed.split("[^0-9]+");
        List<Integer> parts = new ArrayList<>();
        for (String segment : segments) {
            if (segment.isEmpty()) {
                continue;
            }
            try {
                parts.add(Integer.parseInt(segment));
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        if (parts.isEmpty()) {
            return null;
        }
        int[] result = new int[parts.size()];
        for (int i = 0; i < result.length; i++) {
            result[i] = parts.get(i);
        }
        return result;
    }

    private static int compareVersionParts(int[] left, int[] right) {
        int length = Math.max(left.length, right.length);
        for (int i = 0; i < length; i++) {
            int leftPart = i < left.length ? left[i] : 0;
            int rightPart = i < right.length ? right[i] : 0;
            if (leftPart != rightPart) {
                return Integer.compare(leftPart, rightPart);
            }
        }
        return 0;
    }

    enum AnswerResult {
        EMPTY,
        NOISE,
        IGNORED,
        UNCONFIRMED,
        CONFIRMED
    }

    enum ProbeMode {
        NON_FALLBACK,
        EXPECTED
    }

    record FreecamProbe(String name, String key, String group, ProbeMode mode, int score, int threshold,
                        int notifyThreshold, boolean autoPunish, List<String> expected) {
        FreecamProbe {
            expected = List.copyOf(expected);
        }
    }

    record Settings(boolean enabled, int delayTicks, int closeGuiTicks, int repeatDelayTicks, int timeoutTicks,
                    String fallbackText, int noiseTolerance, int probeDistance, String minClientVersion,
                    List<FreecamProbe> probes) {
        Settings {
            probes = List.copyOf(probes);
        }
    }

    static final class PendingProbe {
        private final FreecamProbe probe;
        private final Vector3i position;
        private final WrappedBlockState originalState;
        private boolean restored;

        PendingProbe(FreecamProbe probe, Vector3i position, WrappedBlockState originalState) {
            this.probe = probe;
            this.position = position;
            this.originalState = originalState;
        }

        FreecamProbe probe() {
            return probe;
        }

        Vector3i position() {
            return position;
        }

        WrappedBlockState originalState() {
            return originalState;
        }

        boolean restored() {
            return restored;
        }

        void markRestored() {
            restored = true;
        }
    }

    private static final class GroupScore {
        private int total;
        private boolean confirmed;
        private final List<String> evidence = new ArrayList<>();

        void add(int amount, String line, boolean confirmedHit) {
            total += amount;
            if (confirmedHit) {
                confirmed = true;
            }
            if (line != null && !line.isBlank()) {
                evidence.add(line);
            }
        }

        int total() {
            return total;
        }

        boolean confirmed() {
            return confirmed;
        }

        String evidenceText() {
            return String.join(", ", evidence);
        }
    }
}
