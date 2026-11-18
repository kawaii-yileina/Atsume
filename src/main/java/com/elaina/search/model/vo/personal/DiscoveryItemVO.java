package com.elaina.search.model.vo.personal;

import java.io.Serializable;
import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 发掘池条目视图（Feed 页卡片）
 *
 * @author elaina
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DiscoveryItemVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    private String searchType;

    private String title;

    private String coverUrl;

    private String detailUrl;

    private String source;

    /**
     * 条目标签
     */
    private List<String> tags;

    private String createTime;
}
