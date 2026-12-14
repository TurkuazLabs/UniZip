/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/main/java/com/unizip/desktop/tools/UserDataDirectoryTool.java
Amac: Masaustu kullanici verisi kokunu tek yerde cozmek
Modul - Java
Version: 0.3.1
Aciklama: Explicit absolute config, property precedence ve portable compatibility
Bagimli Oldugu Katman: Tool | Config
*/
package com.unizip.desktop.tools;

import java.nio.file.Path;

public final class UserDataDirectoryTool {
    public static final String PROPERTY_USER_DATA_DIRECTORY = "unizip.userDataDirectory";
    public static final String ENV_USER_DATA_DIRECTORY = "UNIZIP_USER_DATA_DIR";

    private UserDataDirectoryTool() {
    }

    public static Path fromSystem() {
        return resolve(System.getProperty(PROPERTY_USER_DATA_DIRECTORY),
                System.getenv(ENV_USER_DATA_DIRECTORY));
    }

    static Path resolve(String propertyValue, String environmentValue) {
        String configured = propertyValue == null || propertyValue.isBlank()
                ? environmentValue : propertyValue;
        if (configured == null || configured.isBlank()) {
            // Keep the existing portable working-directory contract until migration is approved.
            return Path.of("userdata");
        }
        Path path = Path.of(configured.trim());
        if (!path.isAbsolute() || path.normalize().getParent() == null) {
            throw new IllegalArgumentException("User data directory must be an absolute non-root path");
        }
        return path.normalize();
    }
}
