package ac.grim.grimac.api.external;

import org.jetbrains.annotations.NotNull;

import java.util.Collection;
import java.util.UUID;

/**
 * Public contract for plugins that detect their own violations and want them to
 * behave like AntiCheat checks: alerts, violation level, history and configured
 * punishments.
 *
 * <p>Obtain it from the AntiCheat API and check the type, so a server running an
 * unpatched build fails gracefully:</p>
 * <pre>{@code
 * GrimAbstractAPI api = GrimAPIProvider.getAPI();
 * if (!(api instanceof ExternalCheckApi external)) {
 *     // build without AntiCheat integration
 *     return;
 * }
 * external.register(ExternalCheckDefinition.builder("myplugin.autowalk", "AutoWalk", "Walked without input")
 *         .alternativeName("AutoWalkA")
 *         .build());
 * external.flag(playerId, "myplugin.autowalk", "yaw=90.0 speed=0.31");
 * }</pre>
 *
 * <p>Flags are applied on the player's netty thread, like built-in checks, so
 * the call is safe from any thread. Punishment commands are matched by the
 * definition's {@code name}, so add it to a group in {@code punishments.yml}
 * to enable them; alerts, VL and history work without extra configuration.</p>
 */
public interface ExternalCheckApi {
    /** Upper bound for the verbose payload of a single flag. */
    int MAX_VERBOSE_LENGTH = 512;

    /**
     * Registers a check definition and attaches it to every online player.
     * Registering the same definition twice is a no-op; reusing an id with a
     * different definition is rejected.
     *
     * @throws IllegalArgumentException when the definition is invalid
     * @throws IllegalStateException    when the id is already registered differently
     */
    void register(@NotNull ExternalCheckDefinition definition);

    /**
     * Removes a definition and its instances from all online players.
     *
     * @return {@code true} when the definition existed
     */
    boolean unregister(@NotNull String checkId);

    /**
     * Records a violation for an online player.
     *
     * @param playerId UUID of the player
     * @param checkId  id of a registered definition
     * @param verbose  short, human-readable evidence (at most
     *                 {@link #MAX_VERBOSE_LENGTH} characters)
     * @return {@code false} when the player is offline or the check is not
     * attached to them
     * @throws IllegalArgumentException when the check id is unknown or the
     *                                  verbose payload is too long
     */
    boolean flag(@NotNull UUID playerId, @NotNull String checkId, @NotNull String verbose);

    /** Immutable snapshot of all registered definitions. */
    @NotNull Collection<ExternalCheckDefinition> getRegisteredChecks();
}