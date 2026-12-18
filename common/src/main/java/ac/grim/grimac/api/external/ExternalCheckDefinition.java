package ac.grim.grimac.api.external;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Immutable description of a check owned by another plugin.
 *
 * <p>{@code id} is the stable identity used by the API and by verbose storage.
 * {@code name} is what players and administrators see; punishment groups match
 * it (case-insensitive substring), exactly like built-in checks. Optional
 * per-check settings are read from {@code configName.decay},
 * {@code configName.setbackvl}, {@code configName.displayname} and
 * {@code configName.description}, matching built-in checks.</p>
 */
public record ExternalCheckDefinition(
        @NotNull String id,
        @NotNull String name,
        @NotNull String description,
        @Nullable String configName,
        @Nullable String alternativeName,
        double setback,
        double decay,
        boolean experimental
) {
    public static final int MAX_ID_LENGTH = 64;
    public static final int MAX_NAME_LENGTH = 64;
    public static final int MAX_DESCRIPTION_LENGTH = 256;
    public static final double MAX_SETBACK = 1000.0;
    public static final double MAX_DECAY = 1000.0;

    private static final Pattern ID_PATTERN = Pattern.compile("[a-z0-9_.-]+");
    private static final Pattern CONFIG_NAME_PATTERN = Pattern.compile("[A-Za-z0-9_.-]+");

    public ExternalCheckDefinition {
        id = requireClean(id, "id", MAX_ID_LENGTH);
        if (!ID_PATTERN.matcher(id).matches()) {
            throw new IllegalArgumentException("id must match " + ID_PATTERN.pattern() + ": '" + id + "'");
        }

        name = requireClean(name, "name", MAX_NAME_LENGTH);
        description = description == null ? "" : requireClean(description, "description", MAX_DESCRIPTION_LENGTH);

        configName = configName == null || configName.isBlank() ? name : configName.trim();
        if (!CONFIG_NAME_PATTERN.matcher(configName).matches() || configName.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("configName must match " + CONFIG_NAME_PATTERN.pattern()
                    + " and be at most " + MAX_NAME_LENGTH + " characters: '" + configName + "'");
        }

        alternativeName = alternativeName == null ? "" : alternativeName.trim();
        if (alternativeName.length() > MAX_NAME_LENGTH || containsControlCharacter(alternativeName)) {
            throw new IllegalArgumentException("alternativeName must be at most " + MAX_NAME_LENGTH
                    + " characters and contain no control characters");
        }

        if (!Double.isFinite(setback) || setback < 0 || setback > MAX_SETBACK) {
            throw new IllegalArgumentException("setback must be between 0 and " + MAX_SETBACK + ": " + setback);
        }
        if (!Double.isFinite(decay) || decay < 0 || decay > MAX_DECAY) {
            throw new IllegalArgumentException("decay must be between 0 and " + MAX_DECAY + ": " + decay);
        }
    }

    /** Convenience factory with defaults: no setback, no decay, not experimental. */
    public static @NotNull ExternalCheckDefinition of(final @NotNull String id,
                                                     final @NotNull String name,
                                                     final @NotNull String description) {
        return builder(id, name, description).build();
    }

    public static @NotNull Builder builder(final @NotNull String id,
                                           final @NotNull String name,
                                           final @NotNull String description) {
        return new Builder(id, name, description);
    }

    private static @NotNull String requireClean(final @NotNull String value,
                                                final @NotNull String field,
                                                final int maxLength) {
        Objects.requireNonNull(value, field);
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        if (trimmed.length() > maxLength) {
            throw new IllegalArgumentException(field + " must be at most " + maxLength + " characters");
        }
        if (containsControlCharacter(trimmed)) {
            throw new IllegalArgumentException(field + " must not contain control characters");
        }
        return trimmed;
    }

    private static boolean containsControlCharacter(final @NotNull String value) {
        for (int i = 0; i < value.length(); i++) {
            if (Character.isISOControl(value.charAt(i))) return true;
        }
        return false;
    }

    public static final class Builder {
        private final String id;
        private final String name;
        private final String description;
        private String configName;
        private String alternativeName;
        private double setback;
        private double decay;
        private boolean experimental;

        private Builder(final String id, final String name, final String description) {
            this.id = id;
            this.name = name;
            this.description = description;
        }

        public @NotNull Builder configName(final @Nullable String configName) {
            this.configName = configName;
            return this;
        }

        public @NotNull Builder alternativeName(final @Nullable String alternativeName) {
            this.alternativeName = alternativeName;
            return this;
        }

        public @NotNull Builder setback(final double setback) {
            this.setback = setback;
            return this;
        }

        public @NotNull Builder decay(final double decay) {
            this.decay = decay;
            return this;
        }

        public @NotNull Builder experimental(final boolean experimental) {
            this.experimental = experimental;
            return this;
        }

        public @NotNull ExternalCheckDefinition build() {
            return new ExternalCheckDefinition(id, name, description, configName,
                    alternativeName, setback, decay, experimental);
        }
    }
}