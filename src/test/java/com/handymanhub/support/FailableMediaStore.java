package com.handymanhub.support;

import com.handymanhub.evidence.media.MediaStore;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.context.annotation.Primary;

import java.net.URI;
import java.time.Duration;

/**
 * The application's in-memory store, with deletes that can be made to fail.
 * A test that turns that on must turn it off again: the context is shared.
 */
@TestComponent
@Primary
public class FailableMediaStore implements MediaStore {

    private final MediaStore delegate;
    private volatile boolean failDeletes;

    public FailableMediaStore(@Qualifier("mediaStore") MediaStore delegate) {
        this.delegate = delegate;
    }

    public void failDeletes(boolean fail) {
        this.failDeletes = fail;
    }

    @Override
    public URI presignPut(String key, String contentType, long contentLength, Duration ttl) {
        return delegate.presignPut(key, contentType, contentLength, ttl);
    }

    @Override
    public URI presignGet(String key, Duration ttl) {
        return delegate.presignGet(key, ttl);
    }

    @Override
    public byte[] fetch(String key) {
        return delegate.fetch(key);
    }

    @Override
    public void put(String key, byte[] bytes, String contentType) {
        delegate.put(key, bytes, contentType);
    }

    @Override
    public void delete(String key) {
        if (failDeletes) {
            throw new IllegalStateException("Simulated storage failure");
        }
        delegate.delete(key);
    }
}
