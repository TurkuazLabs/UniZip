/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/main/java/com/unizip/desktop/services/ExplorerShellCommandService.java
Amac: Explorer komutlarini mevcut servislerle yonetmek
Modul - Java
Version: 0.3.1
Aciklama: Tekli secim, normal dosya, ZIP formati ve guvenli cikarma hedefi
Bagimli Oldugu Katman: Service | Tool | Model
*/
package com.unizip.desktop.services;

import com.unizip.desktop.models.ArchiveOperationResult;
import com.unizip.desktop.models.ExtractOverwriteMode;
import com.unizip.desktop.tools.ChecksumTool;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.zip.ZipFile;

public final class ExplorerShellCommandService {
    private static final Set<String> COMMANDS = Set.of(
            "--extract-here", "--extract-to-folder", "--test",
            "--hash-sha256", "--hash-sha512", "--hash-crc32", "--verify-checksum", "--add-to-archive");
    private final ArchiveService archiveService;
    private final ChecksumTool checksumTool;

    public ExplorerShellCommandService(ArchiveService archiveService, ChecksumTool checksumTool) {
        this.archiveService = Objects.requireNonNull(archiveService, "archiveService");
        this.checksumTool = Objects.requireNonNull(checksumTool, "checksumTool");
    }

    public static boolean supports(String command) {
        return command != null && COMMANDS.contains(command.trim().toLowerCase(Locale.ROOT));
    }

    public ArchiveOperationResult execute(String[] args) throws Exception {
        if (args == null || args.length != 2 || !supports(args[0])
                || args[1] == null || args[1].isBlank()) {
            throw new IllegalArgumentException("Explorer islemi tek bir gecerli dosya veya klasor bekliyor");
        }
        String command = args[0].trim().toLowerCase(Locale.ROOT);
        Path inputPath = Path.of(args[1]).toAbsolutePath().normalize();
        validateInput(command, inputPath);
        return switch (command) {
            case "--extract-here" -> archiveService.extractZip(
                    inputPath, shellOutputDirectory(inputPath), false,
                    List.of(), ExtractOverwriteMode.RENAME);
            case "--extract-to-folder" -> archiveService.extractZip(
                    inputPath, safeExtractFolder(inputPath), false,
                    List.of(), ExtractOverwriteMode.RENAME);
            case "--test" -> archiveService.testZip(inputPath);
            case "--hash-sha256" -> new ArchiveOperationResult(
                    true, "SHA-256 dosyasi olusturuldu: "
                    + checksumTool.writeSha256Sidecar(inputPath), 1);
            case "--hash-sha512" -> new ArchiveOperationResult(
                    true, "SHA-512 dosyasi olusturuldu: "
                    + checksumTool.writeSha512Sidecar(inputPath), 1);
            case "--hash-crc32" -> new ArchiveOperationResult(
                    true, "CRC-32 dosyasi olusturuldu: "
                    + checksumTool.writeCrc32Sidecar(inputPath), 1);
            case "--verify-checksum" -> {
                ChecksumTool.ChecksumVerificationResult verified = checksumTool.verifySidecar(inputPath);
                yield new ArchiveOperationResult(verified.matches(),
                        verified.algorithm() + (verified.matches()
                                ? " eslesti: " : " UYUSMUYOR: ") + verified.file(), 1);
            }
            case "--add-to-archive" -> archiveService.createZipNew(
                    inputPath, uniqueArchivePath(inputPath));
            default -> throw new IllegalArgumentException("Desteklenmeyen Explorer islemi");
        };
    }

    static void validateInput(String command, Path inputPath) throws IOException {
        if (Files.isSymbolicLink(inputPath)
                || (!Files.isRegularFile(inputPath, LinkOption.NOFOLLOW_LINKS)
                && !Files.isDirectory(inputPath, LinkOption.NOFOLLOW_LINKS))) {
            throw new IOException("Secili kaynak normal dosya veya klasor olmali");
        }
        if ("--add-to-archive".equals(command)) {
            return;
        }
        if (!Files.isRegularFile(inputPath, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Explorer islemi normal dosya bekliyor");
        }
        if (Set.of("--extract-here", "--extract-to-folder", "--test").contains(command)) {
            if (!inputPath.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip")) {
                throw new IOException("Explorer arsiv islemi yalniz ZIP destekler");
            }
            // A streaming ZIP reader may accept arbitrary bytes as an empty archive.
            try (ZipFile ignored = new ZipFile(inputPath.toFile())) {
                // Validate the central directory before invoking the existing engine.
            }
        }
    }

    static Path safeExtractFolder(Path archivePath) throws IOException {
        Path parent = archivePath.toAbsolutePath().normalize().getParent();
        if (parent == null || archivePath.getFileName() == null) {
            throw new IOException("ZIP hedef klasoru bulunamadi");
        }
        String name = stripExtension(archivePath.getFileName().toString());
        Path target = parent.resolve(name).normalize();
        if (target.equals(parent) || !target.getParent().equals(parent)
                || Files.isSymbolicLink(target)
                || (Files.exists(target, LinkOption.NOFOLLOW_LINKS)
                    && !Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS))) {
            throw new IOException("ZIP cikarma klasoru guvenli degil");
        }
        return target;
    }

    private static Path shellOutputDirectory(Path archivePath) {
        Path parent = archivePath.getParent();
        return parent == null ? Path.of(System.getProperty("user.dir", ".")) : parent;
    }

    static Path uniqueArchivePath(Path inputPath) throws java.io.IOException {
        Path parent = inputPath.toAbsolutePath().normalize().getParent();
        if (parent == null) {
            throw new java.io.IOException("Arsiv hedef klasoru bulunamadi");
        }
        String name = inputPath.getFileName() == null
                ? "archive" : inputPath.getFileName().toString();
        // For directories, retain the complete folder name including dots.
        String baseName = Files.isDirectory(inputPath) ? name : stripExtension(name);
        Path candidate = parent.resolve(baseName + ".zip");
        for (int index = 2; Files.exists(candidate, LinkOption.NOFOLLOW_LINKS); index++) {
            if (index > 10000) {
                throw new java.io.IOException("ZIP hedefi icin bos dosya adi bulunamadi");
            }
            candidate = parent.resolve(baseName + " (" + index + ").zip");
        }
        return candidate;
    }

    private static String stripExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot <= 0 ? name : name.substring(0, dot);
    }
}
