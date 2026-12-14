/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/test/java/com/unizip/desktop/tools/AtomicUserDataWriteToolTest.java
Amac: Atomik kullanici verisi yazim regresyonlari
Modul - Java JUnit
Version: 0.3.1
Aciklama: UTF-8 replacement, staging cleanup ve invalid target rejection
Bagimli Oldugu Katman: Test | Tool
*/
package com.unizip.desktop.tools;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

final class AtomicUserDataWriteToolTest {
    @TempDir Path temp;

    @Test
    void createsAndReplacesCompleteUtf8StateWithoutStagingResidue() throws Exception {
        Path target = temp.resolve("userdata").resolve("settings.yml");
        AtomicUserDataWriteTool.writeUtf8(target, "önceki uzun içerik");
        AtomicUserDataWriteTool.writeUtf8(target, "yeni");
        assertEquals("yeni", Files.readString(target));
        try (var files = Files.list(target.getParent())) {
            assertEquals(1, files.count());
        }
    }

    @Test
    void refusesDirectoryTargetWithoutChangingItsContents() throws Exception {
        Path target = Files.createDirectory(temp.resolve("settings.yml"));
        Path keep = Files.writeString(target.resolve("keep.txt"), "keep");
        assertThrows(IOException.class, () -> AtomicUserDataWriteTool.writeUtf8(target, "replacement"));
        assertEquals("keep", Files.readString(keep));
        try (var files = Files.list(temp)) {
            assertEquals(1, files.count());
        }
    }

    @Test
    void rejectsNullContentBeforeChangingExistingFile() throws Exception {
        Path target = Files.writeString(temp.resolve("license.yml"), "original");
        assertThrows(NullPointerException.class, () -> AtomicUserDataWriteTool.writeUtf8(target, null));
        assertEquals("original", Files.readString(target));
    }
}
