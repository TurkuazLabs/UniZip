/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/test/java/com/unizip/desktop/tools/ArchiveExtractionSecurityTest.java
Amac: ZIP kaynak limiti ve veri koruma regresyonlari
Modul - Java
Version: 0.3.1
Aciklama: Bounded reads, atomik create ve local/central mutation tutarliligi
Bagimli Oldugu Katman: Tool | Config
*/
package com.unizip.desktop.tools;

import com.unizip.desktop.config.ArchiveExtractionLimits;
import com.unizip.desktop.models.ExtractOverwriteMode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

final class ArchiveExtractionSecurityTest {
    @TempDir
    Path temp;

    @Test
    void rejectsParentTraversal() throws Exception {
        Path archive = zipWithEntry("../outside.txt", "out");
        Path output = temp.resolve("out");
        assertThrows(IOException.class, () -> new JavaZipTool(new SafeExtractTool())
                .extract(archive, output, List.of(), ExtractOverwriteMode.OVERWRITE));
        assertFalse(Files.exists(temp.resolve("outside.txt")));
    }

    @Test
    void rejectsExistingSymlinkDirectory() throws Exception {
        Path outside = Files.createDirectory(temp.resolve("outside"));
        Path output = Files.createDirectory(temp.resolve("out"));
        try {
            Files.createSymbolicLink(output.resolve("linked"), outside);
        } catch (IOException | UnsupportedOperationException | SecurityException exception) {
            assumeTrue(false, "OS cannot create test symlink");
        }
        Path archive = zipWithEntry("linked/file.txt", "data");
        assertThrows(IOException.class, () -> new JavaZipTool(new SafeExtractTool())
                .extract(archive, output, List.of(), ExtractOverwriteMode.OVERWRITE));
        assertFalse(Files.exists(outside.resolve("file.txt")));
    }

    @Test
    void extractionLimitPreservesExistingFile() throws Exception {
        Path archive = zipWithEntry("existing.txt", "content exceeds tiny extraction limit");
        Path output = Files.createDirectory(temp.resolve("out"));
        Files.writeString(output.resolve("existing.txt"), "original", StandardCharsets.UTF_8);
        JavaZipTool tool = new JavaZipTool(
                new SafeExtractTool(), new ArchiveExtractionLimits(10, 16, 32));
        assertThrows(IOException.class, () ->
                tool.extract(archive, output, List.of(), ExtractOverwriteMode.OVERWRITE));
        assertEquals("original", Files.readString(output.resolve("existing.txt")));
    }

    @Test
    void extractionLimitAppliesToDirectoryExport() throws Exception {
        Path archive = zipWithEntry("folder/file.txt", "content exceeds tiny extraction limit");
        Path output = Files.createDirectory(temp.resolve("out"));
        JavaZipTool tool = new JavaZipTool(
                new SafeExtractTool(), new ArchiveExtractionLimits(10, 16, 32));
        assertThrows(IOException.class, () ->
                tool.exportEntriesToDirectory(archive, List.of("folder"), output));
        assertFalse(Files.exists(output.resolve("folder/file.txt")));
    }

    @Test
    void skippedEntriesConsumeBudgetBeforeSelection() throws Exception {
        Path archive = zipWithEntries("large.txt", "123456789", "wanted.txt", "ok");
        JavaZipTool tool = limitedTool(10, 8, 16);
        Path output = temp.resolve("out");
        assertThrows(IOException.class, () -> tool.extract(
                archive, output, List.of("wanted.txt"), ExtractOverwriteMode.OVERWRITE));
        assertFalse(Files.exists(output.resolve("wanted.txt")));
        assertThrows(IOException.class, () ->
                tool.exportEntriesToDirectory(archive, List.of("wanted.txt"), output));
        assertThrows(IOException.class, () ->
                tool.exportSingleEntryToFile(archive, "wanted.txt", temp.resolve("export.txt")));
        assertThrows(IOException.class, () -> tool.readEntryBytes(archive, "wanted.txt", 8));
        assertFalse(Files.exists(temp.resolve("export.txt")));
    }

    @Test
    void overwriteSkipStillConsumesBudget() throws Exception {
        Path archive = zipWithEntries("existing.txt", "123456789", "wanted.txt", "ok");
        Path output = Files.createDirectory(temp.resolve("out"));
        Path existing = output.resolve("existing.txt");
        Files.writeString(existing, "original");
        assertThrows(IOException.class, () -> limitedTool(10, 8, 16).extract(
                archive, output, List.of(), ExtractOverwriteMode.SKIP));
        assertEquals("original", Files.readString(existing));
        assertFalse(Files.exists(output.resolve("wanted.txt")));
    }

