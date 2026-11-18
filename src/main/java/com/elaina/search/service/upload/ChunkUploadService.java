package com.elaina.search.service.upload;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import com.elaina.search.common.ErrorCode;
import com.elaina.search.config.upload.UploadProperties;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.model.dto.upload.UploadInitRequest;
import com.elaina.search.model.vo.upload.UploadSessionVO;
import com.elaina.search.utils.text.JsonUtils;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/**
 * 本地磁盘分片上传服务，支持按分片查询和续传。
 *
 * @author elaina
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class ChunkUploadService {

    private static final DateTimeFormatter DIR_FORMAT = DateTimeFormatter.ofPattern("yyyy/MM");

    private final UploadProperties properties;

    private Path root;

    private Path temporaryRoot;

    private Path mediaRoot;

    @PostConstruct
    public void init() {
        try {
            root = Path.of(properties.getDir()).toAbsolutePath().normalize();
            temporaryRoot = root.resolve("tmp");
            mediaRoot = root.resolve("media");
            Files.createDirectories(temporaryRoot);
            Files.createDirectories(mediaRoot);
        } catch (IOException e) {
            throw new IllegalStateException("无法创建上传目录", e);
        }
    }

    public UploadSessionVO init(UploadInitRequest request, long userId) {
        String extension = extension(request.getFileName());
        ThrowUtils.throwIf(!properties.getAllowedExtensions().contains(extension),
                ErrorCode.PARAMS_ERROR, "不支持的文件类型");
        ThrowUtils.throwIf(request.getFileSize() > properties.getMaxFileSize(),
                ErrorCode.PARAMS_ERROR, "文件过大");
        ThrowUtils.throwIf(request.getChunkSize() > properties.getMaxChunkSize(),
                ErrorCode.PARAMS_ERROR, "分片过大");
        ThrowUtils.throwIf(request.getTotalChunks() > properties.getMaxChunks(),
                ErrorCode.PARAMS_ERROR, "分片数量过多");
        long expectedChunks = (request.getFileSize() + request.getChunkSize() - 1)
                / request.getChunkSize();
        ThrowUtils.throwIf(expectedChunks != request.getTotalChunks(),
                ErrorCode.PARAMS_ERROR, "分片数量与文件大小不匹配");

        String uploadId = UUID.randomUUID().toString();
        Path directory = sessionDirectory(uploadId);
        UploadMeta meta = new UploadMeta(uploadId, userId, request.getFileName(),
                request.getFileSize(), request.getContentType(), request.getChunkSize(),
                request.getTotalChunks(), request.getSha256());
        try {
            Files.createDirectories(directory);
            Files.writeString(directory.resolve("meta.json"), JsonUtils.toJson(meta),
                    StandardCharsets.UTF_8);
        } catch (IOException e) {
            deleteQuietly(directory);
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "创建上传会话失败");
        }
        return toStatus(meta, List.of(), false, "");
    }

    public UploadSessionVO uploadChunk(String uploadId, int index, MultipartFile file, long userId) {
        UploadMeta meta = requireMeta(uploadId, userId);
        ThrowUtils.throwIf(index < 0 || index >= meta.totalChunks(),
                ErrorCode.PARAMS_ERROR, "分片下标不合法");
        ThrowUtils.throwIf(file == null || file.isEmpty(), ErrorCode.PARAMS_ERROR, "分片文件为空");
        ThrowUtils.throwIf(file.getSize() > properties.getMaxChunkSize(),
                ErrorCode.PARAMS_ERROR, "分片过大");
        Path target = sessionDirectory(uploadId).resolve(index + ".part");
        try (InputStream input = file.getInputStream()) {
            Files.copy(input, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "分片写入失败");
        }
        return toStatus(meta, uploadedChunks(uploadId), false, "");
    }

    public UploadSessionVO status(String uploadId, long userId) {
        UploadMeta meta = requireMeta(uploadId, userId);
        return toStatus(meta, uploadedChunks(uploadId), false, "");
    }

    public UploadSessionVO complete(String uploadId, long userId) {
        UploadMeta meta = requireMeta(uploadId, userId);
        Path directory = sessionDirectory(uploadId);
        List<Integer> uploaded = uploadedChunks(uploadId);
        ThrowUtils.throwIf(uploaded.size() != meta.totalChunks(),
                ErrorCode.PARAMS_ERROR, "分片尚未上传完整");

        String extension = extension(meta.fileName());
        LocalDate now = LocalDate.now();
        String relativeDir = DIR_FORMAT.format(now);
        String finalName = UUID.randomUUID().toString().replace("-", "") + "." + extension;
        Path finalDirectory = mediaRoot.resolve(relativeDir);
        Path merged = directory.resolve("merged");
        Path target = finalDirectory.resolve(finalName);
        try {
            Files.createDirectories(finalDirectory);
            merge(meta, directory, merged);
            if (meta.sha256() != null && !meta.sha256().isBlank()) {
                ThrowUtils.throwIf(!meta.sha256().equalsIgnoreCase(sha256(merged)),
                        ErrorCode.PARAMS_ERROR, "文件校验失败");
            }
            Files.move(merged, target, StandardCopyOption.REPLACE_EXISTING);
            deleteQuietly(directory);
        } catch (IOException e) {
            deleteQuietly(merged);
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "文件合并失败");
        }
        String url = trimSlash(properties.getPublicPrefix()) + "/" + relativeDir + "/" + finalName;
        log.info("upload completed, uploadId={}, userId={}, size={}", uploadId, userId,
                meta.fileSize());
        return toStatus(meta, uploaded, true, url);
    }

    public void cancel(String uploadId, long userId) {
        requireMeta(uploadId, userId);
        deleteQuietly(sessionDirectory(uploadId));
    }

    @Scheduled(cron = "0 0 3 * * ?")
    public void cleanupExpiredSessions() {
        Instant cutoff = Instant.now().minus(24, ChronoUnit.HOURS);
        try (var paths = Files.list(temporaryRoot)) {
            paths.filter(Files::isDirectory).forEach(directory -> {
                try {
                    Path meta = directory.resolve("meta.json");
                    Instant lastModified = Files.getLastModifiedTime(
                            Files.exists(meta) ? meta : directory).toInstant();
                    if (lastModified.isBefore(cutoff)) {
                        deleteQuietly(directory);
                    }
                } catch (IOException e) {
                    log.debug("check expired upload failed, path={}", directory);
                }
            });
        } catch (IOException e) {
            log.warn("cleanup expired uploads failed, reason={}", e.getMessage());
        }
    }

    private void merge(UploadMeta meta, Path directory, Path merged) throws IOException {
        long written = 0;
        try (OutputStream output = new BufferedOutputStream(Files.newOutputStream(merged,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING))) {
            for (int i = 0; i < meta.totalChunks(); i++) {
                Path part = directory.resolve(i + ".part");
                if (!Files.exists(part)) {
                    throw new BusinessException(ErrorCode.PARAMS_ERROR, "分片缺失");
                }
                try (InputStream input = new BufferedInputStream(Files.newInputStream(part))) {
                    byte[] buffer = new byte[8192];
                    int read;
                    while ((read = input.read(buffer)) >= 0) {
                        output.write(buffer, 0, read);
                        written += read;
                    }
                }
            }
        }
        if (written != meta.fileSize()) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "文件大小与声明不一致");
        }
    }

    private UploadMeta requireMeta(String uploadId, long userId) {
        Path directory = sessionDirectory(uploadId);
        Path metaFile = directory.resolve("meta.json");
        ThrowUtils.throwIf(!Files.isRegularFile(metaFile), ErrorCode.PARAMS_ERROR,
                "上传会话不存在或已过期");
        try {
            UploadMeta meta = JsonUtils.fromJson(Files.readString(metaFile, StandardCharsets.UTF_8),
                    UploadMeta.class);
            ThrowUtils.throwIf(meta == null || meta.userId() != userId,
                    ErrorCode.NO_AUTH_ERROR, "无权访问该上传会话");
            return meta;
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "读取上传会话失败");
        }
    }

    private List<Integer> uploadedChunks(String uploadId) {
        Path directory = sessionDirectory(uploadId);
        List<Integer> indexes = new ArrayList<>();
        try (var paths = Files.list(directory)) {
            paths.filter(path -> path.getFileName().toString().endsWith(".part"))
                    .forEach(path -> {
                        String name = path.getFileName().toString();
                        try {
                            indexes.add(Integer.parseInt(name.substring(0, name.length() - 5)));
                        } catch (NumberFormatException ignored) {
                            // 忽略非法临时文件。
                        }
                    });
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "读取分片状态失败");
        }
        indexes.sort(Integer::compareTo);
        return indexes;
    }

    private UploadSessionVO toStatus(UploadMeta meta, List<Integer> uploaded, boolean complete,
                                     String url) {
        return new UploadSessionVO(meta.uploadId(), meta.fileName(), meta.fileSize(),
                meta.chunkSize(), meta.totalChunks(), uploaded, complete, url);
    }

    private Path sessionDirectory(String uploadId) {
        try {
            UUID.fromString(uploadId);
        } catch (RuntimeException e) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "上传会话 id 不合法");
        }
        Path directory = temporaryRoot.resolve(uploadId).normalize();
        ThrowUtils.throwIf(!directory.startsWith(temporaryRoot), ErrorCode.PARAMS_ERROR,
                "上传路径不合法");
        return directory;
    }

    private String extension(String fileName) {
        if (fileName == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "文件名不能为空");
        }
        int dot = fileName.lastIndexOf('.');
        if (dot <= 0 || dot == fileName.length() - 1) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "文件缺少扩展名");
        }
        return fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private String trimSlash(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    private String sha256(Path file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream input = new BufferedInputStream(Files.newInputStream(file))) {
                byte[] buffer = new byte[8192];
                int read;
                while ((read = input.read(buffer)) >= 0) {
                    digest.update(buffer, 0, read);
                }
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    private void deleteQuietly(Path path) {
        if (path == null || !Files.exists(path)) {
            return;
        }
        try (var paths = Files.walk(path)) {
            paths.sorted((a, b) -> b.getNameCount() - a.getNameCount()).forEach(item -> {
                try {
                    Files.deleteIfExists(item);
                } catch (IOException ignored) {
                    log.debug("cleanup upload path failed, path={}", item);
                }
            });
        } catch (IOException e) {
            log.debug("cleanup upload directory failed, path={}", path);
        }
    }

    /**
     * 上传会话元数据。
     */
    public record UploadMeta(String uploadId, long userId, String fileName, long fileSize,
                             String contentType, long chunkSize, int totalChunks, String sha256) {
    }
}
