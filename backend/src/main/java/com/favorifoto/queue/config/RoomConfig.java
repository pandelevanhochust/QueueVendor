package com.favorifoto.queue.config;

import com.favorifoto.queue.service.RoomSessionGuard;
import java.time.LocalDate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RoomConfig {
    @Bean
    @ConditionalOnMissingBean(RoomSessionGuard.class)
    public RoomSessionGuard defaultRoomSessionGuard() {
        return new RoomSessionGuard() {
            @Override
            public boolean hasActiveSessionsToday(long studioId, long roomId, LocalDate today) {
                return false;
            }

            @Override
            public boolean hasHistoricalSessions(long studioId, long roomId) {
                return false;
            }
        };
    }
}
