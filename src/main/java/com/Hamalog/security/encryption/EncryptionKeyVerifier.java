package com.Hamalog.security.encryption;

import com.Hamalog.domain.setting.AppSetting;
import com.Hamalog.repository.setting.AppSettingRepository;
import com.Hamalog.repository.setting.EncryptedValueSampleRepository;
import com.Hamalog.repository.setting.EncryptedValueSampleRepository.EncryptedColumn;
import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import javax.crypto.AEADBadTagException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

/**
 * 기동 시 지금 암호화 키({@code HAMALOG_ENCRYPTION_KEY})가 이 DB 의 암호화 데이터를 만든 키인지 확인한다 (웹 서버가 요청을 받기 전).
 *
 * <p>다른 키로 뜨면 앱은 정상 기동하고 health 도 UP 이지만 이메일 로그인 401, 로그인된 사용자 모든 API 503, 마음일기·내보내기 500 이
 * 되고, 그동안 저장된 기록은 틀린 키로 암호화돼 섞인다 (2026-12-01 복구 훈련). 그래서 조용히 뜨지 않고 기동을 멈춘다.
 *
 * <ul>
 *   <li>DB({@code app_setting})에 키 지문({@link DataEncryptionUtil#keyFingerprint()}, 백업 덤프 첫 줄의 {@code key-sha256} 과 같은 계산)을
 *       기록해 두고 기동마다 비교한다. 같으면 통과, 다르면 {@link EncryptionKeyMismatchException} 으로 기동 실패
 *       (설명·조치는 {@link EncryptionKeyMismatchFailureAnalyzer}).</li>
 *   <li>기록이 없으면(빈 DB, 이 확인이 생기기 전의 DB·백업) 지금 지문을 기록한다. 단 암호화 컬럼(회원 휴대폰·생년월일·Apple 토큰,
 *       마음일기 본문, 증상 메모)마다 최근 값 {@value #SAMPLES_PER_COLUMN}개를 지금 키로 풀어 보고, 암호문이 있는데 <b>하나도</b>
 *       풀리지 않으면(GCM 태그 불일치) 기록하지 않고 멈춘다 — 지문이 없는 예전 백업을 다른 키로 복원한 경우. 하나라도 풀리면 이 키로 보고
 *       기록한다 (풀리지 않는 것이 섞여 있으면 WARN - 예전에 틀린 키로 저장된 행). 예전에는 회원 테이블의 아무 암호문 하나만 봐서
 *       회원 암호문이 없거나 그 하나가 섞인 행이면 판단이 틀렸다.</li>
 *   <li>키를 일부러 바꿨으면 {@code hamalog.encryption.accept-key-change=true}(환경변수 {@code HAMALOG_ENCRYPTION_ACCEPT_KEY_CHANGE})로
 *       한 번 띄워 지금 지문으로 덮어쓴다 (WARN). 예전 키로 암호화된 데이터는 다시 읽을 수 없다. 확인 뒤 설정을 지운다.</li>
 *   <li>키를 설정하지 않아 기동마다 임시 키를 쓰는 개발 실행은 DB 에 지문이 없을 때만 뜬다 (WARN). 지문이 있으면 그 DB 의 데이터는
 *       실제 키가 있어야 읽히므로 멈춘다 ({@link EncryptionKeyMismatchException.Reason#KEY_NOT_CONFIGURED}).</li>
 * </ul>
 * 같은 DB 를 쓰는 인스턴스 둘이 처음 기록을 동시에 하면 한쪽이 PK 충돌 → 다시 읽어 비교한다.
 * 키 값·평문은 로그에 남기지 않는다 (지문만).
 */
@Component
@Slf4j
public class EncryptionKeyVerifier implements SmartInitializingSingleton {

    /** app_setting.setting_key */
    public static final String FINGERPRINT_SETTING = "encryption.key-fingerprint";

    /** 지문이 기록되지 않은 DB 에서 암호화 컬럼마다 풀어 보는 최근 값 수 */
    static final int SAMPLES_PER_COLUMN = 5;

    private final DataEncryptionUtil encryptionUtil;
    private final AppSettingRepository appSettingRepository;
    private final EncryptedValueSampleRepository sampleRepository;
    private final boolean acceptKeyChange;
    private final Supplier<LocalDateTime> now;

