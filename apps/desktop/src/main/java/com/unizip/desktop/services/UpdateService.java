/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/main/java/com/unizip/desktop/services/UpdateService.java
Amac: Guncelleme kontrol ve indirme
Modul - Java
Version: 0.3.1
Aciklama: Paid update session guard, fresh kanal karari ve atomik commit
Bagimli Oldugu Katman: Service | Repo/Model | Tool
*/
package com.unizip.desktop.services;

import com.unizip.desktop.config.AppVersion;
import com.unizip.desktop.models.AppFeature;
import com.unizip.desktop.models.UpdateCheckResult;
import com.unizip.desktop.models.UpdateConfig;
import com.unizip.desktop.models.UpdateManifest;
import com.unizip.desktop.models.UpdateSource;
import com.unizip.desktop.repositories.UpdateConfigRepository;
import com.unizip.desktop.repositories.LicenseRepository;
import com.unizip.desktop.repositories.UpdateRepository;
import com.unizip.desktop.tools.ChecksumTool;
import com.unizip.desktop.tools.UpdateApiTool;
import com.unizip.desktop.tools.VersionTool;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.Objects;

public final class UpdateService {
    private final UpdateConfig config;
    private final UpdateRepository updateRepository;
    private final UpdateApiTool updateApiTool;
    private final VersionTool versionTool;
    private final ChecksumTool checksumTool;
    private final FeatureGateService featureGateService;
    private final UpdateSourcePolicyService updateSourcePolicyService;

    public UpdateService(
            UpdateConfigRepository configRepository,
            UpdateRepository updateRepository,
            UpdateApiTool updateApiTool,
            VersionTool versionTool,
            ChecksumTool checksumTool,
            FeatureGateService featureGateService,
            UpdateSourcePolicyService updateSourcePolicyService
    ) {
        this.config = Objects.requireNonNull(
                configRepository,
                "configRepository").load();
        this.updateRepository = Objects.requireNonNull(
                updateRepository,
                "updateRepository");
        this.updateApiTool = Objects.requireNonNull(
                updateApiTool,
                "updateApiTool");
        this.versionTool = Objects.requireNonNull(
                versionTool,
                "versionTool");
        this.checksumTool = Objects.requireNonNull(
                checksumTool,
                "checksumTool");
        this.featureGateService = Objects.requireNonNull(
                featureGateService,
                "featureGateService");
        this.updateSourcePolicyService = Objects.requireNonNull(
                updateSourcePolicyService,
                "updateSourcePolicyService");
    }

    public boolean shouldCheckOnStartup() {
        return config.enabled()
                && config.checkOnStartup()
                && featureGateService.isAllowed(AppFeature.AUTO_UPDATE);
    }

    public boolean autoDownloadEnabled() {
        return config.autoDownload();
    }

    public UpdateCheckResult checkForUpdates() throws Exception {
        featureGateService.require(AppFeature.AUTO_UPDATE);

        UpdateSource source = requireSource(updateSourcePolicyService, config);
        LicenseRepository.Snapshot paidSession = null;
        if (isPaidChannel(source.channel())) {
            paidSession = featureGateService.authorizePaidSession(AppFeature.PRIORITY_UPDATE_CHANNEL);
            if (paidSession == null) {
                source = config.sourceFor(UpdateConfig.DEFAULT_CHANNEL);
            }
        }

        UpdateManifest manifest =
                updateApiTool.fetchManifest(source.manifestUrl());

        if (paidSession != null && !featureGateService.isSessionCurrent(paidSession)) {
            throw new IllegalStateException("Lisans oturumu değişti. Güncellemeleri yeniden kontrol edin.");
        }

        if (!source.channel().equalsIgnoreCase(manifest.channel())) {
            updateRepository.saveCheck(Instant.now(), "");
            return UpdateCheckResult.current(
                    AppVersion.CURRENT,
                    manifest);
        }

        boolean available =
                versionTool.compare(
                        manifest.version(),
                        AppVersion.CURRENT) > 0;

        updateRepository.saveCheck(
                Instant.now(),
                available ? manifest.version() : "");

        return available
                ? UpdateCheckResult.available(
                        AppVersion.CURRENT,
                        manifest)
                : UpdateCheckResult.current(
                        AppVersion.CURRENT,
                        manifest);
    }

