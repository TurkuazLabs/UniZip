/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/main/java/com/unizip/desktop/repositories/LicenseRepository.java
Amac: Lisans durumunu saklamak
Modul - Java
Version: 0.3.1
Aciklama: Atomik CAS oturum kaydi ve unique revision ile stale response reddi
Bagimli Oldugu Katman: Repo/Model | Config
*/
package com.unizip.desktop.repositories;

import com.unizip.desktop.models.LicenseEdition;
import com.unizip.desktop.models.LicenseState;
import com.unizip.desktop.models.LicenseStatus;

import java.io.IOException;
import com.unizip.desktop.tools.AtomicUserDataWriteTool;
import com.unizip.desktop.tools.UserDataFileLockTool;
import java.nio.file.LinkOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

public final class LicenseRepository {
    private final Path licensePath;

    public LicenseRepository() {
        this(Path.of("userdata"));
    }

    public LicenseRepository(Path userDataDirectory) {
        this.licensePath = java.util.Objects.requireNonNull(userDataDirectory, "userDataDirectory")
                .resolve("license.yml");
    }

    public Path licensePath() {
        return licensePath;
    }

    public LicenseState load(String fallbackDeviceId, String fallbackDeviceName) {
        try {
            return snapshot(fallbackDeviceId, fallbackDeviceName).state();
        } catch (Exception exception) {
            return LicenseState.community(LicenseState.DEFAULT_API_BASE_URL, fallbackDeviceId, fallbackDeviceName)
                    .withMessage("Lisans kaydi okunamadi");
        }
    }

    // The revision is internal only: never print snapshot contents or credentials.
    public static final class Snapshot {
        private final LicenseState state;
        private final byte[] revision;

        private Snapshot(LicenseState state, byte[] revision) {
            this.state = state;
            this.revision = revision;
        }

        public LicenseState state() { return state; }
    }

    public Snapshot snapshot(String fallbackDeviceId, String fallbackDeviceName) throws IOException {
        String content = readContent();
        if (content == null) {
            return new Snapshot(LicenseState.community(LicenseState.DEFAULT_API_BASE_URL,
                    fallbackDeviceId, fallbackDeviceName), null);
        }
        Map<String, String> values = readValues(content);
        LicenseState state = new LicenseState(
                    values.getOrDefault("api_base_url", LicenseState.DEFAULT_API_BASE_URL),
                    values.getOrDefault("customer_email", ""),
                    values.getOrDefault("access_token", ""),
                    values.getOrDefault("refresh_token", ""),
                    values.getOrDefault("device_id", fallbackDeviceId),
                    values.getOrDefault("device_name", fallbackDeviceName),
                    LicenseEdition.fromText(values.get("edition")),
                    LicenseStatus.fromText(values.get("status")),
                    parseInstant(values.get("last_checked_at")),
                    parseInstant(values.get("expires_at")),
                    parseInt(values.get("offline_grace_days"), 7),
                    values.getOrDefault("message", "")
        );
        return new Snapshot(state, revision(content));
    }

