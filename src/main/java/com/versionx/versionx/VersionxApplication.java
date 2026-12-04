package com.versionx.versionx;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootApplication(scanBasePackages = "com.versionx")
@EntityScan("com.versionx.entity")
@EnableJpaRepositories("com.versionx.repository")
public class VersionxApplication {

	public static void main(String[] args) {
		SpringApplication.run(VersionxApplication.class, args);
	}

}
