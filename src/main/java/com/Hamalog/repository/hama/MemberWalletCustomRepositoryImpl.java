package com.Hamalog.repository.hama;

import com.Hamalog.domain.hama.MemberWallet;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.LocalDateTime;
import org.hibernate.dialect.Dialect;
import org.hibernate.dialect.MySQLDialect;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.query.NativeQuery;

/**
 * 지갑 원자적 생성 구현
 *
 * - MySQL(운영): INSERT … ON DUPLICATE KEY UPDATE. 먼저 넣은 트랜잭션이 끝날 때까지 기다렸다가 아무것도 하지 않고 끝난다.
 * - 그 밖(H2 로컬·테스트): 표준 MERGE … WHEN NOT MATCHED. 같은 회원의 첫 지갑 생성이 정확히 동시에 일어나면
 *   중복 키 오류가 날 수 있으나 로컬·테스트 전용이다.
 */
public class MemberWalletCustomRepositoryImpl implements MemberWalletCustomRepository {

    private static final String MYSQL_INSERT_IF_ABSENT = """
            INSERT INTO member_wallet (member_id, balance, created_at, version)
            VALUES (:memberId, 0, :now, 0)
            ON DUPLICATE KEY UPDATE member_id = member_id
            """;

    private static final String STANDARD_MERGE_IF_ABSENT = """
            MERGE INTO member_wallet w
            USING (SELECT CAST(:memberId AS BIGINT) AS member_id) s
            ON w.member_id = s.member_id
            WHEN NOT MATCHED THEN
                INSERT (member_id, balance, created_at, version) VALUES (s.member_id, 0, :now, 0)
            """;

    @PersistenceContext
    private EntityManager entityManager;

    private volatile Boolean mysql;

    @Override
    public void insertIfAbsent(Long memberId, LocalDateTime now) {
        String sql = isMySql() ? MYSQL_INSERT_IF_ABSENT : STANDARD_MERGE_IF_ABSENT;
        entityManager.createNativeQuery(sql)
                .unwrap(NativeQuery.class)
                .addSynchronizedEntityClass(MemberWallet.class)
                .setParameter("memberId", memberId)
                .setParameter("now", now)
                .executeUpdate();
    }

    private boolean isMySql() {
        if (mysql == null) {
            Dialect dialect = entityManager.getEntityManagerFactory()
                    .unwrap(SessionFactoryImplementor.class)
                    .getJdbcServices()
                    .getDialect();
            mysql = dialect instanceof MySQLDialect;
        }
        return mysql;
    }
}
