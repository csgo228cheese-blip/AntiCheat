package ac.grim.grimac.platform.bukkit.migration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LegacyDataFolderMigrationTest {

    private static final byte[] HISTORY_BYTES = {0x53, 0x51, 0x4C, 0x69, 0x74, 0x65, 0x00, 0x01};

    @TempDir
    Path tempDir;

    private final List<LogRecord> logRecords = new ArrayList<>();
    private Logger logger;
    private Path pluginsDir;

    @BeforeEach
    void captureLogs() {
        pluginsDir = tempDir.resolve("plugins");
        logger = Logger.getAnonymousLogger();
        logger.setUseParentHandlers(false);
        logger.addHandler(new Handler() {
            @Override
            public void publish(LogRecord record) {
                logRecords.add(record);
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        });
    }

    @Test
    void migratesLegacyFolderAndRemovesOldOne() throws IOException {
        Path legacy = createLegacyFolder();

        LegacyDataFolderMigration.migrateIfNeeded(pluginsDir.resolve("AntiCheat").toFile(), logger);

        Path target = pluginsDir.resolve("AntiCheat");
        assertFalse(Files.exists(legacy), "plugins/GrimAC must be gone after a successful migration");
        assertEquals("check-for-updates: true\n", Files.readString(target.resolve("config.yml")));
        assertArrayEquals(HISTORY_BYTES, Files.readAllBytes(target.resolve("data/history.v1.db")));
        assertEquals("db: sqlite\n", Files.readString(target.resolve("dbs/sqlite.yml")));
        assertTrue(Files.isDirectory(target.resolve("data")));
        assertTrue(Files.isDirectory(target.resolve("dbs")));
        assertFalse(Files.exists(pluginsDir.resolve(LegacyDataFolderMigration.STAGING_FOLDER_NAME)));
        assertTrue(hasLog(Level.INFO, "migrated plugins/GrimAC to plugins/AntiCheat"));
        assertFalse(hasLog(Level.WARNING, "plugins/GrimAC"));
        assertFalse(hasLog(Level.SEVERE, "plugins/GrimAC"));
    }

    @Test
    void migratesAnEmptyLegacyFolder() throws IOException {
        Path legacy = pluginsDir.resolve(LegacyDataFolderMigration.LEGACY_FOLDER_NAME);
        Files.createDirectories(legacy);

        LegacyDataFolderMigration.migrateIfNeeded(pluginsDir.resolve("AntiCheat").toFile(), logger);

        assertTrue(Files.isDirectory(pluginsDir.resolve("AntiCheat")));
        assertFalse(Files.exists(legacy));
        assertTrue(hasLog(Level.INFO, "migrated plugins/GrimAC to plugins/AntiCheat"));
    }

    @Test
    void leavesBothFoldersAloneWhenAntiCheatAlreadyExists() throws IOException {
        createLegacyFolder();
        Path target = pluginsDir.resolve("AntiCheat");
        Files.createDirectories(target);
        Files.writeString(target.resolve("config.yml"), "check-for-updates: false\n", StandardCharsets.UTF_8);

        LegacyDataFolderMigration.migrateIfNeeded(target.toFile(), logger);

        assertEquals("check-for-updates: false\n", Files.readString(target.resolve("config.yml")));
        assertFalse(Files.exists(target.resolve("data")), "existing AntiCheat data must not be altered");
        assertTrue(Files.isDirectory(pluginsDir.resolve("GrimAC")), "the legacy folder is left untouched");
        assertFalse(hasLog(Level.INFO, "migrated plugins/GrimAC to plugins/AntiCheat"));
        assertTrue(hasLog(Level.INFO, "Both plugins/AntiCheat and plugins/GrimAC exist"));
    }

    @Test
    void doesNothingWhenThereIsNoLegacyFolder() {
        LegacyDataFolderMigration.migrateIfNeeded(pluginsDir.resolve("AntiCheat").toFile(), logger);

        assertFalse(Files.exists(pluginsDir.resolve("AntiCheat")));
        assertFalse(Files.exists(pluginsDir.resolve(LegacyDataFolderMigration.STAGING_FOLDER_NAME)));
        assertTrue(logRecords.isEmpty());
    }

    @Test
    void isIdempotentAcrossRestarts() throws IOException {
        createLegacyFolder();

        LegacyDataFolderMigration.migrateIfNeeded(pluginsDir.resolve("AntiCheat").toFile(), logger);
        logRecords.clear();
        LegacyDataFolderMigration.migrateIfNeeded(pluginsDir.resolve("AntiCheat").toFile(), logger);

        assertFalse(hasLog(Level.INFO, "migrated plugins/GrimAC to plugins/AntiCheat"));
        assertTrue(logRecords.isEmpty(), "a second start must not log migration work");
        assertEquals("check-for-updates: true\n", Files.readString(pluginsDir.resolve("AntiCheat/config.yml")));
    }

    @Test
    void removesStaleStagingFolderBeforeMigrating() throws IOException {
        createLegacyFolder();
        Path staging = pluginsDir.resolve(LegacyDataFolderMigration.STAGING_FOLDER_NAME);
        Files.createDirectories(staging.resolve("data"));
        Files.writeString(staging.resolve("data/leftover.txt"), "stale");

        LegacyDataFolderMigration.migrateIfNeeded(pluginsDir.resolve("AntiCheat").toFile(), logger);

        assertFalse(Files.exists(staging));
        assertFalse(Files.exists(pluginsDir.resolve("AntiCheat/data/leftover.txt")));
        assertArrayEquals(HISTORY_BYTES, Files.readAllBytes(pluginsDir.resolve("AntiCheat/data/history.v1.db")));
    }

    @Test
    void failedCopyLeavesLegacyDataIntactAndRemovesPendingFiles() throws IOException {
        Path legacy = createLegacyFolder();
        Path target = pluginsDir.resolve("AntiCheat");
        Path staging = pluginsDir.resolve(LegacyDataFolderMigration.STAGING_FOLDER_NAME);

        IOException failure = assertThrows(IOException.class, () -> LegacyDataFolderMigration.copyThenSwap(
                legacy, staging, target, logger, (source, destination) -> {
                    Files.createDirectories(destination.resolve("data"));
                    Files.writeString(destination.resolve("data/history.v1.db"), "half written");
                    throw new IOException("disk full");
                }));

        assertEquals("disk full", failure.getMessage());
        assertFalse(Files.exists(target), "a partial copy must never appear as plugins/AntiCheat");
        assertFalse(Files.exists(staging));
        assertArrayEquals(HISTORY_BYTES, Files.readAllBytes(legacy.resolve("data/history.v1.db")));
        assertEquals("check-for-updates: true\n", Files.readString(legacy.resolve("config.yml")));
    }

    @Test
    void copyFallbackMovesDataThroughStagingAndDeletesLegacyFolder() throws IOException {
        Path legacy = createLegacyFolder();
        Path target = pluginsDir.resolve("AntiCheat");
        Path staging = pluginsDir.resolve(LegacyDataFolderMigration.STAGING_FOLDER_NAME);

        LegacyDataFolderMigration.copyThenSwap(legacy, staging, target, logger, LegacyDataFolderMigration::copyTree);

        assertFalse(Files.exists(legacy));
        assertFalse(Files.exists(staging));
        assertArrayEquals(HISTORY_BYTES, Files.readAllBytes(target.resolve("data/history.v1.db")));
        assertEquals("db: sqlite\n", Files.readString(target.resolve("dbs/sqlite.yml")));
        assertTrue(logRecords.isEmpty());
    }

    private Path createLegacyFolder() throws IOException {
        Path legacy = pluginsDir.resolve(LegacyDataFolderMigration.LEGACY_FOLDER_NAME);
        Files.createDirectories(legacy.resolve("data"));
        Files.createDirectories(legacy.resolve("dbs"));
        Files.writeString(legacy.resolve("config.yml"), "check-for-updates: true\n", StandardCharsets.UTF_8);
        Files.write(legacy.resolve("data/history.v1.db"), HISTORY_BYTES);
        Files.writeString(legacy.resolve("dbs/sqlite.yml"), "db: sqlite\n", StandardCharsets.UTF_8);
        return legacy;
    }

    private boolean hasLog(Level level, String messagePart) {
        return logRecords.stream()
                .anyMatch(record -> record.getLevel().equals(level) && record.getMessage().contains(messagePart));
    }
}