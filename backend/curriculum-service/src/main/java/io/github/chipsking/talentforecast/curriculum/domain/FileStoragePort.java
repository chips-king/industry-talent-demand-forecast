package io.github.chipsking.talentforecast.curriculum.domain;

import java.io.InputStream;
import java.nio.file.Path;

/**
 * 教学资料与实践资源本地持久化端口（一期本地目录，后续可平滑替换对象存储）。
 */
public interface FileStoragePort {

    String store(String directory, String originalFilename, byte[] content);

    byte[] readBytes(String relativePath);

    InputStream openStream(String relativePath);

    Path resolveReadablePath(String relativePath);
}
