package ac.grim.grimac.checks;

import ac.grim.grimac.GrimAPI;
import ac.grim.grimac.api.AbstractCheck;
import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.api.event.events.FlagEvent;
import ac.grim.grimac.api.external.ExternalCheckDefinition;
import ac.grim.grimac.api.storage.verbose.Verbose;
import ac.grim.grimac.api.storage.verbose.VerboseBuf;
import ac.grim.grimac.api.storage.verbose.VerboseRenderContext;
import ac.grim.grimac.internal.storage.verbose.VerboseRegistry;
import ac.grim.grimac.player.GrimPlayer;
import lombok.Getter;
import lombok.Setter;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Objects;
import java.util.function.Supplier;

// Class from https://github.com/Tecnio/AntiCheatBase/blob/master/src/main/java/me/tecnio/anticheat/check/Check.java
@Getter
public class Check extends GrimProcessor implements AbstractCheck {
    private static final FlagEvent.Channel FLAG_CHANNEL = GrimAPI.INSTANCE.getEventBus().get(FlagEvent.class);
    private static final ThreadLocal<VerboseBuf> VERBOSE = ThreadLocal.withInitial(VerboseBuf::new);

    // violations
    public float violations;
    private long lastViolationTime;
    private final VerboseBuf verbose = VERBOSE.get();

    // Share immutable defaults across players. External checks supply their own definition.
    private record Metadata(String name, String configName, String alternativeName, String stableKey,
                            String description, double decay, double setback, boolean experimental,
                            @Nullable String previousName) {}

    private static final ClassValue<Metadata> BUILT_INS = new ClassValue<>() {
        @Override
        protected Metadata computeValue(Class<?> type) {
            CheckData data = type.getAnnotation(CheckData.class);
            if (data == null) {
                throw new IllegalStateException("Check class must have @CheckData annotation. Consider using GrimProcessor instead.");
            }
            String configName = data.configName().equals("DEFAULT") ? data.name() : data.configName();
            return new Metadata(data.name(), configName, data.alternativeName(), data.stableKey(),
                    data.description(), data.decay(), data.setback(), data.experimental(), LegacyCheckNames.previousName(data.name()));
        }
    };

    @Getter(lombok.AccessLevel.NONE)
    private final @NotNull Metadata checkData;

    // configurable
    private @NotNull String displayName;
    private @NotNull String description;
    private float decay;
    private float setbackVL;
    @Setter private boolean isEnabled;

    // permissions
    private boolean exemptPermission;
    private boolean noSetbackPermission;
    private boolean noModifyPacketPermission;

    public Check(final @NotNull GrimPlayer player) {
        this(player, null);
    }

    protected Check(final @NotNull GrimPlayer player, final @Nullable ExternalCheckDefinition definition) {
        super(player, false);
        this.checkData = definition == null ? BUILT_INS.get(getClass())
                : new Metadata(definition.name(), definition.configName(), definition.alternativeName(),
                        definition.id(), definition.description(), definition.decay(), definition.setback(), definition.experimental(), null);
        this.description = checkData.description();
        this.displayName = this.getCheckName();

        reload();
    }

    @Contract(pure = true)
    @Override
    public final @NotNull String getCheckName() {
        return this.checkData.name();
    }

    @Contract(pure = true)
    @Override
    public final @NotNull String getConfigName() {
        return this.checkData.configName();
    }

    @Contract(pure = true)
    @Override
    public final @NotNull String getAlternativeName() {
        return this.checkData.alternativeName();
    }

    @Contract(pure = true)
    @Override
    public final @NotNull String getStableKey() {
        return this.checkData.stableKey();
    }

    @Contract(pure = true)
    @Override
    public final boolean isExperimental() {
        return this.checkData.experimental();
    }

    @Override
    public double getViolations() {
        return violations; // must be a double
    }

    @Override
    public double getSetbackVL() {
        return setbackVL; // must be a double
    }

    @Override
    public double getDecay() {
        return decay; // must be a double
    }

