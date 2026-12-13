/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/main/java/com/unizip/desktop/tools/JavaZipTool.java
Amac: ZIP motoru listeleme, okuma, cikarma ve yazma
Modul - Java
Version: 0.3.1
Aciklama: Bounded ZIP reads, local/central tutarliligi ve atomik arsiv yazma
Bagimli Oldugu Katman: Tool
*/
package com.unizip.desktop.tools;

import com.unizip.desktop.config.ArchiveExtractionLimits;
import com.unizip.desktop.models.ArchiveEntryModel;
import com.unizip.desktop.models.ArchiveTestResultModel;
import com.unizip.desktop.models.ExtractOverwriteMode;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.HashSet;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

public final class JavaZipTool {
    private final SafeExtractTool safeExtractTool;
    private final ArchiveExtractionLimits extractionLimits;

    public JavaZipTool(SafeExtractTool safeExtractTool) {
        this(safeExtractTool, ArchiveExtractionLimits.defaults());
    }

    public JavaZipTool(SafeExtractTool safeExtractTool, ArchiveExtractionLimits extractionLimits) {
        this.safeExtractTool = java.util.Objects.requireNonNull(safeExtractTool, "safeExtractTool");
        this.extractionLimits = java.util.Objects.requireNonNull(extractionLimits, "extractionLimits");
    }

    public List<ArchiveEntryModel> listEntries(Path zipFile) throws IOException {
        List<ArchiveEntryModel> entries = new ArrayList<>();
        ExtractionBudget budget = new ExtractionBudget(extractionLimits);
        try (ZipInputStream zipInputStream = new ZipInputStream(new BufferedInputStream(Files.newInputStream(zipFile)))) {
            ZipEntry entry;
            while ((entry = zipInputStream.getNextEntry()) != null) {
                budget.onEntry();
                entries.add(new ArchiveEntryModel(entry.getName(), entry.getSize(), entry.isDirectory()));
                budget.discard(zipInputStream);
                zipInputStream.closeEntry();
            }
        }
        return entries;
    }

    public byte[] readEntryBytes(Path zipFile, String entryName, int maxBytes) throws IOException {
        if (maxBytes < 0) {
            throw new IllegalArgumentException("Onizleme boyut limiti negatif olamaz");
        }
        ExtractionBudget budget = new ExtractionBudget(extractionLimits);
        try (ZipInputStream zipInputStream = new ZipInputStream(new BufferedInputStream(Files.newInputStream(zipFile)))) {
            ZipEntry entry;
            while ((entry = zipInputStream.getNextEntry()) != null) {
                budget.onEntry();
                if (!entry.getName().equals(entryName)) {
                    budget.discard(zipInputStream);
                    zipInputStream.closeEntry();
                    continue;
                }
                if (entry.isDirectory()) {
                    budget.discard(zipInputStream);
                    return new byte[0];
                }
                ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
                budget.copy(zipInputStream, outputStream, maxBytes);
                zipInputStream.closeEntry();
                return outputStream.toByteArray();
            }
        }
        throw new IOException("ZIP girdisi bulunamadi: " + entryName);
    }

    public ArchiveTestResultModel testZip(Path zipFile) throws IOException {
        int totalEntries = 0;
        int fileEntries = 0;
        int directoryEntries = 0;
        long testedBytes = 0L;
        List<String> warnings = new ArrayList<>();
        Set<String> seenEntryNames = new HashSet<>();

        Path safetyRoot = Files.createTempDirectory("unizip-test-safe-root-");
        ExtractionBudget budget = new ExtractionBudget(extractionLimits);
        try (ZipInputStream zipInputStream = new ZipInputStream(new BufferedInputStream(Files.newInputStream(zipFile)))) {
            ZipEntry entry;
            while ((entry = zipInputStream.getNextEntry()) != null) {
                budget.onEntry();
                totalEntries++;
                String entryName = normalizeEntryName(entry.getName());
                if (entryName.isBlank()) {
                    warnings.add("Bos isimli ZIP girdisi bulundu");
                }
                if (!seenEntryNames.add(entryName)) {
                    warnings.add("Ayni isimli tekrar eden girdi: " + entryName);
                }
                try {
                    safeExtractTool.resolveSafeTarget(safetyRoot, entryName);
                } catch (IOException exception) {
                    warnings.add(exception.getMessage());
                }

                if (entry.isDirectory()) {
                    directoryEntries++;
                    budget.discard(zipInputStream);
                    zipInputStream.closeEntry();
                    continue;
                }

                fileEntries++;
                long entryBytes = budget.discard(zipInputStream);
                testedBytes += entryBytes;
                if (entry.getSize() >= 0 && entry.getSize() != entryBytes) {
                    warnings.add("Boyut uyusmazligi: " + entryName + " beklenen=" + entry.getSize() + " okunan=" + entryBytes);
                }
                zipInputStream.closeEntry();
            }
        } finally {
            try {
                Files.deleteIfExists(safetyRoot);
            } catch (IOException exception) {
                warnings.add("Gecici test klasoru temizlenemedi: " + safetyRoot);
            }
        }

        return new ArchiveTestResultModel(totalEntries, fileEntries, directoryEntries, testedBytes, warnings);
    }

