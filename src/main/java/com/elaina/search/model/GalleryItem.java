package com.elaina.search.model;

import java.io.Serializable;
import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 图集/插画通用结果条目（A2 脚本数据源的统一出参模型）
 * <p>脚本侧约定字段（缺省可空，适配器做容错归一化）：</p>
 * <ul>
 *   <li>kind=image：单图（url 为原图或跳转地址，thumbUrl 为缩略图）</li>
 *   <li>kind=gallery：图集（galleryUrl 为相册页地址，A2.3 图集浏览页按此解析内页图片）</li>
 * </ul>
 *
 * @author elaina
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GalleryItem implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 条目类型：image / gallery
     */
    private String kind;

    /**
     * 标题
     */
    private String title;

    /**
     * 主地址：单图为原图/详情页，图集为相册页
     */
    private String url;

    /**
     * 缩略图地址（pixiv 等需要 no-referrer 引用）
     */
    private String thumbUrl;

    /**
     * 相册页地址（kind=gallery 时有效）
     */
    private String galleryUrl;

    /**
     * 标签列表（booru 系标签/角色名）
     */
    private List<String> tags;

    /**
     * 作者/画师
     */
    private String author;

    /**
     * 发布时间（ISO 字符串或站点原生格式）
     */
    private String publishedAt;

    /**
     * 来源展示名（脚本 meta.displayName）
     */
    private String sourceName;

    /**
     * 原帖地址（danbooru post 页、pixiv artwork 页等，收藏 contentKey 用）
     */
    private String sourceUrl;

    /**
     * 展示地址（A4.1 §9.8）：需凭据的图片主机由服务端代理返回，前端用本字段渲染；
     * 无需代理时等于原图/缩略图地址
     */
    private String displayUrl;
}
