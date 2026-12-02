package com.elaina.search.ai.runtime.usage;

import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;

/**
 * 任务预算登记表：按任务 id 保存跨轮次生效的预算。
 *
 * 生成器只认识任务 id，不负责预算生命周期；任务开始时登记、结束时清理，
 * 这样重试和续跑不会继承上一次运行的用量。
 *
 * 预算与运行代次绑定：取消后立即重试会有两代任务短暂并存，
 * 旧代结束时不能删掉新代的预算，否则新代会静默退回不限额。
 *
 * @author elaina
 */
@Component
public class TaskTokenBudgetRegistry {

    private final ConcurrentHashMap<Long, Entry> budgets = new ConcurrentHashMap<>();

    /**
     * 开始一个任务的预算周期；同一任务重复登记会覆盖旧预算。
     *
     * @param generation 本次运行代次，结束时用它确认删除的是自己那一份
     */
    public TaskTokenBudget begin(long taskId, long limitTokens, int generation) {
        TaskTokenBudget budget = new TaskTokenBudget(limitTokens);
        budgets.put(taskId, new Entry(generation, budget));
        return budget;
    }

    /**
     * 读取任务预算；任务没有登记时返回不限制的临时预算，保证单元测试和直接调用可用。
     */
    public TaskTokenBudget current(long taskId) {
        Entry entry = budgets.get(taskId);
        return entry == null ? new TaskTokenBudget(TaskTokenBudget.UNLIMITED) : entry.budget();
    }

    /**
     * 结束任务预算周期；只有代次匹配时才删除，避免旧代清掉新代的预算。
     */
    public void end(long taskId, int generation) {
        budgets.computeIfPresent(taskId,
                (id, entry) -> entry.generation() == generation ? null : entry);
    }

    /**
     * 预算登记项：运行代次 + 该代的预算
     */
    private record Entry(int generation, TaskTokenBudget budget) {
    }
}
