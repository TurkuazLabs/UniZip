/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/main/java/com/unizip/desktop/services/PaidFeatureAuthorizationService.java
Amac: Harici runtime icin paid feature karar portu
Modul - Java
Version: 0.3.1
Aciklama: Community varsayilan deny-all; I/O yapabilen karar yalniz background worker'da cagrilir
Bagimli Oldugu Katman: Service | Repo/Model
*/
package com.unizip.desktop.services;

import com.unizip.desktop.models.AppFeature;

/**
 * Optional paid-feature authority for a trusted distribution. This is not a
 * replacement for the legacy Community license UI or server authorization.
 * A caller must request a fresh decision for each paid action off the EDT:
 * implementations may perform network or verified cache I/O.
 * Do not cache a positive decision or invoke it for Community features.
 */
@FunctionalInterface
public interface PaidFeatureAuthorizationService {
    boolean isAuthorized(AppFeature feature);

    static PaidFeatureAuthorizationService denyAll() {
        return feature -> false;
    }
}
