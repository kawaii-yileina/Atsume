package com.elaina.search.model.dto.upload;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 分片上传初始化参数。
 *
 * @author elaina
 */
@Data
public class UploadInitRequest {

    @NotBlank(message = "文件名不能为空")
    @Size(max = 255, message = "文件名过长")
    private String fileName;

    @Min(value = 1, message = "文件大小必须大于 0")
    private long fileSize;

    @NotBlank(message = "文件类型不能为空")
    @Size(max = 128, message = "文件类型过长")
    private String contentType;

    @Min(value = 1, message = "分片大小必须大于 0")
    private long chunkSize;

    @Min(value = 1, message = "分片数量必须大于 0")
    private int totalChunks;

    @Size(max = 64, message = "摘要过长")
    private String sha256;
}
