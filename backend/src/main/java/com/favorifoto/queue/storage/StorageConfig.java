package com.favorifoto.queue.storage;

import java.nio.file.Path;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Uses R2 when every R2_* value is set, local disk when none is, and refuses to start when only some are. */
@Configuration
public class StorageConfig {
    private static final Logger log = LoggerFactory.getLogger(StorageConfig.class);

    @Bean
    ThemeImageStorage themeImageStorage(
            @Value("${app.r2.account-id:}") String accountId,
            @Value("${app.r2.access-key-id:}") String accessKeyId,
            @Value("${app.r2.secret-access-key:}") String secretAccessKey,
            @Value("${app.r2.bucket:}") String bucket,
            @Value("${app.r2.public-base-url:}") String publicBaseUrl,
            @Value("${app.local-media-dir:./data/media}") String localDir) {
        String[] r2 = Stream.of(accountId, accessKeyId, secretAccessKey, bucket, publicBaseUrl)
                .map(String::trim).toArray(String[]::new);
        long filled = Stream.of(r2).filter(v -> !v.isEmpty()).count();
        if (filled == r2.length) {
            log.info("Theme preview images: Cloudflare R2 bucket '{}'", r2[3]);
            return new R2ThemeImageStorage(r2[0], r2[1], r2[2], r2[3], r2[4]);
        }
        if (filled > 0) {
            throw new IllegalStateException("R2 is only partly configured. Set all of R2_ACCOUNT_ID, "
                    + "R2_ACCESS_KEY_ID, R2_SECRET_ACCESS_KEY, R2_BUCKET and R2_PUBLIC_BASE_URL, or none of them");
        }
        log.warn("R2 is not configured; theme preview images are stored on local disk at {}", localDir);
        return new LocalThemeImageStorage(Path.of(localDir));
    }
}
