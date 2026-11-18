package com.elaina.search.job.once;

import com.elaina.search.config.app.SyncProperties;
import com.elaina.search.esdao.PostEsDao;
import com.elaina.search.model.dto.post.PostEsDTO;
import com.elaina.search.service.content.PostEsService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.core.IndexOperations;
import org.springframework.stereotype.Component;

/**
 * 启动引导全量同步：ES 索引为空时自动从 MySQL 重建，修复历史帖子搜不到的问题。
 * 仅索引为空时执行，避免每次重启重复全量；强制重建走管理员接口 POST /sync/full。
 * 由 nexus.sync.full-sync-on-startup 控制开关。
 *
 * @author elaina
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class StartupFullSyncRunner implements ApplicationRunner {

    private final SyncProperties syncProperties;

    private final PostEsDao postEsDao;

    private final PostEsService postEsService;

    private final ElasticsearchTemplate elasticsearchTemplate;

    @Override
    public void run(ApplicationArguments args) {
        if (!syncProperties.isFullSyncOnStartup()) {
            return;
        }
        // 索引缺失时按注解 mapping 显式创建，避免动态 mapping 与代码定义不一致
        try {
            IndexOperations indexOps = elasticsearchTemplate.indexOps(PostEsDTO.class);
            if (!indexOps.exists() && !indexOps.createWithMapping()) {
                log.error("create es index with mapping failed, skip startup full sync");
                return;
            }
        } catch (Exception e) {
            // ES 不可用不应阻断应用启动：跳过引导同步，待恢复后由增量任务/手动接口补偿
            log.warn("ensure es index failed, skip startup full sync", e);
            return;
        }
        long existing;
        try {
            existing = postEsDao.count();
        } catch (Exception e) {
            log.warn("check es doc count failed, skip startup full sync", e);
            return;
        }
        if (existing > 0) {
            log.info("es index not empty, count={}, skip startup full sync", existing);
            return;
        }
        try {
            long total = postEsService.fullSyncToEs();
            log.info("startup full sync finished, total={}", total);
        } catch (Exception e) {
            // 启动同步失败不阻断应用：记录告警，可由增量任务或手动 /sync/full 补偿
            log.error("startup full sync failed", e);
        }
    }
}
