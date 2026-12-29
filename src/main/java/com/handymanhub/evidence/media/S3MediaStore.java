package com.handymanhub.evidence.media;

import com.handymanhub.shared.ResourceNotFoundException;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;

// Any S3-compatible store; written for Cloudflare R2, which needs an endpoint
// override and path-style URLs, and takes the region "auto". With a self-hosted
// store (Garage, in the home set-up) the backend reaches it on a private address
// while phones reach it on a public one, so presigned URLs can use a separate
// public endpoint.
public class S3MediaStore implements MediaStore, AutoCloseable {

    private final String bucket;
    private final S3Client client;
    private final S3Presigner presigner;

    public S3MediaStore(String endpoint, String region, String bucket,
                        String accessKeyId, String secretAccessKey) {
        this(endpoint, null, region, bucket, accessKeyId, secretAccessKey);
    }

    /**
     * @param publicEndpoint where phones reach the store; presigned URLs point
     *                       there. Blank means the same as {@code endpoint}.
     */
    public S3MediaStore(String endpoint, String publicEndpoint, String region, String bucket,
                        String accessKeyId, String secretAccessKey) {
        if (bucket == null || bucket.isBlank() || endpoint == null || endpoint.isBlank()) {
            throw new IllegalStateException("MEDIA_S3_BUCKET and MEDIA_S3_ENDPOINT must be set");
        }
        this.bucket = bucket;
        URI endpointUri = URI.create(endpoint.trim());
        URI presignUri = publicEndpoint == null || publicEndpoint.isBlank()
                ? endpointUri : publicOrigin(publicEndpoint.trim());
        StaticCredentialsProvider credentials = StaticCredentialsProvider.create(
                AwsBasicCredentials.create(accessKeyId, secretAccessKey));
        this.client = S3Client.builder()
                .endpointOverride(endpointUri)
                .region(Region.of(region))
                .credentialsProvider(credentials)
                .forcePathStyle(true)
                // The SDK's default extra checksums are not supported by every
                // S3-compatible store.
                .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
                .build();
        this.presigner = S3Presigner.builder()
                .endpointOverride(presignUri)
                .region(Region.of(region))
                .credentialsProvider(credentials)
                .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build())
                .build();
    }

    @Override
    public URI presignPut(String key, String contentType, long contentLength, Duration ttl) {
        PutObjectRequest put = PutObjectRequest.builder()
                .bucket(bucket)
                .key(key)
                .contentType(contentType)
                .contentLength(contentLength)
                .build();
        return toUri(presigner.presignPutObject(PutObjectPresignRequest.builder()
                .signatureDuration(ttl)
                .putObjectRequest(put)
                .build()).url().toString());
    }

    @Override
    public URI presignGet(String key, Duration ttl) {
        return toUri(presigner.presignGetObject(GetObjectPresignRequest.builder()
                .signatureDuration(ttl)
                .getObjectRequest(get(key))
                .build()).url().toString());
    }

    @Override
    public byte[] fetch(String key) {
        try {
            return client.getObjectAsBytes(get(key)).asByteArray();
        } catch (NoSuchKeyException e) {
            throw new ResourceNotFoundException("Object not found: " + key);
        }
    }

    @Override
    public void put(String key, byte[] bytes, String contentType) {
        client.putObject(request -> request.bucket(bucket).key(key).contentType(contentType),
                RequestBody.fromBytes(bytes));
    }

    @Override
    public void delete(String key) {
        client.deleteObject(request -> request.bucket(bucket).key(key));
    }

    @Override
    public void close() {
        presigner.close();
        client.close();
    }

    // Phones load the app over HTTPS and may only upload to an https: origin; a
    // path, query or user part would also change what gets signed.
    private static URI publicOrigin(String value) {
        URI uri;
        try {
            uri = new URI(value);
        } catch (URISyntaxException e) {
            throw new IllegalStateException("MEDIA_S3_PUBLIC_ENDPOINT is not a valid URL: " + value, e);
        }
        String path = uri.getRawPath();
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                || (path != null && !path.isEmpty() && !path.equals("/"))) {
            throw new IllegalStateException(
                    "MEDIA_S3_PUBLIC_ENDPOINT must be a plain https:// address such as https://example.ts.net, not: " + value);
        }
        return uri;
    }

    private GetObjectRequest get(String key) {
        return GetObjectRequest.builder().bucket(bucket).key(key).build();
    }

    private static URI toUri(String url) {
        try {
            return new URI(url);
        } catch (URISyntaxException e) {
            throw new IllegalStateException("The storage SDK built an invalid URL", e);
        }
    }
}
