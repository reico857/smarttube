package com.liskovsoft.smartyoutubetv2.common.auth.test;

import org.junit.Before;
import org.junit.Test;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import static org.junit.Assert.*;

public class OAuthRefreshIntegrationTest {

    private static class OAuthToken {
        String accessToken;
        String refreshToken;
        long expiresIn;
        long createdAt;

        OAuthToken(String accessToken, String refreshToken, long expiresIn) {
            this.accessToken = accessToken;
            this.refreshToken = refreshToken;
            this.expiresIn = expiresIn;
            this.createdAt = System.currentTimeMillis();
        }

        boolean isExpired() {
            return System.currentTimeMillis() >= createdAt + expiresIn;
        }
    }

    private static class OAuthService {
        private OAuthToken currentToken;
        private final List<String> tokenHistory = new ArrayList<>();
        private int refreshSuccessCount = 0;
        private int refreshFailureCount = 0;
        private boolean shouldFailNextRefresh = false;
        private final Object refreshLock = new Object();

        void setToken(OAuthToken token) {
            this.currentToken = token;
            tokenHistory.add(token.accessToken);
        }

        OAuthToken getToken() {
            return currentToken;
        }

        boolean isAuthenticated() {
            return currentToken != null && !currentToken.isExpired();
        }

        boolean refreshToken() {
            synchronized (refreshLock) {
                if (shouldFailNextRefresh) {
                    refreshFailureCount++;
                    shouldFailNextRefresh = false;
                    return false;
                }

                // Simulate network delay
                try {
                    Thread.sleep(50);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                }

                if (currentToken == null) {
                    return false;
                }

                // Generate new token
                String newAccessToken = "access_token_" + (refreshSuccessCount + 1);
                String newRefreshToken = "refresh_token_" + (refreshSuccessCount + 1);
                
                currentToken = new OAuthToken(newAccessToken, newRefreshToken, 3600000);
                tokenHistory.add(newAccessToken);
                refreshSuccessCount++;
                
                return true;
            }
        }

        List<String> getTokenHistory() {
            return new ArrayList<>(tokenHistory);
        }

        int getRefreshSuccessCount() {
            return refreshSuccessCount;
        }

        int getRefreshFailureCount() {
            return refreshFailureCount;
        }

        void setShouldFailNextRefresh(boolean shouldFail) {
            this.shouldFailNextRefresh = shouldFail;
        }

        void clearTokens() {
            currentToken = null;
        }
    }

    private static class ApiClient {
        private final OAuthService oauthService;
        private final List<String> requestLogs = new ArrayList<>();
        private int retryCount = 0;

        ApiClient(OAuthService oauthService) {
            this.oauthService = oauthService;
        }

        static class Response {
            final boolean success;
            final int statusCode;
            final String data;

            Response(boolean success, int statusCode, String data) {
                this.success = success;
                this.statusCode = statusCode;
                this.data = data;
            }
        }

        Response makeRequest(String endpoint) {
            return makeRequest(endpoint, true);
        }

        Response makeRequest(String endpoint, boolean allowRetry) {
            requestLogs.add(endpoint + " (token: " + (oauthService.getToken() != null ? oauthService.getToken().accessToken : "null") + ")");

            if (oauthService.getToken() == null) {
                return new Response(false, 401, "No token");
            }

            if (oauthService.getToken().isExpired()) {
                if (allowRetry) {
                    retryCount++;
                    boolean refreshed = oauthService.refreshToken();
                    if (refreshed) {
                        return makeRequest(endpoint, false);
                    } else {
                        return new Response(false, 401, "Refresh failed");
                    }
                } else {
                    return new Response(false, 401, "Token expired");
                }
            }

            return new Response(true, 200, "Success: " + endpoint);
        }

        List<String> getRequestLogs() {
            return new ArrayList<>(requestLogs);
        }

        int getRetryCount() {
            return retryCount;
        }

        void reset() {
            requestLogs.clear();
            retryCount = 0;
        }
    }

    private OAuthService oauthService;
    private ApiClient apiClient;

    @Before
    public void setUp() {
        oauthService = new OAuthService();
        apiClient = new ApiClient(oauthService);
    }

    @Test
    public void testOAuthTokenRefreshFlow() {
        System.out.println("=== OAuth Token Refresh 流程测试 ===");

        // 1. Initial authentication
        OAuthToken initialToken = new OAuthToken("initial_access", "initial_refresh", 500);
        oauthService.setToken(initialToken);

        assertTrue("Should be authenticated initially", oauthService.isAuthenticated());
        assertEquals("Token history should have 1 entry", 1, oauthService.getTokenHistory().size());

        // 2. Wait for token to expire
        sleepQuietly(600);
        assertFalse("Token should be expired", oauthService.isAuthenticated());

        // 3. Make request - should trigger refresh
        ApiClient.Response response = apiClient.makeRequest("/api/data");

        // 4. Verify
        assertTrue("Request should succeed", response.success);
        assertEquals("Should have 1 retry", 1, apiClient.getRetryCount());
        assertEquals("Should have 1 refresh success", 1, oauthService.getRefreshSuccessCount());
        assertEquals("Token history should have 3 entries (initial + refresh + new)", 3, oauthService.getTokenHistory().size());
        assertTrue("Should be authenticated after refresh", oauthService.isAuthenticated());

        System.out.println("✓ OAuth Token Refresh 流程测试通过");
    }

