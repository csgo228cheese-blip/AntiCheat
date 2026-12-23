package ac.grim.grimac.checks.impl.badpackets;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.api.storage.verbose.Verbose;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PreViaPacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.packettype.PacketTypeCommon;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientClientStatus;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;
import org.jetbrains.annotations.NotNull;

/**
 * Early respawn (AutoRespawn / Meteor / Wurst). The vanilla death screen enables its buttons only
 * on the 20th tick ({@code DeathScreen.tick}), so a PERFORM_RESPAWN before that cannot come from an
 * unmodified client. Time is counted in client ticks: CLIENT_TICK_END on 1.21.2+ clients, movement
 * packets on older ones (ViaBackwards keeps sending one per tick). {@code doImmediateRespawn} sets
 * {@code showsDeathScreen = false}, so it is excluded automatically.
 */
@CheckData(name = "AutoRespawn", stableKey = "grim.badpackets.auto_respawn", setback = 0,
        description = "Respawned before the death screen buttons are enabled")
public class AutoRespawn extends Check implements PreViaPacketReceiveListener {

    private static final Verbose V = Verbose.of("ticks={uint}");
    private static final int DEFAULT_MIN_TICKS = 19;

    private boolean configuredEnabled;
    private int minTicks;
    private boolean deathScreen;
    private int ticksSinceDeathScreen;

    public AutoRespawn(final GrimPlayer player) {
        super(player);
    }

    @Override
    public void onReload(@NotNull ConfigManager config) {
        configuredEnabled = config.getBooleanElse("AutoRespawn.enabled", true);
        int configured = config.getIntElse("AutoRespawn.min-ticks", DEFAULT_MIN_TICKS);
        minTicks = Math.max(1, Math.min(20, configured));
    }

    /** Starts the client-tick timer when the death screen becomes visible. */
    public void onDeathScreen() {
        if (!configuredEnabled || !player.packetStateData.showsDeathScreen) {
            deathScreen = false;
            ticksSinceDeathScreen = 0;
            return;
        }
        if (deathScreen) {
            return;
        }
        deathScreen = true;
        ticksSinceDeathScreen = 0;
    }

    /** The player became alive again without a respawn packet (plugin resurrection/totem). */
    public void onAlive() {
        deathScreen = false;
        ticksSinceDeathScreen = 0;
    }

    public void onRespawn() {
        deathScreen = false;
        ticksSinceDeathScreen = 0;
    }

    @Override
    public void onPreViaPacketReceive(@NotNull PacketReceiveEvent event) {
        if (!configuredEnabled) {
            return;
        }
        PacketTypeCommon packetType = event.getPacketType();
        if (isTickBoundary(packetType)) {
            if (deathScreen) {
                ticksSinceDeathScreen++;
            }
            return;
        }
        if (packetType == PacketType.Play.Client.CLIENT_STATUS
                && new WrapperPlayClientClientStatus(event).getAction()
                == WrapperPlayClientClientStatus.Action.PERFORM_RESPAWN) {
            onRespawnRequest();
        }
    }

    private boolean isTickBoundary(PacketTypeCommon packetType) {
        if (player.supportsEndTickPreVia()) {
            return packetType == PacketType.Play.Client.CLIENT_TICK_END;
        }
        return WrapperPlayClientPlayerFlying.isFlying(packetType);
    }

    /** Called when the client sends PERFORM_RESPAWN; visible for tests. */
    void onRespawnRequest() {
        if (!deathScreen) {
            return;
        }
        int elapsedTicks = ticksSinceDeathScreen;
        deathScreen = false;
        ticksSinceDeathScreen = 0;
        if (elapsedTicks < minTicks) {
            flag(V.write(verbose()).uint(elapsedTicks));
        }
    }
}
