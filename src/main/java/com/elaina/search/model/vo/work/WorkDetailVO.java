package com.elaina.search.model.vo.work;

import java.io.Serializable;
import java.util.List;

import com.elaina.search.model.WorkItem;
import com.elaina.search.model.WorkResource;
import com.elaina.search.model.WorkUnit;

import com.elaina.search.model.vo.animeVO.AnimeMetaVO;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 连续内容作品详情。
 *
 * 首版用于展示作品信息、章节/剧集列表和外链资源，站内阅读器与播放器后续阶段接入。
 *
 * @author elaina
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WorkDetailVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private WorkItem summary;

    private List<WorkUnit> units;

    private List<WorkResource> resources;

    private AnimeMetaVO animeMeta;
}