    public boolean shouldModifyPackets() {
        return isEnabled
                && !player.disableGrim
                && !player.noModifyPacketPermission
                && !noModifyPacketPermission
                && !exemptPermission;
    }

    /**
     * Evaluated once when CheckManager builds the dispatch arrays.
     * Implementations must only depend on immutable connection properties.
     */
    public boolean isApplicable() {
        return true;
    }

    public final void updatePermissions() {
        String id = getConfigName().toLowerCase(Locale.ROOT);
        String legacy = checkData.previousName() == null ? null : checkData.previousName().toLowerCase(Locale.ROOT);
        exemptPermission = hasCheckPermission("grim.exempt.", id, legacy);
        noSetbackPermission = hasCheckPermission("grim.nosetback.", id, legacy);
        noModifyPacketPermission = hasCheckPermission("grim.nomodifypacket.", id, legacy);
    }

    private boolean hasCheckPermission(String prefix, String id, @Nullable String legacy) {
        return player.hasPermission(prefix + id) || legacy != null && player.hasPermission(prefix + legacy);
    }

    public final boolean flag() {
        return flag("");
    }

    public final boolean flag(String verbose) {
        Supplier<String> alertText = constant(verbose);
        if (recordFlag(alertText)) {
            alert(alertText);
            return true;
        }
        return false;
    }

    public final boolean flag(@NotNull Verbose.Writer verbose) {
        BinaryVerbose binary = lazyVerbose(verbose);
        if (recordFlag(binary)) {
            alert(binary.rendered());
            return true;
        }
        return false;
    }

    public final boolean flag(@NotNull Verbose.Writer verbose, @NotNull Supplier<String> alertText) {
        BinaryVerbose binary = lazyVerbose(verbose);
        if (recordFlag(binary)) {
            alert(memoize(Objects.requireNonNull(alertText, "alertText")));
            return true;
        }
        return false;
    }

    private boolean recordFlag(@NotNull Supplier<String> verbose) {
        if (player.disableGrim || (this.isExperimental() && !player.isExperimentalChecks()) || exemptPermission)
            return false; // Avoid calling event if disabled

        if (FLAG_CHANNEL.fire(player, this, verbose)) return false;

        player.punishmentManager.handleViolation(this);
        lastViolationTime = System.currentTimeMillis();
        violations++;
        String verboseWithoutGl = verbose.get().replaceAll(" /gl .*", "");
        GrimAPI.INSTANCE.getDataStoreLifecycle().liveWriteHooks()
                .recordFlagFromCheck(player, this, violations, verboseWithoutGl);
        return true;
    }

    private boolean recordFlag(@NotNull BinaryVerbose verbose) {
        if (player.disableGrim || (this.isExperimental() && !player.isExperimentalChecks()) || exemptPermission)
            return false; // Avoid calling event if disabled

        Supplier<String> rendered = verbose.rendered();
        byte[] verboseData = verbose.data();

        if (FLAG_CHANNEL.fire(player, this, rendered)) return false;

        player.punishmentManager.handleViolation(this);
        lastViolationTime = System.currentTimeMillis();
        violations++;
        GrimAPI.INSTANCE.getDataStoreLifecycle().liveWriteHooks()
                .recordFlagDataFromCheck(player, this, violations, verboseData);
        return true;
    }

    private @NotNull BinaryVerbose lazyVerbose(@NotNull Verbose.Writer writer) {
        Objects.requireNonNull(writer, "writer");
        byte[] verboseData = writer.end().toByteArray();
        Verbose template = writer.verbose();
        Supplier<String> rendered = memoize(() -> template.render(verboseData, new VerboseRenderContext(
                player.getClientVersion().getProtocolVersion(),
                GrimAPI.INSTANCE.getPlatformServer().getPlatformImplementationString())));
        return new BinaryVerbose(verboseData, rendered);
    }

