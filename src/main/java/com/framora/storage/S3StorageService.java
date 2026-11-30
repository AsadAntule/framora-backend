package com.framora.storage;

import com.framora.config.AppProperties;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.Delete;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectsRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.ObjectIdentifier;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;

/**
 * S3-compatible storage (AWS S3, MinIO, Cloudflare R2, ...). Downloads and video streaming are
 * handed over to the storage service with short-lived pre-signed URLs, so large files never
 * pass through this server.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "framora.storage.type", havingValue = "s3")
public class S3StorageService implements StorageService {

    private final S3Client client;
    private final S3Presigner presigner;
    private final String bucket;

    public S3StorageService(AppProperties props) {
        AppProperties.Storage cfg = props.storage();
        this.bucket = cfg.bucket();

        boolean customEndpoint = cfg.endpoint() != null && !cfg.endpoint().isBlank();
        S3Configuration s3Config =
                S3Configuration.builder().pathStyleAccessEnabled(customEndpoint).build();
        AwsCredentialsProvider credentials =
                (cfg.accessKey() == null || cfg.accessKey().isBlank())
                        ? DefaultCredentialsProvider.create()
                        : StaticCredentialsProvider.create(
                                AwsBasicCredentials.create(cfg.accessKey(), cfg.secretKey()));
        Region region = Region.of(cfg.region());

        S3ClientBuilder clientBuilder = S3Client.builder()
                .region(region)
                .credentialsProvider(credentials)
                .serviceConfiguration(s3Config);
        S3Presigner.Builder presignerBuilder = S3Presigner.builder()
                .region(region)
                .credentialsProvider(credentials)
                .serviceConfiguration(s3Config);
        if (customEndpoint) {
            clientBuilder.endpointOverride(URI.create(cfg.endpoint()));
            presignerBuilder.endpointOverride(URI.create(cfg.endpoint()));
        }
        this.client = clientBuilder.build();
        this.presigner = presignerBuilder.build();
        log.info("Using S3 storage, bucket {}", bucket);
    }

    @PreDestroy
    void close() {
        presigner.close();
        client.close();
    }

    @Override
    public void put(String key, InputStream data, long length, String contentType) throws IOException {
        PutObjectRequest request = PutObjectRequest.builder()
                .bucket(bucket)
                .key(key)
                .contentType(contentType)
                .build();
        client.putObject(request, RequestBody.fromInputStream(data, length));
    }

    @Override
    public void putFile(String key, Path file, String contentType) throws IOException {
        PutObjectRequest request = PutObjectRequest.builder()
                .bucket(bucket)
                .key(key)
                .contentType(contentType)
                .build();
        client.putObject(request, RequestBody.fromFile(file));
    }

    @Override
    public Optional<Resource> asResource(String key) {
        return Optional.empty();
    }

    @Override
    public Optional<URI> presignedGetUrl(String key, Duration validFor, String downloadFilename) {
        GetObjectRequest.Builder get = GetObjectRequest.builder().bucket(bucket).key(key);
        if (downloadFilename != null) {
            String safeName = downloadFilename.replace("\"", "");
            get.responseContentDisposition("attachment; filename=\"" + safeName + "\"");
        }
        GetObjectPresignRequest presign = GetObjectPresignRequest.builder()
                .signatureDuration(validFor)
                .getObjectRequest(get.build())
                .build();
        return Optional.of(URI.create(presigner.presignGetObject(presign).url().toString()));
    }

    @Override
    public void delete(String key) {
        try {
            client.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(key).build());
        } catch (RuntimeException e) {
            log.warn("Could not delete {}: {}", key, e.getMessage());
        }
    }

    @Override
    public void deletePrefix(String prefix) {
        try {
            String continuation = null;
            do {
                ListObjectsV2Request.Builder list =
                        ListObjectsV2Request.builder().bucket(bucket).prefix(prefix);
                if (continuation != null) {
                    list.continuationToken(continuation);
                }
                ListObjectsV2Response page = client.listObjectsV2(list.build());
                List<ObjectIdentifier> ids = page.contents().stream()
                        .map(o -> ObjectIdentifier.builder().key(o.key()).build())
                        .toList();
                if (!ids.isEmpty()) {
                    client.deleteObjects(DeleteObjectsRequest.builder()
                            .bucket(bucket)
                            .delete(Delete.builder().objects(ids).build())
                            .build());
                }
                continuation = Boolean.TRUE.equals(page.isTruncated()) ? page.nextContinuationToken() : null;
            } while (continuation != null);
        } catch (RuntimeException e) {
            log.warn("Could not delete prefix {}: {}", prefix, e.getMessage());
        }
    }
}
