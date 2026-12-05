package com.Hamalog.support;

import com.Hamalog.common.time.AppClock;
import java.time.Clock;
import org.springframework.core.Ordered;
import org.springframework.test.context.TestContext;
import org.springframework.test.context.TestExecutionListener;

/**
 * 테스트마다 {@link AppClock} 을 그 테스트 컨텍스트의 Clock 빈으로 다시 끼운다 (META-INF/spring.factories 로 등록)
 *
 * <p>스프링 테스트는 컨텍스트를 캐시해 한 JVM 에 여러 개를 띄운다. AppClock 은 정적이라 마지막에 만든 컨텍스트의 시계가
 * 남는데, 그러면 캐시에서 다시 꺼낸 E2E 컨텍스트(고정 TestClockConfig)의 엔티티가 다른 컨텍스트의 시계로 시각을 찍는다.
 * 테스트 메서드 전에 지금 컨텍스트의 Clock(@Primary 우선)을 끼우고, Clock 빈이 없는 슬라이스 테스트와 테스트 클래스가
 * 끝난 뒤에는 시스템 시계로 되돌려 스프링 없는 단위 테스트로 새지 않게 한다.
 */
public class AppClockTestExecutionListener implements TestExecutionListener, Ordered {

    /** 의존성 주입(2000) 뒤 — 컨텍스트가 이미 떠 있다 */
    @Override
    public int getOrder() {
        return 2500;
    }

    @Override
    public void beforeTestMethod(TestContext testContext) {
        if (!testContext.hasApplicationContext()) {
            AppClock.reset();
            return;
        }
        Clock clock = testContext.getApplicationContext().getBeanProvider(Clock.class).getIfUnique();
        if (clock != null) {
            AppClock.install(clock);
        } else {
            AppClock.reset();
        }
    }

    @Override
    public void afterTestClass(TestContext testContext) {
        AppClock.reset();
    }
}
