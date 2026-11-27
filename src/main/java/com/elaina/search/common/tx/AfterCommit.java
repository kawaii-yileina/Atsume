package com.elaina.search.common.tx;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 事务提交后执行副作用。
 *
 * 脚本注册表重载、异步任务提交这类“必须等数据可见”的动作放在提交后执行，
 * 避免事务回滚后内存里已经出现数据库里不存在的数据。
 *
 * 注意：提交后的动作抛异常不能反向影响已经提交的事务。
 * 此时数据已经落库，如果让异常冒到 Controller，用户会看到失败并重试，
 * 可能造成重复导入或“已有进行中任务”。所以这里只记录日志并继续。
 *
 * @author elaina
 */
public final class AfterCommit {

    private static final Logger log = LoggerFactory.getLogger(AfterCommit.class);

    private AfterCommit() {
    }

    /**
     * 有事务时注册为 afterCommit，没有事务时直接执行。
     */
    public static void run(Runnable action) {
        if (action == null) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    runSafely(action);
                }
            });
        } else {
            runSafely(action);
        }
    }

    /**
     * 提交后动作失败只记录，不改变已提交事务的返回结果。
     */
    private static void runSafely(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException e) {
            log.error("事务提交后动作执行失败，数据已提交，需要人工确认是否需要重试", e);
        }
    }
}
