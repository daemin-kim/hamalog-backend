package com.Hamalog.service.common;

import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

/**
 * 단위 테스트용: 트랜잭션 없이 작업만 실행하는 TransactionRunner
 */
public final class TestTransactions {

    private TestTransactions() {
    }

    public static TransactionRunner runner() {
        return new TransactionRunner(new NoOpTransactionManager());
    }

    static class NoOpTransactionManager extends AbstractPlatformTransactionManager {

        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
        }
    }
}