    public final void registerVerboseTemplates(@Nullable VerboseRegistry registry) {
        if (registry == null || this.getStableKey().isEmpty()) return;
        String pluginVersion = GrimAPI.INSTANCE.getExternalAPI().getGrimVersion();
        for (Verbose template : Verbose.declaredBy(getClass(), Check.class)) {
            registry.registerTemplate(this.getStableKey(), this.getCheckName(), description, pluginVersion, template);
        }
    }

    protected final @NotNull VerboseBuf verbose() {
        return verbose;
    }

    public final boolean flagWithSetback() {
        return flagWithSetback("");
    }

    public final boolean flagWithSetback(String verbose) {
        if (flag(verbose)) {
            setbackIfAboveSetbackVL();
            return true;
        }
        return false;
    }

    public final boolean flagWithSetback(@NotNull Verbose.Writer verbose) {
        if (flag(verbose)) {
            setbackIfAboveSetbackVL();
            return true;
        }
        return false;
    }

    public final boolean flagWithSetback(@NotNull Verbose.Writer verbose, @NotNull Supplier<String> alertText) {
        if (flag(verbose, alertText)) {
            setbackIfAboveSetbackVL();
            return true;
        }
        return false;
    }

    public final void reward() {
        violations = Math.max(0, violations - decay);
    }

    @Override
    public final void reload(@NotNull ConfigManager configuration) {
        String legacy = checkData.previousName();
        double defaultDecay = checkData.decay();
        double defaultSetback = checkData.setback();
        String defaultDisplay = getCheckName();
        String defaultDescription = checkData.description();
        if (legacy != null) {
            defaultDecay = configuration.getDoubleElse(legacy + ".decay", defaultDecay);
            defaultSetback = configuration.getDoubleElse(legacy + ".setbackvl", defaultSetback);
            defaultDisplay = configuration.getStringElse(legacy + ".displayname", defaultDisplay);
            defaultDescription = configuration.getStringElse(legacy + ".description", defaultDescription);
        }
        decay = (float) configuration.getDoubleElse(getConfigName() + ".decay", defaultDecay);
        setbackVL = (float) configuration.getDoubleElse(getConfigName() + ".setbackvl", defaultSetback);
        displayName = configuration.getStringElse(getConfigName() + ".displayname", defaultDisplay);
        description = configuration.getStringElse(getConfigName() + ".description", defaultDescription);

        if (setbackVL == -1) setbackVL = Float.POSITIVE_INFINITY;
        super.reload(configuration);
    }

    public boolean alert(String verbose) {
        return alert(constant(verbose));
    }

    public boolean alert(@NotNull Supplier<String> verbose) {
        return player.punishmentManager.handleAlert(player, memoize(Objects.requireNonNull(verbose, "verbose")), this);
    }

    public boolean setbackIfAboveSetbackVL() {
        if (shouldSetback()) {
            return player.getSetbackTeleportUtil().executeViolationSetback();
        }
        return false;
    }

    public boolean shouldSetback() {
        return !noSetbackPermission && violations > setbackVL;
    }

    public boolean executeViolationSetback() {
        return !noSetbackPermission && player.getSetbackTeleportUtil().executeViolationSetback();
    }

    public String formatOffset(double offset) {
        return offset > 0.001 ? String.format("%.5f", offset) : String.format("%.2E", offset);
    }

    private static @NotNull Supplier<String> constant(String verbose) {
        String value = verbose == null ? "" : verbose;
        return () -> value;
    }

    private static @NotNull Supplier<String> memoize(@NotNull Supplier<String> supplier) {
        return new Supplier<>() {
            private String value;
            private boolean computed;

            @Override
            public synchronized String get() {
                if (!computed) {
                    try {
                        value = supplier.get();
                        if (value == null) value = "";
                    } catch (RuntimeException ignored) {
                        value = "";
                    }
                    computed = true;
                }
                return value;
            }
        };
    }

    private record BinaryVerbose(byte @NotNull [] data, @NotNull Supplier<String> rendered) {}
}
