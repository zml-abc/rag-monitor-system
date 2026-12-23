package com.ragmonitor;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@EnableScheduling
@SpringBootApplication
public class RagMonitorApplication {
    public static void main(String[] args) {
        SpringApplication.run(RagMonitorApplication.class, args);
    }
}
