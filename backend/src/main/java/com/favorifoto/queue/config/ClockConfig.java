package com.favorifoto.queue.config;

import java.time.Clock;
import java.time.ZoneId;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Authoritative GMT+7 (Asia/Ho_Chi_Minh) clock for all studio scheduling, rollover, and expiry rules. */
@Configuration
public class ClockConfig {
    public static final ZoneId STUDIO_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Bean
    @ConditionalOnMissingBean(Clock.class)
    public Clock studioClock() {
        return Clock.system(STUDIO_ZONE);
    }
}
