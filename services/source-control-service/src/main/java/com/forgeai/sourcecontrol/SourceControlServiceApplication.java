package com.forgeai.sourcecontrol;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class SourceControlServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(SourceControlServiceApplication.class, args);
    }
}
