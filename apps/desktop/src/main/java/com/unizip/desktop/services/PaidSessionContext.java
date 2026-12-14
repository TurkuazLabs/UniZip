/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/main/java/com/unizip/desktop/services/PaidSessionContext.java
Amac: Trusted paid adapter icin local session correlation bilgisi
Modul - Java
Version: 0.3.1
Aciklama: Issuer endpoint ve legacy device ile scope edilmis opaque session binding
Bagimli Oldugu Katman: Service | Repo/Model
*/
package com.unizip.desktop.services;

import com.unizip.desktop.models.LicenseState;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Local correlation only. Not a bearer credential, canonical account identity,
 * server-signed proof or device public-key identity. Never log or transmit bindingId.
 * The trusted adapter must establish the verified mapping independently and
 * deny when the mapping is missing, stale or belongs to a different session.
 */
public final class PaidSessionContext {
    private final String legacyEndpoint;
    private final String legacyDeviceId;
    private final String bindingId;

    PaidSessionContext(LicenseState state) {
        legacyEndpoint = state.apiBaseUrl();
        legacyDeviceId = state.deviceId();
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            append(digest, "unizip-local-session-v1");
            append(digest, legacyEndpoint);
            append(digest, legacyDeviceId);
            append(digest, state.accessToken());
            bindingId = HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }

    public String legacyEndpoint() { return legacyEndpoint; }
    public String legacyDeviceId() { return legacyDeviceId; }
    public String bindingId() { return bindingId; }

    private static void append(MessageDigest digest, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        try {
            digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
            digest.update(bytes);
        } finally {
            java.util.Arrays.fill(bytes, (byte) 0);
        }
    }

    @Override
    public String toString() { return "PaidSessionContext{<redacted>}"; }
}
