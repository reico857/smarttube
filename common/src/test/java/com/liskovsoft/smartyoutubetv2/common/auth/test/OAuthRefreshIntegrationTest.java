package com.liskovsoft.smartyoutubetv2.common.auth.test;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Integration tests for OAuth token refresh flow.
 *
 * Focuses on the interaction between:
 * - Token storage (access/refresh token lifecycle)
 * - API layer (401 detection and retry coordination)
 * - UI state synchronization (logged-in vs logged-out)
 *
 * These tests simulate the production flow where:
 * - Requests pass through an interceptor that attaches the bearer token
 * - On 401, the interceptor triggers token refresh via the AuthManager
 * - On refresh success, the original request is retried with the new token
 * - On refresh failure, the session is cleared and UI updates
 */
public class OAuthRefreshIntegrationTest {
    private TokenRefreshManager mTokenManager;
    private AuthStateTracker mTracker;
    private FakeApiClient mApiClient;

    @Before
    public void setUp() {
        mTokenManager = new TokenRefreshManager();
        mTracker = new AuthStateTracker();
        mApiClient = new FakeApiClient(mTokenManager, mTracker);
        mTokenManager.addListener(mTracker);
    }

    @After
    public void tearDown() {
        mTokenManager.removeListener(mTracker);
    }

    @Test
    public void oauth_initialTokensAreStoredAndValid() {
        mTokenManager.setTokens("access_init", "refresh_init");
        mTokenManager.setTokenExpiryMs(60_000);

        assertNotNull("Access token should be stored", mTokenManager.getAccessToken());
        assertNotNull("Refresh token should be stored", mTokenManager.getRefreshToken());
        assertFalse("Token should not be expired initially", mTokenManager.isAccessTokenExpired());
    }

    @Test
    public void oauth_accessTokenExpires_refreshTokenStillValid() {
        mTokenManager.setTokens("access_init", "refresh_init");
        mTokenManager.setTokenExpiryMs(1);
        mTokenManager.expireToken();

        assertTrue("Access token should be expired", mTokenManager.isAccessTokenExpired());
        assertTrue("Refresh token should still be valid", mTokenManager.isRefreshTokenValid());
    }

    @Test
    public void oauth_refresh_rotatesBothTokens() throws Exception {
        mTokenManager.setTokens("access_v1", "refresh_v1");
        mTokenManager.expireToken();

        mTokenManager.setTokenProvider(new Callable<TokenRefreshManager.TokenPair>() {
            @Override
            public TokenRefreshManager.TokenPair call() {
                return new TokenRefreshManager.TokenPair("access_v2", "refresh_v2");
            }
        });

        String newToken = mTokenManager.refreshAccessToken();

        assertEquals("access_v2", newToken);
        assertEquals("access_v2", mTokenManager.getAccessToken());
        assertEquals("refresh_v2", mTokenManager.getRefreshToken());
        assertFalse("New access token should not be expired", mTokenManager.isAccessTokenExpired());
    }

    @Test
    public void oauth_interceptorAttachesCorrectToken() throws Exception {
        mTokenManager.setTokens("access_A", "refresh_A");
        FakeApiClient.FeedResponse r1 = mApiClient.fetchFeed(true, null);
        assertEquals(200, r1.code);

        assertEquals(1, mApiClient.getRequestHistory().size());
        assertEquals("access_A", mApiClient.getRequestHistory().get(0).tokenUsed);
    }

    @Test
    public void oauth_interceptorUsesNewTokenAfterRefresh() throws Exception {
        mTokenManager.setTokens("access_A", "refresh_A");
        mTokenManager.expireToken();

        mTokenManager.setTokenProvider(new Callable<TokenRefreshManager.TokenPair>() {
            @Override
            public TokenRefreshManager.TokenPair call() {
                return new TokenRefreshManager.TokenPair("access_B", "refresh_B");
            }
        });

        mTokenManager.refreshAccessToken();

        FakeApiClient.FeedResponse r1 = mApiClient.fetchFeed(true, null);
        assertEquals(200, r1.code);
        assertEquals("access_B", mApiClient.getRequestHistory().get(0).tokenUsed);
    }

    @Test
    public void oauth_multipleTokenRotationsInSession() throws Exception {
        mTokenManager.setTokens("access_1", "refresh_1");
        mTokenManager.setTokenExpiryMs(1);

        for (int i = 2; i <= 5; i++) {
            mTokenManager.expireToken();
            final String newAccess = "access_" + i;
            final String newRefresh = "refresh_" + i;
            mTokenManager.setTokenProvider(new Callable<TokenRefreshManager.TokenPair>() {
                @Override
                public TokenRefreshManager.TokenPair call() {
                    return new TokenRefreshManager.TokenPair(newAccess, newRefresh);
                }
            });

            String token = mTokenManager.refreshAccessToken();
            assertEquals(newAccess, token);
        }

        assertEquals(4, mTokenManager.getRefreshCallCount());
        assertEquals(4, mTracker.getRefreshSuccessCount());
        assertEquals("access_5", mTokenManager.getAccessToken());
        assertEquals("refresh_5", mTokenManager.getRefreshToken());
    }

    @Test
    public void oauth_noRefreshIfTokenStillValid() throws Exception {
        mTokenManager.setTokens("access_valid", "refresh_valid");
        mTokenManager.setTokenExpiryMs(60_000);

        assertFalse("Token should still be valid", mTokenManager.isAccessTokenExpired());

        FakeApiClient.FeedResponse r1 = mApiClient.fetchFeed(true, null);
        assertEquals(200, r1.code);
        assertEquals(0, mTokenManager.getRefreshCallCount());
    }

    @Test
    public void oauth_concurrentRefresh_coordination() throws Exception {
        mTokenManager.setTokens("access_coord", "refresh_coord");
        mTokenManager.expireToken();

        final AtomicInteger providerCalls = new AtomicInteger(0);
        final CountDownLatch insideProvider = new CountDownLatch(1);
        final CountDownLatch letProviderFinish = new CountDownLatch(1);

        mTokenManager.setTokenProvider(new Callable<TokenRefreshManager.TokenPair>() {
            @Override
            public TokenRefreshManager.TokenPair call() throws Exception {
                providerCalls.incrementAndGet();
                insideProvider.countDown();
                letProviderFinish.await(5, TimeUnit.SECONDS);
                return new TokenRefreshManager.TokenPair("new_access", "new_refresh");
            }
        });

        final AtomicReference<String> thread1Result = new AtomicReference<>();
        final AtomicReference<String> thread2Result = new AtomicReference<>();

        Thread t1 = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    thread1Result.set(mTokenManager.refreshAccessToken());
                } catch (TokenRefreshManager.RefreshFailedException e) {
                    thread1Result.set("ERROR: " + e.getMessage());
                }
            }
        });

        Thread t2 = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    insideProvider.await(5, TimeUnit.SECONDS);
                    thread2Result.set(mTokenManager.refreshAccessToken());
                } catch (Exception e) {
                    thread2Result.set("ERROR: " + e.getMessage());
                }
            }
        });

        t1.start();
        t2.start();

        t1.join(5_000);
        t2.join(5_000);

        letProviderFinish.countDown();

        t1.join(5_000);
        t2.join(5_000);

        assertEquals("Provider should be called exactly once", 1, providerCalls.get());
        assertTrue("Thread 1 should succeed", thread1Result.get() != null && !thread1Result.get().startsWith("ERROR"));
        assertTrue("Thread 2 should succeed", thread2Result.get() != null && !thread2Result.get().startsWith("ERROR"));
    }
}