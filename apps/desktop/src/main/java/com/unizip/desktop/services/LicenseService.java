/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/main/java/com/unizip/desktop/services/LicenseService.java
Amac: Lisans oturumu ve runtime erisim kurallarini yonetmek
Modul - Java
Version: 0.3.1
Aciklama: CAS, login recovery, endpoint ve legacy device izolasyonu
Bagimli Oldugu Katman: Service
*/
package com.unizip.desktop.services;

import com.unizip.desktop.config.AppVersion;
import com.unizip.desktop.models.LicenseApiResponse;
import com.unizip.desktop.models.LicenseEdition;
import com.unizip.desktop.models.LicenseState;
import com.unizip.desktop.models.LicenseStatus;
import com.unizip.desktop.repositories.LicenseRepository;
import com.unizip.desktop.tools.DeviceFingerprintTool;
import com.unizip.desktop.tools.LicenseApiTool;
import com.unizip.desktop.tools.LicenseApiConnectionException;

import java.time.Instant;

public final class LicenseService {
    private final LicenseRepository licenseRepository;
    private final LicenseApiTool licenseApiTool;
    private final DeviceFingerprintTool deviceFingerprintTool;

    public LicenseService(LicenseRepository licenseRepository, LicenseApiTool licenseApiTool, DeviceFingerprintTool deviceFingerprintTool) {
        this.licenseRepository = licenseRepository;
        this.licenseApiTool = licenseApiTool;
        this.deviceFingerprintTool = deviceFingerprintTool;
    }

    public LicenseState currentState() {
        return localView(licenseRepository.load(deviceFingerprintTool.deviceId(), deviceFingerprintTool.deviceName()));
    }

    private boolean matchesLocalDevice(LicenseState state) {
        return deviceFingerprintTool.deviceId().equals(state.deviceId());
    }

    private LicenseState localView(LicenseState state) {
        // A readable DPAPI record is not proof that it belongs to the current device.
        // Preserve the stored record for explicit recovery; do not expose its credentials.
        if (matchesLocalDevice(state)) return state;
        return LicenseState.community(state.apiBaseUrl(), deviceFingerprintTool.deviceId(),
                deviceFingerprintTool.deviceName())
                .withRuntimeStatus(LicenseStatus.INVALID,
                        "Lisans farklı bir cihaz kimliğine ait. Yeniden giriş yapın.");
    }

    private LicenseRepository.Snapshot snapshot() throws java.io.IOException {
        return licenseRepository.snapshot(deviceFingerprintTool.deviceId(), deviceFingerprintTool.deviceName());
    }

    // A local session is necessary for the paid feature lifecycle, not proof of entitlement.
    // The opaque revision stays in the service layer; do not forward legacy credentials.
    LicenseRepository.Snapshot capturePaidSession() throws java.io.IOException {
        LicenseRepository.Snapshot expected = snapshot();
        LicenseState state = expected.state();
        if (!state.hasToken()
                || !matchesLocalDevice(state)
                || (state.status() != LicenseStatus.ACTIVE && state.status() != LicenseStatus.OFFLINE)) {
            throw new java.io.IOException("Etkin yerel lisans oturumu bulunamadi");
        }
        licenseApiTool.validateBaseUrl(state.apiBaseUrl());
        return expected;
    }

    boolean isPaidSessionCurrent(LicenseRepository.Snapshot expected) throws java.io.IOException {
        return licenseRepository.isCurrent(expected)
                && matchesLocalDevice(expected.state());
    }

    private LicenseState commit(LicenseRepository.Snapshot expected, LicenseState replacement)
            throws java.io.IOException {
        licenseRepository.compareAndSave(expected, replacement);
        return replacement;
    }

    public LicenseState saveApiBaseUrl(String apiBaseUrl) throws Exception {
        if (apiBaseUrl == null || apiBaseUrl.isBlank()) {
            throw new IllegalArgumentException("Lisans API adresi bos olamaz");
        }
        String validatedBaseUrl = licenseApiTool.validateBaseUrl(apiBaseUrl);
        LicenseRepository.Snapshot expected = snapshot();
        LicenseState state = expected.state();
        if (state.apiBaseUrl().equals(validatedBaseUrl)) return localView(state);
        // Credentials issued for one endpoint must never be forwarded to another.
        return commit(expected, LicenseState.community(validatedBaseUrl,
                deviceFingerprintTool.deviceId(), deviceFingerprintTool.deviceName()));
    }

    public LicenseState login(String apiBaseUrl, String email, char[] password) throws Exception {
        validateLoginInput(apiBaseUrl, email, password);
        String validatedBaseUrl = licenseApiTool.validateBaseUrl(apiBaseUrl);
        LicenseRepository.LoginRevision expected = licenseRepository.beginLogin();
        String deviceId = deviceFingerprintTool.deviceId();
        String deviceName = deviceFingerprintTool.deviceName();
        LicenseApiResponse response = licenseApiTool.login(validatedBaseUrl, email.trim(), new String(password), deviceId, deviceName, AppVersion.CURRENT);
        if (!response.success()) {
            throw new IllegalStateException(response.message().isBlank() ? "Lisans girisi basarisiz" : response.message());
        }
        if (response.accessToken().isBlank()) {
            throw new IllegalStateException("Lisans girişinde token alınamadı");
        }
        LicenseState replacement = new LicenseState(
                validatedBaseUrl,
                response.customerEmail().isBlank() ? email.trim() : response.customerEmail(),
                response.accessToken(),
                response.refreshToken(),
                deviceId,
                deviceName,
                response.edition(),
                response.status(),
                Instant.now(),
                response.expiresAt(),
                response.offlineGraceDays(),
                response.message()
        );
        if (!matchesLocalDevice(replacement)) {
            throw new IllegalStateException("Cihaz kimliği değişti. Yeniden giriş yapın.");
        }
        licenseRepository.completeLogin(expected, replacement);
        return replacement;
    }