    public int extract(Path zipFile, Path outputDirectory) throws IOException {
        return extract(zipFile, outputDirectory, List.of(), ExtractOverwriteMode.OVERWRITE);
    }

    public int extract(Path zipFile, Path outputDirectory, List<String> selectedEntryNames, ExtractOverwriteMode overwriteMode) throws IOException {
        Set<String> selectedNames = normalizedSelection(selectedEntryNames);
        ExtractOverwriteMode mode = overwriteMode == null ? ExtractOverwriteMode.OVERWRITE : overwriteMode;
        int count = 0;
        ExtractionBudget budget = new ExtractionBudget(extractionLimits);
        try (ZipInputStream zipInputStream = new ZipInputStream(new BufferedInputStream(Files.newInputStream(zipFile)))) {
            ZipEntry entry;
            while ((entry = zipInputStream.getNextEntry()) != null) {
                budget.onEntry();
                String entryName = normalizeEntryName(entry.getName());
                if (!selectedNames.isEmpty() && !shouldDeleteEntry(entryName, selectedNames)) {
                    budget.discard(zipInputStream);
                    zipInputStream.closeEntry();
                    continue;
                }

                Path targetPath = safeExtractTool.resolveSafeTarget(outputDirectory, entryName);
                if (entry.isDirectory()) {
                    budget.discard(zipInputStream);
                    Files.createDirectories(targetPath);
                } else {
                    Path finalTargetPath = resolveExtractTarget(targetPath, mode);
                    if (finalTargetPath == null) {
                        budget.discard(zipInputStream);
                        zipInputStream.closeEntry();
                        continue;
                    }
                    Path parent = finalTargetPath.getParent();
                    if (parent != null) {
                        Files.createDirectories(parent);
                    }
                    writeExtractedEntry(zipInputStream, finalTargetPath, budget);
                    count++;
                }
                zipInputStream.closeEntry();
            }
        }
        return count;
    }

    private Path resolveExtractTarget(Path targetPath, ExtractOverwriteMode overwriteMode) throws IOException {
        if (!Files.exists(targetPath)) {
            return targetPath;
        }
        if (overwriteMode == ExtractOverwriteMode.SKIP) {
            return null;
        }
        if (overwriteMode == ExtractOverwriteMode.RENAME) {
            return uniqueExtractTarget(targetPath);
        }
        return targetPath;
    }

    private Path uniqueExtractTarget(Path targetPath) throws IOException {
        Path parent = targetPath.getParent();
        if (parent == null) {
            parent = Path.of(".");
        }
        String fileName = targetPath.getFileName() == null ? "file" : targetPath.getFileName().toString();
        int dotIndex = fileName.lastIndexOf('.');
        String baseName = dotIndex > 0 ? fileName.substring(0, dotIndex) : fileName;
        String extension = dotIndex > 0 ? fileName.substring(dotIndex) : "";
        int index = 1;
        Path candidate;
        do {
            candidate = parent.resolve(baseName + " (" + index + ")" + extension);
            index++;
        } while (Files.exists(candidate));
        return candidate;
    }

    private Set<String> normalizedSelection(List<String> selectedEntryNames) {
        Set<String> selectedNames = new HashSet<>();
        if (selectedEntryNames == null) {
            return selectedNames;
        }
        for (String entryName : selectedEntryNames) {
            if (entryName == null || entryName.isBlank() || entryName.equals("..")) {
                continue;
            }
            String normalizedName = normalizeEntryName(entryName);
            selectedNames.add(normalizedName);
            if (!normalizedName.endsWith("/")) {
                selectedNames.add(normalizedName + "/");
            }
        }
        return selectedNames;
    }

    public List<String> findAddConflicts(Path zipFile, List<Path> inputPaths) throws IOException {
        Set<String> requestedNames = requestedRootEntryNames(inputPaths);
        if (requestedNames.isEmpty()) {
            return List.of();
        }

        Set<String> conflicts = new HashSet<>();
        ExtractionBudget budget = new ExtractionBudget(extractionLimits);
        try (ZipInputStream zipInputStream = new ZipInputStream(new BufferedInputStream(Files.newInputStream(zipFile)))) {
            ZipEntry entry;
            while ((entry = zipInputStream.getNextEntry()) != null) {
                budget.onEntry();
                String entryName = normalizeEntryName(entry.getName());
                for (String requestedName : requestedNames) {
                    if (entryName.equals(requestedName) || entryName.startsWith(requestedName + "/")) {
                        conflicts.add(requestedName);
                    }
                }
                budget.discard(zipInputStream);
                zipInputStream.closeEntry();
            }
        }
        return conflicts.stream().sorted().toList();
    }

