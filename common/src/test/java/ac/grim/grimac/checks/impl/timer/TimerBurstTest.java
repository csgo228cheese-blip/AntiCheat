package ac.grim.grimac.checks.impl.timer;

import ac.grim.grimac.GrimAPI;
import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.manager.config.BaseConfigManager;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;

import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TimerBurstTest {
    private BaseConfigManager configManager;
    private ConfigManager previousConfig;
    private GrimPlayer player;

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
        when(config.getIntElse(anyString(), anyInt())).thenAnswer(call -> call.getArgument(1));
        configField.set(configManager, config);

        player = mock(GrimPlayer.class);
    }

    @AfterEach
    void tearDown() throws ReflectiveOperationException {
        Field configField = BaseConfigManager.class.getDeclaredField("config");
        configField.setAccessible(true);
        configField.set(configManager, previousConfig);
    }

    private static void setBalance(Timer check, long value) throws ReflectiveOperationException {
        Field field = Timer.class.getDeclaredField("timerBalanceRealTime");
        field.setAccessible(true);
        field.setLong(check, value);
    }

    @Test
    void burstInsideCooldownRaisesNoPerPacketViolations() throws ReflectiveOperationException {
        Timer timer = spy(new Timer(player));
        doReturn(true).when(timer).flag();
        setBalance(timer, System.nanoTime() + 3_000_000_000L);
        // A violation was already raised within the current tick.
        player.lastTimerFlagNanos = System.nanoTime();

        PacketReceiveEvent event = mock(PacketReceiveEvent.class);
        for (int i = 0; i < 20; i++) {
            timer.doCheck(event);
        }
        verify(timer, times(0)).flag();

        // After the 50 ms cooldown the next over-balance packet flags again.
        player.lastTimerFlagNanos = System.nanoTime() - 60_000_000L;
        timer.doCheck(event);
        verify(timer, times(1)).flag();
    }

    @Test
    void timerLimitSharesThePerTickCooldown() throws ReflectiveOperationException {
        TimerLimit limit = spy(new TimerLimit(player));
        doReturn(true).when(limit).flag();
        setBalance(limit, System.nanoTime() + 3_000_000_000L);
        player.lastTimerFlagNanos = System.nanoTime();

        PacketReceiveEvent event = mock(PacketReceiveEvent.class);
        when(event.isCancelled()).thenReturn(false);
        for (int i = 0; i < 20; i++) {
            limit.doCheck(event);
        }
        verify(limit, times(0)).flag();

        player.lastTimerFlagNanos = System.nanoTime() - 60_000_000L;
        limit.doCheck(event);
        verify(limit, times(1)).flag();
    }

    @Test
    void sustainedTimerStillFlagsAfterEachCooldown() throws ReflectiveOperationException {
        Timer timer = spy(new Timer(player));
        doReturn(true).when(timer).flag();
        setBalance(timer, System.nanoTime() + 3_000_000_000L);

        PacketReceiveEvent event = mock(PacketReceiveEvent.class);
        for (int i = 0; i < 3; i++) {
            timer.doCheck(event);
            // Simulate 60 ms of wall time between violations while the balance stays ahead.
            player.lastTimerFlagNanos -= 60_000_000L;
        }

        verify(timer, times(3)).flag();
    }
}