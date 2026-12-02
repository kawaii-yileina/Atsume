package com.elaina.search.service.impl.personal;

import java.util.Set;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.mapper.personal.WatchProgressMapper;
import com.elaina.search.model.dto.personal.WatchProgressSaveRequest;
import com.elaina.search.model.entity.personal.WatchProgress;
import com.elaina.search.model.enums.personal.ContentCategoryEnum;
import com.elaina.search.model.vo.work.WatchProgressVO;
import com.elaina.search.service.personal.WatchProgressService;

import org.apache.commons.lang3.StringUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 观看进度实现：桌面版单用户，按 (类型, 作品) 幂等覆盖，章节类只记录单元。
 *
 * @author elaina
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class WatchProgressServiceImpl implements WatchProgressService {

    /**
     * 允许记录进度的连续内容类型
     */
    private static final Set<String> ALLOWED_TYPES = Set.of("novel", "comic", "anime", "drama");

    private static final int MAX_TITLE = 255;

    private static final int MAX_URL = 1024;

    private final WatchProgressMapper watchProgressMapper;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void save(WatchProgressSaveRequest request) {
        ThrowUtils.throwIf(request == null, ErrorCode.PARAMS_ERROR);
        String type = StringUtils.trimToEmpty(request.getContentType());
        String key = StringUtils.trimToEmpty(request.getContentKey());
        ThrowUtils.throwIf(!ALLOWED_TYPES.contains(type), ErrorCode.PARAMS_ERROR, "不支持记录该类型进度");
        ThrowUtils.throwIf(key.isEmpty() || key.length() > MAX_URL, ErrorCode.PARAMS_ERROR, "作品标识不合法");
        ThrowUtils.throwIf(StringUtils.isBlank(request.getTitle()), ErrorCode.PARAMS_ERROR, "作品标题不能为空");

        WatchProgress row = watchProgressMapper.selectOneByKey(type, key);
        boolean creating = row == null;
        if (creating) {
            row = new WatchProgress();
            row.setContentType(type);
            row.setContentKey(key);
        }
        row.setTitle(StringUtils.abbreviate(request.getTitle().trim(), MAX_TITLE));
        row.setCoverUrl(StringUtils.abbreviate(StringUtils.trimToEmpty(request.getCoverUrl()), MAX_URL));
        row.setDetailUrl(StringUtils.abbreviate(StringUtils.trimToEmpty(request.getDetailUrl()), MAX_URL));
        row.setSourceName(StringUtils.abbreviate(StringUtils.trimToEmpty(request.getSourceName()), 64));
        if (request.getUnitIndex() != null) {
            row.setUnitIndex(Math.max(request.getUnitIndex(), 0));
        }
        row.setUnitTitle(StringUtils.abbreviate(StringUtils.trimToEmpty(request.getUnitTitle()), MAX_TITLE));
        row.setUnitUrl(StringUtils.abbreviate(StringUtils.trimToEmpty(request.getUnitUrl()), MAX_URL));
        int position = Math.max(request.getPositionSeconds() == null ? 0 : request.getPositionSeconds(), 0);
        int duration = Math.max(request.getDurationSeconds() == null ? 0 : request.getDurationSeconds(), 0);
        row.setPositionSeconds(position);
        row.setDurationSeconds(duration);
        if (creating) {
            watchProgressMapper.insert(row);
        } else {
            watchProgressMapper.updateById(row);
        }
    }

    @Override
    public WatchProgressVO get(String contentType, String contentKey) {
        if (StringUtils.isBlank(contentType) || StringUtils.isBlank(contentKey)) {
            return null;
        }
        return toVo(watchProgressMapper.selectOneByKey(contentType.trim(), contentKey.trim()));
    }

    @Override
    public IPage<WatchProgressVO> page(long current, long pageSize) {
        return page(null, current, pageSize);
    }

    @Override
    public IPage<WatchProgressVO> page(String category, long current, long pageSize) {
        LambdaQueryWrapper<WatchProgress> queryWrapper = new LambdaQueryWrapper<WatchProgress>()
                .orderByDesc(WatchProgress::getUpdateTime)
                .orderByDesc(WatchProgress::getId);
        ContentCategoryEnum parsedCategory = ContentCategoryEnum.parse(category);
        if (parsedCategory != null) {
            parsedCategory.applyTo(queryWrapper, WatchProgress::getContentType);
        }
        IPage<WatchProgress> page = watchProgressMapper.selectPage(
                new Page<>(Math.max(current, 1), Math.min(pageSize, 50)),
                queryWrapper);
        return page.convert(this::toVo);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean delete(long id) {
        WatchProgress row = watchProgressMapper.selectById(id);
        ThrowUtils.throwIf(row == null, ErrorCode.NOT_FOUND_ERROR, "观看记录不存在");
        return watchProgressMapper.deleteById(id) > 0;
    }

    private WatchProgressVO toVo(WatchProgress row) {
        if (row == null) {
            return null;
        }
        return WatchProgressVO.builder()
                .id(row.getId())
                .contentType(row.getContentType())
                .contentKey(row.getContentKey())
                .title(row.getTitle())
                .coverUrl(row.getCoverUrl())
                .detailUrl(row.getDetailUrl())
                .sourceName(row.getSourceName())
                .unitIndex(row.getUnitIndex())
                .unitTitle(row.getUnitTitle())
                .unitUrl(row.getUnitUrl())
                .positionSeconds(row.getPositionSeconds())
                .durationSeconds(row.getDurationSeconds())
                .updateTime(row.getUpdateTime())
                .build();
    }
}
