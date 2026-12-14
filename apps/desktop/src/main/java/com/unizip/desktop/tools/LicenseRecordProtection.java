/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/main/java/com/unizip/desktop/tools/LicenseRecordProtection.java
Amac: Lisans kaydinin OS secret protection kontrati
Modul - Java
Version: 0.3.1
Aciklama: Plaintext fallback olmadan koruma ve acma
Bagimli Oldugu Katman: Tool
*/
package com.unizip.desktop.tools;

import java.io.IOException;

public interface LicenseRecordProtection {
    boolean available();
    String protect(String plaintext) throws IOException;
    String unprotect(String protectedRecord) throws IOException;
}