    private String readContent() throws IOException {
        if (Files.notExists(licensePath, LinkOption.NOFOLLOW_LINKS)) return null;
        if (!Files.isRegularFile(licensePath, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("License state must be a regular file");
        }
        return Files.readString(licensePath, StandardCharsets.UTF_8);
    }

    private byte[] revision(String content) {
        if (content == null) return null;
        try {
            return MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }

    public void compareAndSave(Snapshot expected, LicenseState replacement) throws IOException {
        java.util.Objects.requireNonNull(expected, "expected");
        UserDataFileLockTool.runLocked(licensePath, () -> {
            if (!Arrays.equals(expected.revision, revision(readContent()))) {
                throw new IOException("Lisans oturumu degisti. Islemi yeniden deneyin.");
            }
            saveLocked(replacement);
        });
    }

    public void save(LicenseState state) throws IOException {
        UserDataFileLockTool.runLocked(licensePath, () -> saveLocked(state));
    }

    private void saveLocked(LicenseState state) throws IOException {
        String content = "# 📄 Dosya Yolu: userdata/license.yml" + System.lineSeparator()
                + "# 📌 Amac: UniZip lisans oturum durumunu saklamak" + System.lineSeparator()
                + "# 📌 Modul - FileType" + System.lineSeparator()
                + "# Version: 0.1.61" + System.lineSeparator()
                + "# Aciklama: OpenCart lisans API token, cihaz ve edition bilgileri" + System.lineSeparator()
                + System.lineSeparator()
                + "# Bagimli Oldugu Katman: Config" + System.lineSeparator()
                + System.lineSeparator()
                + "# revision: " + UUID.randomUUID() + System.lineSeparator()
                + "license:" + System.lineSeparator()
                + "  api_base_url: \"" + escape(state.apiBaseUrl()) + "\"" + System.lineSeparator()
                + "  customer_email: \"" + escape(state.customerEmail()) + "\"" + System.lineSeparator()
                + "  access_token: \"" + escape(state.accessToken()) + "\"" + System.lineSeparator()
                + "  refresh_token: \"" + escape(state.refreshToken()) + "\"" + System.lineSeparator()
                + "  device_id: \"" + escape(state.deviceId()) + "\"" + System.lineSeparator()
                + "  device_name: \"" + escape(state.deviceName()) + "\"" + System.lineSeparator()
                + "  edition: \"" + state.edition().name().toLowerCase(java.util.Locale.ROOT) + "\"" + System.lineSeparator()
                + "  status: \"" + state.status().name().toLowerCase(java.util.Locale.ROOT) + "\"" + System.lineSeparator()
                + "  last_checked_at: \"" + formatInstant(state.lastCheckedAt()) + "\"" + System.lineSeparator()
                + "  expires_at: \"" + formatInstant(state.expiresAt()) + "\"" + System.lineSeparator()
                + "  offline_grace_days: " + state.offlineGraceDays() + System.lineSeparator()
                + "  message: \"" + escape(state.message()) + "\"" + System.lineSeparator();
        AtomicUserDataWriteTool.writeUtf8(licensePath, content);
    }

    public void clearButKeepEndpoint(String apiBaseUrl, String deviceId, String deviceName) throws IOException {
        save(LicenseState.community(apiBaseUrl, deviceId, deviceName));
    }

    private Map<String, String> readValues(String content) {
        Map<String, String> values = new HashMap<>();
        for (String line : content.lines().toList()) {
            String trimmed = line.trim();
            if (trimmed.isBlank() || trimmed.startsWith("#") || trimmed.equals("license:")) {
                continue;
            }
            int separator = trimmed.indexOf(':');
            if (separator <= 0) {
                continue;
            }
            String key = trimmed.substring(0, separator).trim();
            String value = trimmed.substring(separator + 1).trim();
            values.put(key, unquote(value));
        }
        return values;
    }

    private String unquote(String value) {
        if (value == null) {
            return "";
        }
        String cleaned = value.trim();
        if ((cleaned.startsWith("\"") && cleaned.endsWith("\"")) || (cleaned.startsWith("'") && cleaned.endsWith("'"))) {
            cleaned = cleaned.substring(1, cleaned.length() - 1);
        }
        return cleaned.replace("\\\"", "\"").replace("\\\\", "\\");
    }

    private String escape(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private Instant parseInstant(String value) {
        try {
            if (value == null || value.isBlank()) {
                return null;
            }
            return Instant.parse(value.trim());
        } catch (Exception exception) {
            return null;
        }
    }

    private String formatInstant(Instant instant) {
        return instant == null ? "" : instant.toString();
    }

    private int parseInt(String value, int fallback) {
        try {
            return value == null || value.isBlank() ? fallback : Integer.parseInt(value.trim());
        } catch (Exception exception) {
            return fallback;
        }
    }
}
