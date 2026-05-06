package com.aimeeting.platform;

import org.springframework.amqp.rabbit.annotation.EnableRabbit;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
@EnableRabbit
public class AiMeetingPlatformApplication {

    public static void main(String[] args) {
        SpringApplication.run(AiMeetingPlatformApplication.class, args);
    }
}
