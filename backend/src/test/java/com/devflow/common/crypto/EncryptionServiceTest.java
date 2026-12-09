package com.devflow.common.crypto;

import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EncryptionServiceTest {

    private static String randomKey() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }

    private final EncryptionService service = new EncryptionService(randomKey());

    @Test
    void roundTripsAndNeverStoresPlaintext() {
        String secret = "ghp_abcdefghijklmnopqrstuvwxyz0123456789";
        String stored = service.encrypt(secret);

        assertThat(stored).startsWith("v1:").doesNotContain(secret);
        assertThat(service.isEncrypted(stored)).isTrue();
        assertThat(service.decrypt(stored)).isEqualTo(secret);
    }

    @Test
    void usesRandomIvSoCiphertextsDiffer() {
        assertThat(service.encrypt("same")).isNotEqualTo(service.encrypt("same"));
    }

    @Test
    void detectsTampering() {
        String stored = service.encrypt("value");
        byte[] raw = Base64.getDecoder().decode(stored.substring(3));
        raw[raw.length - 1] ^= 1;
        String tampered = "v1:" + Base64.getEncoder().encodeToString(raw);

        assertThatThrownBy(() -> service.decrypt(tampered)).isInstanceOf(RuntimeException.class);
    }

    @Test
    void cannotDecryptWithDifferentKey() {
        String stored = service.encrypt("value");
        EncryptionService other = new EncryptionService(randomKey());

        assertThatThrownBy(() -> other.decrypt(stored)).isInstanceOf(RuntimeException.class);
    }

    @Test
    void rejectsKeysThatAreNot256Bits() {
        String shortKey = Base64.getEncoder().encodeToString(new byte[16]);
        assertThatThrownBy(() -> new EncryptionService(shortKey)).isInstanceOf(RuntimeException.class);
    }
}