    @Autowired
    public EncryptionKeyVerifier(
            DataEncryptionUtil encryptionUtil,
            AppSettingRepository appSettingRepository,
            EncryptedValueSampleRepository sampleRepository,
            @Value("${hamalog.encryption.accept-key-change:false}") boolean acceptKeyChange) {
        this(encryptionUtil, appSettingRepository, sampleRepository, acceptKeyChange, LocalDateTime::now);
    }

    EncryptionKeyVerifier(DataEncryptionUtil encryptionUtil, AppSettingRepository appSettingRepository,
                          EncryptedValueSampleRepository sampleRepository, boolean acceptKeyChange,
                          Supplier<LocalDateTime> now) {
        this.encryptionUtil = encryptionUtil;
        this.appSettingRepository = appSettingRepository;
        this.sampleRepository = sampleRepository;
        this.acceptKeyChange = acceptKeyChange;
        this.now = now;
    }

    @Override
    public void afterSingletonsInstantiated() {
        verify();
    }

    /**
     * @throws EncryptionKeyMismatchException 지금 키가 DB 의 데이터를 만든 키와 다를 때 (accept-key-change 가 꺼져 있으면),
     *                                        키를 설정하지 않았는데 DB 에 키 지문이 있을 때
     */
    void verify() {
        Optional<String> current = encryptionUtil.keyFingerprint();
        Optional<AppSetting> stored = appSettingRepository.findBySettingKey(FINGERPRINT_SETTING);
        if (current.isEmpty()) {
            if (stored.isPresent()) {
                // 키를 넣지 않은 개발·로컬 실행이 실제 키로 만든 DB 에 붙었다 - 임시 키로 쓰면 그 DB 에 읽을 수 없는 기록이 섞인다
                // (accept-key-change 로도 넘기지 않는다: 기동마다 바뀌는 임시 키는 기록할 지문이 없다)
                throw EncryptionKeyMismatchException.keyNotConfigured(stored.get().getSettingValue());
            }
            log.warn("[ENCRYPTION_KEY] 설정된 암호화 키가 없어 키 지문 확인을 건너뜁니다 (기동마다 바뀌는 임시 키이거나 암호화가 꺼짐, "
                    + "DB 에 키 지문 없음)");
            return;
        }
        String fingerprint = current.get();
        if (stored.isPresent()) {
            compare(stored.get(), fingerprint);
        } else {
            recordFirst(fingerprint);
        }
    }

    private void compare(AppSetting stored, String fingerprint) {
        String storedFingerprint = stored.getSettingValue();
        if (storedFingerprint.equals(fingerprint)) {
            if (acceptKeyChange) {
                log.warn("[ENCRYPTION_KEY] hamalog.encryption.accept-key-change=true 가 켜져 있습니다. 키 지문은 DB 와 같으니({}) "
                        + "HAMALOG_ENCRYPTION_ACCEPT_KEY_CHANGE 를 지우세요 - 켜 두면 다음에 키가 잘못 바뀌어도 막지 못합니다", fingerprint);
            } else {
                log.info("[ENCRYPTION_KEY] 암호화 키 확인 - DB 에 기록된 키 지문과 같음 ({})", fingerprint);
            }
            return;
        }
        if (!acceptKeyChange) {
            throw EncryptionKeyMismatchException.fingerprintDiffers(storedFingerprint, fingerprint);
        }
        stored.changeValue(fingerprint, now.get());
        appSettingRepository.save(stored);
        log.warn("[ENCRYPTION_KEY] hamalog.encryption.accept-key-change=true - DB 의 키 지문을 {} → {} 로 바꿉니다. "
                        + "예전 키로 암호화된 데이터(휴대폰·생년월일·마음일기 등)는 이제 읽을 수 없습니다. "
                        + "확인했으면 HAMALOG_ENCRYPTION_ACCEPT_KEY_CHANGE 를 지우세요 (docs/deploy/DEPLOY.md 10장)",
                storedFingerprint, fingerprint);
    }

