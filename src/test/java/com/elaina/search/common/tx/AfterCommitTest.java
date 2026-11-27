package com.elaina.search.common.tx;

import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 事务提交后动作测试。
 *
 * @author elaina
 */
class AfterCommitTest {

    @AfterEach
    void cleanup() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    @DisplayName("没有事务时立即执行")
    void should_run_immediately_without_transaction() {
        AtomicBoolean ran = new AtomicBoolean();
        AfterCommit.run(() -> ran.set(true));
        assertTrue(ran.get());
    }

    @Test
    @DisplayName("有事务时延迟到 afterCommit 才执行")
    void should_defer_until_after_commit() {
        TransactionSynchronizationManager.initSynchronization();
        AtomicBoolean ran = new AtomicBoolean();
        AfterCommit.run(() -> ran.set(true));
        assertFalse(ran.get());

        TransactionSynchronizationManager.getSynchronizations()
                .forEach(TransactionSynchronization::afterCommit);
        assertTrue(ran.get());
    }

    @Test
    @DisplayName("提交后动作抛异常不再冒泡，避免已提交事务返回失败")
    void should_swallow_after_commit_failure() {
        TransactionSynchronizationManager.initSynchronization();
        AfterCommit.run(() -> {
            throw new IllegalStateException("reload failed");
        });

        assertDoesNotThrow(() -> TransactionSynchronizationManager.getSynchronizations()
                .forEach(TransactionSynchronization::afterCommit));
    }
}