    public LicenseState validateOnline() throws Exception {
        return validateOnline(snapshot());
    }

    private LicenseState validateOnline(LicenseRepository.Snapshot expected) throws Exception {
        LicenseState state = expected.state();
        if (!state.hasToken()) {
            throw new IllegalStateException("Kayitli lisans token bulunamadi");
        }
        if (!matchesLocalDevice(state)) {
            throw new IllegalStateException("Lisans farklı bir cihaz kimliğine ait. Yeniden giriş yapın.");
        }
        LicenseApiResponse response = licenseApiTool.validate(state.apiBaseUrl(), state.accessToken(), state.deviceId(), AppVersion.CURRENT);
        if (!matchesLocalDevice(state)) {
            throw new IllegalStateException("Cihaz kimliği değişti. Yeniden giriş yapın.");
        }
        if (!response.success()) {
            commit(expected, new LicenseState(
                    state.apiBaseUrl(),
                    state.customerEmail(),
                    "",
                    "",
                    state.deviceId(),
                    state.deviceName(),
                    LicenseEdition.COMMUNITY,
                    LicenseStatus.INVALID,
                    Instant.now(),
                    null,
                    state.offlineGraceDays(),
                    response.message()
            ));
            throw new IllegalStateException(response.message().isBlank() ? "Lisans dogrulanamadi" : response.message());
        }
        return commit(expected, new LicenseState(
                state.apiBaseUrl(),
                response.customerEmail().isBlank() ? state.customerEmail() : response.customerEmail(),
                state.accessToken(),
                response.refreshToken().isBlank() ? state.refreshToken() : response.refreshToken(),
                state.deviceId(),
                state.deviceName(),
                response.edition(),
                response.status(),
                Instant.now(),
                response.expiresAt(),
                response.offlineGraceDays(),
                response.message()
        ));
    }

    public LicenseState logout() throws Exception {
        LicenseRepository.Snapshot expected = snapshot();
        LicenseState state = expected.state();
        // Clear locally before any network wait. Never resurrect or clear a newer login
        // when the remote logout eventually completes.
        commit(expected, LicenseState.community(state.apiBaseUrl(),
                deviceFingerprintTool.deviceId(), deviceFingerprintTool.deviceName()));
        if (state.hasToken() && matchesLocalDevice(state)) {
            try {
                licenseApiTool.logout(state.apiBaseUrl(), state.accessToken(), state.deviceId());
            } catch (Exception ignored) {
                // Offline cikista yerel token yine temizlenir.
            }
        }
        return currentState();
    }

    public LicenseState refreshAtStartup() {
        try {
            LicenseRepository.Snapshot expected = snapshot();
            if (!expected.state().hasToken() || !matchesLocalDevice(expected.state())) {
                return localView(expected.state());
            }
            try {
                return validateOnline(expected);
            } catch (LicenseApiConnectionException exception) {
                return applyOfflineState(expected, exception.getMessage());
            }
        } catch (Exception exception) {
            return currentState();
        }
    }

    public LicenseState applyOfflineState(String message) {
        try {
            return applyOfflineState(snapshot(), message);
        } catch (java.io.IOException exception) {
            return currentState();
        }
    }

    private LicenseState applyOfflineState(LicenseRepository.Snapshot expected, String message)
            throws java.io.IOException {
        LicenseState state = expected.state();
        if (!matchesLocalDevice(state)) return localView(state);
        LicenseStatus status = state.status() == LicenseStatus.INVALID
                ? LicenseStatus.INVALID
                : state.isOfflineGraceValid(Instant.now())
                    ? LicenseStatus.OFFLINE : LicenseStatus.EXPIRED;
        return commit(expected, state.withRuntimeStatus(status, message == null ? "Offline" : message));
    }

    public boolean isProActive() {
        return currentState().isProActive();
    }

    public boolean isProUsable() {
        return currentState().effectiveEdition(Instant.now()) == LicenseEdition.PRO;
    }

    public String statusText() {
        LicenseState state = currentState();
        Instant now = Instant.now();
        return state.effectiveEdition(now).displayName() + " / " + state.effectiveStatus(now).name();
    }

    private void validateLoginInput(String apiBaseUrl, String email, char[] password) {
        if (apiBaseUrl == null || apiBaseUrl.isBlank()) {
            throw new IllegalArgumentException("Lisans API adresi bos olamaz");
        }
        if (email == null || email.isBlank() || !email.contains("@")) {
            throw new IllegalArgumentException("Gecerli email girilmedi");
        }
        if (password == null || password.length == 0) {
            throw new IllegalArgumentException("Sifre bos olamaz");
        }
    }
}
