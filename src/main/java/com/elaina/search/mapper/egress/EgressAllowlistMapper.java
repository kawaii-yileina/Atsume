package com.elaina.search.mapper.egress;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.elaina.search.model.entity.egress.EgressAllowlistEntity;
import org.apache.ibatis.annotations.Mapper;

/**
 * 出网白名单 Mapper。
 *
 * @author elaina
 */
@Mapper
public interface EgressAllowlistMapper extends BaseMapper<EgressAllowlistEntity> {
}
