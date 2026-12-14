/*
# Dosya Yolu: apps/desktop/src/test/java/com/unizip/desktop/services/FileAssociationRegistryRoundTripTest.java
# Amac: Windows reg.exe kurulum-kaldirma semantigini izole HKCU namespace'de gercekten dogrulamak
# Modul - JUnit Windows integration test
# Version: 0.3.1
# Aciklama: Temp Registry subkey; no changes to live HKCU\Software\Classes or user defaults
# Bagimli Oldugu Katman: WindowsRegistryTool | FileAssociationService
*/
package com.unizip.desktop.services;

import com.unizip.desktop.tools.WindowsRegistryTool;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.util.UUID;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

@EnabledOnOs(OS.WINDOWS)
final class FileAssociationRegistryRoundTripTest {
    @TempDir Path temp;

    @Test
    void oldLauncherCannotRemoveNewLauncherMenusAndUnmarkedRootsArePreserved() throws Exception {
        WindowsRegistryTool registry = new WindowsRegistryTool();
        FileAssociationService service = new FileAssociationService(registry);
        String subtree = "Software\\UniZip\\CI-Registry-Tests\\" +
                UUID.randomUUID().toString().replace("-", "");
        String root = "HKEY_CURRENT_USER\\Software\\Classes\\";
        String isolated = "HKEY_CURRENT_USER\\" + subtree + "\\";
        String archive = subtree + "\\SystemFileAssociations\\.zip\\shell\\UniZip";
        String foreign = subtree + "\\SystemFileAssociations\\.sha256\\shell\\UniZip.Verify";
        String original = System.getProperty("jpackage.app-path");
        Path old = Files.createFile(temp.resolve("UniZip.exe"));
        Path next = Files.createFile(temp.resolve("UniZip Pro.exe"));
        try {
            System.setProperty("jpackage.app-path", old.toString());
            registry.importRegistryScript(service.buildContextMenuScript().replace(root, isolated));
            assertEquals(FileAssociationService.ExplorerMenuStatus.READY, service.contextMenuStatus(subtree));
            System.setProperty("jpackage.app-path", next.toString());
            registry.importRegistryScript(service.buildContextMenuScript().replace(root, isolated));
            assertEquals(FileAssociationService.ExplorerMenuStatus.READY, service.contextMenuStatus(subtree));

            System.setProperty("jpackage.app-path", old.toString());
            assertEquals(FileAssociationService.ExplorerMenuStatus.REPAIR_REQUIRED,
                    service.contextMenuStatus(subtree));
            assertFalse(service.buildContextMenuRemovalScript(subtree).contains("[-"));
            assertTrue(registry.queryDefaultValue(WindowsRegistryTool.ROOT_CURRENT_USER,
                    archive + "\\shell\\open\\command").orElseThrow().contains(next.toString()));

            System.setProperty("jpackage.app-path", next.toString());
            registry.addStringValue(WindowsRegistryTool.ROOT_CURRENT_USER,
                    foreign, FileAssociationService.MENU_OWNER_VALUE, "foreign-owner");
            String remove = service.buildContextMenuRemovalScript(subtree);
            assertFalse(remove.contains("[-HKEY_CURRENT_USER\\" + foreign + "]"));
            registry.importRegistryScript(remove);
            assertTrue(registry.queryValue(WindowsRegistryTool.ROOT_CURRENT_USER,
                    archive, "MUIVerb").isEmpty());
            assertEquals("foreign-owner", registry.queryValue(WindowsRegistryTool.ROOT_CURRENT_USER,
                    foreign, FileAssociationService.MENU_OWNER_VALUE).orElseThrow());
        } finally {
            if (original == null) System.clearProperty("jpackage.app-path");
            else System.setProperty("jpackage.app-path", original);
            registry.deleteTreeIfExists(WindowsRegistryTool.ROOT_CURRENT_USER, subtree);
        }
    }

