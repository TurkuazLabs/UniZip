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
                    reply(exchange, status, "{\"success\":true,\"edition\":\"pro\",\"license_status\":\"active\"}");
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    exchange.close();
                }
            });
            server.createContext("/login", exchange -> reply(exchange, 200,
                    "{\"success\":true,\"edition\":\"pro\",\"license_status\":\"active\",\"token\":\"new-token\"}"));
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
                "fixture-device", "fixture-name", LicenseEdition.PRO, LicenseStatus.ACTIVE,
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
