package com.Hamalog.security.encryption;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

import com.Hamalog.config.TestEncryptionConfig;
import com.Hamalog.domain.diary.DiaryType;
import com.Hamalog.domain.diary.MoodDiary;
import com.Hamalog.domain.diary.MoodType;
import com.Hamalog.domain.member.Member;
import com.Hamalog.domain.setting.AppSetting;
import com.Hamalog.domain.sideEffect.SideEffectRecord;
import com.Hamalog.repository.diary.MoodDiaryRepository;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.repository.setting.AppSettingRepository;
import com.Hamalog.repository.setting.EncryptedValueSampleRepository;
import com.Hamalog.repository.sideEffect.SideEffectRecordRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 키 지문 확인을 실제 DB(H2)로 - 기동 때처럼 테스트 트랜잭션 없이 저장소 호출마다 트랜잭션.
 * 다른 저장소 테스트와 같은 컨텍스트를 쓰도록(테스트 JVM 메모리) 표본 저장소는 직접 만든다.
 * 엔티티는 test 프로필의 키({@link #DB_KEY}, application-test.properties - DataEncryptionUtil 은 설정 값을 생성자 인자보다 먼저 쓴다)로
 * 암호화돼 저장된다.
 */
@DataJpaTest
@ActiveProfiles("test")
@Import(TestEncryptionConfig.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@DisplayName("암호화 키 지문 확인 - 실제 DB")
class EncryptionKeyVerifierPersistenceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 1, 12, 0);
    /** application-test.properties 의 hamalog.encryption.key = 아래 엔티티를 저장할 때 쓰인 키 */
    private static final String DB_KEY = "dxxQRAud2VfV7VgNmcEzX8CtYoIB+kVO6EzPMHUSO8w=";

    @Autowired
    private AppSettingRepository appSettingRepository;
    @Autowired
    private MemberRepository memberRepository;
    @Autowired
    private MoodDiaryRepository moodDiaryRepository;
    @Autowired
    private SideEffectRecordRepository sideEffectRecordRepository;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private EncryptedValueSampleRepository sampleRepository;

    @BeforeEach
    void setUp() {
        sampleRepository = new EncryptedValueSampleRepository(jdbcTemplate);
    }

    @AfterEach
    void cleanUp() {
        // 다른 키로 넣은 행은 엔티티로 읽으면 복호화에 실패하므로 SQL 로 지운다
        for (String table : new String[] {"side_effect_record", "mood_diary", "member", "app_setting"}) {
            jdbcTemplate.update("DELETE FROM " + table);
        }
    }

    /**
     * 다른 인스턴스가 지문을 방금 넣었는데 이 인스턴스는 '없음' 으로 읽은 경우 (첫 기동이 동시에 일어남, M3).
     * 첫 기록은 INSERT 여야 PK 충돌 → 다시 읽어 비교한다. 예전에는 ID 를 정한 엔티티라 merge(UPDATE)로 그 행을 조용히 덮어써,
     * 다른 키로 뜬 인스턴스가 지문을 자기 것으로 바꾸고 떴다.
     */
    @Test
    @DisplayName("동시 첫 기록: 행이 있는데 '없음' 으로 읽었으면 INSERT 가 PK 충돌 → 다시 읽어 비교 (덮어쓰지 않음)")
    void concurrentFirstWriteDoesNotOverwrite() {
        appSettingRepository.saveAndFlush(new AppSetting(EncryptionKeyVerifier.FINGERPRINT_SETTING,
                EncryptionKeyVerifierTest.FINGERPRINT_1, NOW));

        assertThatThrownBy(() -> verifierThatFirstReadsMissing(EncryptionKeyVerifierTest.KEY_2).verify())
                .isInstanceOfSatisfying(EncryptionKeyMismatchException.class, e -> {
                    assertThat(e.getReason()).isEqualTo(EncryptionKeyMismatchException.Reason.FINGERPRINT_DIFFERS);
                    assertThat(e.getStoredFingerprint()).isEqualTo(EncryptionKeyVerifierTest.FINGERPRINT_1);
                });
        assertThat(storedFingerprint()).as("먼저 기록한 인스턴스의 지문 그대로").isEqualTo(EncryptionKeyVerifierTest.FINGERPRINT_1);

        // 같은 키로 뜬 인스턴스는 충돌 뒤 같은 지문을 읽고 그대로 뜬다
        assertThatCode(() -> verifierThatFirstReadsMissing(EncryptionKeyVerifierTest.KEY_1).verify())
                .doesNotThrowAnyException();
        assertThat(storedFingerprint()).isEqualTo(EncryptionKeyVerifierTest.FINGERPRINT_1);
    }

    @Test
    @DisplayName("처음 기록은 INSERT, 읽어 온 행을 바꾸면 UPDATE (accept-key-change)")
    void firstWriteInsertsAndAcceptedChangeUpdates() {
        verifier(EncryptionKeyVerifierTest.KEY_1, false).verify();
        assertThat(storedFingerprint()).isEqualTo(EncryptionKeyVerifierTest.FINGERPRINT_1);

        new EncryptionKeyVerifier(EncryptionKeyVerifierTest.encryptionWith(EncryptionKeyVerifierTest.KEY_2),
                appSettingRepository, sampleRepository, true, () -> NOW.plusDays(1)).verify();

        AppSetting changed = appSettingRepository.findBySettingKey(EncryptionKeyVerifier.FINGERPRINT_SETTING).orElseThrow();
        assertThat(changed.getSettingValue()).isEqualTo(EncryptionKeyVerifierTest.FINGERPRINT_2);
        assertThat(changed.getUpdatedAt()).isEqualTo(NOW.plusDays(1));
        assertThat(changed.isNew()).as("읽어 온 행").isFalse();
        assertThat(new AppSetting("x", "y", NOW).isNew()).as("생성자로 만든 행").isTrue();
        assertThat(appSettingRepository.count()).isEqualTo(1);
    }

    /**
     * M2: 예전에는 회원 테이블의 암호문 하나만 봐서, 회원 암호문이 없는 DB(카카오·Apple 가입만)는 다른 키로도 떴다.
     * 마음일기 본문은 H2 에서 CLOB 이라 네이티브 쿼리로 다루기 어려웠다 - 같은 SQL 로 MySQL TEXT 도 읽는다.
     */
    @Test
    @DisplayName("지문 없는 DB: 회원 암호문이 없어도 마음일기(H2 CLOB)·증상 메모가 다른 키면 멈추고, 같은 키면 기록한다")
    void samplesDiaryAndSymptomMemo() {
        Member member = saveMemberWithoutEncryptedFields();
        moodDiaryRepository.save(MoodDiary.builder().member(member).diaryDate(LocalDate.of(2026, 11, 30))
                .moodType(MoodType.HAPPY).diaryType(DiaryType.FREE_FORM).freeContent("오늘 일기").build());
        sideEffectRecordRepository.save(SideEffectRecord.builder().member(member).createdAt(NOW).description("두통").build());

        assertThatThrownBy(() -> verifier(EncryptionKeyVerifierTest.KEY_2, false).verify())
                .isInstanceOfSatisfying(EncryptionKeyMismatchException.class, e ->
                        assertThat(e.getReason()).isEqualTo(EncryptionKeyMismatchException.Reason.EXISTING_DATA_UNREADABLE));
        assertThat(appSettingRepository.count()).as("기록하지 않음").isZero();

        verifier(DB_KEY, false).verify();
        assertThat(storedFingerprint()).isEqualTo(DataEncryptionUtil.fingerprintOf(DB_KEY));
    }

    @Test
    @DisplayName("컬럼마다 최근 5개만 본다 - 최근 증상 메모 5개가 다른 키로 저장됐으면 오래된 행이 풀려도 멈춘다")
    void samplesMostRecentRowsPerColumn() {
        Member member = saveMemberWithoutEncryptedFields();
        sideEffectRecordRepository.save(SideEffectRecord.builder().member(member).createdAt(NOW).description("오래된 메모").build());
        DataEncryptionUtil otherKey = EncryptionKeyVerifierTest.encryptionWith(EncryptionKeyVerifierTest.KEY_2);
        for (int i = 0; i < EncryptionKeyVerifier.SAMPLES_PER_COLUMN; i++) {
            Long id = sideEffectRecordRepository.save(SideEffectRecord.builder().member(member).createdAt(NOW.plusMinutes(i))
                    .description("새 메모").build()).getSideEffectRecordId();
            jdbcTemplate.update("UPDATE side_effect_record SET description = ? WHERE side_effect_record_id = ?",
                    otherKey.encrypt("다른 키 메모 " + i), id);
        }

        assertThatThrownBy(() -> verifier(DB_KEY, false).verify()).isInstanceOf(EncryptionKeyMismatchException.class);

        // 최근 것 하나라도 지금 키로 풀리면 (섞인 행은 WARN) 기록한다
        Long newest = sideEffectRecordRepository.save(SideEffectRecord.builder().member(member).createdAt(NOW.plusHours(1))
                .description("가장 최근 메모").build()).getSideEffectRecordId();
        assertThat(newest).isNotNull();
        verifier(DB_KEY, false).verify();
        assertThat(storedFingerprint()).isEqualTo(DataEncryptionUtil.fingerprintOf(DB_KEY));
    }

    @Test
    @DisplayName("빈 문자열(암호화하지 않고 저장된 값)은 표본이 아니다 - 어떤 키로도 '풀리므로'")
    void emptyValuesAreNotSamples() {
        Member member = saveMemberWithoutEncryptedFields();
        jdbcTemplate.update("UPDATE member SET phone_number = '', birthday = '' WHERE member_id = ?", member.getMemberId());
        moodDiaryRepository.save(MoodDiary.builder().member(member).diaryDate(LocalDate.of(2026, 11, 30))
                .moodType(MoodType.HAPPY).diaryType(DiaryType.FREE_FORM).freeContent("오늘 일기").build());
        jdbcTemplate.update("UPDATE mood_diary SET template_answer1 = '' WHERE member_id = ?", member.getMemberId());

        assertThat(sampleRepository.findRecentValues(EncryptionKeyVerifier.SAMPLES_PER_COLUMN).values())
                .as("free_content 한 개만").flatMap(values -> values).hasSize(1);
        assertThatThrownBy(() -> verifier(EncryptionKeyVerifierTest.KEY_2, false).verify())
                .as("빈 값이 '풀린 것' 으로 세어지면 통과해 버린다").isInstanceOf(EncryptionKeyMismatchException.class);
    }

    @Test
    @DisplayName("L5: 키를 넣지 않은 실행(임시 키)은 지문이 기록된 DB 로는 멈춘다, 지문이 없으면 아무것도 쓰지 않고 뜬다")
    void temporaryKeyRefusedWhenFingerprintStored() {
        EncryptionKeyVerifier withoutKey = new EncryptionKeyVerifier(
                new DataEncryptionUtil("", new org.springframework.mock.env.MockEnvironment()), appSettingRepository,
                sampleRepository, false, () -> NOW);
        assertThatCode(withoutKey::verify).doesNotThrowAnyException();
        assertThat(appSettingRepository.count()).isZero();

        verifier(EncryptionKeyVerifierTest.KEY_1, false).verify();

        assertThatThrownBy(withoutKey::verify)
                .isInstanceOfSatisfying(EncryptionKeyMismatchException.class, e -> {
                    assertThat(e.getReason()).isEqualTo(EncryptionKeyMismatchException.Reason.KEY_NOT_CONFIGURED);
                    assertThat(e.getStoredFingerprint()).isEqualTo(EncryptionKeyVerifierTest.FINGERPRINT_1);
                });
        assertThat(storedFingerprint()).isEqualTo(EncryptionKeyVerifierTest.FINGERPRINT_1);
    }

    private Member saveMemberWithoutEncryptedFields() {
        return memberRepository.save(Member.builder().loginId("keyverify-" + UUID.randomUUID() + "@hamalog.test")
                .password("x").nickName("회원").createdAt(NOW).build());
    }

    private EncryptionKeyVerifier verifier(String key, boolean acceptKeyChange) {
        return new EncryptionKeyVerifier(EncryptionKeyVerifierTest.encryptionWith(key), appSettingRepository,
                sampleRepository, acceptKeyChange, () -> NOW);
    }

    /** 첫 findBySettingKey 만 '없음', 그 뒤는 실제 DB (다른 인스턴스가 그 사이에 넣은 것과 같은 상태) */
    private EncryptionKeyVerifier verifierThatFirstReadsMissing(String key) {
        AppSettingRepository racing = mock(AppSettingRepository.class, delegatesTo(appSettingRepository));
        AtomicBoolean firstRead = new AtomicBoolean(true);
        doAnswer(read -> firstRead.getAndSet(false)
                ? Optional.empty()
                : appSettingRepository.findBySettingKey(read.getArgument(0)))
                .when(racing).findBySettingKey(anyString());
        return new EncryptionKeyVerifier(EncryptionKeyVerifierTest.encryptionWith(key), racing, sampleRepository, false,
                () -> NOW);
    }

    private String storedFingerprint() {
        return appSettingRepository.findBySettingKey(EncryptionKeyVerifier.FINGERPRINT_SETTING).orElseThrow().getSettingValue();
    }
}
