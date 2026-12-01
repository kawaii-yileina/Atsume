package com.elaina.search.script.doctor.pipeline;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

import com.elaina.search.model.entity.script.ScriptDevTask;
import com.elaina.search.script.doctor.profile.SiteProfile;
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

    /**
     * 本次失败归因；终止类失败时由边的去向写入，供编排器生成续跑点和用户原因
     */
    private FailureCause failureCause;

    /**
     * 续跑时的起始节点；为 null 表示从图的默认起点开始
     */
    private final String startNodeId;

    /**
     * 本次运行已得到的站点画像；探查只做一次，后续轮次直接复用
     */
    private SiteProfile siteProfile;

    /**
     * 本节点在本次运行中的执行次数，键为步骤标识
     */
    private final Map<String, Integer> stepAttempts = new HashMap<>();

    /**
     * 最近一次开始执行的节点尝试次数，从 1 开始
     */
    private int currentAttempt;

    public PipelineContext(ScriptDevTask task, int generation, int roundNo,
                           BooleanSupplier abortSignal, String forcedScriptName,
                           String previousContent, List<String> feedback) {
        this(task, generation, roundNo, abortSignal, forcedScriptName, previousContent, feedback, null);
    }

    public PipelineContext(ScriptDevTask task, int generation, int roundNo,
                           BooleanSupplier abortSignal, String forcedScriptName,
                           String previousContent, List<String> feedback, String startNodeId) {
        this(task, generation, roundNo, abortSignal, forcedScriptName, previousContent, feedback,
                startNodeId, null);
    }

    public PipelineContext(ScriptDevTask task, int generation, int roundNo,
                           BooleanSupplier abortSignal, String forcedScriptName,
                           String previousContent, List<String> feedback, String startNodeId,
                           SiteProfile siteProfile) {
        this.task = task;
        this.generation = generation;
        this.roundNo = roundNo;
        this.abortSignal = abortSignal;
        this.forcedScriptName = forcedScriptName == null ? "" : forcedScriptName;
        this.previousContent = previousContent;
        this.feedback = feedback == null ? List.of() : List.copyOf(feedback);
        this.startNodeId = startNodeId;
        this.siteProfile = siteProfile;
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

    public FailureCause getFailureCause() {
        return failureCause;
    }

    public void setFailureCause(FailureCause failureCause) {
        this.failureCause = failureCause;
    }

    /**
     * 续跑起始节点；为 null 时使用图默认起点
     */
    public String getStartNodeId() {
        return startNodeId;
    }

    public SiteProfile getSiteProfile() {
        return siteProfile;
    }

    public void setSiteProfile(SiteProfile siteProfile) {
        this.siteProfile = siteProfile;
    }

    /**
     * 记录一次节点执行，返回该节点在本次运行中的第几次执行（从 1 开始）
     */
    public int beginStepAttempt(String stepId) {
        int attempt = stepAttempts.merge(stepId, 1, Integer::sum);
        currentAttempt = attempt;
        return attempt;
    }

    /**
     * 最近一次开始执行的节点尝试次数
     */
    public int currentAttempt() {
        return currentAttempt;
    }
}
