package com.lifeloop.document;

import com.lifeloop.config.DocumentProperties;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Manages encrypted document blobs strictly inside private storage outside any public web root.
 * Enforces canonical path normalization to prevent path traversal attacks.
 */
@Service
public class DocumentStorageService {

    private final Path storageRoot;

    public DocumentStorageService(DocumentProperties properties) {
        this.storageRoot = Path.of(properties.getStorageRoot()).toAbsolutePath().normalize();
    }

    public String writeEncrypted(Long userId, byte[] encryptedBytes) throws IOException {
        if (userId == null || userId <= 0) {
            throw new SecurityException("Invalid owner identifier.");
        }
        String relativePath = userId + "/" + UUID.randomUUID() + ".enc";
        Path target = resolveSafe(relativePath);
        Files.createDirectories(target.getParent());

        Path tempFile = target.resolveSibling(target.getFileName().toString() + ".tmp");
        try {
            Files.write(tempFile, encryptedBytes);
            Files.move(tempFile, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            // Fallback for filesystems that reject ATOMIC_MOVE across mounts
            try {
                if (Files.exists(tempFile)) {
                    Files.move(tempFile, target, StandardCopyOption.REPLACE_EXISTING);
                } else {
                    throw e;
                }
            } catch (IOException ex) {
                Files.deleteIfExists(tempFile);
                throw ex;
            }
        }
        return relativePath;
    }

    public byte[] readEncrypted(String relativePath) throws IOException {
        Path target = resolveSafe(relativePath);
        return Files.readAllBytes(target);
    }

    public void deleteQuietly(String relativePath) {
        if (relativePath == null || relativePath.isBlank()) return;
        try {
            Path target = resolveSafe(relativePath);
            Files.deleteIfExists(target);
        } catch (Exception ignored) {
            // Caller handles audit/cleanup state without crashing
        }
    }

    public Path resolveSafe(String relativePath) {
        if (relativePath == null || relativePath.isBlank()
                || relativePath.contains("..")
                || relativePath.startsWith("/")
                || relativePath.startsWith("\\")
                || relativePath.contains(":")) {
            throw new SecurityException("Invalid storage path.");
        }
        Path resolved = storageRoot.resolve(relativePath).normalize();
        if (!resolved.startsWith(storageRoot)) {
            throw new SecurityException("Path traversal detected.");
        }
        return resolved;
    }

    public Path getStorageRoot() {
        return storageRoot;
    }
}
