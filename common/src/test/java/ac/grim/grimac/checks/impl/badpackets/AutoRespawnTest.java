package ac.grim.grimac.checks.impl.badpackets;

import ac.grim.grimac.GrimAPI;
import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.api.storage.verbose.Verbose;
import ac.grim.grimac.checks.impl.verbose.VerboseCodecs;
import ac.grim.grimac.manager.config.BaseConfigManager;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.data.PacketStateData;
import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.PacketEventsAPI;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.manager.server.ServerManager;
import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.packettype.PacketTypeCommon;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.settings.PacketEventsSettings;
import com.github.retrooper.packetevents.util.LogManager;
import io.github.retrooper.packetevents.impl.netty.NettyManagerImpl;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AutoRespawnTest {

    private static PacketEventsAPI<?> previousApi;
    private BaseConfigManager configManager;
    private ConfigManager previousConfig;
    private GrimPlayer player;
    private PacketStateData packetState;

    @BeforeAll
    static void installPacketEventsApi() {
        previousApi = PacketEvents.getAPI();
        PacketEventsAPI<?> api = mock(PacketEventsAPI.class);
        ServerManager server = mock(ServerManager.class);
        when(api.getServerManager()).thenReturn(server);
        when(server.getVersion()).thenReturn(ServerVersion.V_1_21_11);
        when(api.getNettyManager()).thenReturn(new NettyManagerImpl());
        when(api.getSettings()).thenReturn(new PacketEventsSettings());
        when(api.getLogManager()).thenReturn(mock(LogManager.class));
        PacketEvents.setAPI(api);
    }

    @AfterAll
    static void restorePacketEventsApi() {
        PacketEvents.setAPI(previousApi);
    }

    @BeforeEach
    void setUp() throws ReflectiveOperationException {
        VerboseCodecs.ensureRegistered();
        configManager = GrimAPI.INSTANCE.getConfigManager();
        Field configField = BaseConfigManager.class.getDeclaredField("config");
        configField.setAccessible(true);
        previousConfig = (ConfigManager) configField.get(configManager);

        player = mock(GrimPlayer.class);
        when(player.getClientVersion()).thenReturn(ClientVersion.V_1_21_11);
        when(player.supportsEndTickPreVia()).thenReturn(true);
        packetState = new PacketStateData();
        Field stateField = GrimPlayer.class.getField("packetStateData");
        stateField.setAccessible(true);
        stateField.set(player, packetState);
    }

    @AfterEach
    void tearDown() throws ReflectiveOperationException {
        Field configField = BaseConfigManager.class.getDeclaredField("config");
        configField.setAccessible(true);
        configField.set(configManager, previousConfig);
    }

    private ConfigManager config(boolean enabled, int minTicks) {
        ConfigManager config = mock(ConfigManager.class);
        when(config.getStringElse(anyString(), anyString())).thenAnswer(call -> call.getArgument(1));
        when(config.getDoubleElse(anyString(), anyDouble())).thenAnswer(call -> call.getArgument(1));
        when(config.getIntElse(anyString(), anyInt())).thenAnswer(call -> call.getArgument(1));
        when(config.getBooleanElse(anyString(), anyBoolean())).thenAnswer(call -> call.getArgument(1));
        when(config.getBooleanElse(eq("AutoRespawn.enabled"), anyBoolean())).thenReturn(enabled);
        when(config.getIntElse(eq("AutoRespawn.min-ticks"), anyInt())).thenReturn(minTicks);
        return config;
    }

    private AutoRespawn newCheck(boolean enabled, int minTicks) throws ReflectiveOperationException {
        Field configField = BaseConfigManager.class.getDeclaredField("config");
        configField.setAccessible(true);
        configField.set(configManager, config(enabled, minTicks));
        AutoRespawn check = spy(new AutoRespawn(player));
        doReturn(true).when(check).flag(any(Verbose.Writer.class));
        return check;
    }

    private static PacketReceiveEvent packet(PacketTypeCommon type) {
        PacketReceiveEvent event = mock(PacketReceiveEvent.class);
        when(event.getPacketType()).thenReturn(type);
        return event;
    }

    private static PacketReceiveEvent respawnRequest() {
        User user = mock(User.class);
        when(user.getClientVersion()).thenReturn(ClientVersion.V_1_21_11);
        PacketReceiveEvent event = mock(PacketReceiveEvent.class);
        when(event.getPacketType()).thenReturn(PacketType.Play.Client.CLIENT_STATUS);
        when(event.getUser()).thenReturn(user);
        when(event.getServerVersion()).thenReturn(ServerVersion.V_1_21_11);
        ByteBuf buffer = Unpooled.buffer();
        buffer.writeByte(0); // Action.PERFORM_RESPAWN ordinal
        when(event.getByteBuf()).thenReturn(buffer);
        return event;
    }

    private void deathScreen(AutoRespawn check) {
        packetState.showsDeathScreen = true;
        check.onDeathScreen();
    }

    private void tick(AutoRespawn check, int count) {
        for (int i = 0; i < count; i++) {
            check.onPreViaPacketReceive(packet(PacketType.Play.Client.CLIENT_TICK_END));
        }
    }

    @Test
    void earlyRespawnFlags() throws ReflectiveOperationException {
        AutoRespawn check = newCheck(true, 19);
        deathScreen(check);
        tick(check, 5);

        check.onPreViaPacketReceive(respawnRequest());

        verify(check, times(1)).flag(any(Verbose.Writer.class));
    }

    @Test
    void respawnAtThresholdDoesNotFlag() throws ReflectiveOperationException {
        AutoRespawn check = newCheck(true, 19);
        deathScreen(check);
        tick(check, 19);

        check.onPreViaPacketReceive(respawnRequest());

        verify(check, never()).flag(any(Verbose.Writer.class));
    }

    @Test
    void oneTickBelowThresholdStillFlags() throws ReflectiveOperationException {
        AutoRespawn check = newCheck(true, 19);
        deathScreen(check);
        tick(check, 18);

        check.onPreViaPacketReceive(respawnRequest());

        verify(check, times(1)).flag(any(Verbose.Writer.class));
    }

    @Test
    void customMinTicksIsRespected() throws ReflectiveOperationException {
        AutoRespawn check = newCheck(true, 10);
        deathScreen(check);
        tick(check, 9);
        check.onPreViaPacketReceive(respawnRequest());
        verify(check, times(1)).flag(any(Verbose.Writer.class));

        AutoRespawn second = newCheck(true, 10);
        deathScreen(second);
        tick(second, 10);
        second.onPreViaPacketReceive(respawnRequest());
        verify(second, never()).flag(any(Verbose.Writer.class));
    }

    @Test
    void immediateRespawnGameruleIsIgnored() throws ReflectiveOperationException {
        AutoRespawn check = newCheck(true, 19);
        packetState.showsDeathScreen = false;
        check.onDeathScreen();
        tick(check, 2);

        check.onPreViaPacketReceive(respawnRequest());

        verify(check, never()).flag(any(Verbose.Writer.class));
    }

    @Test
    void respawnWhileAliveIsNotEarlyRespawn() throws ReflectiveOperationException {
        AutoRespawn check = newCheck(true, 19);

        check.onPreViaPacketReceive(respawnRequest());

        verify(check, never()).flag(any(Verbose.Writer.class));
    }

    @Test
    void aliveOrServerRespawnResetsTimer() throws ReflectiveOperationException {
        AutoRespawn check = newCheck(true, 19);
        deathScreen(check);
        tick(check, 10);
        check.onAlive();
        tick(check, 18);
        check.onPreViaPacketReceive(respawnRequest());
        verify(check, never()).flag(any(Verbose.Writer.class));

        deathScreen(check);
        tick(check, 10);
        check.onRespawn();
        tick(check, 18);
        check.onPreViaPacketReceive(respawnRequest());
        verify(check, never()).flag(any(Verbose.Writer.class));
    }

    @Test
    void oneDeathFlagsOnlyOnce() throws ReflectiveOperationException {
        AutoRespawn check = newCheck(true, 19);
        deathScreen(check);
        tick(check, 2);
        check.onPreViaPacketReceive(respawnRequest());
        check.onPreViaPacketReceive(respawnRequest());

        verify(check, times(1)).flag(any(Verbose.Writer.class));
    }

    @Test
    void disabledCheckDoesNotFlag() throws ReflectiveOperationException {
        AutoRespawn check = newCheck(false, 19);
        packetState.showsDeathScreen = true;
        check.onDeathScreen();
        tick(check, 2);
        check.onPreViaPacketReceive(respawnRequest());

        verify(check, never()).flag(any(Verbose.Writer.class));
    }

    @Test
    void olderClientsCountMovementPackets() throws ReflectiveOperationException {
        when(player.supportsEndTickPreVia()).thenReturn(false);
        AutoRespawn check = newCheck(true, 19);
        deathScreen(check);
        for (int i = 0; i < 5; i++) {
            check.onPreViaPacketReceive(packet(PacketType.Play.Client.PLAYER_POSITION));
        }
        // CLIENT_TICK_END belongs to modern clients and must not double count on old clients.
        tick(check, 20);

        check.onPreViaPacketReceive(respawnRequest());

        verify(check, times(1)).flag(any(Verbose.Writer.class));
    }
}
