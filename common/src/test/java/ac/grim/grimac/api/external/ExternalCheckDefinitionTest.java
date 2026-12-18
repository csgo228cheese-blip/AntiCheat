package ac.grim.grimac.api.external;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ExternalCheckDefinitionTest {
    @Test
    void ofUsesDocumentedDefaults() {
        ExternalCheckDefinition definition = ExternalCheckDefinition.of(
                "antibaritone.detect", "AntiBaritone", "Baritone automation detected");

        assertEquals("antibaritone.detect", definition.id());
        assertEquals("AntiBaritone", definition.name());
        assertEquals("Baritone automation detected", definition.description());
        assertEquals("AntiBaritone", definition.configName());
        assertEquals("", definition.alternativeName());
        assertEquals(0.0, definition.setback());
        assertEquals(0.0, definition.decay());
        assertFalse(definition.experimental());
    }

    @Test
    void builderOverridesDefaults() {
        ExternalCheckDefinition definition = ExternalCheckDefinition.builder(
                        "antibaritone.detect", "AntiBaritone", "desc")
                .configName("AntiBaritoneConfig")
                .alternativeName("AntiBaritoneAlias")
                .setback(15.0)
                .decay(0.25)
                .experimental(true)
                .build();

        assertEquals("AntiBaritoneConfig", definition.configName());
        assertEquals("AntiBaritoneAlias", definition.alternativeName());
        assertEquals(15.0, definition.setback());
        assertEquals(0.25, definition.decay());
        assertTrue(definition.experimental());
    }

    @Test
    void stringsAreTrimmed() {
        ExternalCheckDefinition definition = ExternalCheckDefinition.of(
                "  antibaritone.detect  ", "  AntiBaritone  ", "  desc  ");

        assertEquals("antibaritone.detect", definition.id());
        assertEquals("AntiBaritone", definition.name());
        assertEquals("desc", definition.description());
        assertEquals("AntiBaritone", definition.configName());
    }

    @Test
    void nullDescriptionBecomesEmpty() {
        ExternalCheckDefinition definition = ExternalCheckDefinition.of("id.check", "Name", null);
        assertEquals("", definition.description());
    }

    @Test
    void invalidIdsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> ExternalCheckDefinition.of("", "Name", "d"));
        assertThrows(IllegalArgumentException.class, () -> ExternalCheckDefinition.of("Bad Id", "Name", "d"));
        assertThrows(IllegalArgumentException.class, () -> ExternalCheckDefinition.of("Bad/Id", "Name", "d"));
        assertThrows(IllegalArgumentException.class, () -> ExternalCheckDefinition.of("x".repeat(65), "Name", "d"));
    }

    @Test
    void invalidNamesAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> ExternalCheckDefinition.of("id.check", " ", "d"));
        assertThrows(IllegalArgumentException.class, () -> ExternalCheckDefinition.of("id.check", "x".repeat(65), "d"));
        assertThrows(IllegalArgumentException.class, () -> ExternalCheckDefinition.of("id.check", "bad\nname", "d"));
    }

    @Test
    void oversizedDescriptionIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> ExternalCheckDefinition.of("id.check", "Name", "x".repeat(257)));
    }

    @Test
    void invalidConfigNameIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> ExternalCheckDefinition.builder("id.check", "Name", "d")
                .configName("bad name").build());
    }

    @Test
    void invalidNumbersAreRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> ExternalCheckDefinition.builder("id.check", "Name", "d").setback(-1).build());
        assertThrows(IllegalArgumentException.class,
                () -> ExternalCheckDefinition.builder("id.check", "Name", "d").decay(Double.NaN).build());
        assertThrows(IllegalArgumentException.class,
                () -> ExternalCheckDefinition.builder("id.check", "Name", "d").setback(1001).build());
    }

    @Test
    void definitionsWithSameValuesAreEqual() {
        ExternalCheckDefinition first = ExternalCheckDefinition.of("id.check", "Name", "desc");
        ExternalCheckDefinition second = ExternalCheckDefinition.of("id.check", "Name", "desc");
        assertEquals(first, second);
        assertEquals(first.hashCode(), second.hashCode());
    }
}