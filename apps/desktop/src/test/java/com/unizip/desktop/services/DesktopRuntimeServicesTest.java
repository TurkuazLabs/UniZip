/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/test/java/com/unizip/desktop/services/DesktopRuntimeServicesTest.java
Amac: Public runtime composition regresyonlari
Modul - Java
Version: 0.3.1
Aciklama: Eski constructor, deny-all default ve private authority injection
Bagimli Oldugu Katman: Test | Service
*/
package com.unizip.desktop.services;

import com.unizip.desktop.models.AppFeature;
import com.unizip.desktop.models.WindowsFileAssociationIdentity;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

final class DesktopRuntimeServicesTest {

    @Test
    void communityFactoryUsesCommunityPolicy() {
        DesktopRuntimeServices runtime =
                DesktopRuntimeServices.community();

        assertInstanceOf(
                CommunityUpdateSourcePolicyService.class,
                runtime.updateSourcePolicyService());
    }

    @Test
    void customPolicyIsPreserved() {
        UpdateSourcePolicyService policy =
                config -> config.sourceFor(
                        config.channel());

        DesktopRuntimeServices runtime =
                new DesktopRuntimeServices(policy);

        assertSame(
                policy,
                runtime.updateSourcePolicyService());
    }

    @Test
    void legacyAndCommunityRuntimeDenyOptionalPaidAuthority() {
        for (DesktopRuntimeServices runtime : new DesktopRuntimeServices[]{
                DesktopRuntimeServices.community(),
                new DesktopRuntimeServices(new CommunityUpdateSourcePolicyService())}) {
            for (AppFeature feature : AppFeature.values()) {
                assertFalse(runtime.paidFeatureAuthorizationService().isAuthorized(feature));
            }
        }
    }

    @Test
    void injectedPaidAuthorityIsPreservedWithoutChangingUpdatePolicy() {
        UpdateSourcePolicyService updates = new CommunityUpdateSourcePolicyService();
        PaidFeatureAuthorizationService authority =
                feature -> feature == AppFeature.PRIORITY_UPDATE_CHANNEL;
        DesktopRuntimeServices runtime = new DesktopRuntimeServices(updates, authority);
        assertSame(updates, runtime.updateSourcePolicyService());
        assertSame(authority, runtime.paidFeatureAuthorizationService());
        assertTrue(runtime.paidFeatureAuthorizationService().isAuthorized(AppFeature.PRIORITY_UPDATE_CHANNEL));
        assertFalse(runtime.paidFeatureAuthorizationService().isAuthorized(AppFeature.ARCHIVE_CORE));
    }

    @Test
    void explicitNullPaidAuthorityIsRejected() {
        assertThrows(NullPointerException.class,
                () -> new DesktopRuntimeServices(new CommunityUpdateSourcePolicyService(), null));
    }

    @Test
    void explicitIdentityIsIndependentOfPaidAuthority() {
        UpdateSourcePolicyService updates = new CommunityUpdateSourcePolicyService();
        PaidFeatureAuthorizationService authority = PaidFeatureAuthorizationService.denyAll();
        DesktopRuntimeServices runtime = new DesktopRuntimeServices(
                updates, authority, Optional.of(WindowsFileAssociationIdentity.pro()));
        assertSame(WindowsFileAssociationIdentity.pro(), runtime.windowsAssociationIdentity().orElseThrow());
        assertSame(authority, runtime.paidFeatureAuthorizationService());
        assertSame(WindowsFileAssociationIdentity.community(),
                DesktopRuntimeServices.community().windowsAssociationIdentity().orElseThrow());
        assertTrue(new DesktopRuntimeServices(updates, authority).windowsAssociationIdentity().isEmpty());
        assertTrue(new DesktopRuntimeServices(updates).windowsAssociationIdentity().isEmpty());
        assertThrows(NullPointerException.class, () -> new DesktopRuntimeServices(updates, authority, null));
    }

    @Test
    void nullPolicyIsRejected() {
        assertThrows(
                NullPointerException.class,
                () -> new DesktopRuntimeServices(
                        null));
    }
}
