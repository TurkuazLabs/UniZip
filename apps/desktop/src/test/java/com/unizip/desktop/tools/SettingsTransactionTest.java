/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/test/java/com/unizip/desktop/tools/SettingsTransactionTest.java
Amac: Settings read-modify-write process regresyonlari
Modul - Java JUnit
Version: 0.3.1
Aciklama: Gercek child JVM, strict snapshot ve lock conflict
Bagimli Oldugu Katman: Test | Repo | Tool
*/
package com.unizip.desktop.tools;

import com.unizip.desktop.repositories.SettingsRepository;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

final class SettingsTransactionTest {
    @TempDir Path temp;

    @Test
    void independentProcessesMergeThemeAndLanguageChanges() throws Exception {
        SettingsRepository settings = new SettingsRepository(temp);
        settings.ensureDefaults();
        Path path = settings.settingsPath();
        String original = Files.readString(path);
        Files.writeString(path, original.replace("notepad.exe", "custom-editor.exe"));
        Path java = Path.of(System.getProperty("java.home"), "bin",
                System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("windows") ? "java.exe" : "java");
        String cp = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        Process theme = null;
        Process language = null;
        try {
            theme = new ProcessBuilder(java.toString(), "-cp", cp, Writer.class.getName(),
                    temp.toString(), "theme").redirectErrorStream(true)
                    .redirectOutput(temp.resolve("theme.out").toFile()).start();
            language = new ProcessBuilder(java.toString(), "-cp", cp, Writer.class.getName(),
                    temp.toString(), "language").redirectErrorStream(true)
                    .redirectOutput(temp.resolve("language.out").toFile()).start();
            Files.createFile(temp.resolve("start"));
            assertTrue(theme.waitFor(30, TimeUnit.SECONDS));
            assertTrue(language.waitFor(30, TimeUnit.SECONDS));
            assertEquals(0, theme.exitValue(), Files.readString(temp.resolve("theme.out")));
            assertEquals(0, language.exitValue(), Files.readString(temp.resolve("language.out")));
            assertEquals("fixture-theme", settings.readActiveThemeId().orElseThrow());
            assertEquals("en", settings.readActiveLanguageId().orElseThrow());
            assertEquals("custom-editor.exe", settings.readTextEditorCommand());
        } finally {
            for (Process process : new Process[]{theme, language}) {
                if (process != null && process.isAlive()) {
                    process.destroyForcibly();
                    process.waitFor(5, TimeUnit.SECONDS);
                }
            }
        }
    }

    @Test
    void unreadableUtf8SnapshotIsNotOverwrittenWithDefaults() throws Exception {
        SettingsRepository settings = new SettingsRepository(temp);
        byte[] invalid = {(byte) 0xc3, 0x28};
        Files.write(settings.settingsPath(), invalid);
        assertThrows(IOException.class, () -> settings.saveActiveLanguageId("en"));
        assertArrayEquals(invalid, Files.readAllBytes(settings.settingsPath()));
    }

    @Test
    void invalidLockRejectsPartialSaveAndDefaults() throws Exception {
        SettingsRepository settings = new SettingsRepository(temp);
        Files.writeString(settings.settingsPath(), "original");
        Files.createDirectory(temp.resolve("settings.yml.lock"));
        assertThrows(IOException.class, () -> settings.saveUiSettings("Turkuaz", "en"));
        assertThrows(IOException.class, settings::ensureDefaults);
        assertEquals("original", Files.readString(settings.settingsPath()));
    }

    public static final class Writer {
        public static void main(String[] args) throws Exception {
            Path root = Path.of(args[0]);
            long start = System.nanoTime();
            while (!Files.exists(root.resolve("start"))) {
                if (System.nanoTime() - start > TimeUnit.SECONDS.toNanos(10)) {
                    throw new IOException("Start gate timed out");
                }
                Thread.sleep(10);
            }
            SettingsRepository settings = new SettingsRepository(root);
            for (int i = 0; i < 4; i++) {
                if ("theme".equals(args[1])) settings.saveActiveThemeId("fixture-theme");
                else settings.saveActiveLanguageId("en");
            }
        }
    }
}