    @Test
    void totalBudgetCountsDiscardedAndSelectedEntries() throws Exception {
        Path archive = zipWithEntries("skip.txt", "123456", "wanted.txt", "abcdef");
        Path output = temp.resolve("out");
        assertThrows(IOException.class, () -> limitedTool(10, 8, 10).extract(
                archive, output, List.of("wanted.txt"), ExtractOverwriteMode.OVERWRITE));
        assertFalse(Files.exists(output.resolve("wanted.txt")));
        assertThrows(IOException.class, () ->
                limitedTool(10, 8, 10).testZip(archive));
    }

    @Test
    void entryCountLimitAppliesToListingAndSingleExport() throws Exception {
        Path archive = zipWithEntries("first.txt", "a", "second.txt", "b");
        JavaZipTool tool = limitedTool(1, 8, 16);
        assertThrows(IOException.class, () -> tool.listEntries(archive));
        assertThrows(IOException.class, () -> tool.testZip(archive));
        Path output = temp.resolve("export.txt");
        assertThrows(IOException.class, () ->
                tool.exportSingleEntryToFile(archive, "second.txt", output));
        assertFalse(Files.exists(output));
    }

    @Test
    void normalReadAndExportRemainCompatible() throws Exception {
        Path archive = zipWithEntries("first.txt", "a", "second.txt", "bc");
        JavaZipTool tool = limitedTool(2, 2, 3);
        assertEquals(2, tool.listEntries(archive).size());
        assertEquals(3L, tool.testZip(archive).testedBytes());
        assertEquals("bc", new String(tool.readEntryBytes(archive, "second.txt", 2),
                StandardCharsets.UTF_8));
        Path output = temp.resolve("export.txt");
        tool.exportSingleEntryToFile(archive, "second.txt", output);
        assertEquals("bc", Files.readString(output));
        assertThrows(IOException.class, () -> tool.readEntryBytes(archive, "second.txt", 1));
    }

    @Test
    void createZipRejectsSelfAndPreservesSource() throws Exception {
        Path source = temp.resolve("source.txt");
        Files.writeString(source, "original");
        JavaZipTool tool = limitedTool(10, 32, 64);
        assertThrows(IOException.class, () -> tool.createZip(source, source));
        assertEquals("original", Files.readString(source));
    }

    @Test
    void createZipRejectsOutputInsideSourceTree() throws Exception {
        Path source = Files.createDirectory(temp.resolve("source"));
        Path target = source.resolve("output.zip");
        Files.writeString(target, "original");
        assertThrows(IOException.class, () -> limitedTool(10, 32, 64).createZip(source, target));
        assertEquals("original", Files.readString(target));
    }

    @Test
    void createZipFailurePreservesExistingOutput() throws Exception {
        Path target = temp.resolve("output.zip");
        Files.writeString(target, "original");
        assertThrows(IOException.class, () ->
                limitedTool(10, 32, 64).createZip(temp.resolve("missing"), target));
        assertEquals("original", Files.readString(target));
    }

    @Test
    void createZipRoundTripReplacesOutputAfterSuccess() throws Exception {
        Path source = temp.resolve("source.txt");
        Path target = temp.resolve("output.zip");
        Files.writeString(source, "new");
        Files.writeString(target, "original");
        JavaZipTool tool = limitedTool(10, 32, 64);
        assertEquals(1, tool.createZip(source, target));
        assertEquals("new", new String(tool.readEntryBytes(target, "source.txt", 32),
                StandardCharsets.UTF_8));
        try (var files = Files.list(temp)) {
            assertFalse(files.anyMatch(path -> path.getFileName().toString()
                    .startsWith(".unizip-create-")));
        }
    }

    @Test
    void createZipPreservesOutputWhenEntryNamesCollide() throws Exception {
        // A backslash is a valid filename character on Unix, but normalizes to a ZIP slash.
        assumeTrue(java.io.File.separatorChar == '/', "Unix filename semantics required");
        Path source = Files.createDirectory(temp.resolve("source"));
        Files.writeString(source.resolve("a\\b.txt"), "first");
        Files.createDirectory(source.resolve("a"));
        Files.writeString(source.resolve("a/b.txt"), "second");
        Path target = temp.resolve("output.zip");
        Files.writeString(target, "original");
        assertThrows(IOException.class, () -> limitedTool(10, 32, 64).createZip(source, target));
        assertEquals("original", Files.readString(target));
        try (var files = Files.list(temp)) {
            assertFalse(files.anyMatch(path -> path.getFileName().toString()
                    .startsWith(".unizip-create-")));
        }
    }

