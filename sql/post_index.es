-- =====================================================
-- Elasticsearch 索引脚本：post_info
-- 分词：写入 ik_max_word，检索 ik_smart
-- 版本：ES 8.x
-- =====================================================

-- 删除旧索引（重建索引时执行，幂等兜底）
-- DELETE /post_info

PUT /post_info
{
  "settings": {
    "number_of_shards": 1,
    "number_of_replicas": 0,
    "analysis": {
      "analyzer": {
        "content_analyzer": {
          "type": "custom",
          "tokenizer": "ik_max_word"
        },
        "search_analyzer": {
          "type": "custom",
          "tokenizer": "ik_smart"
        }
      }
    }
  },
  "mappings": {
    "properties": {
      "id": {
        "type": "long"
      },
      "title": {
        "type": "text",
        "analyzer": "content_analyzer",
        "search_analyzer": "search_analyzer",
        "fields": {
          "keyword": {
            "type": "keyword",
            "ignore_above": 256
          }
        }
      },
      "content": {
        "type": "text",
        "analyzer": "content_analyzer",
        "search_analyzer": "search_analyzer"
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
        "type": "date"
      },
      "updateTime": {
        "type": "date"
      },
      "isDelete": {
        "type": "integer"
      }
    }
  }
}
