package com.elaina.search.script.doctor.pipeline.step;

import java.util.List;

import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.model.enums.ScriptRevisionEventTypeEnum;
import com.elaina.search.model.enums.ScriptRevisionStatusEnum;
import com.elaina.search.script.doctor.pipeline.FailureCause;
import com.elaina.search.script.doctor.pipeline.PipelineContext;
import com.elaina.search.script.doctor.pipeline.engine.PipelineRecorder;
import com.elaina.search.script.doctor.pipeline.graph.ScriptPipelineNodeId;
import com.elaina.search.script.doctor.pipeline.PipelineStep;
import com.elaina.search.script.doctor.pipeline.RequirementKeywords;
import com.elaina.search.script.doctor.pipeline.StepOutcome;
import com.elaina.search.script.test.pagination.PaginationReport;
import com.elaina.search.script.test.pagination.ScriptPaginationVerifier;
import com.elaina.search.utils.text.JsonUtils;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 分页验收步骤。
 *
 * 沙箱实测只覆盖第 1 页，必须再验证翻页：第 2 页重复、缺条或 hasNext 说谎，
 * 都会让用户“看到列表但翻不动页”。无法验证时跳过，不阻断启用，但任务要标记未验证。
 *
 * @author elaina
 */
@Component
@RequiredArgsConstructor
public class PaginationStep implements PipelineStep {

    private final ScriptProperties properties;

    private final ScriptPaginationVerifier paginationVerifier;

    private final PipelineRecorder recorder;

    @Override
    public String id() {
        return ScriptPipelineNodeId.PAGINATION.getName();
    }

    @Override
    public String displayName() {
        return "分页验收";
    }

    @Override
    public String runningSummary(PipelineContext context) {
        return "正在检查第 2 页是否能翻出新内容";
    }

    @Override
    public StepOutcome execute(PipelineContext context) {
        PaginationReport report = paginationVerifier.verify(
                context.getMeta(), context.getScriptName(), context.getGeneratedContent(),
                RequirementKeywords.extract(context.getTask().getRequirement()));
        for (String trace : report.traces()) {
            recorder.appendEvent(context.getRevisionId(), context.getRoundNo(),
                    ScriptRevisionEventTypeEnum.TEST_KEYWORD, "INFO", trace, null, 0L, null);
        }

        String detailJson = JsonUtils.toJson(report);
        recorder.patchRevision(context.getRevisionId(), revision -> {
            revision.setPaginationStatus(report.status().name());
            revision.setPaginationJson(detailJson);
        });

        String summary = paginationSummary(report);
        if (report.status() == PaginationReport.Status.FAIL) {
            FailureCause cause = report.cause() == null
                    ? FailureCause.SCRIPT_DEFECT : report.cause();
            if (cause == FailureCause.SCRIPT_DEFECT) {
                recorder.updateRevisionStatus(context.getRevisionId(),
                        ScriptRevisionStatusEnum.PAGINATION_FAILED);
            }
            return StepOutcome.fail(cause, report.status().name(), summary, detailJson,
                    report.messages());
        }
        if (report.skipped()) {
            context.setPaginationSkipped(true);
            // 任务最终状态需要一句用户能看懂的未验证原因，不能只写“分页未验证”
            context.setWarningMessage(report.messages().isEmpty()
                    ? "分页未验证：没有找到能翻页的关键词"
                    : report.messages().get(0));
            return StepOutcome.skip(report.status().name(), summary, detailJson);
        }
        return StepOutcome.pass(report.status().name(), summary, detailJson);
    }

    /**
     * 分页验收的一句话结论，供用户时间线与修订卡片直接展示。
     */
    private String paginationSummary(PaginationReport report) {
        if (report.status() == PaginationReport.Status.FAIL) {
            return report.messages().isEmpty() ? "分页检查未通过" : report.messages().get(0);
        }
        if (report.skipped()) {
            return report.messages().isEmpty() ? "分页未验证" : report.messages().get(0);
        }
        // 用报告里实际执行的每页条数取值，不能写死 20：站点每页条数可配置，
        // 写死会让非默认条数的验收结论显示成 0 条。
        int pageSize = report.pages().stream()
                .mapToInt(PaginationReport.PageSnapshot::pageSize)
                .max()
                .orElse(0);
        int first = pageCount(report, pageSize, 1);
        int second = pageCount(report, pageSize, 2);
        return "分页检查通过：第 1 页 " + first + " 条、第 2 页 " + second + " 条，没有重复";
    }

    private int pageCount(PaginationReport report, int pageSize, int page) {
        return report.pages().stream()
                .filter(snapshot -> snapshot.pageSize() == pageSize && snapshot.page() == page)
                .mapToInt(PaginationReport.PageSnapshot::count)
                .findFirst()
                .orElse(0);
    }
}
