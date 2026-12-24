package ac.grim.grimac.checks.impl.badpackets;

import ac.grim.grimac.api.storage.verbose.Verbose;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PreViaPacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.anticheat.LogUtil;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;
import org.jetbrains.annotations.NotNull;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.concurrent.atomic.AtomicBoolean;

@CheckData(name = "BadPacketsW", stableKey = "grim.badpackets.invalid_flying_flags", description = "Sent invalid flag byte in flying packet")
public class BadPacketsW extends Check implements PreViaPacketReceiveListener {
    private static final Verbose V = Verbose.of("flags={uint}");
    // Raw flag accessors were added after PacketEvents 2.15.1. Look them up at runtime so the plugin
    // works with both the latest release (no raw byte) and newer/snapshot builds that expose it.
    private static final MethodHandle GET_FLAGS = lookup("getFlags", MethodType.methodType(byte.class));
    private static final MethodHandle SET_FLAGS = lookup("setFlags", MethodType.methodType(void.class, byte.class));
    private static final AtomicBoolean MISSING_RAW_FLAGS_WARNED = new AtomicBoolean();

    public BadPacketsW(GrimPlayer player) {
        super(player);
    }

    private static MethodHandle lookup(String name, MethodType type) {
        try {
            return MethodHandles.publicLookup().findVirtual(WrapperPlayClientPlayerFlying.class, name, type);
        } catch (NoSuchMethodException | IllegalAccessException error) {
            return null;
        }
    }

    private final boolean onGroundOnly = player.getClientVersion().isOlderThan(ClientVersion.V_1_21_2);
    private final int allowedMask = onGroundOnly ? 0b0000_0001 : 0b0000_0011;

    @Override
    public void onPreViaPacketReceive(@NotNull PacketReceiveEvent event) {
        if (GET_FLAGS == null || !WrapperPlayClientPlayerFlying.isFlying(event.getPacketType())) {
            return;
        }
        WrapperPlayClientPlayerFlying packet = new WrapperPlayClientPlayerFlying(event);
        final int flags;
        try {
            flags = Byte.toUnsignedInt((byte) GET_FLAGS.invokeExact(packet));
        } catch (Throwable error) {
            if (MISSING_RAW_FLAGS_WARNED.compareAndSet(false, true)) {
                LogUtil.warn("BadPacketsW could not read raw flying flags: " + error);
            }
            return;
        }

        if ((flags & ~allowedMask) != 0) {
            if (flag(V.write(verbose()).uint(flags)) && shouldModifyPackets() && SET_FLAGS != null) {
                int newFlags = onGroundOnly ? (flags != 0 ? 1 : 0) : (flags & allowedMask);
                try {
                    SET_FLAGS.invokeExact(packet, (byte) newFlags);
                } catch (Throwable error) {
                    if (MISSING_RAW_FLAGS_WARNED.compareAndSet(false, true)) {
                        LogUtil.warn("BadPacketsW could not rewrite raw flying flags: " + error);
                    }
                }
            }
        }
    }
}
