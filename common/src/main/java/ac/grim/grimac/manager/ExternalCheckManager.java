package ac.grim.grimac.manager;

import ac.grim.grimac.GrimAPI;
import ac.grim.grimac.api.AbstractCheck;
import ac.grim.grimac.api.external.ExternalCheckApi;
import ac.grim.grimac.api.external.ExternalCheckDefinition;
import ac.grim.grimac.checks.ExternalCheck;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.anticheat.LogUtil;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Registry and dispatcher behind {@link ExternalCheckApi}.
 *
 * <p>Definitions are global; each {@link GrimPlayer} owns one
 * {@link ExternalCheck} instance per definition. Registrations that happen while
 * players are online are attached to them immediately, and checks registered
 * before a player connects are created by {@link CheckManager} during setup.</p>
 */
public final class ExternalCheckManager {
    private final ConcurrentMap<String, ExternalCheckDefinition> definitions = new ConcurrentHashMap<>();
    private final Object registrationLock = new Object();
    private final Function<UUID, GrimPlayer> playerLookup;
    private final Supplier<Collection<GrimPlayer>> onlinePlayers;

    public ExternalCheckManager() {
        this(uuid -> GrimAPI.INSTANCE.getPlayerDataManager().getPlayer(uuid),
                () -> GrimAPI.INSTANCE.getPlayerDataManager().getEntries());
    }

    ExternalCheckManager(final @NotNull Function<UUID, GrimPlayer> playerLookup,
                         final @NotNull Supplier<Collection<GrimPlayer>> onlinePlayers) {
        this.playerLookup = Objects.requireNonNull(playerLookup, "playerLookup");
        this.onlinePlayers = Objects.requireNonNull(onlinePlayers, "onlinePlayers");
    }

    /**
     * Registers a definition. Equal re-registration is idempotent; a different
     * definition under a used id is a programming error and is rejected.
     */
    public void register(final @NotNull ExternalCheckDefinition definition) {
        Objects.requireNonNull(definition, "definition");
        synchronized (registrationLock) {
            ExternalCheckDefinition existing = definitions.get(definition.id());
            if (existing != null) {
                if (existing.equals(definition)) return;
                throw new IllegalStateException("External check '" + definition.id()
                        + "' is already registered with a different definition");
            }
            definitions.put(definition.id(), definition);
        }

        for (GrimPlayer player : onlinePlayers.get()) {
            attach(player, definition);
        }
    }

    /**
     * Removes a definition and its instances from every online player.
     *
     * @return {@code true} if the definition existed
     */
    public boolean unregister(final @NotNull String checkId) {
        Objects.requireNonNull(checkId, "checkId");
        final boolean removed;
        synchronized (registrationLock) {
            removed = definitions.remove(checkId) != null;
        }
        if (!removed) return false;

        for (GrimPlayer player : onlinePlayers.get()) {
            if (player.checkManager == null) continue;
            player.checkManager.removeExternalCheck(checkId);
        }
        return true;
    }

    /** Creates the external check instances for a player that is being set up. */
    public @NotNull List<AbstractCheck> createChecks(final @NotNull GrimPlayer player) {
        Objects.requireNonNull(player, "player");
        List<AbstractCheck> checks = new ArrayList<>(definitions.size());
        for (ExternalCheckDefinition definition : definitions.values()) {
            checks.add(new ExternalCheck(player, definition));
        }
        return checks;
    }

    /** Immutable snapshot of the registered definitions. */
    public @NotNull Collection<ExternalCheckDefinition> getRegisteredChecks() {
        return List.copyOf(definitions.values());
    }

    /**
     * Reports a violation on the player's netty thread.
     *
     * @return {@code false} when the player is offline or the check is not
     * attached to them (for example while they are disconnecting)
     */
    public boolean flag(final @NotNull UUID playerId, final @NotNull String checkId, final @NotNull String verbose) {
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(checkId, "checkId");
        Objects.requireNonNull(verbose, "verbose");
        if (verbose.length() > ExternalCheckApi.MAX_VERBOSE_LENGTH) {
            throw new IllegalArgumentException("verbose must be at most "
                    + ExternalCheckApi.MAX_VERBOSE_LENGTH + " characters, got " + verbose.length());
        }
        if (!definitions.containsKey(checkId)) {
            throw new IllegalArgumentException("Unknown external check id: " + checkId);
        }

        GrimPlayer player = playerLookup.apply(playerId);
        if (player == null) return false;

        ExternalCheck check = findCheck(player, checkId);
        if (check == null) return false;

        try {
            player.runNettyTaskInMs(() -> {
                try {
                    check.flag(verbose);
                } catch (RuntimeException exception) {
                    LogUtil.error("External check '" + checkId + "' failed to record a flag for "
                            + playerId + ": " + exception.getMessage(), exception);
                }
            }, 0);
            return true;
        } catch (RuntimeException exception) {
            LogUtil.warn("Unable to schedule external check '" + checkId + "' for " + playerId
                    + ": " + exception.getMessage());
            return false;
        }
    }

    private static ExternalCheck findCheck(final @NotNull GrimPlayer player, final @NotNull String checkId) {
        for (AbstractCheck check : player.getChecks()) {
            if (check instanceof ExternalCheck external && external.getStableKey().equals(checkId)) {
                return external;
            }
        }
        return null;
    }

    private static void attach(final @NotNull GrimPlayer player, final @NotNull ExternalCheckDefinition definition) {
        if (player.checkManager == null) return;
        player.checkManager.addExternalCheck(new ExternalCheck(player, definition));
    }
}