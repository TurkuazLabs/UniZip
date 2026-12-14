/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/test/java/com/unizip/desktop/services/LicenseSessionConcurrencyTest.java
Amac: Gecikmis HTTP lisans yanitlarinin yeni local oturumlari ezmesini engellemek
Modul - Java JUnit
Version: 0.3.1
Aciklama: Gercek loopback HTTP, bagimsiz service instances ve CAS regresyonlari
Bagimli Oldugu Katman: Test | Service | Repo | Tool
*/
package com.unizip.desktop.services;

import com.sun.net.httpserver.HttpServer;
import com.unizip.desktop.models.LicenseEdition;
import com.unizip.desktop.models.LicenseState;
import com.unizip.desktop.models.LicenseStatus;
import com.unizip.desktop.repositories.LicenseRepository;
import com.unizip.desktop.repositories.LicenseRepositoryFixture;
import com.unizip.desktop.tools.DeviceFingerprintTool;
import com.unizip.desktop.tools.LicenseApiFixture;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicInteger;
import java.time.Instant;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

final class LicenseSessionConcurrencyTest {
    @TempDir Path temp;

    @Test
    void delayedSuccessfulValidationCannotResurrectLoggedOutSession() throws Exception {
        race(200, false, true);
    }

    @Test
    void delayedAuthorizationDenialCannotInvalidateNewLogin() throws Exception {
        race(403, false, false);
    }

    @Test
    void delayedStartupOutageCannotMarkNewLoginOffline() throws Exception {
        race(503, true, false);
    }

    @Test
    void endpointChangeClearsCredentialsAndSameEndpointIsNoOp() throws Exception {
        LicenseRepository repo = LicenseRepositoryFixture.create(temp);
        repo.save(active("https://old.example.invalid", "old-token"));
        LicenseService service = service(repo);
        assertTrue(service.saveApiBaseUrl("https://old.example.invalid").hasToken());
        assertThrows(IllegalArgumentException.class, () -> service.saveApiBaseUrl("http://example.invalid"));
        assertEquals("old-token", service.currentState().accessToken());
        LicenseState changed = service.saveApiBaseUrl("https://new.example.invalid");
        assertFalse(changed.hasToken());
        assertEquals("", changed.refreshToken());
        assertEquals("", changed.customerEmail());
        assertEquals(LicenseEdition.COMMUNITY, changed.edition());
        assertEquals(changed.apiBaseUrl(), service(repo).currentState().apiBaseUrl());
    }

    @Test
    void evenIdenticalReplacementInvalidatesOldSnapshot() throws Exception {
        LicenseRepository first = LicenseRepositoryFixture.create(temp);
        LicenseRepository second = LicenseRepositoryFixture.create(temp);
        LicenseState state = active("https://example.invalid", "old-token");
        first.save(state);
        LicenseRepository.Snapshot old = first.snapshot("device", "name");
        second.save(state);
        assertThrows(IOException.class, () -> first.compareAndSave(old,
                LicenseState.community(state.apiBaseUrl(), "device", "name")));
        assertEquals("old-token", second.load("device", "name").accessToken());
    }

