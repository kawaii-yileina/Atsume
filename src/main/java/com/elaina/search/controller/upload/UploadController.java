package com.elaina.search.controller.upload;

import com.elaina.search.annotation.RateLimit;
import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.model.dto.upload.UploadInitRequest;
import com.elaina.search.model.vo.upload.UploadSessionVO;
import com.elaina.search.service.upload.ChunkUploadService;
import com.elaina.search.service.user.UserService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 分片上传入口，支持初始化、上传分片、查询状态、合并和取消。
 *
 * @author elaina
 */
@RestController
@RequestMapping("/upload")
@RequiredArgsConstructor
public class UploadController {

    private final ChunkUploadService chunkUploadService;

    private final UserService userService;

    @RateLimit(action = "upload-init", perSecond = 1.0)
    @PostMapping("/init")
    public BaseResponse<UploadSessionVO> init(@RequestBody @Valid UploadInitRequest request,
                                              HttpServletRequest httpRequest) {
        long userId = userService.getLoginUserMustLogin(httpRequest).getId();
        return ResultUtils.success(chunkUploadService.init(request, userId));
    }

    @RateLimit(action = "upload-chunk", perSecond = 50.0)
    @PutMapping("/{uploadId}/chunks/{index}")
    public BaseResponse<UploadSessionVO> uploadChunk(@PathVariable String uploadId,
                                                     @PathVariable int index,
                                                     @RequestParam("file") MultipartFile file,
                                                     HttpServletRequest httpRequest) {
        long userId = userService.getLoginUserMustLogin(httpRequest).getId();
        return ResultUtils.success(chunkUploadService.uploadChunk(uploadId, index, file, userId));
    }

    @GetMapping("/{uploadId}")
    public BaseResponse<UploadSessionVO> status(@PathVariable String uploadId,
                                                HttpServletRequest httpRequest) {
        long userId = userService.getLoginUserMustLogin(httpRequest).getId();
        return ResultUtils.success(chunkUploadService.status(uploadId, userId));
    }

    @RateLimit(action = "upload-complete", perSecond = 2.0)
    @PostMapping("/{uploadId}/complete")
    public BaseResponse<UploadSessionVO> complete(@PathVariable String uploadId,
                                                  HttpServletRequest httpRequest) {
        long userId = userService.getLoginUserMustLogin(httpRequest).getId();
        return ResultUtils.success(chunkUploadService.complete(uploadId, userId));
    }

    @DeleteMapping("/{uploadId}")
    public BaseResponse<Boolean> cancel(@PathVariable String uploadId,
                                        HttpServletRequest httpRequest) {
        long userId = userService.getLoginUserMustLogin(httpRequest).getId();
        chunkUploadService.cancel(uploadId, userId);
        return ResultUtils.success(true);
    }
}