    private static UpdateSource requireSource(UpdateSourcePolicyService policy, UpdateConfig config) {
        UpdateSource source = policy.resolve(config);
        if (source == null) {
            throw new IllegalStateException("Güncelleme kaynağı bulunamadı");
        }
        return source;
    }

    // A manifest offered earlier is not a continuing paid entitlement.
    // Resolve again on the download worker before any package network or disk I/O.
    static void requireDownloadChannel(UpdateSourcePolicyService policy,
                                       UpdateConfig config,
                                       UpdateManifest manifest) {
        UpdateSource current = requireSource(policy, config);
        if (!current.channel().equalsIgnoreCase(manifest.channel())) {
            throw new IllegalStateException(
                    "Güncelleme kanalına erişim değişti. Güncellemeleri yeniden kontrol edin.");
        }
    }

    private static boolean isPaidChannel(String channel) {
        return CommunityUpdateSourcePolicyService.RESERVED_PAID_CHANNEL.equalsIgnoreCase(channel);
    }

    public Path download(UpdateManifest manifest) throws Exception {
        if (manifest == null) {
            throw new IllegalArgumentException(
                    "Guncelleme manifesti bulunamadi");
        }

        manifest.validate();
        featureGateService.require(AppFeature.AUTO_UPDATE);
        LicenseRepository.Snapshot paidSession = null;
        if (isPaidChannel(manifest.channel())) {
            paidSession = featureGateService.authorizePaidSession(AppFeature.PRIORITY_UPDATE_CHANNEL);
            if (paidSession == null) throw new IllegalStateException("Pro güncelleme yetkisi bulunamadı");
        }
        requireDownloadChannel(updateSourcePolicyService, config, manifest);
        if (paidSession != null && !featureGateService.isSessionCurrent(paidSession)) {
            throw new IllegalStateException("Lisans oturumu değişti");
        }
        Path directory = updateRepository.downloadsDirectory().toAbsolutePath().normalize();
        String fileName = manifest.fileName();
        Path target = directory.resolve(fileName).normalize();
        if (!directory.equals(target.getParent())) {
            throw new IllegalArgumentException("Güncelleme dosya adı geçersiz");
        }
        Files.createDirectories(directory);
        if (Files.isSymbolicLink(directory) || !Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalStateException("Güncelleme dizini güvenli değil");
        }
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)
                && !Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalStateException("Güncelleme hedefi normal dosya değil");
        }
        Path partial = Files.createTempFile(directory, ".unizip-update-", ".part");

        try {
            updateApiTool.download(
                    manifest.downloadUrl(),
                    partial);

            if (manifest.sizeBytes() > 0L
                    && Files.size(partial) != manifest.sizeBytes()) {
                throw new IllegalStateException(
                        "Guncelleme dosya boyutu manifest ile uyusmuyor");
            }

            String actualHash = checksumTool.sha256(partial);
            if (!actualHash.equalsIgnoreCase(manifest.sha256())) {
                throw new IllegalStateException(
                        "Guncelleme SHA-256 dogrulamasi basarisiz");
            }

            if (paidSession != null) {
                if (!featureGateService.isSessionCurrent(paidSession)
                        || !featureGateService.isAllowed(AppFeature.PRIORITY_UPDATE_CHANNEL)) {
                    throw new IllegalStateException("Pro güncelleme yetkisi değişti");
                }
                requireDownloadChannel(updateSourcePolicyService, config, manifest);
                if (!featureGateService.isSessionCurrent(paidSession)) {
                    throw new IllegalStateException("Lisans oturumu değişti");
                }
            }
            if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)
                    && !Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
                throw new IllegalStateException("Güncelleme hedefi değişti");
            }
            return Files.move(partial, target,
                    StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(partial);
        }
    }
}
