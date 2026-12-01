package com.Hamalog.security.encryption;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.Hamalog.domain.setting.AppSetting;
import com.Hamalog.repository.setting.AppSettingRepository;
import com.Hamalog.repository.setting.EncryptedValueSampleRepository;
import com.Hamalog.repository.setting.EncryptedValueSampleRepository.EncryptedColumn;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mock.env.MockEnvironment;

@DisplayName("암호화 키 지문 확인 (기동 시 다른 키로 뜨지 않게)")
class EncryptionKeyVerifierTest {

    /** Base64("key-verifier-test-key-number-01!") - 테스트 전용 */
    static final String KEY_1 = "a2V5LXZlcmlmaWVyLXRlc3Qta2V5LW51bWJlci0wMSE=";
    /** printf %s "$KEY_1" | sha256sum | cut -c1-16 (backup.sh·restore.sh 와 같은 계산으로 셸에서 구한 값) */
    static final String FINGERPRINT_1 = "16a000cf1e45ea99";
    /** Base64("key-verifier-test-key-number-02!") */
    static final String KEY_2 = "a2V5LXZlcmlmaWVyLXRlc3Qta2V5LW51bWJlci0wMiE=";
    static final String FINGERPRINT_2 = "4ced2ce6f43e5cdd";
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 1, 12, 0);

    private final AppSettingRepository appSettings = mock(AppSettingRepository.class);
    private final EncryptedValueSampleRepository samples = mock(EncryptedValueSampleRepository.class);
    private static final EncryptedColumn PHONE = EncryptedValueSampleRepository.ENCRYPTED_COLUMNS.get(0);
    private static final EncryptedColumn DIARY = new EncryptedColumn("mood_diary", "mood_diary_id", "free_content");
    private static final EncryptedColumn SYMPTOM_MEMO = new EncryptedColumn("side_effect_record", "side_effect_record_id", "description");

    static DataEncryptionUtil encryptionWith(String key) {
        MockEnvironment environment = new MockEnvironment().withProperty("hamalog.encryption.key", key);
        environment.setActiveProfiles("test");
        return new DataEncryptionUtil(key, environment);
    }

    private EncryptionKeyVerifier verifier(String key, boolean acceptKeyChange) {
        return new EncryptionKeyVerifier(encryptionWith(key), appSettings, samples, acceptKeyChange, () -> NOW);
    }

    /** 지문이 없을 때 컬럼마다 살펴볼 최근 값 (빈 Map = 암호화 데이터 없음) */
    private void sampled(Map<EncryptedColumn, List<String>> values) {
        when(samples.findRecentValues(anyInt())).thenReturn(values);
    }

    private void sampled(String... phoneValues) {
        sampled(Map.of(PHONE, List.of(phoneValues)));
    }

    private void noFingerprint() {
        when(appSettings.findBySettingKey(EncryptionKeyVerifier.FINGERPRINT_SETTING)).thenReturn(Optional.empty());
    }

    private void stored(String fingerprint) {
        when(appSettings.findBySettingKey(EncryptionKeyVerifier.FINGERPRINT_SETTING))
                .thenReturn(Optional.of(new AppSetting(EncryptionKeyVerifier.FINGERPRINT_SETTING, fingerprint, NOW.minusDays(1))));
    }

    @Test
    @DisplayName("지문 = 키 문자열의 SHA-256 앞 16자 - backup.sh 의 printf %s \"$KEY\" | sha256sum | cut -c1-16 과 같다")
    void fingerprintMatchesBackupScript() {
        assertThat(DataEncryptionUtil.fingerprintOf(KEY_1)).isEqualTo(FINGERPRINT_1);
        assertThat(encryptionWith(KEY_1).keyFingerprint()).contains(FINGERPRINT_1);
        assertThat(encryptionWith(KEY_2).keyFingerprint()).contains(FINGERPRINT_2);
        // 키를 설정하지 않은 개발 실행(기동마다 임시 키)은 지문이 없다
        assertThat(new DataEncryptionUtil("", new MockEnvironment()).keyFingerprint()).isEmpty();
    }

    @Test
    @DisplayName("DB 의 지문과 같으면 통과하고 아무것도 쓰지 않는다")
    void sameFingerprintPasses() {
        stored(FINGERPRINT_1);

        assertThatCode(() -> verifier(KEY_1, false).verify()).doesNotThrowAnyException();

        verify(appSettings, never()).save(any());
        verify(appSettings, never()).saveAndFlush(any());
        verifyNoInteractions(samples);
    }

    @Test
    @DisplayName("기록이 없고 암호화 데이터도 없으면(빈 DB) 지금 지문을 기록한다")
    void recordsFingerprintOnEmptyDatabase() {
        noFingerprint();
        sampled(Map.of());

        verifier(KEY_1, false).verify();

        AppSetting saved = savedSetting();
        assertThat(saved.getSettingKey()).isEqualTo("encryption.key-fingerprint");
        assertThat(saved.getSettingValue()).isEqualTo(FINGERPRINT_1);
        assertThat(saved.getUpdatedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("기록이 없고 기존 암호문이 지금 키로 풀리면 기록한다 (이 확인이 들어간 뒤 첫 기동)")
    void recordsFingerprintWhenExistingDataDecrypts() {
        noFingerprint();
        sampled(encryptionWith(KEY_1).encrypt("01012345678"));

        verifier(KEY_1, false).verify();

        assertThat(savedSetting().getSettingValue()).isEqualTo(FINGERPRINT_1);
    }

    @Test
    @DisplayName("기록이 없는데 기존 암호문이 지금 키로 풀리지 않으면(지문 없는 예전 백업을 다른 키로 복원) 기록하지 않고 멈춘다")
    void refusesWhenExistingDataIsFromAnotherKey() {
        noFingerprint();
        sampled(encryptionWith(KEY_1).encrypt("01012345678"));

        assertThatThrownBy(() -> verifier(KEY_2, false).verify())
                .isInstanceOfSatisfying(EncryptionKeyMismatchException.class, e -> {
                    assertThat(e.getReason()).isEqualTo(EncryptionKeyMismatchException.Reason.EXISTING_DATA_UNREADABLE);
                    assertThat(e.getCurrentFingerprint()).isEqualTo(FINGERPRINT_2);
                    assertThat(e.getStoredFingerprint()).isNull();
                    assertThat(e.getMessage()).contains(FINGERPRINT_2).doesNotContain(KEY_1).doesNotContain(KEY_2);
                });
        verify(appSettings, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("풀리지 않는 기존 암호문이 있어도 accept-key-change 면 지금 지문을 기록한다")
    void acceptKeyChangeRecordsDespiteUnreadableData() {
        noFingerprint();
        sampled(encryptionWith(KEY_1).encrypt("01012345678"));

        verifier(KEY_2, true).verify();

        assertThat(savedSetting().getSettingValue()).isEqualTo(FINGERPRINT_2);
    }

    @Test
    @DisplayName("기존 값이 암호문 형식이 아니면(암호화 전 평문 등) 키를 판단할 수 없어 그대로 기록한다")
    void nonCiphertextSampleIsInconclusive() {
        noFingerprint();
        sampled("01012345678");

        verifier(KEY_1, false).verify();

        assertThat(savedSetting().getSettingValue()).isEqualTo(FINGERPRINT_1);
    }

    @Test
    @DisplayName("DB 의 지문과 다르면 기동을 멈춘다 - 두 지문을 알려 주고 키는 드러내지 않는다")
    void differentFingerprintRefusesToStart() {
        stored(FINGERPRINT_1);

        assertThatThrownBy(() -> verifier(KEY_2, false).verify())
                .isInstanceOfSatisfying(EncryptionKeyMismatchException.class, e -> {
                    assertThat(e.getReason()).isEqualTo(EncryptionKeyMismatchException.Reason.FINGERPRINT_DIFFERS);
                    assertThat(e.getStoredFingerprint()).isEqualTo(FINGERPRINT_1);
                    assertThat(e.getCurrentFingerprint()).isEqualTo(FINGERPRINT_2);
                    assertThat(e.getMessage()).contains(FINGERPRINT_1, FINGERPRINT_2)
                            .doesNotContain(KEY_1).doesNotContain(KEY_2);
                });
        verify(appSettings, never()).save(any());
    }

    @Test
    @DisplayName("다르지만 accept-key-change 면 DB 의 지문을 지금 것으로 바꾸고 뜬다")
    void acceptKeyChangeOverwritesFingerprint() {
        stored(FINGERPRINT_1);

        verifier(KEY_2, true).verify();

        ArgumentCaptor<AppSetting> captor = ArgumentCaptor.forClass(AppSetting.class);
        verify(appSettings).save(captor.capture());
        assertThat(captor.getValue().getSettingValue()).isEqualTo(FINGERPRINT_2);
        assertThat(captor.getValue().getUpdatedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("같은데 accept-key-change 가 켜져 있으면 바꾸지 않는다 (경고만)")
    void acceptKeyChangeWithSameFingerprintChangesNothing() {
        stored(FINGERPRINT_1);

        verifier(KEY_1, true).verify();

        verify(appSettings, never()).save(any());
    }

    @Test
    @DisplayName("키를 설정하지 않은 개발 실행은 DB 에 지문이 없으면 확인 없이 뜬다 (아무것도 쓰지 않음)")
    void skipsWithoutConfiguredKey() {
        noFingerprint();

        new EncryptionKeyVerifier(new DataEncryptionUtil("", new MockEnvironment()), appSettings, samples, false, () -> NOW)
                .afterSingletonsInstantiated();

        verify(appSettings, never()).saveAndFlush(any());
        verify(appSettings, never()).save(any());
        verifyNoInteractions(samples);
    }

    @Test
    @DisplayName("키를 설정하지 않았는데(임시 키) DB 에 지문이 있으면 멈춘다 - accept-key-change 로도 넘기지 않는다 (L5)")
    void refusesTemporaryKeyWhenFingerprintStored() {
        stored(FINGERPRINT_1);

        for (boolean acceptKeyChange : new boolean[] {false, true}) {
            assertThatThrownBy(() -> new EncryptionKeyVerifier(new DataEncryptionUtil("", new MockEnvironment()), appSettings,
                    samples, acceptKeyChange, () -> NOW).verify())
                    .isInstanceOfSatisfying(EncryptionKeyMismatchException.class, e -> {
                        assertThat(e.getReason()).isEqualTo(EncryptionKeyMismatchException.Reason.KEY_NOT_CONFIGURED);
                        assertThat(e.getStoredFingerprint()).isEqualTo(FINGERPRINT_1);
                        assertThat(e.getCurrentFingerprint()).isNull();
                        assertThat(e.getExitCode()).isEqualTo(78);
                    });
        }
        verify(appSettings, never()).save(any());
        verifyNoInteractions(samples);
    }

    @Test
    @DisplayName("다른 인스턴스가 먼저 기록했으면(PK 충돌) 그 값과 비교한다")
    void concurrentFirstRecordComparesWithWinner() {
        when(appSettings.findBySettingKey(EncryptionKeyVerifier.FINGERPRINT_SETTING))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(new AppSetting(EncryptionKeyVerifier.FINGERPRINT_SETTING, FINGERPRINT_1, NOW)));
        sampled(Map.of());
        when(appSettings.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("Duplicate entry"));

        assertThatThrownBy(() -> verifier(KEY_2, false).verify())
                .isInstanceOfSatisfying(EncryptionKeyMismatchException.class,
                        e -> assertThat(e.getStoredFingerprint()).isEqualTo(FINGERPRINT_1));
    }

    @Test
    @DisplayName("회원 암호문이 없어도 마음일기·증상 메모 등 다른 암호화 컬럼으로 확인한다 - 하나도 안 풀리면 멈춘다")
    void checksEveryEncryptedTable() {
        noFingerprint();
        DataEncryptionUtil other = encryptionWith(KEY_1);
        Map<EncryptedColumn, List<String>> values = new LinkedHashMap<>();
        values.put(PHONE, List.of());
        values.put(DIARY, List.of(other.encrypt("오늘 일기"), other.encrypt("어제 일기")));
        values.put(SYMPTOM_MEMO, List.of(other.encrypt("두통")));
        sampled(values);

        assertThatThrownBy(() -> verifier(KEY_2, false).verify())
                .isInstanceOfSatisfying(EncryptionKeyMismatchException.class, e ->
                        assertThat(e.getReason()).isEqualTo(EncryptionKeyMismatchException.Reason.EXISTING_DATA_UNREADABLE));
        verify(appSettings, never()).saveAndFlush(any());
        verify(samples).findRecentValues(EncryptionKeyVerifier.SAMPLES_PER_COLUMN);
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    @DisplayName("일부만 풀려도(예전에 틀린 키로 저장된 행이 섞임) 지금 키가 맞다고 보고 기록한다 - WARN 에 컬럼 이름·개수만, 값은 없다")
    void someReadableRecordsWithWarning(CapturedOutput output) {
        noFingerprint();
        String strayPhone = encryptionWith(KEY_2).encrypt("01099998888");
        Map<EncryptedColumn, List<String>> values = new LinkedHashMap<>();
        values.put(PHONE, List.of(strayPhone, encryptionWith(KEY_1).encrypt("01012345678")));
        values.put(DIARY, List.of(encryptionWith(KEY_1).encrypt("오늘 일기")));
        sampled(values);

        verifier(KEY_1, false).verify();

        assertThat(savedSetting().getSettingValue()).isEqualTo(FINGERPRINT_1);
        assertThat(output.getOut()).contains("기존 암호문 3개 중 1개(member.phone_number)", FINGERPRINT_1)
                .doesNotContain(strayPhone).doesNotContain("01099998888").doesNotContain(KEY_1);
    }

    @Test
    @DisplayName("암호문 형식이 아닌 값은 판단에서 빼고, 남은 암호문이 하나도 안 풀리면 멈춘다")
    void nonCiphertextDoesNotCountAsReadable() {
        noFingerprint();
        sampled("01012345678", encryptionWith(KEY_1).encrypt("01012345678"));

        assertThatThrownBy(() -> verifier(KEY_2, false).verify()).isInstanceOf(EncryptionKeyMismatchException.class);
    }

    private AppSetting savedSetting() {
        ArgumentCaptor<AppSetting> captor = ArgumentCaptor.forClass(AppSetting.class);
        verify(appSettings).saveAndFlush(captor.capture());
        return captor.getValue();
    }
}
