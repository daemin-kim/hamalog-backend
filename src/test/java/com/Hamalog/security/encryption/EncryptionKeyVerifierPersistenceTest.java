package com.Hamalog.security.encryption;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

import com.Hamalog.config.TestEncryptionConfig;
import com.Hamalog.domain.setting.AppSetting;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.repository.setting.AppSettingRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 키 지문 확인을 실제 DB(H2)로 - 기동 때처럼 테스트 트랜잭션 없이 저장소 호출마다 트랜잭션.
 */
@DataJpaTest
@ActiveProfiles("test")
@Import(TestEncryptionConfig.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@DisplayName("암호화 키 지문 확인 - 실제 DB")
class EncryptionKeyVerifierPersistenceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 1, 12, 0);

    @Autowired
    private AppSettingRepository appSettingRepository;

    @AfterEach
    void cleanUp() {
        appSettingRepository.deleteAll();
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
        new EncryptionKeyVerifier(EncryptionKeyVerifierTest.encryptionWith(EncryptionKeyVerifierTest.KEY_1),
                appSettingRepository, emptyMembers(), false, () -> NOW).verify();
        assertThat(storedFingerprint()).isEqualTo(EncryptionKeyVerifierTest.FINGERPRINT_1);

        new EncryptionKeyVerifier(EncryptionKeyVerifierTest.encryptionWith(EncryptionKeyVerifierTest.KEY_2),
                appSettingRepository, emptyMembers(), true, () -> NOW.plusDays(1)).verify();

        AppSetting changed = appSettingRepository.findBySettingKey(EncryptionKeyVerifier.FINGERPRINT_SETTING).orElseThrow();
        assertThat(changed.getSettingValue()).isEqualTo(EncryptionKeyVerifierTest.FINGERPRINT_2);
        assertThat(changed.getUpdatedAt()).isEqualTo(NOW.plusDays(1));
        assertThat(changed.isNew()).as("읽어 온 행").isFalse();
        assertThat(new AppSetting("x", "y", NOW).isNew()).as("생성자로 만든 행").isTrue();
        assertThat(appSettingRepository.count()).isEqualTo(1);
    }

    /** 첫 findBySettingKey 만 '없음', 그 뒤는 실제 DB (다른 인스턴스가 그 사이에 넣은 것과 같은 상태) */
    private EncryptionKeyVerifier verifierThatFirstReadsMissing(String key) {
        AppSettingRepository racing = mock(AppSettingRepository.class, delegatesTo(appSettingRepository));
        AtomicBoolean firstRead = new AtomicBoolean(true);
        doAnswer(read -> firstRead.getAndSet(false)
                ? Optional.empty()
                : appSettingRepository.findBySettingKey(read.getArgument(0)))
                .when(racing).findBySettingKey(anyString());
        return new EncryptionKeyVerifier(EncryptionKeyVerifierTest.encryptionWith(key), racing, emptyMembers(), false,
                () -> NOW);
    }

    private static MemberRepository emptyMembers() {
        MemberRepository members = mock(MemberRepository.class);
        Mockito.when(members.findAnyEncryptedValue()).thenReturn(List.of());
        return members;
    }

    private String storedFingerprint() {
        return appSettingRepository.findBySettingKey(EncryptionKeyVerifier.FINGERPRINT_SETTING).orElseThrow().getSettingValue();
    }
}