    public int addToZip(Path zipFile, List<Path> inputPaths, boolean overwriteExisting) throws IOException {
        if (inputPaths == null || inputPaths.isEmpty()) {
            return 0;
        }

        validateMutableArchive(zipFile);
        for (Path inputPath : inputPaths) {
            validateAddSource(zipFile, inputPath);
        }
        Path parentDirectory = zipFile.getParent();
        if (parentDirectory == null) {
            parentDirectory = Path.of(".");
        }
        Path temporaryZip = Files.createTempFile(parentDirectory, "unizip-add-", ".zip");
        Set<String> usedEntryNames = new HashSet<>();
        Set<String> requestedRootNames = requestedRootEntryNames(inputPaths);
        int addedCount = 0;

        try {
            try (
                    ZipInputStream zipInputStream = new ZipInputStream(new BufferedInputStream(Files.newInputStream(zipFile)));
                    ZipOutputStream zipOutputStream = new ZipOutputStream(new BufferedOutputStream(Files.newOutputStream(temporaryZip)))
            ) {
                copyExistingEntries(zipInputStream, zipOutputStream, usedEntryNames, requestedRootNames, overwriteExisting);

                for (Path inputPath : inputPaths) {
                    validateAddSource(zipFile, inputPath);
                    if (Files.isDirectory(inputPath)) {
                        int directoryCount = addDirectoryWithUniqueNames(zipOutputStream, inputPath,
                                inputPath.getFileName(), usedEntryNames, overwriteExisting);
                        if (overwriteExisting && directoryCount == 0) {
                            throw new IOException("Bos klasor mevcut ZIP girdilerinin uzerine yazilamaz");
                        }
                        addedCount += directoryCount;
                    } else if (Files.isRegularFile(inputPath)) {
                        addFileWithRequestedName(zipOutputStream, inputPath, inputPath.getFileName(), usedEntryNames, overwriteExisting);
                        addedCount++;
                    }
                }
            }

            if (addedCount > 0) {
                commitArchiveMutation(temporaryZip, zipFile);
            }
            return addedCount;
        } finally {
            Files.deleteIfExists(temporaryZip);
        }
    }

    private void copyExistingEntries(
            ZipInputStream zipInputStream,
            ZipOutputStream zipOutputStream,
            Set<String> usedEntryNames,
            Set<String> requestedRootNames,
            boolean overwriteExisting
    ) throws IOException {
        ZipEntry entry;
        ExtractionBudget budget = new ExtractionBudget(extractionLimits);
        Set<String> seen = new HashSet<>();

        while ((entry = zipInputStream.getNextEntry()) != null) {
            budget.onEntry();
            String entryName = normalizeEntryName(entry.getName());
            safeExtractTool.resolveSafeTarget(Path.of(".").toAbsolutePath().normalize(), entryName);

            if (!seen.add(entryName)) {
                throw new IOException("Tekrar eden ZIP girdisi: " + entryName);
            }

            if (overwriteExisting && conflictsWithRequestedRoot(entryName, requestedRootNames)) {
                budget.discard(zipInputStream);
                zipInputStream.closeEntry();
                continue;
            }

            ZipEntry copiedEntry = new ZipEntry(entryName);
            copiedEntry.setTime(entry.getTime());
            zipOutputStream.putNextEntry(copiedEntry);

            budget.copy(zipInputStream, zipOutputStream);

            zipOutputStream.closeEntry();
            zipInputStream.closeEntry();
            usedEntryNames.add(entryName);
        }
    }

    private int addDirectoryWithUniqueNames(
            ZipOutputStream zipOutputStream,
            Path sourceDirectory,
            Path zipRoot,
            Set<String> usedEntryNames,
            boolean overwriteExisting
    ) throws IOException {
        int[] count = {0};
        try (var stream = Files.walk(sourceDirectory)) {
            stream.forEach(path -> {
                try {
                    if (Files.isSymbolicLink(path)) {
                        throw new IOException("ZIP eklenecek kaynak sembolik baglanti: " + path);
                    }
                    if (!Files.isRegularFile(path)) {
                        return;
                    }
                    Path relative = sourceDirectory.relativize(path);
                    Path entryName = zipRoot.resolve(relative);
                    addFileWithRequestedName(zipOutputStream, path, entryName, usedEntryNames, overwriteExisting);
                    count[0]++;
                } catch (IOException exception) {
                    throw new IllegalStateException(exception);
                }
            });
        } catch (IllegalStateException exception) {
            if (exception.getCause() instanceof IOException ioException) {
                throw ioException;
            }
            throw exception;
        }
        return count[0];
    }

