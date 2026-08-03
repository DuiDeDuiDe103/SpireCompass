package com.spire.copilot.knowledge.storage;

import com.spire.copilot.config.StorageProperties;
import com.spire.copilot.web.ClientRequestException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Controlled local directory storage. Only server-generated names are used;
 * caller-supplied filenames never become paths.
 */
@Component
public class LocalFileStorage {

    private final Path uploadRoot;

    public LocalFileStorage(StorageProperties properties) {
        this.uploadRoot = Path.of(properties.getUploadDir()).toAbsolutePath().normalize();
    }

    /** Stores content under a server-generated name; returns the relative key. */
    public String store(String extension, byte[] content) {
        String relative = UUID.randomUUID().toString().replace("-", "") + "." + extension;
        Path target = safeResolve(relative);
        try {
            Files.createDirectories(uploadRoot);
            Files.write(target, content);
        } catch (IOException e) {
            throw new UncheckedIOException("文件保存失败", e);
        }
        return relative;
    }

    public byte[] read(String relativeKey) {
        try {
            return Files.readAllBytes(safeResolve(relativeKey));
        } catch (IOException e) {
            throw new UncheckedIOException("文件读取失败", e);
        }
    }

    public void delete(String relativeKey) {
        try {
            Files.deleteIfExists(safeResolve(relativeKey));
        } catch (IOException e) {
            throw new UncheckedIOException("文件删除失败", e);
        }
    }

    public Path uploadRoot() {
        return uploadRoot;
    }

    private Path safeResolve(String relativeKey) {
        Path resolved = uploadRoot.resolve(relativeKey).normalize();
        if (!resolved.startsWith(uploadRoot)) {
            throw new ClientRequestException("非法存储路径");
        }
        return resolved;
    }
}
