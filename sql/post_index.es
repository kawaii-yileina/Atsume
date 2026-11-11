-- =====================================================
-- Elasticsearch 索引脚本：post_info
-- 分词：写入 ik_max_word，检索 ik_smart
-- 日期：与 PostEsDTO 的 DATE_PATTERN 保持一致（LocalDateTime 无时区）
-- 版本：ES 8.x
-- 注意：本脚本与 @Document/@Field 注解自动建索引结果必须一致，否则手工建索引与
--       代码写入格式不匹配会导致写入失败。
-- =====================================================

-- 删除旧索引（重建索引时执行，幂等兜底）
-- DELETE /post_info

PUT /post_info
{
  "settings": {
    "number_of_shards": 1,
    "number_of_replicas": 0
  },
  "mappings": {
    "properties": {
      "id": {
        "type": "long"
      },
      "title": {
        "type": "text",
        "analyzer": "ik_max_word",
        "search_analyzer": "ik_smart",
        "fields": {
          "keyword": {
            "type": "keyword",
            "ignore_above": 256
          }
        }
      },
      "content": {
        "type": "text",
        "analyzer": "ik_max_word",
        "search_analyzer": "ik_smart"
      },
      "tags": {
        "type": "keyword"
      },
      "userId": {
        "type": "long"
      },
      "thumbCount": {
        "type": "long"
      },
      "favourCount": {
        "type": "long"
      },
      "createTime": {
        "type": "date",
        "format": "uuuu-MM-dd'T'HH:mm:ss.SSS"
      },
      "updateTime": {
        "type": "date",
        "format": "uuuu-MM-dd'T'HH:mm:ss.SSS"
      },
      "isDelete": {
        "type": "integer"
      }
    }
  }
}
