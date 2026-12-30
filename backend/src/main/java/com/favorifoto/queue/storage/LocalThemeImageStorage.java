package com.favorifoto.queue.storage;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/** Development fallback used when R2 is not configured: files on disk, served by MediaController. */
public class LocalThemeImageStorage implements ThemeImageStorage {
    public static final String URL_PREFIX = "/api/public/media/";

    private final Path root;

    public LocalThemeImageStorage(Path root) {
        this.root = root.toAbsolutePath().normalize();
    }

    @Override
    public void put(String key, byte[] data, String contentType) {
        Path target = resolve(key).orElseThrow(() -> new IllegalArgumentException("Invalid image key"));
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, data);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void delete(String key) {
        resolve(key).ifPresent(p -> {
            try {
                Files.deleteIfExists(p);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
    }

    @Override
    public String publicUrl(String key) {
        return URL_PREFIX + key;
    }

    public Optional<byte[]> read(String key) {
        return resolve(key).filter(Files::isRegularFile).map(p -> {
            try {
                return Files.readAllBytes(p);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
    }

    /** Rejects keys that would escape the storage folder. */
    private Optional<Path> resolve(String key) {
        Path p = root.resolve(key).normalize();
        return p.startsWith(root) && !p.equals(root) ? Optional.of(p) : Optional.empty();
    }
}
