package io.github.chipsking.talentforecast.data.domain;

import java.io.InputStream;
import java.nio.file.Path;

/**
 * 文件持久化端口（一期实现为可配置本地目录，后续可平滑替换 MinIO/OSS）。
 */
public interface FileStoragePort {

    String store(String directory, String originalFilename, byte[] content);

    byte[] readBytes(String relativePath);

    InputStream openStream(String relativePath);

    Path resolveReadablePath(String relativePath);
}
