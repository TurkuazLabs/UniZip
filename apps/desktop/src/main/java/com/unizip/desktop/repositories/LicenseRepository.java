/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/main/java/com/unizip/desktop/repositories/LicenseRepository.java
Amac: Lisans durumunu saklamak
Modul - Java
Version: 0.3.1
Aciklama: Atomik CAS, DPAPI envelope, strict entitlement ve login recovery
Bagimli Oldugu Katman: Repo/Model | Config
*/
package com.unizip.desktop.repositories;

import com.unizip.desktop.models.LicenseEdition;
import com.unizip.desktop.models.LicenseState;
import com.unizip.desktop.models.LicenseStatus;

import java.io.IOException;
import com.unizip.desktop.tools.AtomicUserDataWriteTool;
import com.unizip.desktop.tools.UserDataFileLockTool;
import com.unizip.desktop.tools.LicenseRecordProtection;
import com.unizip.desktop.tools.WindowsLicenseRecordProtection;
import java.util.Set;
import java.nio.file.LinkOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

public final class LicenseRepository {
    private static final String FORMAT_KEY = "credential_format";
    private static final String RECORD_KEY = "protected_state";
    private static final String FORMAT = "dpapi-v1";
    private static final Set<String> STATE_KEYS = Set.of("api_base_url", "customer_email", "access_token",
            "refresh_token", "device_id", "device_name", "edition", "status", "last_checked_at",
            "expires_at", "offline_grace_days", "message");
    private final Path licensePath;
    private final LicenseRecordProtection protection;

    public LicenseRepository() {
        this(Path.of("userdata"));
    }

    public LicenseRepository(Path userDataDirectory) {
        this(userDataDirectory, new WindowsLicenseRecordProtection());
    }

    // Test-only injection is package scoped; public construction uses the OS provider.
    LicenseRepository(Path userDataDirectory, LicenseRecordProtection protection) {
        this.licensePath = java.util.Objects.requireNonNull(userDataDirectory, "userDataDirectory")
                .resolve("license.yml");
        this.protection = java.util.Objects.requireNonNull(protection, "protection");
    }

    public Path licensePath() {
        return licensePath;
    }

