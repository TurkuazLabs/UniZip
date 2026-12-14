/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/main/java/com/unizip/desktop/services/PaidFeatureAuthorizationService.java
Amac: Harici runtime icin paid feature karar portu
Modul - Java
Version: 0.3.1
Aciklama: Geriye uyumlu port, session-bound karar ve deny-by-default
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
    // Legacy method kept for source and binary compatibility; the runtime gate
    // does not accept an unbound positive decision.
    boolean isAuthorized(AppFeature feature);

    default boolean isAuthorized(AppFeature feature, PaidSessionContext session) {
        return false;
    }

    @FunctionalInterface
    interface SessionDecision {
        boolean isAuthorized(AppFeature feature, PaidSessionContext session);
    }

    /**
     * Only trusted adapters with a server-verified identity link may grant paid access.
     * The context is correlation data, not an identity credential or signed entitlement.
     */
    static PaidFeatureAuthorizationService sessionBound(SessionDecision decision) {
        java.util.Objects.requireNonNull(decision, "decision");
        return new PaidFeatureAuthorizationService() {
            @Override
            public boolean isAuthorized(AppFeature feature) { return false; }
            @Override
            public boolean isAuthorized(AppFeature feature, PaidSessionContext session) {
                return session != null && decision.isAuthorized(feature, session);
            }
        };
    }

    static PaidFeatureAuthorizationService denyAll() {
        return feature -> false;
    }
}