    @Test
    void invalidArchiveCannotBeSilentlyReplaced() throws Exception {
        Path archive = temp.resolve("invalid.zip");
        Files.writeString(archive, "not a zip");
        Path source = temp.resolve("new.txt");
        Files.writeString(source, "new");
        JavaZipTool tool = limitedTool(10, 32, 64);
        byte[] original = Files.readAllBytes(archive);
        assertThrows(IOException.class, () -> tool.addToZip(archive, List.of(source), true));
        assertThrows(IOException.class, () -> tool.deleteEntries(archive, List.of("old.txt")));
        assertArrayEquals(original, Files.readAllBytes(archive));
    }

    @Test
    void missingOverwriteSourcePreservesArchive() throws Exception {
        Path archive = zipWithEntry("existing.txt", "original");
        byte[] original = Files.readAllBytes(archive);
        assertThrows(IOException.class, () -> limitedTool(10, 32, 64).addToZip(
                archive, List.of(temp.resolve("existing.txt")), true));
        assertArrayEquals(original, Files.readAllBytes(archive));
    }

    @Test
    void emptyOverwriteDirectoryPreservesArchive() throws Exception {
        Path archive = zipWithEntry("folder/existing.txt", "original");
        Path folder = Files.createDirectory(temp.resolve("folder"));
        byte[] original = Files.readAllBytes(archive);
        assertThrows(IOException.class, () -> limitedTool(10, 32, 64).addToZip(
                archive, List.of(folder), true));
        assertArrayEquals(original, Files.readAllBytes(archive));
    }

    @Test
    void addRejectsArchiveAsInputAndContainingDirectory() throws Exception {
        Path archive = zipWithEntry("existing.txt", "original");
        byte[] original = Files.readAllBytes(archive);
        JavaZipTool tool = limitedTool(10, 32, 64);
        assertThrows(IOException.class, () -> tool.addToZip(archive, List.of(archive), false));
        assertThrows(IOException.class, () -> tool.addToZip(archive, List.of(temp), false));
        assertArrayEquals(original, Files.readAllBytes(archive));
    }

    @Test
    void deleteAndReplaceRespectDiscardBudget() throws Exception {
        Path archive = zipWithEntries("large.txt", "123456789", "small.txt", "ok");
        Path source = temp.resolve("replacement.txt");
        Files.writeString(source, "new");
        byte[] original = Files.readAllBytes(archive);
        JavaZipTool tool = limitedTool(10, 8, 16);
        assertThrows(IOException.class, () -> tool.deleteEntries(archive, List.of("large.txt")));
        assertArrayEquals(original, Files.readAllBytes(archive));
        assertThrows(IOException.class, () -> tool.replaceEntryFromFile(archive, "large.txt", source));
        assertArrayEquals(original, Files.readAllBytes(archive));
        assertThrows(IOException.class, () -> tool.renameEntry(archive, "small.txt", "new.txt"));
        assertArrayEquals(original, Files.readAllBytes(archive));
    }

    @Test
    void deleteMissingEntryLeavesArchiveBytesUnchanged() throws Exception {
        Path archive = zipWithEntry("existing.txt", "original");
        byte[] original = Files.readAllBytes(archive);
        assertEquals(0, limitedTool(10, 32, 64).deleteEntries(archive, List.of("missing.txt")));
        assertArrayEquals(original, Files.readAllBytes(archive));
    }

    @Test
    void mutationRoundTripRetainsOtherEntries() throws Exception {
        Path archive = zipWithEntries("keep.txt", "keep", "old.txt", "old");
        Path source = temp.resolve("new.txt");
        Files.writeString(source, "new");
        JavaZipTool tool = limitedTool(10, 32, 64);
        assertEquals(1, tool.addToZip(archive, List.of(source), false));
        assertEquals(1, tool.replaceEntryFromFile(archive, "old.txt", source));
        assertEquals(1, tool.renameEntry(archive, "old.txt", "renamed.txt"));
        assertEquals(1, tool.deleteEntries(archive, List.of("new.txt")));
        assertEquals("new", new String(tool.readEntryBytes(archive, "renamed.txt", 32),
                StandardCharsets.UTF_8));
        assertEquals("keep", new String(tool.readEntryBytes(archive, "keep.txt", 32),
                StandardCharsets.UTF_8));
        assertEquals(2, tool.listEntries(archive).size());
    }

