package ac.grim.grimac.checks.impl.breaking;

import ac.grim.grimac.GrimAPI;
import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.api.storage.verbose.Verbose;
import ac.grim.grimac.checks.impl.verbose.VerboseCodecs;
import ac.grim.grimac.manager.config.BaseConfigManager;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.anticheat.update.BlockBreak;
import ac.grim.grimac.utils.data.PacketStateData;
import ac.grim.grimac.utils.latency.CompensatedCameraEntity;
import ac.grim.grimac.utils.latency.CompensatedEntities;
import ac.grim.grimac.utils.math.TrigHandler;
import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.PacketEventsAPI;
import com.github.retrooper.packetevents.manager.server.ServerManager;
import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.protocol.attribute.Attributes;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.DiggingAction;
import com.github.retrooper.packetevents.protocol.world.BlockFace;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.protocol.world.states.type.StateTypes;
import com.github.retrooper.packetevents.settings.PacketEventsSettings;
import com.github.retrooper.packetevents.util.LogManager;
import com.github.retrooper.packetevents.util.Vector3i;
import io.github.retrooper.packetevents.impl.netty.NettyManagerImpl;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RotationBreakTest {
    private static final ClientVersion CLIENT = ClientVersion.V_1_21_11;
    private static PacketEventsAPI<?> previousApi;

    private BaseConfigManager configManager;
    private ConfigManager previousConfig;
    private GrimPlayer player;
    private RotationBreak check;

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
    void setUp() throws ReflectiveOperationException {
        VerboseCodecs.ensureRegistered();
        configManager = GrimAPI.INSTANCE.getConfigManager();
        Field configField = BaseConfigManager.class.getDeclaredField("config");
        configField.setAccessible(true);
        previousConfig = (ConfigManager) configField.get(configManager);
        ConfigManager config = mock(ConfigManager.class);
        when(config.getStringElse(anyString(), anyString())).thenAnswer(call -> call.getArgument(1));
        when(config.getDoubleElse(anyString(), anyDouble())).thenAnswer(call -> call.getArgument(1));
        when(config.getBooleanElse(anyString(), anyBoolean())).thenAnswer(call -> call.getArgument(1));
        when(config.getIntElse(anyString(), anyInt())).thenAnswer(call -> call.getArgument(1));
        configField.set(configManager, config);

        player = mock(GrimPlayer.class);
        when(player.getClientVersion()).thenReturn(CLIENT);
        when(player.isPointThree()).thenCallRealMethod();
        when(player.getMovementThreshold()).thenCallRealMethod();
        when(player.getPossibleEyeHeights()).thenReturn(new double[]{1.62});
        when(player.inVehicle()).thenReturn(false);

        CompensatedCameraEntity camera = mock(CompensatedCameraEntity.class);
        when(camera.isSelf()).thenReturn(true);

        player.x = 0.5;
        player.y = 64;
        player.z = 0.5;
        player.yaw = 0;
        player.pitch = 0;
        player.lastTickYaw = 0;
        player.lastTickPitch = 0;

        setField("cameraEntity", camera);
        setField("trigHandler", new TrigHandler(player));
        setField("lastTransactionSent", new AtomicInteger(0));
        setField("packetStateData", new PacketStateData());

        CompensatedEntities entities = new CompensatedEntities(player);
        entities.self.setAttribute(Attributes.BLOCK_INTERACTION_RANGE, 4.5);
        setField("compensatedEntities", entities);

        check = spy(new RotationBreak(player));
        check.setEnabled(true);
        doReturn(true).when(check).flag(any(Verbose.Writer.class));
    }

    @AfterEach
    void tearDown() throws ReflectiveOperationException {
        Field configField = BaseConfigManager.class.getDeclaredField("config");
        configField.setAccessible(true);
        configField.set(configManager, previousConfig);
    }

    private void setField(String name, Object value) throws ReflectiveOperationException {
        Field field = GrimPlayer.class.getField(name);
        field.setAccessible(true);
        field.set(player, value);
    }

    private BlockBreak digging(Vector3i position) {
        return new BlockBreak(player, position, BlockFace.UP, 1, DiggingAction.FINISHED_DIGGING, 0,
                WrappedBlockState.getDefaultState(CLIENT, StateTypes.STONE));
    }

    @Test
    void blockInFrontIsNotFlagged() {
        // Eye at (0.5, 65.62, 0.5) looking at +Z; the block is right in front.
        check.onPostFlyingBlockBreak(digging(new Vector3i(0, 65, 2)));

        verify(check, never()).flag();
        verify(check, never()).flag(any(Verbose.Writer.class));
    }

    @Test
    void blockBehindTheBackIsFlagged() {
        // Eye at (0.5, 65.62, 0.5) looking at +Z; the block is in the opposite direction.
        check.onPostFlyingBlockBreak(digging(new Vector3i(0, 65, -3)));

        verify(check).flag(any(Verbose.Writer.class));
    }

    @Test
    void previousLookDirectionIsAcceptedWhileTheCurrentLookMovedAway() {
        player.lastTickYaw = 0;   // the block was in front during the previous tick
        player.lastYaw = 180; // a later rotation packet must not erase the previous tick
        player.yaw = 180;     // the next flying packet turned away

        check.onPostFlyingBlockBreak(digging(new Vector3i(0, 65, 2)));

        verify(check, never()).flag();
        verify(check, never()).flag(any(Verbose.Writer.class));
    }

    @Test
    void confirmedMissCancelsTheNextDiggingPacket() {
        check.onPostFlyingBlockBreak(digging(new Vector3i(0, 65, -3)));

        BlockBreak second = digging(new Vector3i(0, 65, -3));
        check.onBlockBreak(second);

        assertTrue(second.isCancelled());
    }

    @Test
    void acceptsCurrentYawWithPreviousTickPitch() {
        player.lastTickYaw = 180;
        player.pitch = player.lastPitch = 80;
        check.onPostFlyingBlockBreak(digging(new Vector3i(0, 65, 2)));
        verify(check, never()).flag(any(Verbose.Writer.class));
    }

    @Test
    void oldClientsCanBeCloserThanTheySent() {
        when(player.getClientVersion()).thenReturn(ClientVersion.V_1_18);
        player.x = -0.02;
        check.onPostFlyingBlockBreak(digging(new Vector3i(0, 65, 2)));
        verify(check, never()).flag(any(Verbose.Writer.class));
        player.x = -0.04;
        check.onPostFlyingBlockBreak(digging(new Vector3i(0, 65, 2)));
        verify(check).flag(any(Verbose.Writer.class));
    }

    @Test
    void newClientsSendEveryMovement() {
        when(player.getClientVersion()).thenReturn(ClientVersion.V_1_18_2);
        player.x = -0.02;
        check.onPostFlyingBlockBreak(digging(new Vector3i(0, 65, 2)));
        verify(check).flag(any(Verbose.Writer.class));
    }
}
