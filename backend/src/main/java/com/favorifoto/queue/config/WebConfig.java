package com.favorifoto.queue.config;

import com.favorifoto.queue.entity.AppState;
import com.favorifoto.queue.repo.AppStateRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {
    @Value("${app.cors-allowed-origins:}")
    private String allowedOrigins;

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        if (allowedOrigins == null || allowedOrigins.isBlank()) return;
        registry.addMapping("/api/**")
                .allowedOrigins(allowedOrigins.trim().split("\\s*,\\s*"))
                .allowedMethods("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")
                .allowCredentials(true);
    }

    /** Make sure the single shared-state row exists. */
    @Bean
    CommandLineRunner seedState(AppStateRepository repo) {
        return args -> {
            if (!repo.existsById(AppState.ID)) repo.save(new AppState());
        };
    }

    /** API responses are live queue data and must never be cached. */
    @Component
    public static class NoStoreFilter extends OncePerRequestFilter {
        @Override
        protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
                throws ServletException, IOException {
            if (req.getRequestURI().startsWith("/api/")) res.setHeader("Cache-Control", "no-store");
            chain.doFilter(req, res);
        }
    }
}
