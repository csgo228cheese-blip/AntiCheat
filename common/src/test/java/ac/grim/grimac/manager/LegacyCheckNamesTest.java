package ac.grim.grimac.manager;

import ac.grim.grimac.GrimAPI;
import ac.grim.grimac.api.AbstractCheck;
import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.impl.elytra.ElytraFrequency;
import ac.grim.grimac.checks.impl.elytra.GroundElytra;
import ac.grim.grimac.manager.config.BaseConfigManager;
import ac.grim.grimac.player.GrimPlayer;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LegacyCheckNamesTest {
    @Test
    void bundledRulesAssignEachForkCheckAndTimerToOneGroup() throws IOException {
        GrimPlayer player = mock(GrimPlayer.class);
        List<AbstractCheck> checks = List.of("WallHit", "EntityPierce", "InventoryA", "InventoryD",
                "Freecam", "AutoRespawn", "RotationBreak", "Timer", "TimerLimit", "VehicleTimer")
                .stream().map(name -> {
                    AbstractCheck check = mock(AbstractCheck.class, name);
                    when(check.getCheckName()).thenReturn(name);
                    when(check.getAlternativeName()).thenReturn("UNKNOWN");
                    return check;
                }).toList();
        doReturn(checks).when(player).getChecks();
        PunishmentManager manager = new PunishmentManager(player);
        for (String locale : List.of("de", "en", "es", "fr", "it", "ja", "nl", "pt", "ru", "tr", "zh")) {
            String path = "/punishments/" + locale + ".yml";
            try (InputStream in = getClass().getResourceAsStream(path)) {
                assertNotNull(in, path);
                Map<String, Map<String, Object>> yaml = new Yaml().load(in);
                ConfigManager config = mock(ConfigManager.class);
                doReturn(List.copyOf(yaml.get("Punishments").values())).when(config)
                        .getStringListElse(eq("Punishments"), anyList());
                manager.reload(config);
                for (AbstractCheck check : checks) {
                    verify(check, description(path)).setEnabled(true);
                    clearInvocations(check);
                }
            }
        }
    }

    @Test
    void vehicleTimerIsEnabledOnceWithTheOldDefaultGroups() {
        GrimPlayer player = mock(GrimPlayer.class);
        AbstractCheck timer = mock(AbstractCheck.class);
        when(timer.getCheckName()).thenReturn("VehicleTimer");
        when(timer.getAlternativeName()).thenReturn("UNKNOWN");
        when(timer.getStableKey()).thenReturn("grim.timer.vehicle");
        doReturn(List.of(timer)).when(player).getChecks();
        ConfigManager config = mock(ConfigManager.class);
        LinkedHashMap<String, Object> simulation = new LinkedHashMap<>();
        simulation.put("checks", List.of("Simulation", "GroundSpoof", "Timer", "TimerLimit", "NoFall"));
        LinkedHashMap<String, Object> misc = new LinkedHashMap<>();
        misc.put("checks", List.of("Vehicle", "NoSlow", "Sprint", "MultiActions", "Place", "Baritone",
                "Break", "TransactionOrder", "Elytra", "Chat", "Exploit"));
        doReturn(List.of(simulation, misc)).when(config).getStringListElse(eq("Punishments"), anyList());
        PunishmentManager manager = new PunishmentManager(player);
        manager.reload(config);
        verify(timer).setEnabled(true);

        // A server using only the vehicle group must keep its timer.
        clearInvocations(timer);
        doReturn(List.of(misc)).when(config).getStringListElse(eq("Punishments"), anyList());
        manager.reload(config);
        verify(timer).setEnabled(true);
    }

    @Test
    void oldElytraFStillSelectsGroundAndHonoursExclusions() throws ReflectiveOperationException {
        GrimPlayer player = mock(GrimPlayer.class);
        ConfigManager config = mock(ConfigManager.class);
        when(config.getStringElse(anyString(), anyString())).thenAnswer(call -> call.getArgument(1));
        when(config.getDoubleElse(anyString(), anyDouble())).thenAnswer(call -> call.getArgument(1));
        when(config.getDoubleElse("ElytraF.setbackvl", 25)).thenReturn(7.0);
        when(player.hasPermission("grim.exempt.elytraf")).thenReturn(true);

        BaseConfigManager manager = GrimAPI.INSTANCE.getConfigManager();
        Field field = BaseConfigManager.class.getDeclaredField("config");
        field.setAccessible(true);
        ConfigManager previous = manager.getConfig();
        GroundElytra ground;
        ElytraFrequency frequency;
        try {
            field.set(manager, config);
            ground = new GroundElytra(player);
            frequency = new ElytraFrequency(player);
        } finally {
            field.set(manager, previous);
        }

        assertEquals(7, ground.getSetbackVL());
        when(config.getDoubleElse("GroundElytra.setbackvl", 7)).thenReturn(3.0);
        ground.reload(config);
        assertEquals(3, ground.getSetbackVL());
        ground.updatePermissions();
        assertTrue(ground.isExemptPermission());

        doReturn(List.of(ground, frequency)).when(player).getChecks();
        PunishmentManager punishments = new PunishmentManager(player);
        LinkedHashMap<String, Object> group = new LinkedHashMap<>();
        doReturn(List.of(group)).when(config).getStringListElse(eq("Punishments"), anyList());
        group.put("checks", List.of("ElytraF"));
        punishments.reload(config);
        assertTrue(ground.isEnabled());
        assertFalse(frequency.isEnabled());

        group.put("checks", List.of("Elytra", "GroundElytra", "!ElytraF"));
        punishments.reload(config);
        assertFalse(ground.isEnabled());
        assertTrue(frequency.isEnabled());
    }
}
