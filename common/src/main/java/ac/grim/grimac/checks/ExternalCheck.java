package ac.grim.grimac.checks;

import ac.grim.grimac.api.external.ExternalCheckDefinition;
import ac.grim.grimac.player.GrimPlayer;
import org.jetbrains.annotations.NotNull;

/**
 * A {@link Check} whose metadata comes from an {@link ExternalCheckDefinition}
 * instead of the {@link CheckData} annotation.
 *
 * <p>Instances are created per player by the external check registry and behave
 * exactly like built-in checks. Plugins must not instantiate this class
 * directly; use {@code ExternalCheckApi.register(...)} and
 * {@code ExternalCheckApi.flag(...)}.</p>
 */
public final class ExternalCheck extends Check {
    public ExternalCheck(final @NotNull GrimPlayer player, final @NotNull ExternalCheckDefinition definition) {
        super(player, definition);
        setEnabled(true);
    }
}