    private void recordFirst(String fingerprint) {
        boolean unreadable = existingDataUnreadable(fingerprint);
        try {
            // 새 AppSetting 은 Persistable.isNew() 라 INSERT - 다른 인스턴스가 그 사이에 넣었으면 덮어쓰지 않고 PK 충돌
            appSettingRepository.saveAndFlush(new AppSetting(FINGERPRINT_SETTING, fingerprint, now.get()));
        } catch (DataIntegrityViolationException e) {
            // 같은 DB 의 다른 인스턴스가 먼저 기록했다 → 그 값과 비교
            AppSetting stored = appSettingRepository.findBySettingKey(FINGERPRINT_SETTING).orElseThrow(() -> e);
            compare(stored, fingerprint);
            return;
        }
        if (unreadable) {
            log.warn("[ENCRYPTION_KEY] hamalog.encryption.accept-key-change=true - 지금 키(지문 {})로 풀리지 않는 기존 암호화 데이터가 "
                    + "있지만 이 지문을 기록합니다. 예전 키로 암호화된 데이터는 읽을 수 없습니다. "
                    + "확인했으면 HAMALOG_ENCRYPTION_ACCEPT_KEY_CHANGE 를 지우세요", fingerprint);
        } else {
            log.info("[ENCRYPTION_KEY] 암호화 키 지문을 DB 에 처음 기록합니다: {} (다음 기동부터 이 지문과 다른 키로는 뜨지 않습니다)",
                    fingerprint);
        }
    }

    /**
     * 지문 기록 전의 DB: 암호화 컬럼마다 최근 값 {@value #SAMPLES_PER_COLUMN}개를 지금 키로 풀어 본다.
     * 암호문(GCM 태그가 있는 값)이 있는데 하나도 풀리지 않으면(다른 키) accept-key-change 가 꺼져 있을 때 멈춘다.
     * 하나라도 풀리면 이 키가 맞다고 보고, 풀리지 않는 것이 섞여 있으면 WARN 한다. 값은 로그에 남기지 않는다 (컬럼 이름·개수만).
     *
     * @return 하나도 풀리지 않는데 accept-key-change 로 넘어가는 경우 true
     */
    private boolean existingDataUnreadable(String fingerprint) {
        Map<EncryptedColumn, List<String>> samples = sampleRepository.findRecentValues(SAMPLES_PER_COLUMN);
        int readable = 0;
        int unreadable = 0;
        int notCiphertext = 0;
        Set<String> unreadableColumns = new LinkedHashSet<>();
        RuntimeException firstMismatch = null;
        for (Map.Entry<EncryptedColumn, List<String>> column : samples.entrySet()) {
            for (String value : column.getValue()) {
                try {
                    encryptionUtil.decrypt(value);
                    readable++;
                } catch (RuntimeException e) {
                    if (!isTagMismatch(e)) {
                        // 암호문 형식이 아닌 값(암호화 도입 전 평문 등) - 키가 맞는지 판단할 수 없다
                        notCiphertext++;
                        continue;
                    }
                    unreadable++;
                    unreadableColumns.add(column.getKey().label());
                    if (firstMismatch == null) {
                        firstMismatch = e;
                    }
                }
            }
        }
        if (notCiphertext > 0) {
            log.warn("[ENCRYPTION_KEY] 기존 암호화 컬럼 값 {}개를 암호문으로 읽지 못해 키 확인에서 뺍니다 (암호화 전 평문 등)", notCiphertext);
        }
        if (unreadable == 0) {
            return false;
        }
        if (readable > 0) {
            log.warn("[ENCRYPTION_KEY] 기존 암호문 {}개 중 {}개({})가 지금 키(지문 {})로 풀리지 않습니다. 풀리는 암호문이 있어 이 키를 "
                            + "맞는 키로 보고 지문을 기록합니다 - 풀리지 않는 행은 다른 키로 저장된 것이니 확인하세요 (docs/deploy/DEPLOY.md 10장)",
                    readable + unreadable, unreadable, String.join(", ", unreadableColumns), fingerprint);
            return false;
        }
        if (!acceptKeyChange) {
            throw EncryptionKeyMismatchException.existingDataUnreadable(fingerprint, firstMismatch);
        }
        return true;
    }

    private static boolean isTagMismatch(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof AEADBadTagException) {
                return true;
            }
        }
        return false;
    }
}
