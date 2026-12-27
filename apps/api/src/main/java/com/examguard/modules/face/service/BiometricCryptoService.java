package com.examguard.modules.face.service;

import com.examguard.config.BiometricProperties;
import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Map;

/**
 * Encrypts & decrypts 512-d float32 face embeddings using AES-256-GCM
 * (12-byte random IV + 128-bit authentication tag) per Master Spec v2 §3 (#7) & §16.
 * Plaintext embeddings exist ONLY in RAM during verification and are zeroed immediately.
 */
@Service
public class BiometricCryptoService {

    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int IV_LENGTH_BYTES = 12;
    private static final int TAG_LENGTH_BITS = 128;

    private final Map<Short, SecretKey> keysByVersion;
    private final short activeKeyVersion;
    private final SecureRandom secureRandom = new SecureRandom();

    public BiometricCryptoService(BiometricProperties properties) {
        byte[] rawKey = Base64.getDecoder().decode(properties.aesKeyV1().trim());
        if (rawKey.length != 32) {
            throw new IllegalArgumentException("BIOMETRIC_AES_KEY_V1 must decode to exactly 32 bytes (256 bits)");
        }
        SecretKey keyV1 = new SecretKeySpec(rawKey, "AES");
        Arrays.fill(rawKey, (byte) 0);

        this.keysByVersion = Map.of((short) 1, keyV1);
        this.activeKeyVersion = properties.activeKeyVersion();
        if (!this.keysByVersion.containsKey(this.activeKeyVersion)) {
            throw new IllegalArgumentException("Active biometric key version is not configured: " + this.activeKeyVersion);
        }
    }

    public short activeKeyVersion() {
        return activeKeyVersion;
    }

    public EncryptedEmbedding encrypt(float[] embedding) {
        if (embedding == null || embedding.length == 0) {
            throw new IllegalArgumentException("Embedding must not be empty");
        }
        SecretKey key = keysByVersion.get(activeKeyVersion);
        byte[] plaintext = floatsToBytes(embedding);
        byte[] iv = new byte[IV_LENGTH_BYTES];
        secureRandom.nextBytes(iv);

        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_LENGTH_BITS, iv));
            byte[] ciphertext = cipher.doFinal(plaintext);

            byte[] combined = new byte[IV_LENGTH_BYTES + ciphertext.length];
            System.arraycopy(iv, 0, combined, 0, IV_LENGTH_BYTES);
            System.arraycopy(ciphertext, 0, combined, IV_LENGTH_BYTES, ciphertext.length);
            return new EncryptedEmbedding(combined, activeKeyVersion);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Biometric encryption failed", ex);
        } finally {
            Arrays.fill(plaintext, (byte) 0);
        }
    }

    public float[] decrypt(byte[] combined, short keyVersion) {
        if (combined == null || combined.length <= IV_LENGTH_BYTES + (TAG_LENGTH_BITS / 8)) {
            throw new BiometricCryptoException("Malformed biometric ciphertext");
        }
        SecretKey key = keysByVersion.get(keyVersion);
        if (key == null) {
            throw new BiometricCryptoException("Unsupported biometric key version: " + keyVersion);
        }

        byte[] iv = Arrays.copyOfRange(combined, 0, IV_LENGTH_BYTES);
        byte[] ciphertext = Arrays.copyOfRange(combined, IV_LENGTH_BYTES, combined.length);
        byte[] plaintext = null;

        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_LENGTH_BITS, iv));
            plaintext = cipher.doFinal(ciphertext);
            return bytesToFloats(plaintext);
        } catch (GeneralSecurityException ex) {
            throw new BiometricCryptoException("Biometric decryption or GCM integrity check failed", ex);
        } finally {
            Arrays.fill(iv, (byte) 0);
            Arrays.fill(ciphertext, (byte) 0);
            if (plaintext != null) {
                Arrays.fill(plaintext, (byte) 0);
            }
        }
    }

    public double cosineSimilarity(float[] a, float[] b) {
        if (a == null || b == null || a.length == 0 || a.length != b.length) {
            throw new IllegalArgumentException("Embedding vectors must have matching non-zero dimensions");
        }
        double dot = 0.0;
        double normA = 0.0;
        double normB = 0.0;
        for (int i = 0; i < a.length; i++) {
            double va = a[i];
            double vb = b[i];
            dot += va * vb;
            normA += va * va;
            normB += vb * vb;
        }
        double denom = Math.sqrt(normA) * Math.sqrt(normB);
        if (denom <= 1e-12) {
            return 0.0;
        }
        return dot / denom;
    }

    private static byte[] floatsToBytes(float[] floats) {
        ByteBuffer buf = ByteBuffer.allocate(floats.length * Float.BYTES).order(ByteOrder.LITTLE_ENDIAN);
        for (float f : floats) {
            buf.putFloat(f);
        }
        return buf.array();
    }

    private static float[] bytesToFloats(byte[] bytes) {
        if (bytes.length % Float.BYTES != 0) {
            throw new BiometricCryptoException("Decrypted embedding byte length is not a multiple of 4");
        }
        int count = bytes.length / Float.BYTES;
        float[] floats = new float[count];
        ByteBuffer buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < count; i++) {
            floats[i] = buf.getFloat();
        }
        return floats;
    }

    public record EncryptedEmbedding(byte[] ciphertext, short keyVersion) {}

    public static class BiometricCryptoException extends RuntimeException {
        public BiometricCryptoException(String message) {
            super(message);
        }
        public BiometricCryptoException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
