package ac.grim.grimac.checks.impl.misc;

import ac.grim.grimac.GrimAPI;
import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.impl.misc.Freecam.AnswerResult;
import ac.grim.grimac.checks.impl.misc.Freecam.FreecamProbe;
import ac.grim.grimac.checks.impl.misc.Freecam.PendingProbe;
import ac.grim.grimac.checks.impl.misc.Freecam.ProbeMode;
import ac.grim.grimac.manager.config.BaseConfigManager;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.data.PacketStateData;
import ac.grim.grimac.utils.latency.CompensatedWorld;
import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.PacketEventsAPI;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.manager.server.ServerManager;
import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.protocol.nbt.NBTCompound;
import com.github.retrooper.packetevents.protocol.nbt.NBTList;
import com.github.retrooper.packetevents.protocol.nbt.NBTString;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.world.blockentity.BlockEntityTypes;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.protocol.world.states.type.StateTypes;
import com.github.retrooper.packetevents.settings.PacketEventsSettings;
import com.github.retrooper.packetevents.util.LogManager;
import com.github.retrooper.packetevents.util.Vector3i;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockChange;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockEntityData;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerCloseWindow;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerOpenSignEditor;
import io.github.retrooper.packetevents.impl.netty.NettyManagerImpl;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class FreecamTest {
    private static final ClientVersion CLIENT = ClientVersion.V_1_21_11;
    private static PacketEventsAPI<?> previousApi;

    private GrimPlayer player;
    private User user;
    private CompensatedWorld world;
    private WrappedBlockState air;
    private List<PacketWrapper<?>> sentPackets;

    @BeforeAll
    static void enableBlockMappings() {
        previousApi = PacketEvents.getAPI();
        PacketEventsAPI<?> api = mock(PacketEventsAPI.class);
        ServerManager server = mock(ServerManager.class);
        when(api.getNettyManager()).thenReturn(new NettyManagerImpl());
        when(api.getServerManager()).thenReturn(server);
        when(server.getVersion()).thenReturn(ServerVersion.V_1_21_11);
        when(api.getSettings()).thenReturn(new PacketEventsSettings());
        when(api.getLogManager()).thenReturn(mock(LogManager.class));
        PacketEvents.setAPI(api);
    }

    @AfterAll
    static void restoreApi() {
        PacketEvents.setAPI(previousApi);
    }

    @BeforeEach
    void preparePlayer() throws ReflectiveOperationException {
        player = mock(GrimPlayer.class);
        user = mock(User.class);
        world = mock(CompensatedWorld.class);
        sentPackets = new ArrayList<>();
        doAnswer(call -> {
            sentPackets.add(call.getArgument(0));
            return null;
        }).when(user).sendPacketSilently(any(PacketWrapper.class));
        when(player.getClientVersion()).thenReturn(CLIENT);
        setPlayerField("user", user);
        setPlayerField("compensatedWorld", world);
        setPlayerField("packetStateData", new PacketStateData());
        when(world.getMinHeight()).thenReturn(-64);
        when(world.getMaxHeight()).thenReturn(320);
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
        air = WrappedBlockState.getDefaultState(CLIENT, StateTypes.AIR);
        when(world.getBlock(anyInt(), anyInt(), anyInt())).thenReturn(air);
        player.x = 0.5;
        player.y = 64;
        player.z = 0.5;
    }

    private void setPlayerField(String name, Object value) throws ReflectiveOperationException {
        Field field = GrimPlayer.class.getField(name);
        field.setAccessible(true);
        field.set(player, value);
    }

    private static ConfigManager defaultConfig() {
        ConfigManager config = mock(ConfigManager.class);
        when(config.getDoubleElse(anyString(), anyDouble())).thenAnswer(call -> call.getArgument(1));
        when(config.getBooleanElse(anyString(), anyBoolean())).thenAnswer(call -> call.getArgument(1));
        when(config.getIntElse(anyString(), anyInt())).thenAnswer(call -> call.getArgument(1));
        when(config.getStringElse(anyString(), anyString())).thenAnswer(call -> call.getArgument(1));
        when(config.getStringListElse(anyString(), any())).thenAnswer(call -> call.getArgument(1));
        return config;
    }

    private static ConfigManager enabledConfig() {
        ConfigManager config = defaultConfig();
        when(config.getBooleanElse(eq("Freecam.enabled"), anyBoolean())).thenReturn(true);
        return config;
    }

    private Freecam newCheck(ConfigManager config) throws ReflectiveOperationException {
        Field field = BaseConfigManager.class.getDeclaredField("config");
        field.setAccessible(true);
        BaseConfigManager manager = GrimAPI.INSTANCE.getConfigManager();
        ConfigManager previous = manager.getConfig();
        try {
            field.set(manager, config);
            return new Freecam(player);
        } finally {
            field.set(manager, previous);
        }
    }

    private Freecam newSpyCheck(ConfigManager config) throws ReflectiveOperationException {
        Freecam check = spy(newCheck(config));
        check.setEnabled(true);
        doReturn(true).when(check).flag(anyString());
        doReturn(true).when(check).alert(anyString());
        return check;
    }

    @SafeVarargs
    private static List<Map<String, Object>> probeList(Map<String, Object>... maps) {
        List<Map<String, Object>> list = new ArrayList<>();
        for (Map<String, Object> map : maps) {
            list.add(map);
        }
        return list;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static ConfigManager configWithProbes(List<Map<String, Object>> probes) {
        ConfigManager config = defaultConfig();
        when(config.getStringListElse(eq("Freecam.probes"), any())).thenReturn((List) probes);
        return config;
    }

    private static Map<String, Object> probeMap(String name, String key, String group, int score, int threshold,
                                                int notifyThreshold, boolean autoPunish) {
        Map<String, Object> map = new HashMap<>();
        map.put("name", name);
        map.put("key", key);
        map.put("group", group);
        map.put("score", score);
        map.put("threshold", threshold);
        map.put("notify-threshold", notifyThreshold);
        map.put("auto-punish", autoPunish);
        return map;
    }

    @Test
    void normalizeStripsLegacyCodesAndLowercases() {
        assertEquals("toggle freecam", Freecam.normalize(" §aToggle Freecam§r "));
        assertEquals("fullb", Freecam.normalize("FULLB"));
        assertEquals("", Freecam.normalize(null));
        assertEquals("", Freecam.normalize("   "));
    }

    @Test
    void levenshteinAndNoiseDistanceWorkAtToleranceBoundaries() {
        assertEquals(0, Freecam.levenshtein("fullb", "fullb"));
        assertEquals(1, Freecam.levenshtein("fullb", "fullbw"));
        assertEquals(3, Freecam.levenshtein("kitten", "sitting"));
        assertEquals(3, Freecam.levenshtein("", "abc"));
        assertTrue(Freecam.withinDistance("fullb", "fullbw", 2));
        assertTrue(Freecam.withinDistance("fullb", "fullx", 2));
        assertFalse(Freecam.withinDistance("fullb", "fullxyz", 2));
        assertFalse(Freecam.withinDistance("fullb", "fullbxx", 1));
    }

    @Test
    void buildsModernSignNbtForOneTwentyAndNewer() {
        NBTCompound nbt = Freecam.buildSignNbt(CLIENT, "key.freecam.toggle", "fullb");

        assertTrue(nbt.contains("front_text"));
        assertFalse(nbt.contains("Text1"));
        NBTCompound frontText = nbt.getCompoundTagOrThrow("front_text");
        NBTList<NBTString> messages = frontText.getStringListTagOrThrow("messages");
        assertEquals(4, messages.size());
        assertEquals("{\"translate\":\"key.freecam.toggle\",\"fallback\":\"fullb\"}", messages.getTag(0).getValue());
        assertEquals("{\"text\":\"\"}", messages.getTag(1).getValue());
        assertEquals("{\"text\":\"\"}", messages.getTag(2).getValue());
        assertEquals("{\"text\":\"\"}", messages.getTag(3).getValue());

        NBTCompound boundary = Freecam.buildSignNbt(ClientVersion.V_1_20, "key", "fb");
        assertTrue(boundary.contains("front_text"));
    }

    @Test
    void buildsLegacySignNbtBeforeOneTwenty() {
        NBTCompound nbt = Freecam.buildSignNbt(ClientVersion.V_1_19_4, "key.freecam.toggle", "fullb");

        assertFalse(nbt.contains("front_text"));
        assertEquals("{\"translate\":\"key.freecam.toggle\",\"fallback\":\"fullb\"}",
                nbt.getStringTagValueOrThrow("Text1"));
        assertEquals("{\"text\":\"\"}", nbt.getStringTagValueOrThrow("Text2"));
        assertEquals("{\"text\":\"\"}", nbt.getStringTagValueOrThrow("Text3"));
        assertEquals("{\"text\":\"\"}", nbt.getStringTagValueOrThrow("Text4"));
        assertFalse(nbt.contains("Text5"));
    }

    @Test
    void extractPlainTextHandlesPlainAndJsonComponents() {
        assertEquals("Toggle Freecam", Freecam.extractPlainText("Toggle Freecam"));
        assertEquals("Toggle Freecam", Freecam.extractPlainText("{\"text\":\"Toggle Freecam\"}"));
        assertEquals("fullb", Freecam.extractPlainText("\"fullb\""));
        assertEquals("Toggle Freecam",
                Freecam.extractPlainText("{\"text\":\"Toggle \",\"extra\":[{\"text\":\"Freecam\"}]}"));
        assertTrue(Freecam.extractPlainText("{\"translate\":\"key.freecam.toggle\"}").contains("key.freecam.toggle"));
        assertEquals("", Freecam.extractPlainText(""));
        assertEquals("", Freecam.extractPlainText(null));
    }

    @Test
    void defaultProbesMatchBriefWeightsAndGroups() {
        List<FreecamProbe> probes = Freecam.readProbes(defaultConfig());

        assertEquals(4, probes.size());
        FreecamProbe freecam = probes.get(0);
        assertEquals("Freecam", freecam.name());
        assertEquals("key.freecam.toggle", freecam.key());
        assertEquals("Freecam", freecam.group());
        assertEquals(ProbeMode.NON_FALLBACK, freecam.mode());
        assertEquals(100, freecam.score());
        assertEquals(100, freecam.threshold());
        assertEquals(100, freecam.notifyThreshold());
        assertTrue(freecam.autoPunish());

        long meteorCount = probes.stream().filter(p -> p.group().equals("Meteor")).count();
        assertEquals(3, meteorCount);
        for (FreecamProbe probe : probes.subList(1, 4)) {
            assertEquals(20, probe.score());
            assertEquals(60, probe.threshold());
            assertEquals(20, probe.notifyThreshold());
            assertTrue(probe.autoPunish());
        }
    }

    @Test
    void readsConfiguredProbesFromMapList() {
        Map<String, Object> custom = probeMap("Custom", "mod.freecam.toggle", "CustomGroup", 40, 80, 30, false);
        custom.put("mode", "expected");
        custom.put("expected", List.of("Open Freecam", "Freecam"));
        Map<String, Object> defaults = new HashMap<>();
        defaults.put("key", "mod.other.toggle");
        Map<String, Object> disabled = probeMap("Disabled", "mod.disabled", "G", 10, 10, 10, true);
        disabled.put("enabled", false);
        Map<String, Object> noKey = new HashMap<>();
        noKey.put("name", "Broken");

        List<FreecamProbe> probes = Freecam.readProbes(configWithProbes(probeList(custom, defaults, disabled, noKey)));

        assertEquals(2, probes.size());
        FreecamProbe first = probes.get(0);
        assertEquals("Custom", first.name());
        assertEquals("mod.freecam.toggle", first.key());
        assertEquals("CustomGroup", first.group());
        assertEquals(ProbeMode.EXPECTED, first.mode());
        assertEquals(40, first.score());
        assertEquals(80, first.threshold());
        assertEquals(30, first.notifyThreshold());
        assertFalse(first.autoPunish());
        assertEquals(List.of("Open Freecam", "Freecam"), first.expected());

        FreecamProbe second = probes.get(1);
        assertEquals("mod.other.toggle", second.key());
        assertEquals("mod.other.toggle", second.name());
        assertEquals("mod.other.toggle", second.group());
        assertEquals(ProbeMode.NON_FALLBACK, second.mode());
        assertEquals(50, second.score());
        assertEquals(50, second.threshold());
        assertEquals(50, second.notifyThreshold());
        assertTrue(second.autoPunish());
        assertTrue(second.expected().isEmpty());
    }

    @Test
    void positionFinderPlacesProbeFarBelowAndAwayFromPlayer() {
        Vector3i position = Freecam.findProbePosition(world, 0, 64, 0, 16);

        assertNotNull(position);
        assertEquals(-64 + 2, position.y);
        assertEquals(16, Math.abs(position.x) + Math.abs(position.z));
    }

    @Test
    void positionFinderSkipsUnloadedChunksAndTriesOtherDirections() {
        when(world.isChunkLoaded(1, 0)).thenReturn(false);
        when(world.isChunkLoaded(-1, 0)).thenReturn(true);

        Vector3i position = Freecam.findProbePosition(world, 0, 64, 0, 16);
        assertEquals(new Vector3i(-16, -62, 0), position);

        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(false);
        assertNull(Freecam.findProbePosition(world, 0, 64, 0, 16));
    }

    @Test
    void positionFinderRejectsWorldsTooShortForHiddenProbe() {
        when(world.getMinHeight()).thenReturn(0);
        when(world.getMaxHeight()).thenReturn(3);

        assertNull(Freecam.findProbePosition(world, 0, 0, 0, 16));
    }

    @Test
    void probeDistanceIsClampedToConfiguredBounds() {
        assertEquals(new Vector3i(8, -62, 0), Freecam.findProbePosition(world, 0, 64, 0, 1));
        assertEquals(new Vector3i(64, -62, 0), Freecam.findProbePosition(world, 0, 64, 0, 999));
    }

    @Test
    void minClientVersionIsParsedByReleaseVersion() {
        assertTrue(Freecam.meetsMinClientVersion(ClientVersion.V_1_13, "1.13"));
        assertFalse(Freecam.meetsMinClientVersion(ClientVersion.V_1_12_2, "1.13"));
        assertTrue(Freecam.meetsMinClientVersion(ClientVersion.V_1_21_11, "1.13"));
        assertTrue(Freecam.meetsMinClientVersion(ClientVersion.V_1_20, "1.20"));
        assertFalse(Freecam.meetsMinClientVersion(ClientVersion.V_1_19_4, "1.20"));
        assertTrue(Freecam.meetsMinClientVersion(ClientVersion.V_1_21_11, "1.20.5"));
    }

    @Test
    void fallbackEmptyAndNoisyAnswersAreIgnoredWithoutScore() throws ReflectiveOperationException {
        Freecam check = newSpyCheck(defaultConfig());
        FreecamProbe probe = Freecam.defaultProbes().get(0);

        assertEquals(AnswerResult.NOISE, check.processAnswer(probe, "fullb"));
        assertEquals(AnswerResult.NOISE, check.processAnswer(probe, "§aFULLB§r"));
        assertEquals(AnswerResult.NOISE, check.processAnswer(probe, "fullbw"));
        assertEquals(AnswerResult.EMPTY, check.processAnswer(probe, "   "));
        assertEquals(AnswerResult.UNCONFIRMED, check.processAnswer(probe, "key.freecam.toggle"));

        verify(check, never()).flag(anyString());
        verify(check, never()).alert(anyString());
    }

    @Test
    void confidentFreecamResponseFlagsOncePerGroup() throws ReflectiveOperationException {
        Freecam check = newSpyCheck(defaultConfig());
        FreecamProbe probe = Freecam.defaultProbes().get(0);

        assertEquals(AnswerResult.CONFIRMED, check.processAnswer(probe, "Toggle Freecam"));
        assertEquals(AnswerResult.CONFIRMED, check.processAnswer(probe, "Toggle Freecam"));

        verify(check, times(1)).flag("Freecam=Toggle Freecam");
        verify(check, never()).alert(anyString());
    }

    @Test
    void meteorGroupNotifiesAtNotifyThresholdAndFlagsAtThreshold() throws ReflectiveOperationException {
        Freecam check = newSpyCheck(defaultConfig());
        List<FreecamProbe> probes = Freecam.defaultProbes();

        check.processAnswer(probes.get(1), "Open GUI");
        verify(check, times(1)).alert("Meteor GUI=Open GUI");
        verify(check, never()).flag(anyString());

        check.processAnswer(probes.get(2), "Open Commands");
        verify(check, times(1)).alert(anyString());
        verify(check, never()).flag(anyString());

        check.processAnswer(probes.get(3), "Meteor Client");
        verify(check, times(1)).flag("Meteor GUI=Open GUI, Meteor Commands=Open Commands, Meteor Category=Meteor Client");
        verify(check, times(1)).alert(anyString());

        check.processAnswer(probes.get(3), "Meteor Client");
        verify(check, times(1)).flag(anyString());
        verify(check, times(1)).alert(anyString());
    }

    @Test
    void unconfirmedRawKeyContributesPartialScoreAndEscalatesWithoutFlag() throws ReflectiveOperationException {
        ConfigManager config = configWithProbes(probeList(
                probeMap("RawKey", "mod.raw.toggle", "RawGroup", 10, 10, 10, true)));
        Freecam check = newSpyCheck(config);
        FreecamProbe probe = Freecam.readProbes(config).get(0);

        assertEquals(AnswerResult.UNCONFIRMED, check.processAnswer(probe, "mod.raw.toggle"));
        assertEquals(AnswerResult.UNCONFIRMED, check.processAnswer(probe, "{\"translate\":\"mod.raw.toggle\"}"));
        verify(check, never()).alert(anyString());
        verify(check, never()).flag(anyString());

        // Third unconfirmed hit reaches 12 >= 10 but has no confirmed hit: alert only.
        assertEquals(AnswerResult.UNCONFIRMED, check.processAnswer(probe, "translate"));
        verify(check, times(1)).alert("RawKey=mod.raw.toggle, RawKey={\"translate\":\"mod.raw.toggle\"}, RawKey=translate");
        verify(check, never()).flag(anyString());

        assertEquals(AnswerResult.CONFIRMED, check.processAnswer(probe, "Resolved"));
        verify(check, times(1)).flag(
                "RawKey=mod.raw.toggle, RawKey={\"translate\":\"mod.raw.toggle\"}, RawKey=translate, RawKey=Resolved");
    }

    @Test
    void unconfirmedScoreIsAtLeastOnePoint() throws ReflectiveOperationException {
        ConfigManager config = configWithProbes(probeList(
                probeMap("OnePoint", "mod.one", "OneGroup", 1, 2, 2, true)));
        Freecam check = newSpyCheck(config);
        FreecamProbe probe = Freecam.readProbes(config).get(0);

        check.processAnswer(probe, "mod.one");
        verify(check, never()).alert(anyString());
        check.processAnswer(probe, "mod.one");
        verify(check, times(1)).alert("OnePoint=mod.one, OnePoint=mod.one");
        verify(check, never()).flag(anyString());
    }

    @Test
    void expectedModeRequiresFuzzyMatchAgainstExpectedList() throws ReflectiveOperationException {
        Map<String, Object> map = probeMap("Expected", "mod.expected", "ExpectedGroup", 100, 100, 100, true);
        map.put("mode", "expected");
        map.put("expected", List.of("Toggle Freecam"));
        ConfigManager config = configWithProbes(probeList(map));
        Freecam check = newSpyCheck(config);
        FreecamProbe probe = Freecam.readProbes(config).get(0);

        assertEquals(AnswerResult.IGNORED, check.processAnswer(probe, "Something else"));
        verify(check, never()).flag(anyString());

        assertEquals(AnswerResult.CONFIRMED, check.processAnswer(probe, "toggle freecamm"));
        verify(check, times(1)).flag("Expected=toggle freecamm");
    }

    @Test
    void autoPunishFalseAlertsOnceInsteadOfFlagging() throws ReflectiveOperationException {
        ConfigManager config = configWithProbes(probeList(
                probeMap("ReviewOnly", "mod.review", "ReviewGroup", 100, 100, 100, false)));
        Freecam check = newSpyCheck(config);
        FreecamProbe probe = Freecam.readProbes(config).get(0);

        assertEquals(AnswerResult.CONFIRMED, check.processAnswer(probe, "Freecam Toggle"));
        verify(check, times(1)).alert("ReviewOnly=Freecam Toggle");
        verify(check, never()).flag(anyString());

        check.processAnswer(probe, "Freecam Toggle");
        verify(check, times(1)).alert(anyString());
        verify(check, never()).flag(anyString());
    }

    @Test
    void fallbackNoiseRetriesOnceThenMovesToNextProbe() throws ReflectiveOperationException {
        Freecam check = newSpyCheck(enabledConfig());
        VirtualScheduler scheduler = new VirtualScheduler();

        check.onPacketReceive(playerLoadedEvent());
        scheduler.advanceTo(1000);
        assertNotNull(check.pendingProbe());
        List<PacketWrapper<?>> packets = sentPackets();
        assertEquals(3, packets.size());
        assertTrue(packets.get(0) instanceof WrapperPlayServerBlockChange);
        WrapperPlayServerBlockChange fakeSignChange = (WrapperPlayServerBlockChange) packets.get(0);
        assertEquals(new Vector3i(16, -62, 0), fakeSignChange.getBlockPosition());
        assertEquals(StateTypes.OAK_SIGN, fakeSignChange.getBlockState().getType());
        WrapperPlayServerBlockEntityData entityData = (WrapperPlayServerBlockEntityData) packets.get(1);
        assertEquals(BlockEntityTypes.SIGN, entityData.getBlockEntityType());
        assertEquals(new Vector3i(16, -62, 0), entityData.getPosition());
        NBTCompound frontText = entityData.getNBT().getCompoundTagOrThrow("front_text");
        NBTList<NBTString> messages = frontText.getStringListTagOrThrow("messages");
        assertTrue(messages.getTag(0).getValue().contains("key.freecam.toggle"));
        assertTrue(messages.getTag(0).getValue().contains("\"fallback\":\"fullb\""));
        WrapperPlayServerOpenSignEditor openEditor = (WrapperPlayServerOpenSignEditor) packets.get(2);
        assertEquals(new Vector3i(16, -62, 0), openEditor.getPosition());
        assertTrue(openEditor.isFrontText());

        scheduler.advanceTo(1500);
        packets = sentPackets();
        assertEquals(5, packets.size());
        WrapperPlayServerCloseWindow closeWindow = (WrapperPlayServerCloseWindow) packets.get(3);
        assertEquals(0, closeWindow.getWindowId());
        WrapperPlayServerBlockChange restore = (WrapperPlayServerBlockChange) packets.get(4);
        assertEquals(new Vector3i(16, -62, 0), restore.getBlockPosition());
        assertEquals(air.getType(), restore.getBlockState().getType());

        PendingProbe firstPending = check.pendingProbe();
        assertNotNull(firstPending);
        check.completePending(firstPending, "fullb");
        assertNull(check.pendingProbe());
        verify(check, never()).flag(anyString());
        verify(check, never()).alert(anyString());

        // One retry after repeat-delay-ticks (40 ticks = 2000 ms).
        scheduler.advanceTo(3499);
        assertEquals(5, sentPackets().size());
        scheduler.advanceTo(3500);
        assertEquals(8, sentPackets().size());
        WrapperPlayServerBlockEntityData retryData = (WrapperPlayServerBlockEntityData) sentPackets().get(6);
        assertTrue(retryData.getNBT().getCompoundTagOrThrow("front_text")
                .getStringListTagOrThrow("messages").getTag(0).getValue().contains("key.freecam.toggle"));

        scheduler.advanceTo(4000);
        check.completePending(check.pendingProbe(), "fullb");
        // Second fallback does not retry again; the next probe follows after the gap (14 ticks = 700 ms).
        scheduler.advanceTo(4699);
        assertEquals(10, sentPackets().size());
        scheduler.advanceTo(4700);
        assertEquals(13, sentPackets().size());
        WrapperPlayServerBlockEntityData nextData = (WrapperPlayServerBlockEntityData) sentPackets().get(11);
        assertTrue(nextData.getNBT().getCompoundTagOrThrow("front_text")
                .getStringListTagOrThrow("messages").getTag(0).getValue().contains("key.meteor-client.open-gui"));
        verify(check, never()).flag(anyString());
    }

    @Test
    void timeoutRestoresBlockAndRetriesOnce() throws ReflectiveOperationException {
        Freecam check = newSpyCheck(enabledConfig());
        VirtualScheduler scheduler = new VirtualScheduler();

        check.onPacketReceive(playerLoadedEvent());
        scheduler.advanceTo(1000);
        assertNotNull(check.pendingProbe());
        scheduler.advanceTo(1500);
        assertNotNull(check.pendingProbe());
        assertEquals(air.getType(), ((WrapperPlayServerBlockChange) sentPackets().get(4)).getBlockState().getType());

        // Timeout is closeGuiTicks + timeoutTicks = 10 + 30 = 40 ticks = 2000 ms.
        scheduler.advanceTo(2999);
        assertNotNull(check.pendingProbe());
        scheduler.advanceTo(3000);
        assertNull(check.pendingProbe());
        // Retry after repeat-delay-ticks (2000 ms from timeout).
        scheduler.advanceTo(4999);
        assertEquals(5, sentPackets().size());
        scheduler.advanceTo(5000);
        assertEquals(8, sentPackets().size());
        assertTrue(check.pendingProbe() != null);

        // Second timeout does not retry again: next probe after gap (700 ms after the second timeout).
        scheduler.advanceTo(5500);
        assertEquals(10, sentPackets().size());
        scheduler.advanceTo(7000);
        assertNull(check.pendingProbe());
        scheduler.advanceTo(7699);
        assertEquals(10, sentPackets().size());
        scheduler.advanceTo(7700);
        assertEquals(13, sentPackets().size());
        WrapperPlayServerBlockEntityData nextData = (WrapperPlayServerBlockEntityData) sentPackets().get(11);
        assertTrue(nextData.getNBT().getCompoundTagOrThrow("front_text")
                .getStringListTagOrThrow("messages").getTag(0).getValue().contains("key.meteor-client.open-gui"));
    }

    @Test
    void probeIsEnabledByDefault() throws ReflectiveOperationException {
        Freecam check = newSpyCheck(defaultConfig());
        VirtualScheduler scheduler = new VirtualScheduler();

        check.onPacketReceive(playerLoadedEvent());
        verify(player, times(1)).runNettyTaskInMs(any(), anyInt());
        scheduler.advanceTo(1000);
        assertNotNull(check.pendingProbe());
    }

    @Test
    void triggerSkipsDisabledOldClientsAndInventoryOpen() throws ReflectiveOperationException {
        ConfigManager disabledConfig = defaultConfig();
        when(disabledConfig.getBooleanElse(eq("Freecam.enabled"), anyBoolean())).thenReturn(false);
        Freecam disabled = newSpyCheck(disabledConfig);
        disabled.onPacketReceive(playerLoadedEvent());
        verify(player, never()).runNettyTaskInMs(any(), anyInt());

        ConfigManager minVersionConfig = enabledConfig();
        when(minVersionConfig.getStringElse(eq("Freecam.min-client-version"), anyString())).thenReturn("1.20");
        when(player.getClientVersion()).thenReturn(ClientVersion.V_1_19_4);
        Freecam oldClient = newSpyCheck(minVersionConfig);
        oldClient.onPacketReceive(playerLoadedEvent());
        verify(player, never()).runNettyTaskInMs(any(), anyInt());

        when(player.getClientVersion()).thenReturn(CLIENT);
        player.hasInventoryOpen = true;
        Freecam inventoryOpen = newSpyCheck(enabledConfig());
        VirtualScheduler scheduler = new VirtualScheduler();
        inventoryOpen.onPacketReceive(playerLoadedEvent());
        scheduler.advanceTo(100000);
        assertTrue(sentPackets().isEmpty());
        assertNull(inventoryOpen.pendingProbe());
    }

    @Test
    void triggerIsSentOnlyOncePerSession() throws ReflectiveOperationException {
        Freecam check = newSpyCheck(enabledConfig());
        VirtualScheduler scheduler = new VirtualScheduler();

        check.onPacketReceive(playerLoadedEvent());
        check.onPacketReceive(playerLoadedEvent());
        verify(player, times(1)).runNettyTaskInMs(any(), anyInt());
        scheduler.advanceTo(1000);
        assertNotNull(check.pendingProbe());
    }

    private PacketReceiveEvent playerLoadedEvent() {
        PacketReceiveEvent event = mock(PacketReceiveEvent.class);
        when(event.getPacketType()).thenReturn(PacketType.Play.Client.PLAYER_LOADED);
        return event;
    }

    private List<PacketWrapper<?>> sentPackets() {
        return new ArrayList<>(sentPackets);
    }

    private final class VirtualScheduler {
        private final PriorityQueue<Task> tasks = new PriorityQueue<>(
                Comparator.comparingLong(Task::due).thenComparingLong(Task::sequence));
        private long nowMs;
        private long nextSequence;

        VirtualScheduler() {
            doAnswer(call -> {
                Runnable runnable = call.getArgument(0);
                int delayMs = call.getArgument(1);
                tasks.add(new Task(nowMs + delayMs, nextSequence++, runnable));
                return null;
            }).when(player).runNettyTaskInMs(any(Runnable.class), anyInt());
        }

        void advanceTo(long targetMs) {
            while (!tasks.isEmpty() && tasks.peek().due() <= targetMs) {
                Task task = tasks.poll();
                nowMs = task.due();
                task.runnable().run();
            }
            nowMs = Math.max(nowMs, targetMs);
        }
    }

    private record Task(long due, long sequence, Runnable runnable) {
    }
}
