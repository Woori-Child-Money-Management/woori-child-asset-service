package com.woori.childasset.planreview.notification;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
class PushTokenCipher {
    private static final int NONCE_BYTES = 12;
    static final int MAX_TOKEN_BYTES = 1024 - NONCE_BYTES - 16;
    private final SecureRandom random = new SecureRandom();
    private final SecretKeySpec key;

    PushTokenCipher(@Value("${be4.push.token-key:${BE4_PUSH_TOKEN_KEY:}}") String encodedKey) {
        byte[] bytes = Base64.getDecoder().decode(encodedKey);
        if (bytes.length != 0 && bytes.length != 32)
            throw new IllegalArgumentException("푸시 토큰 암호화 키는 Base64로 인코딩한 32바이트 키여야 합니다.");
        key = bytes.length == 0 ? null : new SecretKeySpec(bytes, "AES");
    }

    private Cipher cipher(int mode, byte[] nonce) throws GeneralSecurityException {
        if (key == null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "푸시 키 설정 필요");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, key, new GCMParameterSpec(128, nonce));
        return cipher;
    }

    byte[] encrypt(byte[] token) {
        byte[] nonce = new byte[NONCE_BYTES];
        random.nextBytes(nonce);
        try {
            byte[] encrypted = cipher(Cipher.ENCRYPT_MODE, nonce).doFinal(token);
            return ByteBuffer.allocate(nonce.length + encrypted.length).put(nonce).put(encrypted).array();
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("푸시 토큰 암호화 실패", ex);
        }
    }

    byte[] decrypt(byte[] stored) {
        try {
            return cipher(Cipher.DECRYPT_MODE, Arrays.copyOf(stored, NONCE_BYTES))
                    .doFinal(stored, NONCE_BYTES, stored.length - NONCE_BYTES);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("푸시 토큰 복호화 실패", ex);
        }
    }
}
