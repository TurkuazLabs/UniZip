/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/main/java/com/unizip/desktop/tools/WindowsLicenseRecordProtection.java
Amac: Windows kullanici kapsamli DPAPI lisans korumasi
Modul - Java
Version: 0.3.1
Aciklama: CryptProtectData ve CryptUnprotectData; machine scope ve UI yok
Bagimli Oldugu Katman: Tool
*/
package com.unizip.desktop.tools;

import com.sun.jna.platform.win32.Crypt32Util;
import com.sun.jna.platform.win32.WinCrypt;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.Locale;

public final class WindowsLicenseRecordProtection implements LicenseRecordProtection {
    private static final int FLAGS = WinCrypt.CRYPTPROTECT_UI_FORBIDDEN;

    @Override
    public boolean available() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
    }

    @Override
    public String protect(String plaintext) throws IOException {
        requireWindows();
        byte[] clear = plaintext.getBytes(StandardCharsets.UTF_8);
        try {
            return Base64.getEncoder().encodeToString(Crypt32Util.cryptProtectData(clear, FLAGS));
        } catch (RuntimeException | LinkageError failure) {
            throw new IOException("Lisans kaydi Windows DPAPI ile korunamadi");
        } finally {
            Arrays.fill(clear, (byte) 0);
        }
    }

    @Override
    public String unprotect(String protectedRecord) throws IOException {
        requireWindows();
        byte[] clear = null;
        try {
            clear = Crypt32Util.cryptUnprotectData(Base64.getDecoder().decode(protectedRecord), FLAGS);
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(clear)).toString();
        } catch (RuntimeException | LinkageError | java.nio.charset.CharacterCodingException failure) {
            throw new IOException("Korunan lisans kaydi acilamadi");
        } finally {
            if (clear != null) Arrays.fill(clear, (byte) 0);
        }
    }

    private void requireWindows() throws IOException {
        if (!available()) throw new IOException("Windows DPAPI bu platformda kullanilamiyor");
    }
}
