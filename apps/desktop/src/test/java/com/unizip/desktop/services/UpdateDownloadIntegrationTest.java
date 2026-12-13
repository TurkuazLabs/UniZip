/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/test/java/com/unizip/desktop/services/UpdateDownloadIntegrationTest.java
Amac: Gercek local HTTP indirme regresyonlari
Modul - Java
Version: 0.3.1
Aciklama: Yetki kaybi, SHA-256, eski hedef ve staging cleanup
Bagimli Oldugu Katman: Test | Service | Tool
*/
package com.unizip.desktop.services;

import com.sun.net.httpserver.HttpServer;
import com.unizip.desktop.models.UpdateManifest;
import com.unizip.desktop.repositories.LicenseRepository;
import com.unizip.desktop.repositories.UpdateConfigRepository;
import com.unizip.desktop.repositories.UpdateRepository;
import com.unizip.desktop.tools.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

final class UpdateDownloadIntegrationTest {
    @TempDir Path temp;
    private final byte[] payload = "test package".getBytes(StandardCharsets.UTF_8);

    @Test
    void revokedOfferMakesNoPackageRequestAndCreatesNoDirectory() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        HttpServer server = start(requests);
        try {
            AtomicReference<String> channel = new AtomicReference<>("priority");
            UpdateService service = service(config -> config.sourceFor(channel.get()));
            UpdateManifest offer = manifest(server, "priority", digest(), payload.length);
            channel.set("stable");
            assertThrows(IllegalStateException.class, () -> service.download(offer));
            assertEquals(0, requests.get());
            assertFalse(Files.exists(temp.resolve("updates")));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void validPackageCommitsAndBadHashOrLengthPreservePreviousFile() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        HttpServer server = start(requests);
        try {
            UpdateService service = service(config -> config.sourceFor("stable"));
            Path target = service.download(manifest(server, "stable", digest(), payload.length));
            assertArrayEquals(payload, Files.readAllBytes(target));
            assertThrows(IllegalStateException.class,
                    () -> service.download(manifest(server, "stable", "0".repeat(64), payload.length)));
            assertThrows(IllegalStateException.class,
                    () -> service.download(manifest(server, "stable", digest(), payload.length + 1)));
            assertArrayEquals(payload, Files.readAllBytes(target));
            assertEquals(3, requests.get());
            try (var files = Files.list(target.getParent())) {
                assertEquals(1, files.count());
            }
        } finally {
            server.stop(0);
        }
    }

    @Test
    void unsafeManifestNamesCannotEscapeDownloadDirectory() {
        for (String url : new String[]{"https://example.invalid/..", "https://example.invalid/CON.zip",
                "https://example.invalid/%2e%2e", "https://example.invalid/"}) {
            UpdateManifest manifest = new UpdateManifest("UNIZIP", "../../escape", "stable",
                    false, "", url, "0".repeat(64), 1, "", "");
            Path name = Path.of(manifest.fileName());
            assertEquals(1, name.getNameCount());
            assertFalse(name.toString().contains(".."+java.io.File.separator));
            assertTrue(name.toString().startsWith("UniZip_Update_"));
        }
    }

    private UpdateService service(UpdateSourcePolicyService policy) {
        SimpleYamlTool yaml = new SimpleYamlTool();
        LicenseService license = new LicenseService(new LicenseRepository(temp),
                new LicenseApiTool(), new DeviceFingerprintTool());
        return new UpdateService(new UpdateConfigRepository(yaml), new UpdateRepository(temp),
                new UpdateApiTool(yaml), new VersionTool(), new ChecksumTool(),
                new FeatureGateService(license), policy);
    }

    private HttpServer start(AtomicInteger requests) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/package.zip", exchange -> {
            requests.incrementAndGet();
            exchange.sendResponseHeaders(200, payload.length);
            try (var output = exchange.getResponseBody()) {
                output.write(payload);
            }
        });
        server.start();
        return server;
    }

    private UpdateManifest manifest(HttpServer server, String channel, String hash, long length) {
        return new UpdateManifest("UNIZIP", "1.0.0", channel, false, "",
                "http://127.0.0.1:" + server.getAddress().getPort() + "/package.zip",
                hash, length, "", "");
    }

    private String digest() throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(payload));
    }
}
