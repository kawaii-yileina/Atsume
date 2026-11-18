package com.elaina.search.model.vo.work;

import java.io.Serializable;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 播放源可用性探测结果。
 *
 * @author elaina
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WorkSourceProbeVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private String sourceName;

    private String detailUrl;

    private boolean available;

    private long latencyMs;

    private String message;
}
