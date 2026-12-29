package com.handymanhub.evidence;

import com.handymanhub.evidence.media.InMemoryMediaStore;
import com.handymanhub.evidence.media.MediaStore;
import com.handymanhub.evidence.media.MediaStoreConfig;
import com.handymanhub.evidence.media.S3MediaStore;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.net.URI;
import java.time.Duration;
import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

// Presigning is computed locally, so nothing here touches the network. The
// signature's own timestamp is the real time, not the application clock.
class S3MediaStoreTest {

    private static final S3MediaStore store = new S3MediaStore(
            "https://example.invalid", "auto", "test-bucket", "AKIDEXAMPLE", "not-a-real-secret");

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(MediaStoreConfig.class);

    @AfterAll
    static void close() {
        store.close();
    }

    @Test
    void presignedPutSignsContentTypeAndLength() {
        URI url = store.presignPut("evidence/e/m", "image/jpeg", 1234, Duration.ofMinutes(5));

        Map<String, String> query = query(url);
        // Exactly these: a phone sends nothing else, so any further signed
        // header (such as an SDK checksum) would make R2 refuse the upload.
        assertEquals("content-length%3Bcontent-type%3Bhost", query.get("X-Amz-SignedHeaders"));
        assertFalse(url.getRawQuery().toLowerCase().contains("checksum"), url.getRawQuery());
    }

    @Test
    void urlsArePathStyleOnTheConfiguredEndpoint() {
        for (URI url : new URI[] {
                store.presignPut("evidence/e/m", "image/webp", 1, Duration.ofMinutes(5)),
                store.presignGet("evidence/e/m", Duration.ofMinutes(5))}) {
            assertEquals("https", url.getScheme());
            assertEquals("example.invalid", url.getHost());
            assertEquals("/test-bucket/evidence/e/m", url.getPath());
            assertTrue(query(url).get("X-Amz-Credential").contains("%2Fauto%2Fs3%2F"), url.toString());
        }
    }

    @Test
    void presignedUrlsUseThePublicEndpointWhenOneIsSet() {
        // The backend talks to the store on a private address (http://minio:9000),
        // but phones must be sent to the address the public reaches it on.
        try (S3MediaStore split = new S3MediaStore("http://minio:9000", "https://hunarsetu.example.ts.net",
                "us-east-1", "test-bucket", "AKIDEXAMPLE", "not-a-real-secret")) {
            for (URI url : new URI[] {
                    split.presignPut("evidence/e/m", "image/jpeg", 1, Duration.ofMinutes(5)),
                    split.presignGet("evidence/e/m", Duration.ofMinutes(5))}) {
                assertEquals("https", url.getScheme());
                assertEquals("hunarsetu.example.ts.net", url.getHost());
                assertEquals(-1, url.getPort());
                assertEquals("/test-bucket/evidence/e/m", url.getPath());
            }
        }
    }

    @Test
    void aBlankPublicEndpointMeansTheSameEndpoint() {
        try (S3MediaStore same = new S3MediaStore("https://example.invalid", " ",
                "auto", "test-bucket", "AKIDEXAMPLE", "not-a-real-secret")) {
            assertEquals("example.invalid", same.presignGet("k", Duration.ofMinutes(5)).getHost());
        }
    }

    @Test
    void configPassesThePublicEndpointToTheStore() {
        context.withPropertyValues("media.store=s3", "media.s3.endpoint=http://minio:9000",
                        "media.s3.public-endpoint=https://hunarsetu.example.ts.net", "media.s3.region=us-east-1",
                        "media.s3.bucket=b", "media.s3.access-key-id=a", "media.s3.secret-access-key=s")
                .run(started -> assertEquals("hunarsetu.example.ts.net", started.getBean(MediaStore.class)
                        .presignGet("k", Duration.ofMinutes(5)).getHost()));
    }

    @Test
    void presignedUrlExpiresAfterTtl() {
        Duration ttl = Duration.ofMinutes(5);

        assertEquals("300", query(store.presignPut("k", "image/jpeg", 1, ttl)).get("X-Amz-Expires"));
        assertEquals("300", query(store.presignGet("k", ttl)).get("X-Amz-Expires"));
    }

    @Test
    void s3WithoutBucketOrEndpointFailsAtStartup() {
        for (String[] settings : new String[][] {
                {"media.s3.endpoint=https://example.invalid", "media.s3.bucket="},
                {"media.s3.endpoint= ", "media.s3.bucket=test-bucket"}}) {
            context.withPropertyValues(withKeys("media.store=s3", settings[0], settings[1]))
                    .run(started -> {
                        Throwable root = started.getStartupFailure();
                        assertNotNull(root);
                        while (root.getCause() != null) {
                            root = root.getCause();
                        }
                        assertInstanceOf(IllegalStateException.class, root);
                        assertEquals("MEDIA_S3_BUCKET and MEDIA_S3_ENDPOINT must be set", root.getMessage());
                    });
        }
    }

    @Test
    void theStoreSettingPicksTheImplementation() {
        context.withPropertyValues(withKeys("media.store=s3",
                        "media.s3.endpoint=https://example.invalid", "media.s3.bucket=test-bucket"))
                .run(started -> assertInstanceOf(S3MediaStore.class, started.getBean(MediaStore.class)));
        context.withPropertyValues(withKeys("media.store=memory", "media.s3.endpoint=", "media.s3.bucket="))
                .run(started -> assertInstanceOf(InMemoryMediaStore.class, started.getBean(MediaStore.class)));
        // A typo must not fall back to keeping pilot photos in memory.
        context.withPropertyValues(withKeys("media.store=s33", "media.s3.endpoint=", "media.s3.bucket="))
                .run(started -> assertNotNull(started.getStartupFailure()));
    }

    private static String[] withKeys(String... properties) {
        String[] all = Arrays.copyOf(properties, properties.length + 3);
        all[properties.length] = "media.s3.region=auto";
        all[properties.length + 1] = "media.s3.access-key-id=AKIDEXAMPLE";
        all[properties.length + 2] = "media.s3.secret-access-key=not-a-real-secret";
        return all;
    }

    private static Map<String, String> query(URI url) {
        return Arrays.stream(url.getRawQuery().split("&"))
                .map(pair -> pair.split("=", 2))
                .collect(Collectors.toMap(pair -> pair[0], pair -> pair[1]));
    }
}
