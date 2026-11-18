package com.elaina.search.model.vo.search;

import java.util.List;

/**
 * 搜索结果质量信息（A4.2）：本次过滤掉的重复/死链数量，以及被降级的来源
 *
 * @param duplicateRemoved 跨源/跨引擎去重移除的条数
 * @param deadLinkRemoved  失效链接移除的条数（含格式非法的地址）
 * @param degradedSources  本次检索中处于降级状态的来源
 * @author elaina
 */
public record SearchQualityVO(int duplicateRemoved, int deadLinkRemoved,
                              List<SourceHealthVO> degradedSources) {
}
