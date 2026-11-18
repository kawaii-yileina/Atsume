package com.elaina.search.model;

import java.io.Serializable;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 作品资源入口：阅读、观看、图片或下载。
 *
 * 首版只保存外链元数据，不托管视频、不代理视频流。
 *
 * @author elaina
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WorkResource implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * READ / WATCH / IMAGE / DOWNLOAD
     */
    private String kind;

    private String url;

    private String language;

    private String quality;

    private boolean official;
}
