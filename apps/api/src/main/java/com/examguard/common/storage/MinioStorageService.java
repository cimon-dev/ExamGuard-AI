package com.examguard.common.storage;

import com.examguard.common.error.AppException;
import com.examguard.common.error.ErrorCode;
import io.minio.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class MinioStorageService {

    private static final Logger log = LoggerFactory.getLogger(MinioStorageService.class);
    private static final long MAX_IMAGE_BYTES = 5L * 1024 * 1024; // 5 MB
    private static final Set<String> ALLOWED_IMAGE_MIME = Set.of("image/png", "image/jpeg", "image/webp");

    private final StorageProperties props;
    private final MinioClient client;
    private final Set<String> ensuredBuckets = ConcurrentHashMap.newKeySet();

    public MinioStorageService(StorageProperties props) {
        this.props = props;
        this.client = MinioClient.builder()
                .endpoint(props.endpoint())
                .credentials(props.accessKey(), props.secretKey())
                .build();
        // Evidence is stored while the student's attempt is locked, so a stuck storage must fail fast.
        client.setTimeout(3_000, 10_000, 10_000);
    }

    public String getAttachmentsBucket() {
        return props.attachmentsBucket();
    }

    public String getEvidenceBucket() {
        return props.evidenceBucket();
    }

    public void validateImageBytes(byte[] bytes, String contentType) {
        if (bytes == null || bytes.length == 0) {
            throw new AppException(ErrorCode.INVALID_FILE_TYPE, "Empty upload");
        }
        if (bytes.length > MAX_IMAGE_BYTES) {
            throw new AppException(ErrorCode.FILE_TOO_LARGE, "Image exceeds 5MB limit");
        }
        if (contentType == null || !ALLOWED_IMAGE_MIME.contains(contentType.toLowerCase())) {
            throw new AppException(ErrorCode.INVALID_FILE_TYPE, "Disallowed MIME type: " + contentType);
        }
        if (!matchesImageMagicBytes(bytes)) {
            throw new AppException(ErrorCode.INVALID_FILE_TYPE, "File signature does not match PNG/JPEG/WebP");
        }
    }

    public void putPrivateObject(String bucket, String objectKey, byte[] content, String contentType) {
        ensureBucket(bucket);
        try (InputStream is = new ByteArrayInputStream(content)) {
            client.putObject(
                    PutObjectArgs.builder()
                            .bucket(bucket)
                            .object(objectKey)
                            .stream(is, content.length, -1)
                            .contentType(contentType)
                            .build()
            );
        } catch (Exception ex) {
            log.error("MinIO putObject failed [bucket={}, key={}]: {}", bucket, objectKey, ex.getMessage());
            throw new AppException(ErrorCode.INTERNAL_ERROR, "Object storage upload failed", ex);
        }
    }

    public byte[] getObjectBytes(String bucket, String objectKey) {
        try (InputStream is = client.getObject(
                GetObjectArgs.builder().bucket(bucket).object(objectKey).build()
        )) {
            return is.readAllBytes();
        } catch (Exception ex) {
            log.warn("MinIO getObject failed [bucket={}, key={}]: {}", bucket, objectKey, ex.getMessage());
            throw new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Stored object not found", ex);
        }
    }

    public void deleteObject(String bucket, String objectKey) {
        try {
            client.removeObject(RemoveObjectArgs.builder().bucket(bucket).object(objectKey).build());
        } catch (Exception ex) {
            log.warn("MinIO removeObject failed [bucket={}, key={}]: {}", bucket, objectKey, ex.getMessage());
        }
    }

    public boolean objectExists(String bucket, String objectKey) {
        try {
            client.statObject(StatObjectArgs.builder().bucket(bucket).object(objectKey).build());
            return true;
        } catch (Exception ex) {
            return false;
        }
    }

    public boolean ping() {
        try {
            client.listBuckets();
            return true;
        } catch (Exception ex) {
            return false;
        }
    }

    private void ensureBucket(String bucket) {
        if (ensuredBuckets.contains(bucket)) return;
        synchronized (this) {
            if (ensuredBuckets.contains(bucket)) return;
            try {
                boolean exists = client.bucketExists(BucketExistsArgs.builder().bucket(bucket).build());
                if (!exists) {
                    client.makeBucket(MakeBucketArgs.builder().bucket(bucket).build());
                }
                ensuredBuckets.add(bucket);
            } catch (Exception ex) {
                log.error("Failed to ensure MinIO bucket [{}]: {}", bucket, ex.getMessage());
                throw new AppException(ErrorCode.INTERNAL_ERROR, "Object storage unavailable", ex);
            }
        }
    }

    private static boolean matchesImageMagicBytes(byte[] b) {
        if (b.length < 12) return false;
        // PNG: 89 50 4E 47
        boolean isPng = (b[0] & 0xFF) == 0x89 && b[1] == 0x50 && b[2] == 0x4E && b[3] == 0x47;
        // JPEG: FF D8 FF
        boolean isJpeg = (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF;
        // WebP: RIFF....WEBP
        boolean isWebp = b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P';
        return isPng || isJpeg || isWebp;
    }
}

