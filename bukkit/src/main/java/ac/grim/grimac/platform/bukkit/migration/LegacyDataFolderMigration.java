package ac.grim.grimac.platform.bukkit.migration;

import java.io.File;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Moves the data folder of the pre-rename build ({@code plugins/GrimAC}) to the AntiCheat data
 * folder ({@code plugins/AntiCheat}) on the first start after the upgrade. Runs before the plugin
 * loads any config or datastore, so every component sees the migrated folder.
 */
public final class LegacyDataFolderMigration {

    public static final String LEGACY_FOLDER_NAME = "GrimAC";
    public static final String STAGING_FOLDER_NAME = ".AntiCheat-migration-staging";

    private LegacyDataFolderMigration() {
    }

    @FunctionalInterface
    interface TreeCopier {
        void copy(Path source, Path destination) throws IOException;
    }

    public static void migrateIfNeeded(File dataFolder, Logger logger) {
        Path target = dataFolder.toPath().toAbsolutePath().normalize();
        Path pluginsDir = target.getParent();
        if (pluginsDir == null) {
            return;
        }
        Path legacy = pluginsDir.resolve(LEGACY_FOLDER_NAME);
        if (Files.exists(target)) {
            if (Files.exists(legacy)) {
                logger.info("Both plugins/AntiCheat and plugins/GrimAC exist; using plugins/AntiCheat and leaving plugins/GrimAC untouched");
            }
            return;
        }
        if (!Files.isDirectory(legacy)) {
            return;
        }

        Path staging = pluginsDir.resolve(STAGING_FOLDER_NAME);
        try {
            deleteTree(staging);
            if (!tryAtomicMove(legacy, target)) {
                copyThenSwap(legacy, staging, target, logger, LegacyDataFolderMigration::copyTree);
            }
            logger.info("migrated plugins/GrimAC to plugins/AntiCheat");
        } catch (IOException | RuntimeException e) {
            logger.log(Level.SEVERE, "Failed to migrate plugins/GrimAC to plugins/AntiCheat; data remains in plugins/GrimAC", e);
        }
    }

    /**
     * Single rename inside the plugins directory: atomic and free on every filesystem that allows
     * it. Returns false when the rename is not possible, in which case the caller falls back to
     * copying through a staging directory.
     */
    private static boolean tryAtomicMove(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
            return true;
        } catch (AtomicMoveNotSupportedException e) {
            return false;
        } catch (IOException e) {
            // A failed rename must leave exactly one complete copy of the data.
            if (Files.exists(target) && !Files.exists(source)) {
                return true;
            }
            if (Files.exists(target)) {
                throw e;
            }
            return false;
        }
    }

    /**
     * Fallback when a rename is not possible: copy the whole tree into a staging folder, swap the
     * staging folder into place, and only then delete the legacy folder. A failed copy never touches
     * the legacy data and never leaves a half-written target behind.
     */
    static void copyThenSwap(Path legacy, Path staging, Path target, Logger logger, TreeCopier copier) throws IOException {
        try {
            copier.copy(legacy, staging);
            try {
                Files.move(staging, target, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(staging, target);
            }
        } catch (IOException | RuntimeException e) {
            try {
                deleteTree(staging);
            } catch (IOException cleanupFailure) {
                e.addSuppressed(cleanupFailure);
            }
            throw e;
        }
        try {
            deleteTree(legacy);
        } catch (IOException e) {
            logger.warning("Copied plugins/GrimAC to plugins/AntiCheat but could not remove the old folder (" + e
                    + "); it is no longer used and can be deleted manually");
        }
    }

    static void copyTree(Path source, Path destination) throws IOException {
        Files.walkFileTree(source, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                Files.createDirectories(destination.resolve(source.relativize(dir)));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.copy(file, destination.resolve(source.relativize(file)),
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    static void deleteTree(Path root) throws IOException {
        if (!Files.exists(root)) {
            return;
        }
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                if (exc != null) {
                    throw exc;
                }
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
