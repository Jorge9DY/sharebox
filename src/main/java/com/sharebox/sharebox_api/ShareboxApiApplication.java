package com.sharebox.sharebox_api;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

// @EnableScheduling activa los métodos @Scheduled (p. ej. la limpieza periódica de LoginAttemptLimiter).
@SpringBootApplication
@EnableScheduling
public class ShareboxApiApplication {

	public static void main(String[] args) {
		SpringApplication.run(ShareboxApiApplication.class, args);

	}

}
