package com.Hamalog;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class HamalogApplication {

	public static void main(String[] args) {
		// LocalDateTime.now() 등 Clock 을 거치지 않는 코드도 서비스 기준 시간대를 쓰도록 맞춘다
		java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone(
				System.getenv().getOrDefault("HAMALOG_TIME_ZONE", "Asia/Seoul")));
		SpringApplication.run(HamalogApplication.class, args);
	}

}
