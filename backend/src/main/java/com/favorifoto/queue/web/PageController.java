package com.favorifoto.queue.web;

import io.swagger.v3.oas.annotations.Operation;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** System health endpoint. */
@RestController
public class PageController {
    @Operation(summary = "Health check", tags = "System")
    @GetMapping("/health")
    public Map<String, Object> health() {
        return Map.of("ok", true);
    }
}
