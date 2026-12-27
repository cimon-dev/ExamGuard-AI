package com.examguard.modules.face.service;

import com.examguard.config.BiometricProperties;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BiometricCryptoServiceTest {

    private static final String TEST_KEY_V1 = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY="; // 32 bytes

    private BiometricCryptoService newService() {
        return new BiometricCryptoService(new BiometricProperties(TEST_KEY_V1, (short) 1, 0.35, 3, 45, "v1.0-BVDLCN-2025"));
    }

    @Test
    void encryptAndDecrypt512dEmbeddingMatchesBitForBitWithRandomIv() {
        BiometricCryptoService svc = newService();
        Random rng = new Random(2026);
        float[] original = new float[512];
        for (int i = 0; i < original.length; i++) {
            original[i] = (rng.nextFloat() * 2.0f) - 1.0f;
        }

        BiometricCryptoService.EncryptedEmbedding enc1 = svc.encrypt(original);
        BiometricCryptoService.EncryptedEmbedding enc2 = svc.encrypt(original);

        assertThat(enc1.keyVersion()).isEqualTo((short) 1);
        // 12-byte IV + 2048-byte payload + 16-byte GCM tag = 2076 bytes
        assertThat(enc1.ciphertext()).hasSize(12 + 512 * 4 + 16);
        // Random IV guarantees semantic security (different ciphertext each time)
        assertThat(enc1.ciphertext()).isNotEqualTo(enc2.ciphertext());

        float[] decrypted = svc.decrypt(enc1.ciphertext(), enc1.keyVersion());
        assertThat(decrypted).hasSize(512);
        for (int i = 0; i < 512; i++) {
            assertThat(Float.floatToIntBits(decrypted[i])).isEqualTo(Float.floatToIntBits(original[i]));
        }
    }

    @Test
    void flippingSingleByteInCiphertextFailsGcmAuthenticationImmediately() {
        BiometricCryptoService svc = newService();
        float[] original = new float[512];
        original[0] = 0.5f;
        original[1] = -0.25f;

        BiometricCryptoService.EncryptedEmbedding enc = svc.encrypt(original);
        byte[] tampered = enc.ciphertext().clone();
        tampered[42] ^= 0x01; // Flip 1 bit in ciphertext

        assertThatThrownBy(() -> svc.decrypt(tampered, enc.keyVersion()))
                .isInstanceOf(BiometricCryptoService.BiometricCryptoException.class);

        byte[] tamperedTag = enc.ciphertext().clone();
        tamperedTag[tamperedTag.length - 1] ^= (byte) 0x80; // Flip 1 bit in GCM auth tag
        assertThatThrownBy(() -> svc.decrypt(tamperedTag, enc.keyVersion()))
                .isInstanceOf(BiometricCryptoService.BiometricCryptoException.class);
    }

    @Test
    void cosineSimilarityComputesExpectedScores() {
        BiometricCryptoService svc = newService();
        float[] a = {1.0f, 0.0f, 0.0f};
        float[] b = {1.0f, 0.0f, 0.0f};
        float[] c = {0.0f, 1.0f, 0.0f};
        float[] d = {-1.0f, 0.0f, 0.0f};

        assertThat(svc.cosineSimilarity(a, b)).isCloseTo(1.0, org.assertj.core.data.Offset.offset(1e-6));
        assertThat(svc.cosineSimilarity(a, c)).isCloseTo(0.0, org.assertj.core.data.Offset.offset(1e-6));
        assertThat(svc.cosineSimilarity(a, d)).isCloseTo(-1.0, org.assertj.core.data.Offset.offset(1e-6));
    }
}
