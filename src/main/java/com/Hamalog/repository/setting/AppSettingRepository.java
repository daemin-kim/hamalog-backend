package com.Hamalog.repository.setting;

import com.Hamalog.domain.setting.AppSetting;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AppSettingRepository extends JpaRepository<AppSetting, String> {

    Optional<AppSetting> findBySettingKey(String settingKey);
}
