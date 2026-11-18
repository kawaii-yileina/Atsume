package com.elaina.search.datasource.media;
import com.elaina.search.datasource.DataSourceRegistry;
import com.elaina.search.datasource.TypedDataSource;
import com.elaina.search.model.enums.SearchTypeEnum;
import com.elaina.search.model.vo.content.PostVO;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 视频数据源（OCP 自证演示桩，编码要求 §8.1 验收项）
 * 本类的存在即验收证据：它是搜索中台建成之后新增的数据源，
 * 接入过程未修改任何既有类（门面/注册器/控制器零改动），仅：
 *
 * - 新建本实现类（自动被 DataSourceRegistry 发现注册）；
 * - SearchTypeEnum 增加 VIDEO 枚举值一行。
 *
 *
 * 当前视频数据尚未接入（无上游数据方），doSearch 返回空分页；
 * 未来接入 B 站/视频站时只需在本类内实现真实检索逻辑，主链路依旧零改动。
 *
 * @author elaina
 */
@Component
@Slf4j
public class VideoDataSource implements TypedDataSource<com.elaina.search.model.vo.content.PostVO> {

    @Override
    public String getType() {
        return "video";
    }

    @Override
    public IPage<com.elaina.search.model.vo.content.PostVO> doSearch(String searchText, long pageNum, long pageSize) {
        // 数据源未接入上游：返回空分页，保证聚合搜索中该源恒降级不报错
        log.debug("video datasource not connected yet, keyword length={}, page={}", searchText.length(), pageNum);
        Page<com.elaina.search.model.vo.content.PostVO> emptyPage = new Page<>(pageNum, pageSize, 0);
        emptyPage.setRecords(java.util.List.of());
        return emptyPage;
    }
}
