/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/main/java/com/unizip/desktop/services/LicenseGuardService.java
Amac: Uygulama acilisinda lisans dogrulamasi
Modul - Java Service
Version: 0.3.1
Aciklama: Online ve offline sonucu ayni snapshot'a baglar
Bagimli Oldugu Katman: Service
*/
package com.unizip.desktop.services;

import com.unizip.desktop.models.LicenseState;

public final class LicenseGuardService {
    private final LicenseService licenseService;

    public LicenseGuardService(LicenseService licenseService) {
        this.licenseService = licenseService;
    }

    public LicenseState refreshAtStartup() {
        return licenseService.refreshAtStartup();
    }
}
