package com.Hamalog;

import static org.assertj.core.api.Assertions.assertThat;

import com.Hamalog.config.TestRedisConfig;
import com.Hamalog.controller.notification.NotificationController;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * 로컬 개발 프로필(application-local.properties: H2 + ddl-auto=update)로 애플리케이션 컨텍스트가 뜨는지 확인한다.
 * 앱 개발 중 ./gradlew bootRun --args=--spring.profiles.active=local 로 띄우는 설정과 같다 (Redis 만 가짜).
 */
@SpringBootTest
@ActiveProfiles("local")
@Import(TestRedisConfig.class)
@DisplayName("로컬 프로필 컨텍스트 로드")
class LocalProfileContextTest {

    @Autowired
    private ApplicationContext context;

    @Test
    @DisplayName("로컬 프로필로 컨텍스트가 뜨고, 서버 푸시·메시지 큐 빈은 없다")
    void contextLoadsWithoutPushInfrastructure() {
        assertThat(context.getBean(NotificationController.class)).isNotNull();
        assertThat(context.getBeanDefinitionNames())
                .noneMatch(name -> name.toLowerCase().contains("fcm")
                        || name.toLowerCase().contains("firebase")
                        || name.toLowerCase().contains("messagequeue")
                        || name.toLowerCase().contains("notificationscheduler")
                        || name.toLowerCase().contains("notificationconsumer"));
    }
}
