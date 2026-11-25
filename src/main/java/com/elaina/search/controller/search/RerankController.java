package com.elaina.search.controller.search;

import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.datasource.web.rerank.WebRerankService;
import com.elaina.search.model.dto.search.WebRerankRequest;
import com.elaina.search.model.vo.rerank.WebRerankVO;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 网页 AI 重排接口。
 *
 * @author elaina
 */
@RestController
@RequestMapping("/search")
@RequiredArgsConstructor
public class RerankController {

    private final WebRerankService webRerankService;

    @PostMapping("/rerank")
    public BaseResponse<WebRerankVO> rerank(@RequestBody @Valid WebRerankRequest request) {
        return ResultUtils.success(webRerankService.rerank(request));
    }
}
