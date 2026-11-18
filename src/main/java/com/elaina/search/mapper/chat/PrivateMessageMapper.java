package com.elaina.search.mapper.chat;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.elaina.search.model.entity.chat.PrivateMessage;
import org.apache.ibatis.annotations.Mapper;

/**
 * 私聊消息 Mapper。
 *
 * @author elaina
 */
@Mapper
public interface PrivateMessageMapper extends BaseMapper<PrivateMessage> {
}
