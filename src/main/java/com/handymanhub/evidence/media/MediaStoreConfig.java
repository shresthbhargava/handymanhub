package com.handymanhub.evidence.media;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

// media.store: "s3" for real storage, "memory" for development and tests.
@Configuration
public class MediaStoreConfig {

    @Bean
    MediaStore mediaStore(@Value("${media.store}") String store,
                          @Value("${media.s3.endpoint}") String endpoint,
                          @Value("${media.s3.public-endpoint:}") String publicEndpoint,
                          @Value("${media.s3.region}") String region,
                          @Value("${media.s3.bucket}") String bucket,
                          @Value("${media.s3.access-key-id}") String accessKeyId,
                          @Value("${media.s3.secret-access-key}") String secretAccessKey) {
        return switch (store) {
            case "s3" -> new S3MediaStore(endpoint, publicEndpoint, region, bucket, accessKeyId, secretAccessKey);
            case "memory" -> new InMemoryMediaStore();
            default -> throw new IllegalStateException("media.store must be s3 or memory, not: " + store);
        };
    }
}
