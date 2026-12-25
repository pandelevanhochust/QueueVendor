package com.favorifoto.queue.web;

import java.util.Map;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseBody;

/** Mounts the single-page frontend (../index.html, copied to classpath:/static at build time). */
@Controller
public class PageController {
    @GetMapping({"/", "/guest"})
    public String index() {
        return "forward:/index.html";
    }

    @io.swagger.v3.oas.annotations.Operation(summary = "Health check", tags = "System")
    @GetMapping("/health")
    @ResponseBody
    public Map<String, Object> health() {
        return Map.of("ok", true);
    }
}
