package com.elaina.search.model.entity.content;

import java.io.Serializable;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 图片结果（实时爬取，不落库不建索引）
 *
 * @author elaina
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class Picture implements Serializable {

    private static final long serialVersionUID = 1L;

    private String title;

    private String url;
}