    @Test
    public void testMultipleSequentialRefreshes() {
        System.out.println("=== 多次连续 Refresh 测试 ===");

        OAuthToken token = new OAuthToken("token_1", "refresh_1", 200);
        oauthService.setToken(token);

        // Refresh 1
        sleepQuietly(250);
        apiClient.makeRequest("/api/1");
        assertEquals("Refresh count 1", 1, oauthService.getRefreshSuccessCount());

        // Refresh 2
        token = oauthService.getToken();
        token.expiresIn = 200;
        token.createdAt = System.currentTimeMillis();
        sleepQuietly(250);
        apiClient.reset();
        apiClient.makeRequest("/api/2");
        assertEquals("Refresh count 2", 2, oauthService.getRefreshSuccessCount());

        // Refresh 3
        token = oauthService.getToken();
        token.expiresIn = 200;
        token.createdAt = System.currentTimeMillis();
        sleepQuietly(250);
        apiClient.reset();
        apiClient.makeRequest("/api/3");
        assertEquals("Refresh count 3", 3, oauthService.getRefreshSuccessCount());

        assertEquals("Token history should have 7 entries", 7, oauthService.getTokenHistory().size());

        System.out.println("✓ 多次连续 Refresh 测试通过");
    }

    @Test
    public void testRefreshTokenFailure() {
        System.out.println("=== Refresh Token 失败测试 ===");

        OAuthToken token = new OAuthToken("token_x", "refresh_x", 200);
        oauthService.setToken(token);
        oauthService.setShouldFailNextRefresh(true);

        sleepQuietly(250);

        ApiClient.Response response = apiClient.makeRequest("/api/test");

        assertFalse("Request should fail", response.success);
        assertEquals("Status code should be 401", 401, response.statusCode);
        assertEquals("Refresh failure count", 1, oauthService.getRefreshFailureCount());
        assertEquals("Refresh success count should still be 0", 0, oauthService.getRefreshSuccessCount());

        System.out.println("✓ Refresh Token 失败测试通过");
    }

    @Test
    public void testConcurrentOAuthRefresh() throws InterruptedException {
        System.out.println("=== 并发 OAuth Refresh 测试 ===");

        OAuthToken token = new OAuthToken("concurrent_token", "concurrent_refresh", 100);
        oauthService.setToken(token);
        sleepQuietly(150);

        int threadCount = 20;
        CountDownLatch latch = new CountDownLatch(threadCount);
        List<ApiClient.Response> responses = new ArrayList<>();
        AtomicInteger successCount = new AtomicInteger(0);

        for (int i = 0; i < threadCount; i++) {
            final int threadId = i;
            new Thread(() -> {
                try {
                    ApiClient.Response response = apiClient.makeRequest("/api/thread_" + threadId);
                    synchronized (responses) {
                        responses.add(response);
                    }
                    if (response.success) {
                        successCount.incrementAndGet();
                    }
                } finally {
                    latch.countDown();
                }
            }).start();
        }

        assertTrue("All threads should complete", latch.await(5, TimeUnit.SECONDS));

        assertEquals("All requests should succeed", threadCount, successCount.get());
        assertEquals("Only one refresh should occur", 1, oauthService.getRefreshSuccessCount());

        System.out.println("✓ 并发 OAuth Refresh 测试通过");
        System.out.println("  - Threads: " + threadCount);
        System.out.println("  - Successes: " + successCount.get());
        System.out.println("  - Refreshes: " + oauthService.getRefreshSuccessCount());
    }

    @Test
    public void testTokenHistoryTracking() {
        System.out.println("=== Token 历史记录测试 ===");

        OAuthToken token1 = new OAuthToken("token_v1", "refresh_v1", 100);
        oauthService.setToken(token1);

        assertEquals("Initial token in history", "token_v1", oauthService.getTokenHistory().get(0));

        // Create more tokens
        sleepQuietly(150);
        apiClient.makeRequest("/api/1");

        sleepQuietly(150);
        apiClient.reset();
        apiClient.makeRequest("/api/2");

        List<String> history = oauthService.getTokenHistory();
        assertEquals("History length", 5, history.size());
        assertEquals("First token", "token_v1", history.get(0));
        assertTrue("Second token should be access_token_1", history.get(1).startsWith("access_token_"));
        assertTrue("Third token should be access_token_1", history.get(2).startsWith("access_token_"));
        assertTrue("Fourth token should be access_token_2", history.get(3).startsWith("access_token_"));
        assertTrue("Fifth token should be access_token_2", history.get(4).startsWith("access_token_"));

        System.out.println("✓ Token 历史记录测试通过");
    }

    @Test
    public void testNoRetryOnDisabled() {
        System.out.println("=== 禁用重试测试 ===");

        OAuthToken token = new OAuthToken("token_no_retry", "refresh_no_retry", 100);
        oauthService.setToken(token);
        sleepQuietly(150);

        ApiClient.Response response = apiClient.makeRequest("/api/no_retry", false);

        assertFalse("Request should fail", response.success);
        assertEquals("No retry should occur", 0, apiClient.getRetryCount());
        assertEquals("No refresh should occur", 0, oauthService.getRefreshSuccessCount());

        System.out.println("✓ 禁用重试测试通过");
    }

    private void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static class AtomicInteger {
        private int value;

        AtomicInteger(int initialValue) {
            this.value = initialValue;
        }

        void incrementAndGet() {
            synchronized (this) {
                value++;
            }
        }

        int get() {
            synchronized (this) {
                return value;
            }
        }
    }
}