    public LicenseState load(String fallbackDeviceId, String fallbackDeviceName) {
        try {
            return snapshot(fallbackDeviceId, fallbackDeviceName).state();
        } catch (Exception exception) {
            return LicenseState.community(LicenseState.DEFAULT_API_BASE_URL, fallbackDeviceId, fallbackDeviceName)
                    .withMessage("Lisans kaydı okunamadı. Yeniden giriş yapın.");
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
        byte[] raw = readBytes();
        String content = decodeContent(raw);
        Snapshot initial = decodeSnapshot(content, fallbackDeviceId, fallbackDeviceName, revision(raw));
        if (!requiresMigration(content, initial.state())) return initial;

        // Re-read under the same lock used by CAS. Never overwrite a newer login/logout
        // or publish a plaintext fallback if protection fails.
        Snapshot[] migrated = new Snapshot[1];
        UserDataFileLockTool.runLocked(licensePath, () -> {
            byte[] currentRaw = readBytes();
            String current = decodeContent(currentRaw);
            Snapshot latest = decodeSnapshot(current, fallbackDeviceId, fallbackDeviceName, revision(currentRaw));
            if (requiresMigration(current, latest.state())) {
                saveLocked(latest.state());
                byte[] migratedRaw = readBytes();
                latest = decodeSnapshot(decodeContent(migratedRaw), fallbackDeviceId, fallbackDeviceName,
                        revision(migratedRaw));
            }
            migrated[0] = latest;
        });
        return migrated[0];
    }

    private boolean requiresMigration(String content, LicenseState state) throws IOException {
        return content != null && !readValues(content).containsKey(FORMAT_KEY) && requiresProtection(state);
    }

    private boolean requiresProtection(LicenseState state) {
        return state.hasToken() || !state.refreshToken().isBlank() || !state.customerEmail().isBlank()
                || state.edition() == LicenseEdition.PRO;
    }

    private Snapshot decodeSnapshot(String content, String fallbackDeviceId, String fallbackDeviceName,
                                    byte[] revision) throws IOException {
        if (content == null) {
            return new Snapshot(LicenseState.community(LicenseState.DEFAULT_API_BASE_URL,
                    fallbackDeviceId, fallbackDeviceName), null);
        }
        Map<String, String> values = readValues(content);
        if (values.containsKey(FORMAT_KEY) || values.containsKey(RECORD_KEY)) {
            if (!values.keySet().equals(Set.of(FORMAT_KEY, RECORD_KEY))
                    || !FORMAT.equals(values.get(FORMAT_KEY)) || values.get(RECORD_KEY).isBlank()) {
                throw new IOException("Lisans koruma formati gecersiz");
            }
            values = readValues(protection.unprotect(values.get(RECORD_KEY)));
            if (!values.keySet().equals(STATE_KEYS)) throw new IOException("Lisans kaydi gecersiz");
        }
        LicenseEdition edition = LicenseEdition.fromText(values.get("edition"));
        // Never assign today's device or default endpoint to a credential-bearing
        // record whose original binding was lost. Preserve it for explicit login.
        if (edition == LicenseEdition.PRO
                || !values.getOrDefault("access_token", "").isBlank()
                || !values.getOrDefault("refresh_token", "").isBlank()
                || !values.getOrDefault("customer_email", "").isBlank()) {
            if (values.getOrDefault("device_id", "").isBlank()
                    || values.getOrDefault("api_base_url", "").isBlank()) {
                throw new IOException("Lisans kaydi kimlik alanlari eksik");
            }
        }
        // A truncated Pro record must not become a perpetual or default-grace license.
        if (edition == LicenseEdition.PRO) {
            String status = values.get("status");
            if (status == null || status.isBlank()
                    || Arrays.stream(LicenseStatus.values()).noneMatch(item -> item.name().equalsIgnoreCase(status.trim()))
                    || !values.containsKey("last_checked_at") || !values.containsKey("expires_at")
                    || !values.containsKey("offline_grace_days")) {
                throw new IOException("Lisans yetki alanlari eksik veya gecersiz");
            }
        }
        LicenseState state = new LicenseState(
                    values.getOrDefault("api_base_url", LicenseState.DEFAULT_API_BASE_URL),
                    values.getOrDefault("customer_email", ""),
                    values.getOrDefault("access_token", ""),
                    values.getOrDefault("refresh_token", ""),
                    values.getOrDefault("device_id", fallbackDeviceId),
                    values.getOrDefault("device_name", fallbackDeviceName),
                    edition,
                    LicenseStatus.fromText(values.get("status")),
                    parseInstant(values.get("last_checked_at")),
                    parseInstant(values.get("expires_at")),
                    parseInt(values.get("offline_grace_days"), 7),
                    values.getOrDefault("message", "")
        );
        return new Snapshot(state, revision);
    }

    private byte[] readBytes() throws IOException {
        if (Files.notExists(licensePath, LinkOption.NOFOLLOW_LINKS)) return null;
        if (!Files.isRegularFile(licensePath, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("License state must be a regular file");
        }
        try (var input = Files.newInputStream(licensePath, LinkOption.NOFOLLOW_LINKS)) {
            return input.readAllBytes();
        }
    }

    private String decodeContent(byte[] bytes) throws IOException {
        return bytes == null ? null : StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
    }

    private byte[] revision(byte[] bytes) {
        if (bytes == null) return null;
        try {
            return MessageDigest.getInstance("SHA-256").digest(bytes);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }

    // Explicit login can replace an unreadable local session after successful server login.
    // Capture only the exact byte revision, never trust its entitlement claims.
    public static final class LoginRevision {
        private final byte[] revision;
        private LoginRevision(byte[] revision) { this.revision = revision; }
    }

    public LoginRevision beginLogin() throws IOException {
        if (!protection.available()) {
            throw new IOException("Bu platformda güvenli lisans kaydı desteklenmiyor");
        }
        return new LoginRevision(revision(readBytes()));
    }

    public void completeLogin(LoginRevision expected, LicenseState replacement) throws IOException {
        java.util.Objects.requireNonNull(expected, "expected");
        if (!replacement.hasToken()) throw new IOException("Lisans girişinde token alınamadı");
        compareRevisionAndSave(expected.revision, replacement);
    }

    // Read-only exact revision check; never decodes or mutates the current record.
    public boolean isCurrent(Snapshot expected) throws IOException {
        java.util.Objects.requireNonNull(expected, "expected");
        return Arrays.equals(expected.revision, revision(readBytes()));
    }

    public void compareAndSave(Snapshot expected, LicenseState replacement) throws IOException {
        java.util.Objects.requireNonNull(expected, "expected");
        compareRevisionAndSave(expected.revision, replacement);
    }

    private void compareRevisionAndSave(byte[] expected, LicenseState replacement) throws IOException {
        UserDataFileLockTool.runLocked(licensePath, () -> {
            if (!Arrays.equals(expected, revision(readBytes()))) {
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
        if (protection.available()) {
            String encrypted = protection.protect(content);
            content = "# UniZip protected license record" + System.lineSeparator()
                    + "# revision: " + UUID.randomUUID() + System.lineSeparator()
                    + "license:" + System.lineSeparator()
                    + "  " + FORMAT_KEY + ": \"" + FORMAT + "\"" + System.lineSeparator()
                    + "  " + RECORD_KEY + ": \"" + encrypted + "\"" + System.lineSeparator();
        } else if (requiresProtection(state)) {
            throw new IOException("Bu platformda guvenli lisans kaydi desteklenmiyor");
        }
        AtomicUserDataWriteTool.writeUtf8(licensePath, content);
    }

    public void clearButKeepEndpoint(String apiBaseUrl, String deviceId, String deviceName) throws IOException {
        save(LicenseState.community(apiBaseUrl, deviceId, deviceName));
    }

    private Map<String, String> readValues(String content) throws IOException {
        Map<String, String> values = new HashMap<>();
        for (String line : content.lines().toList()) {
            String trimmed = line.trim();
            if (trimmed.isBlank() || trimmed.startsWith("#") || trimmed.equals("license:")) {
                continue;
            }
            int separator = trimmed.indexOf(':');
            if (separator <= 0) throw new IOException("Lisans kaydi gecersiz");
            String key = trimmed.substring(0, separator).trim();
            String value = trimmed.substring(separator + 1).trim();
            if (values.putIfAbsent(key, unquote(value)) != null) {
                throw new IOException("Lisans kaydi tekrarli alan iceriyor");
            }
        }
        return values;
    }

    private String unquote(String value) throws IOException {
        String cleaned = value.trim();
        if (!cleaned.startsWith("\"") && !cleaned.startsWith("'")) return cleaned;
        char quote = cleaned.charAt(0);
        if (cleaned.length() < 2 || cleaned.charAt(cleaned.length() - 1) != quote) {
            throw new IOException("Lisans kaydi gecersiz");
        }
        StringBuilder result = new StringBuilder();
        for (int i = 1; i < cleaned.length() - 1; i++) {
            char ch = cleaned.charAt(i);
            if (ch != '\\') {
                result.append(ch);
                continue;
            }
            if (++i >= cleaned.length() - 1) throw new IOException("Lisans kaydi gecersiz");
            char escaped = cleaned.charAt(i);
            switch (escaped) {
                case '\\', '"' -> result.append(escaped);
                case 'n' -> result.append('\n');
                case 'r' -> result.append('\r');
                default -> result.append('\\').append(escaped);
            }
        }
        return result.toString();
    }

    private String escape(String value) {
        if (value == null) return "";
        return value.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\r", "\\r").replace("\n", "\\n");
    }

    private Instant parseInstant(String value) throws IOException {
        if (value == null || value.isBlank()) return null;
        try {
            return Instant.parse(value.trim());
        } catch (java.time.format.DateTimeParseException exception) {
            // A malformed expiration is not the same as an explicitly unlimited license.
            throw new IOException("Lisans zaman alani gecersiz");
        }
    }

    private String formatInstant(Instant instant) {
        return instant == null ? "" : instant.toString();
    }

    private int parseInt(String value, int fallback) throws IOException {
        if (value == null) return fallback;
        try {
            int parsed = Integer.parseInt(value.trim());
            if (parsed <= 0) throw new NumberFormatException();
            return parsed;
        } catch (NumberFormatException exception) {
            throw new IOException("Lisans offline grace alani gecersiz");
        }
    }
}