    @Test
    void missingLocalSignatureCannotDiscardCentralEntries() throws Exception {
        Path archive = zipWithEntries("keep.txt", "keep", "old.txt", "old");
        byte[] damaged = Files.readAllBytes(archive);
        damaged[0] = 0;
        Files.write(archive, damaged);
        assertMutationRejectedWithoutChange(archive);
    }

    @Test
    void mismatchedCentralNameCannotRewriteArchive() throws Exception {
        Path archive = zipWithEntry("old.txt", "original");
        byte[] damaged = Files.readAllBytes(archive);
        int central = centralHeaderOffset(damaged);
        // Central header fixed portion is 46 bytes, followed by entry name.
        damaged[central + 46] = (byte) 'x';
        Files.write(archive, damaged);
        assertMutationRejectedWithoutChange(archive);
    }

    @Test
    void mismatchedCentralCrcCannotRewriteArchive() throws Exception {
        Path archive = zipWithEntry("old.txt", "original");
        byte[] damaged = Files.readAllBytes(archive);
        int central = centralHeaderOffset(damaged);
        // CRC32 starts at byte 16 of the central file header.
        damaged[central + 16] ^= 1;
        Files.write(archive, damaged);
        assertMutationRejectedWithoutChange(archive);
    }

    @Test
    void normalizedDuplicateCannotRewriteArchive() throws Exception {
        Path archive = zipWithEntries("folder/old.txt", "one", "folder\\old.txt", "two");
        assertMutationRejectedWithoutChange(archive);
    }

    @Test
    void emptyZipRemainsValidMutationInput() throws Exception {
        Path archive = zipWithEntries();
        Path source = temp.resolve("new.txt");
        Files.writeString(source, "new");
        JavaZipTool tool = limitedTool(10, 32, 64);
        assertEquals(1, tool.addToZip(archive, List.of(source), false));
        assertEquals(1, tool.listEntries(archive).size());
    }

    @Test
    void stagedMutationExceedingBudgetPreservesOriginal() throws Exception {
        Path archive = zipWithEntry("keep.txt", "keep");
        Path source = temp.resolve("new.txt");
        Files.writeString(source, "123456789");
        byte[] original = Files.readAllBytes(archive);
        assertThrows(IOException.class, () -> limitedTool(10, 8, 16)
                .addToZip(archive, List.of(source), false));
        assertArrayEquals(original, Files.readAllBytes(archive));
    }

    private void assertMutationRejectedWithoutChange(Path archive) throws Exception {
        Path source = temp.resolve("replacement.txt");
        Files.writeString(source, "new");
        JavaZipTool tool = limitedTool(10, 32, 64);
        byte[] original = Files.readAllBytes(archive);
        assertThrows(IOException.class, () -> tool.addToZip(archive, List.of(source), false));
        assertThrows(IOException.class, () -> tool.deleteEntries(archive, List.of("old.txt")));
        assertThrows(IOException.class, () -> tool.renameEntry(archive, "old.txt", "renamed.txt"));
        assertThrows(IOException.class, () -> tool.replaceEntryFromFile(archive, "old.txt", source));
        assertArrayEquals(original, Files.readAllBytes(archive));
    }

    private int centralHeaderOffset(byte[] bytes) {
        for (int i = 0; i <= bytes.length - 46; i++) {
            if (bytes[i] == 0x50 && bytes[i + 1] == 0x4b
                    && bytes[i + 2] == 0x01 && bytes[i + 3] == 0x02) {
                return i;
            }
        }
        throw new AssertionError("Central header missing from fixture");
    }

    private JavaZipTool limitedTool(int entries, long entryBytes, long totalBytes) {
        return new JavaZipTool(new SafeExtractTool(),
                new ArchiveExtractionLimits(entries, entryBytes, totalBytes));
    }

    private Path zipWithEntries(String... namesAndContents) throws IOException {
        Path archive = Files.createTempFile(temp, "unizip-security-", ".zip");
        try (ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(archive))) {
            for (int index = 0; index < namesAndContents.length; index += 2) {
                output.putNextEntry(new ZipEntry(namesAndContents[index]));
                output.write(namesAndContents[index + 1].getBytes(StandardCharsets.UTF_8));
                output.closeEntry();
            }
        }
        return archive;
    }

    private Path zipWithEntry(String name, String content) throws IOException {
        Path archive = Files.createTempFile(temp, "unizip-security-", ".zip");
        try (ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(archive))) {
            output.putNextEntry(new ZipEntry(name));
            output.write(content.getBytes(StandardCharsets.UTF_8));
            output.closeEntry();
        }
        return archive;
    }
}
