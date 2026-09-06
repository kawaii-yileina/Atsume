# NexusSearch ES 镜像：官方镜像 + IK 分词器（版本必须与 ES 完全一致）
# 说明：PostEsDTO 注解声明了 ik_max_word/ik_smart，Spring Data ES 启动时自动建索引，
#       因此 ik 必须在索引创建前就位（官方镜像没有 ik，直接启动会建索引失败）
FROM elasticsearch:8.11.4
RUN elasticsearch-plugin install --batch \
    https://get.infini.cloud/elasticsearch/analysis-ik/8.11.4
