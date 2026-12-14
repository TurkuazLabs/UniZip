/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/main/java/com/unizip/desktop/services/FeatureGateService.java
Amac: Community ve paid ozellik erisim sinirini dogrulamak
Modul - Java
Version: 0.3.1
Aciklama: Fresh background authority ve local session revision guard
Bagimli Oldugu Katman: Service | Repo/Model
*/
package com.unizip.desktop.services;

import com.unizip.desktop.models.AppFeature;
import com.unizip.desktop.models.LicenseEdition;
import com.unizip.desktop.repositories.LicenseRepository;
import java.io.IOException;
import javax.swing.SwingUtilities;
import java.util.Objects;

public final class FeatureGateService {
    private final LicenseService licenseService;
    private final PaidFeatureAuthorizationService paidAuthority;

    // Keep the public constructor signature used by existing integrations.
    // Legacy local edition is display state, not a paid-feature authority.
    public FeatureGateService(LicenseService licenseService) {
        this(licenseService, PaidFeatureAuthorizationService.denyAll());
    }

    public FeatureGateService(LicenseService licenseService,
                              PaidFeatureAuthorizationService paidAuthority) {
        this.licenseService = Objects.requireNonNull(licenseService, "licenseService");
        this.paidAuthority = Objects.requireNonNull(paidAuthority, "paidAuthority");
    }

    public boolean isAllowed(AppFeature feature) {
        if (feature == null) return false;
        if (feature.minimumEdition() == LicenseEdition.COMMUNITY) return true;

        // An authority may perform network or verified-cache I/O. Never call it
        // from Swing's EDT, never reuse an earlier positive decision.
        if (SwingUtilities.isEventDispatchThread()) return false;
        try {
            LicenseRepository.Snapshot session = licenseService.capturePaidSession();
            if (!paidAuthority.isAuthorized(feature)) return false;
            // Discard a decision if local session bytes changed during the request.
            return licenseService.isPaidSessionCurrent(session);
        } catch (IOException | RuntimeException exception) {
            return false;
        }
    }

    public void require(AppFeature feature) {
        if (!isAllowed(feature)) {
            throw new IllegalStateException("Bu özellik UniZip Pro lisansı gerektirir");
        }
    }
}
