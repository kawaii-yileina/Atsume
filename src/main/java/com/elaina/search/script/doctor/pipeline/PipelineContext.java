package com.elaina.search.script.doctor.pipeline;

import java.util.List;
import java.util.function.BooleanSupplier;

import com.elaina.search.model.entity.script.ScriptDevTask;
import com.elaina.search.script.model.ScriptMeta;
import com.elaina.search.script.test.TestExecution;

/**
 * 一轮工作流执行过程中共享的上下文。
 *
 * 只保存“本轮”的数据：轮次结束后由编排器重建，
 * 避免上一轮的脚本内容、失败原因和产物污染下一轮。
 *
 * @author elaina
 */
public class PipelineContext {

    private final ScriptDevTask task;

    private final int generation;

    private final int roundNo;

    private final BooleanSupplier abortSignal;

    /**
     * 修复任务强制沿用的脚本名；新建任务为空串
     */
    private final String forcedScriptName;

    /**
     * 上一轮生成的内容，作为本轮修订底稿；第一轮为修复原稿或 null
     */
    private final String previousContent;

    /**
     * 上一轮失败原因，供生成步骤参考
     */
    private final List<String> feedback;

    private String scriptName;

    private String generatedContent;

    private ScriptMeta meta;

    private long revisionId;

    private TestExecution effectiveExecution;

    private boolean paginationSkipped;

    private String warningMessage;

    private String failedStepId;

    public PipelineContext(ScriptDevTask task, int generation, int roundNo,
                           BooleanSupplier abortSignal, String forcedScriptName,
                           String previousContent, List<String> feedback) {
        this.task = task;
        this.generation = generation;
        this.roundNo = roundNo;
        this.abortSignal = abortSignal;
        this.forcedScriptName = forcedScriptName == null ? "" : forcedScriptName;
        this.previousContent = previousContent;
        this.feedback = feedback == null ? List.of() : List.copyOf(feedback);
    }

    /**
     * 是否已被取消或被更新的运行取代
     */
    public boolean isAborted() {
        return abortSignal.getAsBoolean();
    }

    public ScriptDevTask getTask() {
        return task;
    }

    public int getGeneration() {
        return generation;
    }

    public int getRoundNo() {
        return roundNo;
    }

    public String getForcedScriptName() {
        return forcedScriptName;
    }

    public String getPreviousContent() {
        return previousContent;
    }

    public List<String> getFeedback() {
        return feedback;
    }

    public String getScriptName() {
        return scriptName;
    }

    public void setScriptName(String scriptName) {
        this.scriptName = scriptName;
    }

    public String getGeneratedContent() {
        return generatedContent;
    }

    public void setGeneratedContent(String generatedContent) {
        this.generatedContent = generatedContent;
    }

    public ScriptMeta getMeta() {
        return meta;
    }

    public void setMeta(ScriptMeta meta) {
        this.meta = meta;
    }

    public long getRevisionId() {
        return revisionId;
    }

    public void setRevisionId(long revisionId) {
        this.revisionId = revisionId;
    }

    public TestExecution getEffectiveExecution() {
        return effectiveExecution;
    }

    public void setEffectiveExecution(TestExecution effectiveExecution) {
        this.effectiveExecution = effectiveExecution;
    }

    public boolean isPaginationSkipped() {
        return paginationSkipped;
    }

    public void setPaginationSkipped(boolean paginationSkipped) {
        this.paginationSkipped = paginationSkipped;
    }

    public String getWarningMessage() {
        return warningMessage;
    }

    public void setWarningMessage(String warningMessage) {
        this.warningMessage = warningMessage;
    }

    public String getFailedStepId() {
        return failedStepId;
    }

    public void setFailedStepId(String failedStepId) {
        this.failedStepId = failedStepId;
    }
}