    private void addFileWithRequestedName(
            ZipOutputStream zipOutputStream,
            Path sourceFile,
            Path requestedEntryName,
            Set<String> usedEntryNames,
            boolean overwriteExisting
    ) throws IOException {
        String normalizedName = normalizeEntryName(requestedEntryName.toString());
        String finalName = overwriteExisting ? normalizedName : uniqueEntryName(normalizedName, usedEntryNames);
        ZipEntry zipEntry = new ZipEntry(finalName);
        zipOutputStream.putNextEntry(zipEntry);

        try (InputStream inputStream = new BufferedInputStream(Files.newInputStream(sourceFile))) {
            inputStream.transferTo(zipOutputStream);
        }

        zipOutputStream.closeEntry();
        usedEntryNames.add(finalName);
    }

    private Set<String> requestedRootEntryNames(List<Path> inputPaths) {
        Set<String> requestedNames = new HashSet<>();
        if (inputPaths == null) {
            return requestedNames;
        }
        for (Path inputPath : inputPaths) {
            if (inputPath == null || inputPath.getFileName() == null) {
                continue;
            }
            requestedNames.add(normalizeEntryName(inputPath.getFileName().toString()));
        }
        return requestedNames;
    }

    private boolean conflictsWithRequestedRoot(String entryName, Set<String> requestedRootNames) {
        for (String requestedRootName : requestedRootNames) {
            if (entryName.equals(requestedRootName) || entryName.startsWith(requestedRootName + "/")) {
                return true;
            }
        }
        return false;
    }

    private String normalizeEntryName(String entryName) {
        return entryName.replace('\\', '/');
    }

    private String uniqueEntryName(String requestedName, Set<String> usedEntryNames) {
        if (!usedEntryNames.contains(requestedName)) {
            return requestedName;
        }

        int slashIndex = requestedName.lastIndexOf('/');
        String directory = slashIndex >= 0 ? requestedName.substring(0, slashIndex + 1) : "";
        String fileName = slashIndex >= 0 ? requestedName.substring(slashIndex + 1) : requestedName;

        int dotIndex = fileName.lastIndexOf('.');
        String baseName = dotIndex > 0 ? fileName.substring(0, dotIndex) : fileName;
        String extension = dotIndex > 0 ? fileName.substring(dotIndex) : "";

        int copyIndex = 1;
        String candidate;
        do {
            candidate = directory + baseName + " (" + copyIndex + ")" + extension;
            copyIndex++;
        } while (usedEntryNames.contains(candidate));

        return candidate;
    }

    public int exportEntriesToDirectory(Path zipFile, List<String> entryNames, Path outputDirectory) throws IOException {
        if (entryNames == null || entryNames.isEmpty()) {
            return 0;
        }

        Set<String> normalizedExportNames = new HashSet<>();
        for (String entryName : entryNames) {
            if (entryName == null || entryName.isBlank()) {
                continue;
            }
            String normalizedName = normalizeEntryName(entryName);
            normalizedExportNames.add(normalizedName);
            if (!normalizedName.endsWith("/")) {
                normalizedExportNames.add(normalizedName + "/");
            }
        }

        int exportedCount = 0;
        ExtractionBudget budget = new ExtractionBudget(extractionLimits);
        try (ZipInputStream zipInputStream = new ZipInputStream(new BufferedInputStream(Files.newInputStream(zipFile)))) {
            ZipEntry entry;
            while ((entry = zipInputStream.getNextEntry()) != null) {
                budget.onEntry();
                String entryName = normalizeEntryName(entry.getName());
                if (!shouldDeleteEntry(entryName, normalizedExportNames)) {
                    budget.discard(zipInputStream);
                    zipInputStream.closeEntry();
                    continue;
                }

                Path targetPath = safeExtractTool.resolveSafeTarget(outputDirectory, entryName);
                if (entry.isDirectory()) {
                    budget.discard(zipInputStream);
                    Files.createDirectories(targetPath);
                } else {
                    Path parent = targetPath.getParent();
                    if (parent != null) {
                        Files.createDirectories(parent);
                    }
                    writeExtractedEntry(zipInputStream, targetPath, budget);
                    exportedCount++;
                }
                zipInputStream.closeEntry();
            }
        }
        return exportedCount;
    }

