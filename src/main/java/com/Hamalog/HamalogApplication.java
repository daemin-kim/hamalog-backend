package com.Hamalog;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class HamalogApplication {

	// JVM 기본 시간대는 기동 중에 hamalog.time-zone 으로 맞춘다 (config.ServiceTimeZone)
	public static void main(String[] args) {
		SpringApplication.run(HamalogApplication.class, args);
	}

}
