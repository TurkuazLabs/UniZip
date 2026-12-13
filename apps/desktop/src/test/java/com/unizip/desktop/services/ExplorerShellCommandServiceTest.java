/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/test/java/com/unizip/desktop/services/ExplorerShellCommandServiceTest.java
Amac: Explorer komut ve cikarma hedefi regresyonlari
Modul - Java
Version: 0.3.1
Aciklama: Tekli komut, gecersiz ZIP ve linked root reddi
Bagimli Oldugu Katman: Test | Service
*/
package com.unizip.desktop.services;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.util.zip.ZipOutputStream;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

final class ExplorerShellCommandServiceTest {
    @TempDir Path temp;

    @Test
    void acceptsOnlyImplementedExplorerVerbs() {
        for (String verb : new String[] {
                "--extract-here", "--extract-to-folder", "--test",
                "--hash-sha256", "--hash-sha512", "--hash-crc32",
                "--verify-checksum", "--add-to-archive"}) {
            assertTrue(ExplorerShellCommandService.supports(verb), verb);
        }
        assertFalse(ExplorerShellCommandService.supports("--erase"));
        assertFalse(ExplorerShellCommandService.supports("--extract-rar"));
        assertFalse(ExplorerShellCommandService.supports(null));
    }

    @Test
    void choosesNewArchiveNameWithoutOverwritingExistingOne() throws Exception {
        Path input = temp.resolve("one.txt");
        Files.writeString(input, "data");
        Path existing = temp.resolve("one.zip");
        Files.writeString(existing, "original");
        Path other = temp.resolve("one (2).zip");
        Files.writeString(other, "also original");

        assertEquals(temp.resolve("one (3).zip"),
                ExplorerShellCommandService.uniqueArchivePath(input));
        assertEquals("original", Files.readString(existing));
        assertEquals("also original", Files.readString(other));
    }

    @Test
    void preservesCompleteFolderNameContainingDots() throws Exception {
        Path folder = Files.createDirectory(temp.resolve("photos.2026"));
        assertEquals(temp.resolve("photos.2026.zip"),
                ExplorerShellCommandService.uniqueArchivePath(folder));
    }

    @Test
    void rejectsNonZipAndInvalidZipBeforeArchiveOperations() throws Exception {
        Path ordinary = Files.writeString(temp.resolve("file.txt"), "text");
        Path invalid = Files.writeString(temp.resolve("broken.zip"), "not a ZIP");
        for (String verb : new String[]{"--test", "--extract-here", "--extract-to-folder"}) {
            assertThrows(IOException.class, () -> ExplorerShellCommandService.validateInput(verb, ordinary));
            assertThrows(IOException.class, () -> ExplorerShellCommandService.validateInput(verb, invalid));
            assertThrows(IOException.class, () -> ExplorerShellCommandService.validateInput(verb, temp));
        }
    }

    @Test
    void acceptsValidEmptyZipAndNormalDirectoryForCreation() throws Exception {
        Path archive = temp.resolve("empty.ZIP");
        try (ZipOutputStream ignored = new ZipOutputStream(Files.newOutputStream(archive))) {
            // A legitimate zero-entry ZIP still has a central directory.
        }
        assertDoesNotThrow(() -> ExplorerShellCommandService.validateInput("--test", archive));
        assertDoesNotThrow(() -> ExplorerShellCommandService.validateInput("--add-to-archive", temp));
    }

    @Test
    void extractFolderRejectsFileCollisionAndParentAlias() throws Exception {
        Path archive = temp.resolve("sample.zip");
        assertEquals(temp.resolve("sample"), ExplorerShellCommandService.safeExtractFolder(archive));
        Files.writeString(temp.resolve("sample"), "keep");
        assertThrows(IOException.class, () -> ExplorerShellCommandService.safeExtractFolder(archive));
        assertEquals("keep", Files.readString(temp.resolve("sample")));
        assertThrows(IOException.class, () -> ExplorerShellCommandService.safeExtractFolder(temp.resolve("..zip")));
    }

    @Test
    void extractFolderRejectsSymlinkRoot() throws Exception {
        Path outside = Files.createDirectory(temp.resolve("other"));
        try {
            Files.createSymbolicLink(temp.resolve("sample"), outside);
        } catch (IOException | UnsupportedOperationException | SecurityException error) {
            org.junit.jupiter.api.Assumptions.assumeTrue(false, "No symlink permission");
        }
        assertThrows(IOException.class, () -> ExplorerShellCommandService.safeExtractFolder(temp.resolve("sample.zip")));
        assertThrows(IOException.class, () -> ExplorerShellCommandService.validateInput("--add-to-archive", temp.resolve("sample")));
    }

    @Test
    void protectsExistingArchiveWithSameNameAsSelectedZip() throws Exception {
        Path input = temp.resolve("already.zip");
        Files.writeString(input, "dummy");
        assertEquals(temp.resolve("already (2).zip"),
                ExplorerShellCommandService.uniqueArchivePath(input));
    }
}
