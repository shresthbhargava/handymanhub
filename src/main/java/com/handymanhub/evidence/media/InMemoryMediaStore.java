package com.handymanhub.evidence.media;

import com.handymanhub.shared.ResourceNotFoundException;

import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

// For tests and local development without object storage. Its URLs point
// nowhere, so tests "upload" by calling put. Everything is lost on restart.
public class InMemoryMediaStore implements MediaStore {

    private final Map<String, byte[]> objects = new ConcurrentHashMap<>();

    @Override
    public URI presignPut(String key, String contentType, long contentLength, Duration ttl) {
        return url(key);
    }

    @Override
    public URI presignGet(String key, Duration ttl) {
        return url(key);
    }

    @Override
    public byte[] fetch(String key) {
        byte[] bytes = objects.get(key);
        if (bytes == null) {
            throw new ResourceNotFoundException("Object not found: " + key);
        }
        return bytes.clone();
    }

    @Override
    public void put(String key, byte[] bytes, String contentType) {
        objects.put(key, bytes.clone());
    }

    @Override
    public void delete(String key) {
        objects.remove(key);
    }

    private static URI url(String key) {
        return URI.create("memory://" + key);
    }
}
