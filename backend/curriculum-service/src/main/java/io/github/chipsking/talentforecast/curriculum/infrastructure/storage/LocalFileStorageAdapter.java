package io.github.chipsking.talentforecast.curriculum.infrastructure.storage;

import io.github.chipsking.talentforecast.curriculum.domain.ApiException;
import io.github.chipsking.talentforecast.curriculum.domain.FileStoragePort;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

@Component
public class LocalFileStorageAdapter implements FileStoragePort {

    private final Path rootDir;

    public LocalFileStorageAdapter(@Value("${app.storage.local-root:./storage}") String localRoot) {
        this.rootDir = Path.of(localRoot).toAbsolutePath().normalize();
    }

    @Override
    public String store(String directory, String originalFilename, byte[] content) {
        String safeDir = sanitizeRelativeSegmentPath(directory);
        String safeName = sanitizeFilename(originalFilename);
        String rel = (safeDir.isEmpty() ? "" : safeDir + "/") + UUID.randomUUID() + "_" + safeName;
        Path target = resolveSafe(rel);
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, content);
            return rootDir.relativize(target).toString().replace('\\', '/');
        } catch (IOException ex) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "FILE_STORAGE_ERROR", "写入本地文件失败", ex);
        }
    }

    @Override
    public byte[] readBytes(String relativePath) {
        Path target = resolveReadablePath(relativePath);
        try {
            return Files.readAllBytes(target);
        } catch (IOException ex) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "FILE_STORAGE_ERROR", "读取本地文件失败", ex);
        }
    }

    @Override
    public InputStream openStream(String relativePath) {
        Path target = resolveReadablePath(relativePath);
        try {
            return Files.newInputStream(target);
        } catch (IOException ex) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "FILE_STORAGE_ERROR", "打开本地文件流失败", ex);
        }
    }

    @Override
    public Path resolveReadablePath(String relativePath) {
        Path target = resolveSafe(relativePath);
        if (!Files.exists(target) || !Files.isRegularFile(target)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "FILE_NOT_FOUND", "指定文件不存在: " + relativePath);
        }
        return target;
    }

    private Path resolveSafe(String relativePath) {
        if (relativePath == null || relativePath.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_STORAGE_PATH", "文件路径不能为空");
        }
        Path candidate = rootDir.resolve(relativePath).normalize();
        if (!candidate.startsWith(rootDir) || candidate.equals(rootDir)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_STORAGE_PATH", "非法文件路径");
        }
        return candidate;
    }

    private static String sanitizeRelativeSegmentPath(String dir) {
        if (dir == null || dir.isBlank()) {
            return "";
        }
        String normalized = dir.replace('\\', '/').trim();
        if (normalized.contains("..") || normalized.startsWith("/")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_STORAGE_PATH", "非法存储目录");
        }
        return normalized.replaceAll("[^a-zA-Z0-9_/-]", "_");
    }

    private static String sanitizeFilename(String name) {
        if (name == null || name.isBlank()) {
            return "resource.bin";
        }
        String base = Path.of(name).getFileName().toString();
        String cleaned = base.replaceAll("[^a-zA-Z0-9._-]", "_");
        return cleaned.isBlank() ? "resource.bin" : cleaned;
    }
}
