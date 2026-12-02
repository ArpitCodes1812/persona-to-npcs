package dev.livingvillagers.paper;

import dev.livingvillagers.core.FamilyCodec;
import dev.livingvillagers.core.FamilyGraph;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.logging.Logger;

/**
 * The family registry file, kept inside the main world folder
 * ({@code world/livingvillagers/family.json}) so it travels with the world.
 */
final class FamilyStore {
    private final Path file;
    private final Logger log;
    private final Object writeLock = new Object();

    FamilyStore(Path worldFolder, Logger log) {
        this.file = worldFolder.resolve("livingvillagers").resolve("family.json");
        this.log = log;
    }

    Path file() {
        return file;
    }

    FamilyGraph load() {
        if (!Files.exists(file)) return new FamilyGraph();
        try {
            return FamilyCodec.read(Files.readString(file, StandardCharsets.UTF_8));
        } catch (Exception e) {
            // Never crash the server: keep the broken file aside and rebuild from villagers' own data.
            log.warning("Could not read " + file + " (" + e + "); rebuilding from villager data.");
            try {
                Files.move(file, file.resolveSibling("family.broken-" + System.currentTimeMillis() + ".json"));
            } catch (IOException ignored) { }
            return new FamilyGraph();
        }
    }

    /** Write a JSON snapshot (taken on the main thread). Safe to call from any thread. */
    void write(String json) {
        synchronized (writeLock) {
            try {
                Files.createDirectories(file.getParent());
                Path tmp = file.resolveSibling("family.json.tmp");
                Files.writeString(tmp, json, StandardCharsets.UTF_8);
                try {
                    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException e) {
                log.warning("Could not save " + file + ": " + e);
            }
        }
    }
}
