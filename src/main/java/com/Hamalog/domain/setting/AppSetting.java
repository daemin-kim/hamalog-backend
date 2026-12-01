package com.Hamalog.domain.setting;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 서버가 스스로 기록하고 기동 때 확인하는 값 한 줄 (키-값, V37). 회원 데이터가 아니다.
 *
 * <ul>
 *   <li>{@code encryption.key-fingerprint}: 이 DB 의 암호화 데이터를 만든 {@code HAMALOG_ENCRYPTION_KEY} 의 지문
 *       ({@link com.Hamalog.security.encryption.EncryptionKeyVerifier})</li>
 * </ul>
 */
@Entity
@Table(name = "app_setting")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AppSetting {

    @Id
    @Column(name = "setting_key", length = 64)
    private String settingKey;

    @Column(name = "setting_value", nullable = false, length = 255)
    private String settingValue;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public AppSetting(String settingKey, String settingValue, LocalDateTime updatedAt) {
        this.settingKey = settingKey;
        this.settingValue = settingValue;
        this.updatedAt = updatedAt;
    }

    public void changeValue(String settingValue, LocalDateTime updatedAt) {
        this.settingValue = settingValue;
        this.updatedAt = updatedAt;
    }
}
