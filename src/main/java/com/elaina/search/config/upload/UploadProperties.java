package com.elaina.search.config.upload;

import java.util.ArrayList;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

/**
 * 分片上传配置，目录、大小限制和公开访问前缀统一在这里维护。
 *
 * @author elaina
 */
@Data
@ConfigurationProperties(prefix = "nexus.upload")
public class UploadProperties {

    private String dir = "./uploads";

    private String publicPrefix = "/api/files";

    private long maxFileSize = 200L * 1024 * 1024;

    private long maxChunkSize = 5L * 1024 * 1024;

    private int maxChunks = 10_000;

    private List<String> allowedExtensions = new ArrayList<>(List.of(
            "jpg", "jpeg", "png", "webp", "gif", "avif",
            "mp4", "webm", "ogg", "mp3", "wav", "m4a"));
}
