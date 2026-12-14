/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/test/java/com/unizip/desktop/tools/LicenseApiFixture.java
Amac: Lisans transport testleri icin izole loopback istemcisi
Modul - Java Test
Version: 0.3.1
Aciklama: Production HTTP politikasini zayiflatmadan sentetik HTTP testi
Bagimli Oldugu Katman: Test | Tool
*/
package com.unizip.desktop.tools;

public final class LicenseApiFixture {
    private LicenseApiFixture() {}

    public static LicenseApiTool loopbackOnly() {
        return new LicenseApiTool(true);
    }
}
