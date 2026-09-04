package com.elaina.search.esdao;

import com.elaina.search.model.dto.post.PostEsDTO;
import org.springframework.data.elasticsearch.repository.ElasticsearchRepository;

/**
 * 帖子 ES 数据访问层
 * <p>saveAll 即 bulk upsert（按 id 幂等），供双写与同步任务复用。</p>
 *
 * @author elaina
 */
public interface PostEsDao extends ElasticsearchRepository<PostEsDTO, Long> {
}
