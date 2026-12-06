package com.flexfit.desktop;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.flexfit.desktop.model.BackendHealth;
import com.flexfit.desktop.service.BackendClient;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class BackendClientTest {

    @AfterEach
    void tearDown() {
        BackendClient.shutdownShared();
    }

    @Test
    @DisplayName("BackendClient should initialize with proper base URL and strip trailing slashes")
    void testClientInitialization() {
        BackendClient localhostClient = new BackendClient("http://localhost:8080/");
        assertEquals("http://localhost:8080", localhostClient.getBaseUrl());

        BackendClient loopbackClient = new BackendClient("http://127.0.0.1:8080/");
        assertEquals("http://127.0.0.1:8080", loopbackClient.getBaseUrl());

        BackendClient remoteHttpsClient = new BackendClient("https://api.flexfit.example.com/");
        assertEquals("https://api.flexfit.example.com", remoteHttpsClient.getBaseUrl());
    }

    @Test
    @DisplayName("BackendClient should reject remote HTTP and invalid URLs")
    void testRejectsInsecureRemoteHttpAndInvalidUrls() {
        IllegalArgumentException remoteHttpEx = assertThrows(
                IllegalArgumentException.class,
                () -> new BackendClient("http://api.flexfit.example.com:8080")
        );
        assertTrue(remoteHttpEx.getMessage().contains("HTTPS"));

        assertThrows(IllegalArgumentException.class, () -> new BackendClient("ftp://localhost:8080"));
        assertThrows(IllegalArgumentException.class, () -> new BackendClient("   "));
    }

    @Test
    @DisplayName("BackendHealth model should serialize and deserialize JSON correctly")
    void testBackendHealthJsonMapping() throws Exception {
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());

        String json = """
                {
                    "status": "UP",
                    "service": "flexfit-backend",
                    "version": "1.0.0-SNAPSHOT",
                    "timestamp": "2026-11-23T12:00:00Z",
                    "databaseStatus": "CONNECTED",
                    "mlServiceStatus": "STANDBY",
                    "systemDetails": {
                        "javaVersion": "21",
                        "osName": "Windows 11"
                    }
                }
                """;

        BackendHealth health = mapper.readValue(json, BackendHealth.class);

        assertNotNull(health);
        assertEquals("UP", health.getStatus());
        assertEquals("flexfit-backend", health.getService());
        assertEquals("CONNECTED", health.getDatabaseStatus());
        assertEquals("Windows 11", health.getSystemDetails().get("osName"));
    }

    @Test
    @DisplayName("Shared BackendClient lifecycle reuses instance and resets cleanly on shutdown")
    void testSharedClientLifecycleAndShutdown() {
        BackendClient first = BackendClient.getSharedInstance();
        BackendClient second = BackendClient.getSharedInstance();
        assertSame(first, second);

        BackendClient.shutdownShared();
        BackendClient afterShutdown = BackendClient.getSharedInstance();
        assertNotSame(first, afterShutdown);
        BackendClient.shutdownShared();
    }

    @Test
    @DisplayName("BackendClient pingAsync succeeds against local HttpServer and cleans up server resources")
    void testPingAsyncAgainstLocalHttpServer() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/ping", exchange -> {
            byte[] body = "{\"status\":\"ok\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });
        server.start();
        try {
            int port = server.getAddress().getPort();
            BackendClient client = new BackendClient("http://127.0.0.1:" + port);
            Long latencyMs = client.pingAsync().get();
            assertNotNull(latencyMs);
            assertTrue(latencyMs >= 0);
        } finally {
            server.stop(0);
        }
    }
}
