package com.elaina.search.model.dto.post;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.json.JSONUtil;
import com.elaina.search.model.entity.content.Post;
import com.elaina.search.model.enums.SearchTypeEnum;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.elasticsearch.annotations.Document;
import org.springframework.data.elasticsearch.annotations.Field;
import org.springframework.data.elasticsearch.annotations.FieldType;
import org.springframework.data.elasticsearch.annotations.Setting;

/**
 * 帖子 ES 文档模型
 * 三种同步方式（双写 / 定时增量 / Logstash）写入的文档结构必须与本项目录保持同构，
 * 避免不同来源数据互相覆盖时出现字段缺失。
 *
 * @author elaina
 */
@Document(indexName = "post_info")
@Setting(shards = 1, replicas = 0)
@JsonIgnoreProperties(ignoreUnknown = true)
@Data
public class PostEsDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * ES 日期格式：LocalDateTime 不含时区/偏移量，必须使用无偏移量的自定义 pattern。
     * 若使用 {@code DateFormat.date_time}（pattern 含 OffsetSeconds），序列化 LocalDateTime
     * 会抛 UnsupportedTemporalTypeException 导致写入静默失败、索引恒为空。
     * 该 pattern 必须与 sql/post_index.es 的 mapping 保持一致。
     */
    private static final String DATE_PATTERN = "uuuu-MM-dd'T'HH:mm:ss.SSS";

    /**
     * 文档主键，与 MySQL post.id 一致，保证 upsert 幂等
     */
    @Id
    private Long id;

    /**
     * 标题（ik 分词）
     */
    @Field(type = FieldType.Text, analyzer = "ik_max_word", searchAnalyzer = "ik_smart")
    private String title;

    /**
     * 正文（ik 分词）
     */
    @Field(type = FieldType.Text, analyzer = "ik_max_word", searchAnalyzer = "ik_smart")
    private String content;

    /**
     * 标签（keyword 精确匹配）
     */
    @Field(type = FieldType.Keyword)
    private List<String> tags;

    @Field(type = FieldType.Long)
    private Long userId;

    @Field(type = FieldType.Long)
    private Long thumbCount;

    @Field(type = FieldType.Long)
    private Long favourCount;

    /**
     * Jackson 序列化 LocalDateTime 使用无偏移量 pattern，与索引 mapping 的 date 格式对应
     */
    @Field(type = FieldType.Date, format = {}, pattern = DATE_PATTERN)
    @JsonProperty("createTime")
    private LocalDateTime createTime;

    @Field(type = FieldType.Date, format = {}, pattern = DATE_PATTERN)
    @JsonProperty("updateTime")
    private LocalDateTime updateTime;

    /**
     * 逻辑删除标记（同步删除态到 ES，检索时过滤）
     */
    @Field(type = FieldType.Integer)
    private Integer isDelete;

    /**
     * 实体转 ES 文档
     */
    public static PostEsDTO objToDto(Post post) {
        if (post == null) {
            return null;
        }
        PostEsDTO dto = new PostEsDTO();
        BeanUtil.copyProperties(post, dto);
        dto.setTags(SearchTypeEnum.fromJsonTags(post.getTags()));
        return dto;
    }

    /**
     * ES 文档转实体（回填 MySQL 模型供 VO 转换复用）
     */
    public Post toObj() {
        Post post = new Post();
        BeanUtil.copyProperties(this, post);
        post.setTags(this.tags == null ? "[]" : JSONUtil.toJsonStr(this.tags));
        return post;
    }
}