    @Test
    void successfulLoginRepairsUnreadableRecordWithoutTrustingItsClaims() throws Exception {
        LicenseRepository repo = LicenseRepositoryFixture.create(temp);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/login", exchange -> reply(exchange, 200,
                "{\"success\":true,\"edition\":\"pro\",\"license_status\":\"active\",\"token\":\"recovered-token\",\"expires_at\":\"2099-01-01T00:00:00Z\",\"offline_grace_days\":7}"));
        server.start();
        try {
            String endpoint = "http://127.0.0.1:" + server.getAddress().getPort();
            for (byte[] unreadable : new byte[][]{
                    {(byte) 0xc3, (byte) 0x28},
                    "license:\n  credential_format: \"dpapi-v1\"\n  protected_state: \"invalid!\"\n".getBytes(StandardCharsets.UTF_8)}) {
                Files.write(repo.licensePath(), unreadable);
                assertFalse(service(repo).currentState().hasToken());
                assertArrayEquals(unreadable, Files.readAllBytes(repo.licensePath()));
                LicenseState recovered = service(repo).login(endpoint, "fixture@example.invalid", "fixture".toCharArray());
                assertEquals("recovered-token", recovered.accessToken());
                assertEquals("recovered-token", service(LicenseRepositoryFixture.create(temp)).currentState().accessToken());
                assertFalse(Files.readString(repo.licensePath()).contains("recovered-token"));
            }
        } finally {
            server.stop(0);
        }
    }

    @Test
    void rejectedLoginOrMissingTokenLeavesUnreadableBytesUnchanged() throws Exception {
        LicenseRepository repo = LicenseRepositoryFixture.create(temp);
        byte[] unreadable = {(byte) 0xc3, (byte) 0x28};
        Files.write(repo.licensePath(), unreadable);
        AtomicReference<String> response = new AtomicReference<>("{\"success\":false}");
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/login", exchange -> reply(exchange, 200, response.get()));
        server.start();
        try {
            String endpoint = "http://127.0.0.1:" + server.getAddress().getPort();
            LicenseService service = service(repo);
            assertThrows(IllegalStateException.class,
                    () -> service.login(endpoint, "fixture@example.invalid", "fixture".toCharArray()));
            assertArrayEquals(unreadable, Files.readAllBytes(repo.licensePath()));
            response.set("{\"success\":true,\"edition\":\"pro\"}");
            assertThrows(IllegalStateException.class,
                    () -> service.login(endpoint, "fixture@example.invalid", "fixture".toCharArray()));
            assertArrayEquals(unreadable, Files.readAllBytes(repo.licensePath()));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void delayedRecoveryLoginCannotOverwriteNewLocalSession() throws Exception {
        LicenseRepository repo = LicenseRepositoryFixture.create(temp);
        Files.write(repo.licensePath(), new byte[]{(byte) 0xc3, (byte) 0x28});
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try (ExecutorService workers = Executors.newCachedThreadPool();
             ExecutorService client = Executors.newSingleThreadExecutor()) {
            server.setExecutor(workers);
            server.createContext("/login", exchange -> {
                entered.countDown();
                try {
                    if (!release.await(15, TimeUnit.SECONDS)) throw new IOException("Test gate timeout");
                    reply(exchange, 200, "{\"success\":true,\"token\":\"stale-token\",\"edition\":\"pro\",\"license_status\":\"active\",\"expires_at\":\"2099-01-01T00:00:00Z\",\"offline_grace_days\":7}");
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    exchange.close();
                }
            });
            server.start();
            try {
                String endpoint = "http://127.0.0.1:" + server.getAddress().getPort();
                Future<LicenseState> pending = client.submit(() ->
                        service(repo).login(endpoint, "fixture@example.invalid", "fixture".toCharArray()));
                assertTrue(entered.await(10, TimeUnit.SECONDS));
                LicenseRepositoryFixture.create(temp).save(active(endpoint, "newer-token"));
                release.countDown();
                ExecutionException failure = assertThrows(ExecutionException.class,
                        () -> pending.get(10, TimeUnit.SECONDS));
                assertInstanceOf(IOException.class, failure.getCause());
                assertEquals("newer-token", service(repo).currentState().accessToken());
            } finally {
                release.countDown();
                server.stop(0);
            }
        }
    }

    @Test
    void nonRegularLicensePathCannotStartRecoveryLogin() throws Exception {
        LicenseRepository repo = LicenseRepositoryFixture.create(temp);
        Files.createDirectory(repo.licensePath());
        assertThrows(IOException.class, repo::beginLogin);
        assertTrue(Files.isDirectory(repo.licensePath()));
    }

    @Test
    void readableForeignDeviceRecordCannotRestoreProOrSendStoredToken() throws Exception {
        LicenseRepository repo = LicenseRepositoryFixture.create(temp);
        AtomicInteger requests = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            reply(exchange, 500, "{}");
        });
        server.start();
        try {
            String endpoint = "http://127.0.0.1:" + server.getAddress().getPort();
            repo.save(foreignState(endpoint));
            byte[] original = Files.readAllBytes(repo.licensePath());
            LicenseService service = service(repo);
            assertForeignSessionDenied(service.currentState());
            assertFalse(service.isProActive());
            assertFalse(service.isProUsable());
            assertForeignSessionDenied(service.refreshAtStartup());
            assertForeignSessionDenied(service.applyOfflineState("offline fixture"));
            assertForeignSessionDenied(service.saveApiBaseUrl(endpoint));
            assertThrows(IllegalStateException.class, service::validateOnline);
            assertEquals(0, requests.get());
            assertArrayEquals(original, Files.readAllBytes(repo.licensePath()));
            assertFalse(service.logout().hasToken());
            assertEquals(0, requests.get());
            assertFalse(repo.load("fallback", "fallback").hasToken());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void explicitLoginReplacesForeignDeviceOnlyAfterSuccessfulResponse() throws Exception {
        LicenseRepository repo = LicenseRepositoryFixture.create(temp);
        AtomicReference<String> response = new AtomicReference<>("{\"success\":false}");
        AtomicInteger requests = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/login", exchange -> {
            requests.incrementAndGet();
            reply(exchange, 200, response.get());
        });
        server.start();
        try {
            String endpoint = "http://127.0.0.1:" + server.getAddress().getPort();
            repo.save(foreignState(endpoint));
            byte[] original = Files.readAllBytes(repo.licensePath());
            LicenseService service = service(repo);
            assertThrows(IllegalStateException.class,
                    () -> service.login(endpoint, "fixture@example.invalid", "fixture".toCharArray()));
            assertArrayEquals(original, Files.readAllBytes(repo.licensePath()));
            response.set("{\"success\":true,\"edition\":\"pro\",\"license_status\":\"active\",\"token\":\"local-token\",\"expires_at\":\"2099-01-01T00:00:00Z\",\"offline_grace_days\":7}");
            LicenseState recovered = service.login(endpoint, "fixture@example.invalid", "fixture".toCharArray());
            assertEquals(new DeviceFingerprintTool().deviceId(), recovered.deviceId());
            assertEquals("local-token", recovered.accessToken());
            assertEquals("local-token", service(repo).currentState().accessToken());
            assertEquals(2, requests.get());
        } finally {
            server.stop(0);
        }
    }

    private static LicenseState foreignState(String endpoint) {
        return new LicenseState(endpoint, "foreign@example.invalid", "foreign-token", "foreign-refresh",
                "foreign-device", "fixture", LicenseEdition.PRO, LicenseStatus.ACTIVE,
                Instant.now(), null, 7, "");
    }

    private static void assertForeignSessionDenied(LicenseState state) {
        assertEquals(LicenseEdition.COMMUNITY, state.edition());
        assertEquals(LicenseStatus.INVALID, state.status());
        assertFalse(state.hasToken());
        assertTrue(state.refreshToken().isEmpty());
        assertTrue(state.customerEmail().isEmpty());
        assertEquals(new DeviceFingerprintTool().deviceId(), state.deviceId());
    }

    private void race(int status, boolean startup, boolean logout) throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try (ExecutorService workers = Executors.newCachedThreadPool();
             ExecutorService client = Executors.newSingleThreadExecutor()) {
            server.setExecutor(workers);
            server.createContext("/validate", exchange -> {
                entered.countDown();
                try {
                    if (!release.await(15, TimeUnit.SECONDS)) throw new IOException("Test gate timeout");
                    reply(exchange, status, "{\"success\":true,\"edition\":\"pro\",\"license_status\":\"active\",\"expires_at\":\"2099-01-01T00:00:00Z\",\"offline_grace_days\":7}");
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    exchange.close();
                }
            });
            server.createContext("/login", exchange -> reply(exchange, 200,
                    "{\"success\":true,\"edition\":\"pro\",\"license_status\":\"active\",\"token\":\"new-token\",\"expires_at\":\"2099-01-01T00:00:00Z\",\"offline_grace_days\":7}"));
            server.createContext("/logout", exchange -> reply(exchange, 200, "{\"success\":true}"));
            server.start();
            try {
                String endpoint = "http://127.0.0.1:" + server.getAddress().getPort();
                LicenseRepository repo = LicenseRepositoryFixture.create(temp);
                repo.save(active(endpoint, "old-token"));
                LicenseService old = service(repo);
                LicenseService newer = service(LicenseRepositoryFixture.create(temp));
                Future<LicenseState> pending = client.submit(() -> startup
                        ? new LicenseGuardService(old).refreshAtStartup() : old.validateOnline());
                assertTrue(entered.await(10, TimeUnit.SECONDS));
                if (logout) newer.logout();
                else newer.login(endpoint, "fixture@example.invalid", "fixture".toCharArray());
                release.countDown();
                if (startup) {
                    assertEquals("new-token", pending.get(10, TimeUnit.SECONDS).accessToken());
                } else {
                    ExecutionException failure = assertThrows(ExecutionException.class,
                            () -> pending.get(10, TimeUnit.SECONDS));
                    assertInstanceOf(IOException.class, failure.getCause());
                }
                LicenseState actual = old.currentState();
                assertEquals(logout ? "" : "new-token", actual.accessToken());
                assertEquals(logout ? LicenseEdition.COMMUNITY : LicenseEdition.PRO, actual.edition());
                if (!logout) assertEquals(LicenseStatus.ACTIVE, actual.status());
            } finally {
                release.countDown();
                server.stop(0);
            }
        }
    }

    private static LicenseService service(LicenseRepository repo) {
        return new LicenseService(repo, LicenseApiFixture.loopbackOnly(), new DeviceFingerprintTool());
    }

    private static LicenseState active(String endpoint, String token) {
        return new LicenseState(endpoint, "fixture@example.invalid", token, "fixture-refresh",
                new DeviceFingerprintTool().deviceId(), "fixture-name", LicenseEdition.PRO, LicenseStatus.ACTIVE,
                Instant.now(), null, 7, "");
    }

    private static void reply(com.sun.net.httpserver.HttpExchange exchange, int status, String body)
            throws IOException {
        try (exchange) {
            exchange.getRequestBody().readAllBytes();
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
    }
}
