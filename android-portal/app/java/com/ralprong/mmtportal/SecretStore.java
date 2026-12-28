package com.ralprong.mmtportal;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * 用 Android Keystore（AES/GCM）加密保存小秘密（如 Beryl 7 root 密码）。
 * 密文存 SharedPreferences，密钥永不出 Keystore；minSdk 24 下 Keystore 可用。
 */
final class SecretStore {
    private static final String KS = "AndroidKeyStore";
    private static final String ALIAS = "mmt_portal_secrets_v1";
    private static final String PREFS = "mmt_secrets";

    private final SharedPreferences sp;

    SecretStore(Context c) {
        sp = c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    boolean has(String name) {
        return !sp.getString(name, "").isEmpty();
    }

    void put(String name, String value) {
        if (value == null || value.isEmpty()) {
            sp.edit().remove(name).apply();
            return;
        }
        try {
            KeyStore ks = KeyStore.getInstance(KS);
            ks.load(null);
            SecretKey key;
            if (ks.containsAlias(ALIAS)) {
                key = (SecretKey) ks.getKey(ALIAS, null);
            } else {
                KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KS);
                kg.init(new KeyGenParameterSpec.Builder(ALIAS,
                        KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build());
                key = kg.generateKey();
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key);
            byte[] iv = cipher.getIV();
            byte[] enc = cipher.doFinal(value.getBytes("UTF-8"));
            String stored = Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
                    Base64.encodeToString(enc, Base64.NO_WRAP);
            sp.edit().putString(name, stored).apply();
        } catch (Exception e) {
            // Keystore 不可用时退化为不保存（不降级为明文）
            sp.edit().remove(name).apply();
        }
    }

    String get(String name) {
        String stored = sp.getString(name, "");
        if (stored.isEmpty()) {
            return "";
        }
        try {
            String[] parts = stored.split(":");
            if (parts.length != 2) {
                return "";
            }
            KeyStore ks = KeyStore.getInstance(KS);
            ks.load(null);
            SecretKey key = (SecretKey) ks.getKey(ALIAS, null);
            if (key == null) {
                return "";
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key,
                    new GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)));
            byte[] dec = cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP));
            return new String(dec, "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    void remove(String name) {
        sp.edit().remove(name).apply();
    }
}