    public void exportSingleEntryToFile(Path zipFile, String entryName, Path outputFile) throws IOException {
        String normalizedTargetName = normalizeEntryName(entryName);
        safeExtractTool.resolveSafeTarget(Path.of(".").toAbsolutePath().normalize(), normalizedTargetName);

        ExtractionBudget budget = new ExtractionBudget(extractionLimits);
        try (ZipInputStream zipInputStream = new ZipInputStream(new BufferedInputStream(Files.newInputStream(zipFile)))) {
            ZipEntry entry;
            while ((entry = zipInputStream.getNextEntry()) != null) {
                budget.onEntry();
                String currentName = normalizeEntryName(entry.getName());
                if (!currentName.equals(normalizedTargetName)) {
                    budget.discard(zipInputStream);
                    zipInputStream.closeEntry();
                    continue;
                }
                if (entry.isDirectory()) {
                    throw new IOException("Klasor harici editor ile acilamaz: " + entryName);
                }

                Path parent = outputFile.getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }
                writeExtractedEntry(zipInputStream, outputFile, budget);
                zipInputStream.closeEntry();
                return;
            }
        }
        throw new IOException("ZIP girdisi bulunamadi: " + entryName);
    }

    public int replaceEntryFromFile(Path zipFile, String entryName, Path sourceFile) throws IOException {
        String normalizedTargetName = normalizeEntryName(entryName);
        safeExtractTool.resolveSafeTarget(Path.of(".").toAbsolutePath().normalize(), normalizedTargetName);

        validateMutableArchive(zipFile);
        Path parentDirectory = zipFile.getParent();
        if (parentDirectory == null) {
            parentDirectory = Path.of(".");
        }
        Path temporaryZip = Files.createTempFile(parentDirectory, "unizip-edit-", ".zip");
        int replacedCount = 0;

        try {
            try (
                    ZipInputStream zipInputStream = new ZipInputStream(new BufferedInputStream(Files.newInputStream(zipFile)));
                    ZipOutputStream zipOutputStream = new ZipOutputStream(new BufferedOutputStream(Files.newOutputStream(temporaryZip)))
            ) {
                ZipEntry entry;
                ExtractionBudget budget = new ExtractionBudget(extractionLimits);
                while ((entry = zipInputStream.getNextEntry()) != null) {
                    budget.onEntry();
                    String currentName = normalizeEntryName(entry.getName());
                    safeExtractTool.resolveSafeTarget(Path.of(".").toAbsolutePath().normalize(), currentName);

                    if (currentName.equals(normalizedTargetName)) {
                        budget.discard(zipInputStream);
                        ZipEntry updatedEntry = new ZipEntry(normalizedTargetName);
                        updatedEntry.setTime(System.currentTimeMillis());
                        zipOutputStream.putNextEntry(updatedEntry);
                        try (InputStream inputStream = new BufferedInputStream(Files.newInputStream(sourceFile))) {
                            inputStream.transferTo(zipOutputStream);
                        }
                        zipOutputStream.closeEntry();
                        zipInputStream.closeEntry();
                        replacedCount++;
                        continue;
                    }

                    ZipEntry copiedEntry = new ZipEntry(currentName);
                    copiedEntry.setTime(entry.getTime());
                    zipOutputStream.putNextEntry(copiedEntry);

                    budget.copy(zipInputStream, zipOutputStream);

                    zipOutputStream.closeEntry();
                    zipInputStream.closeEntry();
                }
            }

            if (replacedCount == 0) {
                throw new IOException("Guncellenecek ZIP girdisi bulunamadi: " + entryName);
            }

            commitArchiveMutation(temporaryZip, zipFile);
            return replacedCount;
        } finally {
            Files.deleteIfExists(temporaryZip);
        }
    }


    public int renameEntry(Path zipFile, String oldEntryName, String newEntryName) throws IOException {
        String normalizedOldName = normalizeEntryName(oldEntryName);
        String normalizedNewName = normalizeEntryName(newEntryName);
        safeExtractTool.resolveSafeTarget(Path.of(".").toAbsolutePath().normalize(), normalizedOldName);
        safeExtractTool.resolveSafeTarget(Path.of(".").toAbsolutePath().normalize(), normalizedNewName);

        if (normalizedOldName.equals(normalizedNewName)) {
            return 0;
        }
        validateMutableArchive(zipFile);
        if (entryExists(zipFile, normalizedNewName)) {
            throw new IOException("Hedef isim ZIP icinde zaten var: " + normalizedNewName);
        }

        Path parentDirectory = zipFile.getParent();
        if (parentDirectory == null) {
            parentDirectory = Path.of(".");
        }
        Path temporaryZip = Files.createTempFile(parentDirectory, "unizip-rename-", ".zip");
        int renamedCount = 0;

        try {
            try (
                    ZipInputStream zipInputStream = new ZipInputStream(new BufferedInputStream(Files.newInputStream(zipFile)));
                    ZipOutputStream zipOutputStream = new ZipOutputStream(new BufferedOutputStream(Files.newOutputStream(temporaryZip)))
            ) {
                ZipEntry entry;
                ExtractionBudget budget = new ExtractionBudget(extractionLimits);
                while ((entry = zipInputStream.getNextEntry()) != null) {
                    budget.onEntry();
                    String currentName = normalizeEntryName(entry.getName());
                    safeExtractTool.resolveSafeTarget(Path.of(".").toAbsolutePath().normalize(), currentName);

                    String outputName = renameEntryName(currentName, normalizedOldName, normalizedNewName);
                    ZipEntry copiedEntry = new ZipEntry(outputName);
                    copiedEntry.setTime(entry.getTime());
                    zipOutputStream.putNextEntry(copiedEntry);

                    budget.copy(zipInputStream, zipOutputStream);

                    zipOutputStream.closeEntry();
                    zipInputStream.closeEntry();
                    if (!outputName.equals(currentName)) {
                        renamedCount++;
                    }
                }
            }

            if (renamedCount == 0) {
                throw new IOException("Yeniden adlandirilacak ZIP girdisi bulunamadi: " + oldEntryName);
            }

            commitArchiveMutation(temporaryZip, zipFile);
            return renamedCount;
        } finally {
            Files.deleteIfExists(temporaryZip);
        }
    }

    private boolean entryExists(Path zipFile, String targetEntryName) throws IOException {
        String normalizedTarget = normalizeEntryName(targetEntryName);
        String normalizedTargetFolder = normalizedTarget.endsWith("/") ? normalizedTarget : normalizedTarget + "/";
        ExtractionBudget budget = new ExtractionBudget(extractionLimits);
        try (ZipInputStream zipInputStream = new ZipInputStream(new BufferedInputStream(Files.newInputStream(zipFile)))) {
            ZipEntry entry;
            while ((entry = zipInputStream.getNextEntry()) != null) {
                budget.onEntry();
                String currentName = normalizeEntryName(entry.getName());
                budget.discard(zipInputStream);
                zipInputStream.closeEntry();
                if (currentName.equals(normalizedTarget)) {
                    return true;
                }
                if (targetEntryName.endsWith("/") && currentName.startsWith(normalizedTargetFolder)) {
                    return true;
                }
            }
        }
        return false;
    }

    private String renameEntryName(String currentName, String oldName, String newName) {
        if (currentName.equals(oldName)) {
            return newName;
        }
        String oldFolder = oldName.endsWith("/") ? oldName : oldName + "/";
        String newFolder = newName.endsWith("/") ? newName : newName + "/";
        if (currentName.startsWith(oldFolder)) {
            return newFolder + currentName.substring(oldFolder.length());
        }
        return currentName;
    }

    public int deleteEntries(Path zipFile, List<String> entryNames) throws IOException {
        if (entryNames == null || entryNames.isEmpty()) {
            return 0;
        }

        Set<String> normalizedDeleteNames = new HashSet<>();
        for (String entryName : entryNames) {
            if (entryName == null || entryName.isBlank()) {
                continue;
            }
            String normalizedName = normalizeEntryName(entryName);
            normalizedDeleteNames.add(normalizedName);
            if (!normalizedName.endsWith("/")) {
                normalizedDeleteNames.add(normalizedName + "/");
            }
        }

        validateMutableArchive(zipFile);
        Path parentDirectory = zipFile.getParent();
        if (parentDirectory == null) {
            parentDirectory = Path.of(".");
        }
        Path temporaryZip = Files.createTempFile(parentDirectory, "unizip-delete-", ".zip");
        int deletedCount = 0;

        try {
            try (
                    ZipInputStream zipInputStream = new ZipInputStream(new BufferedInputStream(Files.newInputStream(zipFile)));
                    ZipOutputStream zipOutputStream = new ZipOutputStream(new BufferedOutputStream(Files.newOutputStream(temporaryZip)))
            ) {
                ZipEntry entry;
                ExtractionBudget budget = new ExtractionBudget(extractionLimits);
                while ((entry = zipInputStream.getNextEntry()) != null) {
                    budget.onEntry();
                    String entryName = normalizeEntryName(entry.getName());
                    safeExtractTool.resolveSafeTarget(Path.of(".").toAbsolutePath().normalize(), entryName);

                    if (shouldDeleteEntry(entryName, normalizedDeleteNames)) {
                        budget.discard(zipInputStream);
                        deletedCount++;
                        zipInputStream.closeEntry();
                        continue;
                    }

                    ZipEntry copiedEntry = new ZipEntry(entryName);
                    copiedEntry.setTime(entry.getTime());
                    zipOutputStream.putNextEntry(copiedEntry);

                    budget.copy(zipInputStream, zipOutputStream);

                    zipOutputStream.closeEntry();
                    zipInputStream.closeEntry();
                }
            }

            if (deletedCount > 0) {
                commitArchiveMutation(temporaryZip, zipFile);
            }
            return deletedCount;
        } finally {
            Files.deleteIfExists(temporaryZip);
        }
    }

    private void validateMutableArchive(Path archive) throws IOException {
        if (Files.isSymbolicLink(archive) || !Files.isRegularFile(archive)) {
            throw new IOException("ZIP degistirme hedefi normal dosya olmali");
        }
        // Mutations rewrite the local stream. Refuse to rewrite if the central
        // inventory disagrees, including a stream that silently stops early.
        Map<String, ZipEntry> remaining = new HashMap<>();
        Set<String> normalizedNames = new HashSet<>();
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            if (zip.size() > extractionLimits.maxEntries()) {
                throw new IOException("ZIP kayit sayisi guvenlik limitini asti");
            }
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry central = entries.nextElement();
                String normalized = normalizeEntryName(central.getName());
                // Directory markers and a file with the same path are ambiguous.
                String key = normalized.endsWith("/")
                        ? normalized.substring(0, normalized.length() - 1) : normalized;
                if (!normalizedNames.add(key)
                        || remaining.putIfAbsent(central.getName(), central) != null) {
                    throw new IOException("Belirsiz veya tekrar eden ZIP girdisi: " + normalized);
                }
            }
        }

        ExtractionBudget budget = new ExtractionBudget(extractionLimits);
        try (ZipInputStream input = new ZipInputStream(
                new BufferedInputStream(Files.newInputStream(archive)))) {
            ZipEntry local;
            while ((local = input.getNextEntry()) != null) {
                budget.onEntry();
                ZipEntry central = remaining.remove(local.getName());
                if (central == null || central.getMethod() != local.getMethod()) {
                    throw new IOException("ZIP yerel kayit ve merkez dizini uyusmuyor");
                }
                long bytes = budget.discard(input);
                input.closeEntry();
                // Data-descriptor entries only have final size and CRC after EOF.
                if (central.getSize() != bytes || central.getSize() != local.getSize()
                        || central.getCrc() != local.getCrc()
                        || central.getCompressedSize() != local.getCompressedSize()) {
                    throw new IOException("ZIP boyut veya CRC kayitlari uyusmuyor");
                }
            }
        }
        if (!remaining.isEmpty()) {
            throw new IOException("ZIP merkez dizininde okunamayan yerel kayit var");
        }
    }

    private void validateAddSource(Path archive, Path source) throws IOException {
        if (source == null || source.getFileName() == null || Files.isSymbolicLink(source)
                || (!Files.isRegularFile(source) && !Files.isDirectory(source))) {
            throw new IOException("ZIP eklenecek kaynak bulunamadi veya desteklenmiyor");
        }
        Path archiveReal = archive.toRealPath();
        Path sourceReal = source.toRealPath();
        if (Files.isSameFile(archiveReal, sourceReal)
                || (Files.isDirectory(sourceReal) && archiveReal.startsWith(sourceReal))) {
            throw new IOException("ZIP kendi kaynagina eklenemez");
        }
    }

    private void commitArchiveMutation(Path staged, Path archive) throws IOException {
        // Validate the finished local stream and central inventory before replacing the original.
        validateMutableArchive(staged);
        if (Files.isSymbolicLink(archive) || !Files.isRegularFile(archive)) {
            throw new IOException("ZIP degistirme hedefi artik normal dosya degil");
        }
        Files.move(staged, archive, StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING);
    }

    private boolean shouldDeleteEntry(String entryName, Set<String> normalizedDeleteNames) {
        for (String deleteName : normalizedDeleteNames) {
            if (entryName.equals(deleteName)) {
                return true;
            }
            if (deleteName.endsWith("/") && entryName.startsWith(deleteName)) {
                return true;
            }
        }
        return false;
    }

    public int createZip(Path inputPath, Path outputZip) throws IOException {
        return createZip(inputPath, outputZip, true);
    }

    public int createZipNew(Path inputPath, Path outputZip) throws IOException {
        return createZip(inputPath, outputZip, false);
    }

    private int createZip(Path inputPath, Path outputZip, boolean replaceExisting) throws IOException {
        if (Files.isSymbolicLink(inputPath)
                || (!Files.isRegularFile(inputPath) && !Files.isDirectory(inputPath))) {
            throw new IOException("ZIP kaynagi normal dosya veya klasor olmali");
        }
        Path source = inputPath.toRealPath();
        Path target = outputZip.toAbsolutePath().normalize();
        if (target.getParent() == null || inputPath.getFileName() == null) {
            throw new IOException("ZIP kaynak veya hedef dosya adi gecersiz");
        }
        Path sourceName = inputPath.getFileName();
        Path parent = target.getParent().toRealPath();
        target = parent.resolve(target.getFileName());
        if (!replaceExisting && Files.exists(target, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            throw new java.nio.file.FileAlreadyExistsException(target.toString());
        }

        // Staging inside the source tree would include the archive in itself.
        if (Files.isSymbolicLink(target)
                || (Files.exists(target) && Files.isSameFile(source, target))
                || (Files.isDirectory(source) && target.startsWith(source))) {
            throw new IOException("ZIP kaynak ve hedef yollari cakismamali");
        }

        Path staged = Files.createTempFile(parent, ".unizip-create-", ".part");
        try {
            int count;
            try (ZipOutputStream zipOutputStream = new ZipOutputStream(
                    new BufferedOutputStream(Files.newOutputStream(staged)))) {
                if (Files.isDirectory(source)) {
                    count = addDirectory(zipOutputStream, source, sourceName);
                } else {
                    addFile(zipOutputStream, source, sourceName);
                    count = 1;
                }
            }
            if (replaceExisting) {
                Files.move(staged, target, StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } else {
                // Preserve Explorer's existing no-replace move contract.
                // ATOMIC_MOVE alone does not guarantee no replacement.
                Files.move(staged, target);
            }
            return count;
        } finally {
            Files.deleteIfExists(staged);
        }
    }

    private int addDirectory(ZipOutputStream zipOutputStream, Path sourceDirectory, Path zipRoot) throws IOException {
        int[] count = {0};
        try (var stream = Files.walk(sourceDirectory)) {
            stream.forEach(path -> {
                try {
                    if (Files.isSymbolicLink(path)) {
                        throw new IOException("ZIP kaynaginda sembolik baglanti desteklenmiyor");
                    }
                    if (Files.isDirectory(path)) {
                        return;
                    }
                    if (!Files.isRegularFile(path)) {
                        throw new IOException("ZIP kaynaginda desteklenmeyen dosya tipi");
                    }
                    Path relative = sourceDirectory.relativize(path);
                    Path entryName = zipRoot.resolve(relative);
                    addFile(zipOutputStream, path, entryName);
                    count[0]++;
                } catch (IOException exception) {
                    throw new IllegalStateException(exception);
                }
            });
        } catch (IllegalStateException exception) {
            if (exception.getCause() instanceof IOException ioException) {
                throw ioException;
            }
            throw exception;
        }
        return count[0];
    }

    private void addFile(ZipOutputStream zipOutputStream, Path sourceFile, Path entryName) throws IOException {
        String normalizedName = entryName.toString().replace('\\', '/');
        ZipEntry zipEntry = new ZipEntry(normalizedName);
        zipOutputStream.putNextEntry(zipEntry);
        try (InputStream inputStream = new BufferedInputStream(Files.newInputStream(sourceFile))) {
            inputStream.transferTo(zipOutputStream);
        }
        zipOutputStream.closeEntry();
    }

    private void writeExtractedEntry(
            InputStream inputStream,
            Path target,
            ExtractionBudget budget
    ) throws IOException {
        Path parent = target.toAbsolutePath().normalize().getParent();
        if (parent == null) {
            throw new IOException("Cikarma hedefinin ust klasoru yok");
        }
        Files.createDirectories(parent);
        Path staged = Files.createTempFile(parent, ".unizip-extract-", ".part");
        try {
            try (OutputStream outputStream = new BufferedOutputStream(Files.newOutputStream(staged))) {
                budget.copy(inputStream, outputStream);
            }
            if (Files.isSymbolicLink(target)) {
                throw new IOException("Cikarma hedefi sembolik baglanti: " + target);
            }
            Files.move(staged, target, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(staged);
        }
    }

    private static final class ExtractionBudget {
        private final ArchiveExtractionLimits limits;
        private int entryCount;
        private long totalBytes;

        private ExtractionBudget(ArchiveExtractionLimits limits) {
            this.limits = limits;
        }

        private void onEntry() throws IOException {
            entryCount++;
            if (entryCount > limits.maxEntries()) {
                throw new IOException("ZIP kayit sayisi guvenlik limitini asti");
            }
        }

        private long discard(InputStream input) throws IOException {
            return copy(input, OutputStream.nullOutputStream(), limits.maxEntryBytes());
        }

        private void copy(InputStream input, OutputStream output) throws IOException {
            copy(input, output, limits.maxEntryBytes());
        }

        private long copy(InputStream input, OutputStream output, long entryLimit) throws IOException {
            long maxEntryBytes = Math.min(entryLimit, limits.maxEntryBytes());
            long entryBytes = 0;
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) != -1) {
                if (read == 0) {
                    continue;
                }
                if (entryBytes > maxEntryBytes - read
                        || totalBytes > limits.maxTotalBytes() - read) {
                    throw new IOException("ZIP acilan dosya boyutu guvenlik limitini asti");
                }
                entryBytes += read;
                totalBytes += read;
                output.write(buffer, 0, read);
            }
            return entryBytes;
        }
    }

}
