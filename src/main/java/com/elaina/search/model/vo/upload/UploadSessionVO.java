package com.elaina.search.model.vo.upload;

import java.util.List;

/**
 * 分片上传会话状态。
 *
 * @param uploadId       上传会话 id
 * @param fileName       原始文件名
 * @param fileSize       文件总大小
 * @param chunkSize      分片大小
 * @param totalChunks    分片总数
 * @param uploadedChunks 已上传分片下标
 * @param complete       是否已经合并完成
 * @param url            完成后的公开访问地址
 * @author elaina
 */
public record UploadSessionVO(String uploadId, String fileName, long fileSize, long chunkSize,
                              int totalChunks, List<Integer> uploadedChunks, boolean complete,
                              String url) {
}
