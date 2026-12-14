/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/test/java/com/unizip/desktop/tools/UserDataDirectoryToolTest.java
Amac: Kalici kullanici verisi yolu ve repository roundtrip
Modul - Java
Version: 0.3.1
Aciklama: Isolated absolute path, legacy default, invalid config ve gercek dosya I/O
Bagimli Oldugu Katman: Test | Tool | Repo/Model
*/
package com.unizip.desktop.tools;

import com.unizip.desktop.repositories.SettingsRepository;
import com.unizip.desktop.repositories.HistoryRepository;
import com.unizip.desktop.repositories.RecentArchiveRepository;
import com.unizip.desktop.repositories.LicenseRepository;
import com.unizip.desktop.repositories.UpdateRepository;
import com.unizip.desktop.models.LicenseState;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

final class UserDataDirectoryToolTest {
    @TempDir Path temp;

    @Test
    void explicitPropertyTakesPrecedenceAndEnvironmentFallbackIsAbsolute() {
        Path property = temp.resolve("property");
        Path environment = temp.resolve("environment");
        assertEquals(property, UserDataDirectoryTool.resolve(property.toString(), environment.toString()));
        assertEquals(environment, UserDataDirectoryTool.resolve(" ", environment.toString()));
        assertEquals(property, UserDataDirectoryTool.resolve(
                property.resolve("nested").resolve("..").toString(), null));
    }

    @Test
    void portableDefaultAndInvalidExplicitPaths() {
        assertEquals(Path.of("userdata"), UserDataDirectoryTool.resolve(null, null));
        assertEquals(Path.of("userdata"), new SettingsRepository().settingsPath().getParent());
        assertThrows(IllegalArgumentException.class,
                () -> UserDataDirectoryTool.resolve("relative/path", temp.toString()));
        assertThrows(IllegalArgumentException.class,
                () -> UserDataDirectoryTool.resolve(temp.getRoot().toString(), null));
    }

    @Test
    void allFiveRepositoriesUseSameExplicitRootAcrossInstances() throws Exception {
        Path data = temp.resolve("persistent");
        Path archive = temp.resolve("example.zip");
        new SettingsRepository(data).saveUiSettings("Turkuaz", "en");
        new HistoryRepository(data).append("fixture history");
        new RecentArchiveRepository(data).addRecentArchive(archive);
        new LicenseRepository(data).save(LicenseState.community(
                LicenseState.DEFAULT_API_BASE_URL, "fixture-device", "fixture-name"));
        new UpdateRepository(data).saveCheck(Instant.EPOCH, "0.3.2");

        assertEquals("en", new SettingsRepository(data).readActiveLanguageId().orElseThrow());
        assertEquals(List.of("fixture history"), new HistoryRepository(data).readAll());
        assertEquals(List.of(archive), new RecentArchiveRepository(data).readRecentArchives());
        assertEquals("fixture-device",
                new LicenseRepository(data).load("other-device", "other-name").deviceId());
        assertTrue(Files.readString(data.resolve("update-state.yml")).contains("0.3.2"));
        assertEquals(data.resolve("updates"), new UpdateRepository(data).downloadsDirectory());
        try (var files = Files.list(data)) {
            assertEquals(java.util.Set.of("settings.yml", "history.log", "recent-archives.yml",
                    "license.yml", "update-state.yml", "history.log.lock", "recent-archives.yml.lock", "settings.yml.lock", "license.yml.lock"),
                    files.map(path -> path.getFileName().toString()).collect(java.util.stream.Collectors.toSet()));
        }
    }
}
