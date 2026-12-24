package com.handymanhub.evidence;

import com.handymanhub.evidence.media.S3MediaStore;
import com.handymanhub.shared.ResourceNotFoundException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

// Talks to real storage, so it runs only where the MEDIA_S3_* variables are set.
@EnabledIfEnvironmentVariable(named = "MEDIA_S3_BUCKET", matches = ".+")
class S3MediaStoreIntegrationTest {

    private static S3MediaStore store;

    private final String key = "it/" + UUID.randomUUID();
    private final byte[] bytes = ("photo " + key).getBytes();

    @BeforeAll
    static void open() {
        store = new S3MediaStore(
                System.getenv("MEDIA_S3_ENDPOINT"),
                region(),
                System.getenv("MEDIA_S3_BUCKET"),
                System.getenv("MEDIA_S3_ACCESS_KEY_ID"),
                System.getenv("MEDIA_S3_SECRET_ACCESS_KEY"));
    }

    // Blank counts as unset: CI passes an absent secret as an empty string.
    private static String region() {
        String region = System.getenv("MEDIA_S3_REGION");
        return region == null || region.isBlank() ? "auto" : region;
    }

    @AfterAll
    static void close() {
        if (store != null) {
            store.close();
        }
    }

    @Test
    void putFetchDeleteRoundTrip() {
        store.put(key, bytes, "image/jpeg");

        assertArrayEquals(bytes, store.fetch(key));
        store.delete(key);
        assertThrows(ResourceNotFoundException.class, () -> store.fetch(key));
    }

    @Test
    void presignedPutAcceptsAnHttpUpload() throws Exception {
        HttpRequest request = HttpRequest
                .newBuilder(store.presignPut(key, "image/jpeg", bytes.length, Duration.ofMinutes(5)))
                .header("Content-Type", "image/jpeg")
                .PUT(HttpRequest.BodyPublishers.ofByteArray(bytes))
                .build();
        try {
            HttpResponse<String> response = HttpClient.newHttpClient()
                    .send(request, HttpResponse.BodyHandlers.ofString());

            assertEquals(200, response.statusCode(), response.body());
            assertArrayEquals(bytes, store.fetch(key));
        } finally {
            store.delete(key);
        }
    }
}
