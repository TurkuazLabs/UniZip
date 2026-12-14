/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/test/java/com/unizip/desktop/repositories/LicenseRepositoryFixture.java
Amac: Platform bagimsiz lisans repository regresyon fixture'i
Modul - Java
Version: 0.3.1
Aciklama: Windows gercek DPAPI; diger OS testlerinde surece ozel in-memory record map
Bagimli Oldugu Katman: Test
*/
package com.unizip.desktop.repositories;

import com.unizip.desktop.tools.LicenseRecordProtection;
import com.unizip.desktop.tools.WindowsLicenseRecordProtection;
import java.io.IOException;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class LicenseRepositoryFixture {
    private static final LicenseRecordProtection TEST_ONLY = new LicenseRecordProtection() {
        private final ConcurrentHashMap<String, String> records = new ConcurrentHashMap<>();
        public boolean available() { return true; }
        public String protect(String plaintext) {
            String id = UUID.randomUUID().toString();
            records.put(id, plaintext);
            return id;
        }
        public String unprotect(String protectedRecord) throws IOException {
            String value = records.get(protectedRecord);
            if (value == null) throw new IOException("Unknown synthetic record");
            return value;
        }
    };

    private LicenseRepositoryFixture() {}

    public static LicenseRepository create(Path path) {
        return new WindowsLicenseRecordProtection().available()
                ? new LicenseRepository(path) : new LicenseRepository(path, TEST_ONLY);
    }
}