    @Test
    void windowsRegistryImporterInstallsAndRemovesIsolatedExplorerVerbs() throws Exception {
        WindowsRegistryTool registry = new WindowsRegistryTool();
        FileAssociationService service = new FileAssociationService(registry);

        String subtree = "Software\\UniZip\\CI-Registry-Tests\\" +
                UUID.randomUUID().toString().replace("-", "");
        String originalRoot = "HKEY_CURRENT_USER\\Software\\Classes\\";
        String isolatedRoot = "HKEY_CURRENT_USER\\" + subtree + "\\";

        // Rewrite every HKCU Classes path, including legacy deletion entries,
        // into a fresh sandbox owned by this test. Never touch live Explorer verbs.
        String install = service.buildContextMenuScript()
                .replace(originalRoot, isolatedRoot);
        assertFalse(install.contains(originalRoot));
        assertFalse(install.contains("HKEY_LOCAL_MACHINE"));
        try {
            registry.importRegistryScript(install);

            String archive = subtree + "\\SystemFileAssociations\\.zip\\shell\\UniZip";
            String regular = subtree + "\\*\\shell\\UniZip.Compress";
            assertEquals("UniZip",
                    registry.queryValue(WindowsRegistryTool.ROOT_CURRENT_USER,
                            archive, "MUIVerb").orElseThrow());
            assertEquals("NOT System.FileExtension:=.zip"
                            + " AND NOT System.FileExtension:=.sha256"
                            + " AND NOT System.FileExtension:=.sha512"
                            + " AND NOT System.FileExtension:=.crc32",
                    registry.queryValue(WindowsRegistryTool.ROOT_CURRENT_USER,
                            regular, "AppliesTo").orElseThrow());
            String verifyKey = subtree
                    + "\\SystemFileAssociations\\.sha256\\shell\\UniZip.Verify";
            assertEquals("UniZip",
                    registry.queryValue(WindowsRegistryTool.ROOT_CURRENT_USER,
                            verifyKey, "MUIVerb").orElseThrow());
            assertTrue(registry.queryDefaultValue(
                    WindowsRegistryTool.ROOT_CURRENT_USER,
                    verifyKey + "\\command").orElseThrow().contains("--verify-checksum"));
            String zipTestCommand = registry.queryDefaultValue(
                    WindowsRegistryTool.ROOT_CURRENT_USER,
                    archive + "\\shell\\test\\command").orElseThrow();
            assertTrue(zipTestCommand.contains("--test"));
            assertTrue(zipTestCommand.contains("%1"));
            assertEquals(FileAssociationService.ExplorerMenuStatus.READY,
                    service.contextMenuStatus(subtree));

            // A moved portable EXE leaves the menu present but pointing to a stale command.
            registry.addDefaultValue(WindowsRegistryTool.ROOT_CURRENT_USER,
                    archive + "\\shell\\test\\command", "stale-EXE --test \"%1\"");
            assertEquals(FileAssociationService.ExplorerMenuStatus.REPAIR_REQUIRED,
                    service.contextMenuStatus(subtree));

            registry.importRegistryScript(install);
            assertEquals(FileAssociationService.ExplorerMenuStatus.READY,
                    service.contextMenuStatus(subtree));

            // A partial installation is not healthy, but can still be removed.
            registry.deleteTreeIfExists(WindowsRegistryTool.ROOT_CURRENT_USER, verifyKey);
            assertEquals(FileAssociationService.ExplorerMenuStatus.REPAIR_REQUIRED,
                    service.contextMenuStatus(subtree));

            String remove = service.buildContextMenuRemovalScript(subtree);
            assertFalse(remove.contains(originalRoot));
            registry.importRegistryScript(remove);
            assertTrue(registry.queryValue(
                    WindowsRegistryTool.ROOT_CURRENT_USER,
                    archive, "MUIVerb").isEmpty());
            assertTrue(registry.queryValue(
                    WindowsRegistryTool.ROOT_CURRENT_USER,
                    regular, "MUIVerb").isEmpty());
            assertTrue(registry.queryValue(
                    WindowsRegistryTool.ROOT_CURRENT_USER,
                    verifyKey, "MUIVerb").isEmpty());
            assertEquals(FileAssociationService.ExplorerMenuStatus.NOT_INSTALLED,
                    service.contextMenuStatus(subtree));
        } finally {
            // Clean all owned sandbox state, even if assertions or import fail.
            registry.deleteTreeIfExists(WindowsRegistryTool.ROOT_CURRENT_USER, subtree);
        }
    }
}
