package com.elaina.search.service.upload;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import com.elaina.search.config.upload.UploadProperties;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.model.dto.upload.UploadInitRequest;
import com.elaina.search.model.vo.upload.UploadSessionVO;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

class ChunkUploadServiceTest {

    @TempDir
    Path tempDir;

    private UploadProperties properties;

    private ChunkUploadService service;

    @BeforeEach
    void setUp() {
        properties = new UploadProperties();
        properties.setDir(tempDir.toString());
        service = new ChunkUploadService(properties);
        service.init();
    }

    @Test
    void uploads_chunks_and_merges_file() throws Exception {
        byte[] content = "hello world!".getBytes();
        UploadInitRequest request = request(content.length, 5, 3);
        UploadSessionVO started = service.init(request, 7L);

        service.uploadChunk(started.uploadId(), 0,
                part(content, 0, 5), 7L);
        service.uploadChunk(started.uploadId(), 1,
                part(content, 5, 10), 7L);

        UploadSessionVO half = service.status(started.uploadId(), 7L);
        assertEquals(List.of(0, 1), half.uploadedChunks());

        service.uploadChunk(started.uploadId(), 2,
                part(content, 10, 12), 7L);
        UploadSessionVO completed = service.complete(started.uploadId(), 7L);

        assertTrue(completed.complete());
        assertTrue(completed.url().startsWith("/api/files/"));
        Path saved = tempDir.resolve("media")
                .resolve(completed.url().substring("/api/files/".length()));
        assertArrayEquals(content, Files.readAllBytes(saved));
    }

    @Test
    void rejects_other_user_and_missing_chunks() {
        UploadInitRequest request = request(12, 5, 3);
        UploadSessionVO started = service.init(request, 7L);

        assertThrows(BusinessException.class,
                () -> service.status(started.uploadId(), 8L));
        assertThrows(BusinessException.class,
                () -> service.complete(started.uploadId(), 7L));
    }

    @Test
    void rejects_invalid_chunk_count() {
        UploadInitRequest request = request(12, 5, 2);
        assertThrows(BusinessException.class, () -> service.init(request, 7L));
    }

    private UploadInitRequest request(long size, long chunkSize, int chunks) {
        UploadInitRequest request = new UploadInitRequest();
        request.setFileName("avatar.png");
        request.setFileSize(size);
        request.setContentType("image/png");
        request.setChunkSize(chunkSize);
        request.setTotalChunks(chunks);
        return request;
    }

    private MockMultipartFile part(byte[] source, int from, int to) {
        byte[] data = new byte[to - from];
        System.arraycopy(source, from, data, 0, data.length);
        return new MockMultipartFile("file", "part", "application/octet-stream", data);
    }
}
