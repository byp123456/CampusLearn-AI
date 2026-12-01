package com.campuslearn.common.tx;

import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 事务提交后执行动作（会话吊销 / 缓存失效等 Redis 操作），避免远程调用混入 DB 事务。
 *
 * <p>无事务上下文时立即执行，便于单元测试与无事务调用路径。
 */
public final class AfterCommitRunner {

    private AfterCommitRunner() {
    }

    public static void run(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }
}
