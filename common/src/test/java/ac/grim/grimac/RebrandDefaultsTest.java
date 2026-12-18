package ac.grim.grimac;

import ac.grim.grimac.manager.config.BaseConfigManager;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.InputStream;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class RebrandDefaultsTest {

    private static final List<String> MESSAGE_LOCALES = List.of(
            "de", "en", "es", "fr", "it", "ja", "nl", "pt", "ru", "tr", "zh");

    @Test
    void everyBundledLocaleDefaultsToTheAntiCheatPrefix() {
        for (String locale : MESSAGE_LOCALES) {
            Map<String, Object> messages = loadMessages(locale);
            assertEquals("&bAntiCheat &8\u00BB", messages.get("prefix"), "messages/" + locale + ".yml");
            assertFalse(String.valueOf(messages.get("prefix")).contains("&bGrim"), "messages/" + locale + ".yml");
        }
    }

    @Test
    void prefixFallbackUsedWithoutAConfiguredValueIsAntiCheat() {
        assertEquals("&bAntiCheat &8\u00BB", new BaseConfigManager().getPrefix());
    }

    private Map<String, Object> loadMessages(String locale) {
        String resource = "messages/" + locale + ".yml";
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(resource)) {
            assertNotNull(in, resource);
            return new Yaml().load(in);
        } catch (Exception e) {
            throw new AssertionError("Cannot read " + resource, e);
        }
    }
}