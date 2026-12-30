package ac.grim.grimac.checks;

import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/** Keep 2.3.75 configuration, permissions and punishment selectors on the same checks after Grim's renames. */
public final class LegacyCheckNames {
    private LegacyCheckNames() {}

    private static final Map<String, String> LEGACY = Map.ofEntries(
            Map.entry("ElytraAlreadyGliding", "ElytraA"),
            Map.entry("ElytraInput", "ElytraB"),
            Map.entry("ElytraFrequency", "ElytraC"),
            Map.entry("MissingElytra", "ElytraD"),
            Map.entry("FlyingElytra", "ElytraE"),
            Map.entry("GroundElytra", "ElytraF"),
            Map.entry("LevitationElytra", "ElytraG"),
            Map.entry("VehicleElytra", "ElytraH"),
            Map.entry("WaterElytra", "ElytraI"),
            Map.entry("MultiInteractTarget", "MultiInteractA"),
            Map.entry("MultiInteractCursor", "MultiInteractB"),
            Map.entry("HungerSprint", "SprintA"),
            Map.entry("SneakSprint", "SprintB"),
            Map.entry("ItemUseSprint", "SprintC"),
            Map.entry("BlindSprint", "SprintD"),
            Map.entry("WallSprint", "SprintE"),
            Map.entry("GlidingSprint", "SprintF"),
            Map.entry("WaterSprint", "SprintG")
    );

    private static final Map<String, String> SELECTORS = LEGACY.entrySet().stream().collect(Collectors.toUnmodifiableMap(
            entry -> entry.getValue().toLowerCase(Locale.ROOT), entry -> entry.getKey().toLowerCase(Locale.ROOT)));

    public static @Nullable String previousName(String current) {
        return LEGACY.get(current);
    }

    // Resolve exact old names before substring matching. For example, ElytraF meant GroundElytra,
    // but as a substring it would now incorrectly match ElytraFrequency.
    public static String resolveSelector(String lowerCaseSelector) {
        return SELECTORS.getOrDefault(lowerCaseSelector, lowerCaseSelector);
    }
}
