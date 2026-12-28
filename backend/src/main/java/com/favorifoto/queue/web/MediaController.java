package com.favorifoto.queue.web;

import com.favorifoto.queue.storage.LocalThemeImageStorage;
import com.favorifoto.queue.storage.ThemeImageStorage;
import io.swagger.v3.oas.annotations.Hidden;
import java.time.Duration;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** Serves Theme previews from local disk. With R2 configured browsers load them from the bucket instead. */
@Hidden
@RestController
public class MediaController {
    private final ThemeImageStorage storage;

    public MediaController(ThemeImageStorage storage) {
        this.storage = storage;
    }

    @GetMapping(LocalThemeImageStorage.URL_PREFIX + "{*key}")
    public ResponseEntity<byte[]> image(@PathVariable String key) {
        if (!(storage instanceof LocalThemeImageStorage local)) return ResponseEntity.notFound().build();
        String relative = key.substring(1);
        return local.read(relative)
                .map(data -> ResponseEntity.ok()
                        .contentType(MediaTypeFactory.getMediaType(relative).orElse(MediaType.APPLICATION_OCTET_STREAM))
                        .header("X-Content-Type-Options", "nosniff")
                        .cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
                        .body(data))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}
