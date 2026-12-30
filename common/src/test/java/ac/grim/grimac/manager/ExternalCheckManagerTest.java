package ac.grim.grimac.manager;

import ac.grim.grimac.GrimAPI;
import ac.grim.grimac.api.AbstractCheck;
import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.api.external.ExternalCheckApi;
import ac.grim.grimac.api.external.ExternalCheckDefinition;
import ac.grim.grimac.checks.ExternalCheck;
import ac.grim.grimac.manager.config.BaseConfigManager;
import ac.grim.grimac.api.plugin.GrimPlugin;
import ac.grim.grimac.platform.api.PlatformLoader;
import ac.grim.grimac.player.GrimPlayer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ExternalCheckManagerTest {
    private static final UUID PLAYER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final ExternalCheckDefinition DEFINITION = ExternalCheckDefinition.of(
            "test.external", "TestExternal", "A test external check");

    private ConfigManager previousConfig;
    private PlatformLoader previousLoader;
    private BaseConfigManager configManager;
    private GrimPlayer player;
    private CheckManager checkManager;
    private List<AbstractCheck> playerChecks;
    private ExternalCheckManager manager;

    @BeforeEach
    void setUp() throws ReflectiveOperationException {
        configManager = GrimAPI.INSTANCE.getConfigManager();
        Field configField = BaseConfigManager.class.getDeclaredField("config");
        configField.setAccessible(true);
        previousConfig = (ConfigManager) configField.get(configManager);
        ConfigManager config = mock(ConfigManager.class);
        when(config.getStringElse(anyString(), anyString())).thenAnswer(call -> call.getArgument(1));
        when(config.getDoubleElse(anyString(), anyDouble())).thenAnswer(call -> call.getArgument(1));
        when(config.getBooleanElse(anyString(), anyBoolean())).thenAnswer(call -> call.getArgument(1));
        configField.set(configManager, config);

        Field loaderField = GrimAPI.class.getDeclaredField("loader");
        loaderField.setAccessible(true);
        previousLoader = (PlatformLoader) loaderField.get(GrimAPI.INSTANCE);
        PlatformLoader loader = mock(PlatformLoader.class);
        GrimPlugin plugin = mock(GrimPlugin.class);
        when(plugin.getLogger()).thenReturn(Logger.getLogger("ExternalCheckManagerTest"));
        when(loader.getPlugin()).thenReturn(plugin);
        loaderField.set(GrimAPI.INSTANCE, loader);

        player = mock(GrimPlayer.class);
        checkManager = mock(CheckManager.class);
        playerChecks = new CopyOnWriteArrayList<>();
        Field checkManagerField = GrimPlayer.class.getField("checkManager");
        checkManagerField.setAccessible(true);
        checkManagerField.set(player, checkManager);
        doReturn(playerChecks).when(player).getChecks();
        doAnswer(call -> {
            ((Runnable) call.getArgument(0)).run();
            return null;
        }).when(player).runNettyTaskInMs(any(Runnable.class), anyInt());
        doAnswer(call -> {
            playerChecks.add(call.getArgument(0));
            return null;
        }).when(checkManager).addExternalCheck(any());

        List<GrimPlayer> online = new ArrayList<>(List.of(player));
        Function<UUID, GrimPlayer> lookup = id -> PLAYER_ID.equals(id) ? player : null;
        Supplier<Collection<GrimPlayer>> onlineSupplier = () -> online;
        manager = new ExternalCheckManager(lookup, onlineSupplier);
    }

    @AfterEach
    void tearDown() throws ReflectiveOperationException {
        Field configField = BaseConfigManager.class.getDeclaredField("config");
        configField.setAccessible(true);
        configField.set(configManager, previousConfig);

        Field loaderField = GrimAPI.class.getDeclaredField("loader");
        loaderField.setAccessible(true);
        loaderField.set(GrimAPI.INSTANCE, previousLoader);
    }

    @Test
    void registerAttachesToOnlinePlayers() {
        manager.register(DEFINITION);

        verify(checkManager).addExternalCheck(argThat(check -> check instanceof ExternalCheck external
                && external.getStableKey().equals(DEFINITION.id())));
        assertEquals(List.of(DEFINITION), List.copyOf(manager.getRegisteredChecks()));
    }

    @Test
    void externalMetadataAndDefaultsSurviveReload() {
        ExternalCheckDefinition definition = ExternalCheckDefinition.builder("test.move", "Move", "Movement")
                .alternativeName("LegacyMove").configName("CustomMove")
                .setback(7).decay(0.25).experimental(true).build();
        manager.register(definition);
        ExternalCheck check = assertInstanceOf(ExternalCheck.class, playerChecks.get(0));
        assertEquals("test.move", check.getStableKey());
        assertEquals("Move", check.getCheckName());
        assertEquals("CustomMove", check.getConfigName());
        assertEquals("LegacyMove", check.getAlternativeName());
        assertTrue(check.isExperimental());

        ConfigManager override = mock(ConfigManager.class);
        when(override.getStringElse("CustomMove.description", "Movement")).thenReturn("Override");
        when(override.getDoubleElse("CustomMove.setbackvl", 7)).thenReturn(2.0);
        check.reload(override);
        assertEquals("Override", check.getDescription());
        assertEquals(2, check.getSetbackVL());
        check.reload();
        assertEquals("Movement", check.getDescription());
        assertEquals("Move", check.getDisplayName());
        assertEquals(7, check.getSetbackVL());
        assertEquals(0.25, check.getDecay());
    }

    @Test
    void equalRegistrationIsIdempotent() {
        manager.register(DEFINITION);
        manager.register(DEFINITION);

        verify(checkManager, times(1)).addExternalCheck(any());
        assertEquals(1, manager.getRegisteredChecks().size());
    }

    @Test
    void conflictingDefinitionIsRejected() {
        manager.register(DEFINITION);
        ExternalCheckDefinition conflicting = ExternalCheckDefinition.builder(
                DEFINITION.id(), DEFINITION.name(), "different").build();

        assertThrows(IllegalStateException.class, () -> manager.register(conflicting));
    }

    @Test
    void checksCreatedForPlayersThatConnectLater() {
        ExternalCheckManager offline = new ExternalCheckManager(id -> null, List::of);
        offline.register(DEFINITION);

        List<AbstractCheck> created = offline.createChecks(player);

        assertEquals(1, created.size());
        assertInstanceOf(ExternalCheck.class, created.get(0));
        assertEquals(DEFINITION.id(), created.get(0).getStableKey());
    }

    @Test
    void unregisterRemovesCheckFromPlayers() {
        manager.register(DEFINITION);

        assertTrue(manager.unregister(DEFINITION.id()));
        verify(checkManager).removeExternalCheck(DEFINITION.id());
        assertTrue(manager.getRegisteredChecks().isEmpty());
        assertFalse(manager.unregister(DEFINITION.id()));
    }

    @Test
    void flagForOfflinePlayerReturnsFalse() {
        manager.register(DEFINITION);
        UUID other = UUID.fromString("00000000-0000-0000-0000-000000000002");
        assertFalse(manager.flag(other, DEFINITION.id(), "moved"));
    }

    @Test
    void flagForUnknownCheckIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> manager.flag(PLAYER_ID, "unknown", "moved"));
    }

    @Test
    void flagWithTooLongVerboseIsRejected() {
        manager.register(DEFINITION);
        String verbose = "x".repeat(ExternalCheckApi.MAX_VERBOSE_LENGTH + 1);
        assertThrows(IllegalArgumentException.class, () -> manager.flag(PLAYER_ID, DEFINITION.id(), verbose));
    }

    @Test
    void flagSchedulesTheCheckOnTheNettyThread() {
        manager.register(DEFINITION);
        playerChecks.clear();
        ExternalCheck check = mock(ExternalCheck.class);
        when(check.getStableKey()).thenReturn(DEFINITION.id());
        playerChecks.add(check);

        assertTrue(manager.flag(PLAYER_ID, DEFINITION.id(), "moved 1.2 blocks"));

        verify(player).runNettyTaskInMs(any(Runnable.class), eq(0));
        verify(check).flag("moved 1.2 blocks");
    }

    @Test
    void flagReturnsFalseWhenCheckIsNotAttached() {
        manager.register(DEFINITION);
        playerChecks.clear();

        assertFalse(manager.flag(PLAYER_ID, DEFINITION.id(), "moved"));
    }

    @Test
    void flagErrorsInsideTheTaskAreContained() {
        manager.register(DEFINITION);
        playerChecks.clear();
        ExternalCheck check = mock(ExternalCheck.class);
        when(check.getStableKey()).thenReturn(DEFINITION.id());
        doThrow(new IllegalStateException("boom")).when(check).flag(anyString());
        playerChecks.add(check);

        // The scheduling call itself must succeed; the failure is logged, not thrown at the caller.
        assertTrue(manager.flag(PLAYER_ID, DEFINITION.id(), "moved"));
    }

    @Test
    void registeredDefinitionsAreImmutableSnapshots() {
        manager.register(DEFINITION);

        Collection<ExternalCheckDefinition> snapshot = manager.getRegisteredChecks();
        assertThrows(UnsupportedOperationException.class, () -> snapshot.clear());
        assertEquals(1, manager.getRegisteredChecks().size(),
                "clearing the snapshot must not change the registry");
    }
}