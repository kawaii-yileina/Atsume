package com.elaina.search.model.vo.personal;

import java.io.Serializable;
import java.time.LocalDateTime;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 订阅视图（红点：newCount > 0 即显示）
 *
 * @author elaina
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SubscriptionVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    private String searchType;

    private String keyword;

    private Integer newCount;

    private LocalDateTime lastSyncTime;
}
