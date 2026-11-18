package com.elaina.search.manager;

import com.elaina.search.model.WorkItem;
import com.elaina.search.model.context.SearchContext;

/**
 * 按标题查找聚合作品来源，隔离 service 与 datasource。
 */
public interface WorkGroupLookup {

    WorkItem find(String title, String type, String workUrl, SearchContext context);
}
