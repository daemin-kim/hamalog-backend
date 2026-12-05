package com.Hamalog.repository.setting;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * 암호화 컬럼마다 최근 값 몇 개 (DB 에 든 암호문 그대로, 복호화하지 않음) - 키 지문이 기록되지 않은 DB 에서 지금 키가 그 데이터를 만든 키인지
 * 확인할 때 쓴다 ({@link com.Hamalog.security.encryption.EncryptionKeyVerifier}, 기동 때 한 번). 값은 로그에 남기지 않는다.
 *
 * <p>컬럼은 {@code @Convert(EncryptedStringConverter·EncryptedLocalDateConverter)} 필드 전부 ({@link #ENCRYPTED_COLUMNS},
 * 엔티티와 맞는지는 EncryptedValueSampleRepositoryTest 가 본다). 마음일기·증상 메모의 TEXT 는 H2(테스트)에서 CLOB 이라 네이티브 쿼리로
 * 비교·String 변환이 DB 마다 달라, JDBC getString 으로 읽고 빈 값은 LENGTH 로 거른다 (MySQL·H2 둘 다 같은 SQL).
 */
@Repository
@RequiredArgsConstructor
public class EncryptedValueSampleRepository {

    /** 암호화해 저장하는 컬럼 (테이블 · 기본 키 · 컬럼) */
    public record EncryptedColumn(String table, String idColumn, String column) {

        /** 로그에 쓰는 이름 (값 아님) */
        public String label() {
            return table + "." + column;
        }
    }

    public static final List<EncryptedColumn> ENCRYPTED_COLUMNS = List.of(
            new EncryptedColumn("member", "member_id", "phone_number"),
            new EncryptedColumn("member", "member_id", "birthday"),
            new EncryptedColumn("member", "member_id", "apple_refresh_token"),
            new EncryptedColumn("mood_diary", "mood_diary_id", "template_answer1"),
            new EncryptedColumn("mood_diary", "mood_diary_id", "template_answer2"),
            new EncryptedColumn("mood_diary", "mood_diary_id", "template_answer3"),
            new EncryptedColumn("mood_diary", "mood_diary_id", "template_answer4"),
            new EncryptedColumn("mood_diary", "mood_diary_id", "free_content"),
            new EncryptedColumn("side_effect_record", "side_effect_record_id", "description"));

    private final JdbcTemplate jdbcTemplate;

    /**
     * 컬럼마다 기본 키 역순(최근에 만든 행부터)으로 비어 있지 않은 값을 {@code perColumn} 개까지.
     * 빈 문자열은 암호화하지 않고 그대로 저장되므로(어떤 키로도 '풀린다') 뺀다.
     */
    public Map<EncryptedColumn, List<String>> findRecentValues(int perColumn) {
        Map<EncryptedColumn, List<String>> samples = new LinkedHashMap<>();
        for (EncryptedColumn encrypted : ENCRYPTED_COLUMNS) {
            // 테이블·컬럼 이름은 위 상수뿐 (요청 값이 들어가지 않는다)
            String sql = "SELECT " + encrypted.column() + " FROM " + encrypted.table()
                    + " WHERE " + encrypted.column() + " IS NOT NULL AND LENGTH(" + encrypted.column() + ") > 0"
                    + " ORDER BY " + encrypted.idColumn() + " DESC LIMIT ?";
            samples.put(encrypted, jdbcTemplate.queryForList(sql, String.class, perColumn));
        }
        return samples;
    }
}
