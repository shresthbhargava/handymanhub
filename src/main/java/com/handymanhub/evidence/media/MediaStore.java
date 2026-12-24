package com.handymanhub.evidence.media;

import java.net.URI;
import java.time.Duration;

/** Where photo bytes live. Keys are built by the server, never taken from a request. */
public interface MediaStore {

    /** A URL that accepts one PUT of exactly this type and length until the ttl ends. */
    URI presignPut(String key, String contentType, long contentLength, Duration ttl);

    URI presignGet(String key, Duration ttl);

    /** @throws com.handymanhub.shared.ResourceNotFoundException if nothing is stored under the key */
    byte[] fetch(String key);

    void put(String key, byte[] bytes, String contentType);

    void delete(String key);
}
