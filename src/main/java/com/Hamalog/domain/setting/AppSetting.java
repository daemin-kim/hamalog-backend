package com.Hamalog.domain.setting;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.data.domain.Persistable;

/**
 * 서버가 스스로 기록하고 기동 때 확인하는 값 한 줄 (키-값, V37). 회원 데이터가 아니다.
 *
 * <ul>
 *   <li>{@code encryption.key-fingerprint}: 이 DB 의 암호화 데이터를 만든 {@code HAMALOG_ENCRYPTION_KEY} 의 지문
 *       ({@link com.Hamalog.security.encryption.EncryptionKeyVerifier})</li>
 * </ul>
 *
 * <p>키를 직접 정하는 엔티티라 {@link Persistable} 로 새 행인지 알린다: {@code new AppSetting(...)} 의 저장은 INSERT(이미 있으면 PK 충돌),
 * 읽어 온 행의 저장은 UPDATE. 예전에는 Spring Data 가 ID 가 있으니 merge 해서, 다른 인스턴스가 방금 넣은 행을 조용히 덮어썼다
 * (첫 지문 기록이 동시에 일어나면 PK 충돌로 알아채야 하는데 못 했다).
 */
@Entity
@Table(name = "app_setting")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AppSetting implements Persistable<String> {

    @Id
    @Column(name = "setting_key", length = 64)
    private String settingKey;

    @Column(name = "setting_value", nullable = false, length = 255)
    private String settingValue;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    /** DB 에 있는 행인지 (읽어 왔거나 저장한 뒤 true). 생성자로 만든 것은 새 행 */
    @Transient
    @Getter(AccessLevel.NONE)
    private boolean stored;

    public AppSetting(String settingKey, String settingValue, LocalDateTime updatedAt) {
        this.settingKey = settingKey;
        this.settingValue = settingValue;
        this.updatedAt = updatedAt;
    }

    public void changeValue(String settingValue, LocalDateTime updatedAt) {
        this.settingValue = settingValue;
        this.updatedAt = updatedAt;
    }

    @Override
    public String getId() {
        return settingKey;
    }

    @Override
    public boolean isNew() {
        return !stored;
    }

    @PostLoad
    @PostPersist
    void markStored() {
        this.stored = true;
    }
}
