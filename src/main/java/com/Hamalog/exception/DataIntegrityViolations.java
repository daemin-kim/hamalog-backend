package com.Hamalog.exception;

import java.sql.SQLException;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DuplicateKeyException;

/**
 * DataIntegrityViolationException 의 원인 구분
 *
 * <p>Spring 은 유니크 위반·FK 위반·NOT NULL 위반·"Data too long" 을 모두 DataIntegrityViolationException 으로 바꾼다.
 * 동시 요청 경합(유니크 위반)만 409 로 응답하고 나머지는 서버 쪽 문제(500)로 다뤄야 해서 원인을 본다.
 * Hibernate 의 ConstraintKind(MySQL 1062, H2 23505 등을 방언이 분류) → SQLState/벤더 코드 순으로 확인한다.
 */
public final class DataIntegrityViolations {

    /** MySQL ER_DUP_ENTRY */
    private static final int MYSQL_DUPLICATE_ENTRY = 1062;
    /** SQL 표준 unique_violation (H2·PostgreSQL) */
    private static final String SQLSTATE_UNIQUE_VIOLATION = "23505";

    private DataIntegrityViolations() {
    }

    /**
     * 유니크 제약(중복 키) 위반인지
     */
    public static boolean isUniqueViolation(Throwable throwable) {
        for (Throwable cause = throwable; cause != null; cause = next(cause)) {
            if (cause instanceof DuplicateKeyException) {
                return true;
            }
            if (cause instanceof ConstraintViolationException violation
                    && violation.getKind() == ConstraintViolationException.ConstraintKind.UNIQUE) {
                return true;
            }
            if (cause instanceof SQLException sql
                    && (sql.getErrorCode() == MYSQL_DUPLICATE_ENTRY || SQLSTATE_UNIQUE_VIOLATION.equals(sql.getSQLState()))) {
                return true;
            }
        }
        return false;
    }

    private static Throwable next(Throwable cause) {
        Throwable next = cause.getCause();
        return next == cause ? null : next;
    }
}
