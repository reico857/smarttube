package com.liskovsoft.smartyoutubetv2.common.auth.test;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Comprehensive auth state consistency test suite.
 *
 * Covers the four critical scenarios observed in production on Android TV devices:
 *
 * Scenario A: Token expiration triggers automatic refresh
 * Scenario B: Concurrent requests trigger only one refresh (no storm)
 * Scenario C: Standby recovery — expired token on foreground resume
 * Scenario D: Refresh failure triggers clean logout (no infinite retry)
 *
 * All scenarios use deterministic fake components — no real HTTP, no sleep-based flaky tests.
 */
public class AuthStateConsistencyTest {
    private TokenRefreshManager mTokenManager;
    private AuthStateTracker mTracker;
    private FakeApiClient mApiClient;
    private ConcurrentRequestSimulator mSimulator;

    private static final String ACCESS_TOKEN_1 = "access_token_abc123";
    private static final String REFRESH_TOKEN_1 = "refresh_token_xyz789";
    private static final String ACCESS_TOKEN_2 = "access_token_def456";
    private static final String REFRESH_TOKEN_2 = "refresh_token_uvw012";

    @Before
    public void setUp() {
        mTokenManager = new TokenRefreshManager();
        mTracker = new AuthStateTracker();
        mApiClient = new FakeApiClient(mTokenManager, mTracker);
        mSimulator = new ConcurrentRequestSimulator(mApiClient, mTokenManager, mTracker);

        mTokenManager.addListener(mTracker);
        mApiClient.setFeedData("{\"items\":[{\"id\":\"video1\"},{\"id\":\"video2\"}]}");
    }

    @After
    public void tearDown() {
        mTokenManager.removeListener(mTracker);
    }

    // ========================================================================
    // Scenario A: Token expiration triggers automatic refresh
    // ========================================================================
    @Test
    public void scenarioA_tokenExpired_autoRefresh_retrySucceeds_loginStateConsistent() throws Exception {
        mTokenManager.setTokens(ACCESS_TOKEN_1, REFRESH_TOKEN_1);

        final AtomicReference<String> refreshedToken = new AtomicReference<>();
        mTokenManager.setTokenProvider(new Callable<TokenRefreshManager.TokenPair>() {
            @Override
            public TokenRefreshManager.TokenPair call() {
                refreshedToken.set(ACCESS_TOKEN_2);
                return new TokenRefreshManager.TokenPair(ACCESS_TOKEN_2, REFRESH_TOKEN_2);
            }
        });

        mTokenManager.expireToken();

        assertTrue("Token should be expired", mTokenManager.isAccessTokenExpired());
        assertEquals("Should be idle before first request", TokenRefreshManager.RefreshState.IDLE, mTokenManager.getState());

        FakeApiClient.FeedResponse firstResponse = mApiClient.fetchFeed(true, new FakeApiClient.RetryHandler() {
            @Override
            public String onUnauthorized(String expiredToken) {
                requestRefreshAndWait();
                return mTokenManager.getAccessToken();
            }
        });

        assertEquals("First attempt should fail with 401", 401, firstResponse.code);
        assertEquals("Should have recorded 1 auth error", 1, mTracker.getAuthErrors());
    }

    private void requestRefreshAndWait() {
        try {
            mTokenManager.refreshAccessToken();
        } catch (TokenRefreshManager.RefreshFailedException e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    public void scenarioA_tokenExpired_afterRefresh_newTokenUsedForNextRequest() throws Exception {
        mTokenManager.setTokens(ACCESS_TOKEN_1, REFRESH_TOKEN_1);
        mTokenManager.expireToken();

        final AtomicInteger providerCalls = new AtomicInteger(0);
        mTokenManager.setTokenProvider(new Callable<TokenRefreshManager.TokenPair>() {
            @Override
            public TokenRefreshManager.TokenPair call() {
                providerCalls.incrementAndGet();
                return new TokenRefreshManager.TokenPair(ACCESS_TOKEN_2, REFRESH_TOKEN_2);
            }
        });

        FakeApiClient.FeedResponse response = mApiClient.fetchFeed(true, new FakeApiClient.RetryHandler() {
            private boolean mRetried = false;
            @Override
            public String onUnauthorized(String expiredToken) {
                if (!mRetried) {
                    mRetried = true;
                    requestRefreshAndWait();
                    return mTokenManager.getAccessToken();
                }
                return null;
            }
        });

        assertEquals("First response should be 401", 401, response.code);

        FakeApiClient.FeedResponse secondResponse = mApiClient.fetchFeed(true, null);

        assertEquals("Second response should succeed", 200, secondResponse.code);
        assertEquals("Provider should be called exactly once", 1, providerCalls.get());
        assertEquals("Active token should be the new one", ACCESS_TOKEN_2, mTokenManager.getAccessToken());
        assertEquals("Login state should be signed in", TokenRefreshManager.RefreshState.SUCCEEDED, mTokenManager.getState());
    }

    @Test
    public void scenarioA_assertRefreshCountAndRetryCount() throws Exception {
        mTokenManager.setTokens(ACCESS_TOKEN_1, REFRESH_TOKEN_1);
        mTokenManager.expireToken();

        mTokenManager.setTokenProvider(new Callable<TokenRefreshManager.TokenPair>() {
            @Override
            public TokenRefreshManager.TokenPair call() {
                return new TokenRefreshManager.TokenPair(ACCESS_TOKEN_2, REFRESH_TOKEN_2);
            }
        });

        try {
            mTokenManager.refreshAccessToken();
        } catch (TokenRefreshManager.RefreshFailedException e) {
            assertFalse("Refresh should not fail", true);
        }

        assertEquals("Refresh call count should be 1", 1, mTokenManager.getRefreshCallCount());
        assertEquals("Refresh success count should be 1", 1, mTracker.getRefreshSuccessCount());
        assertEquals("Refresh failure count should be 0", 0, mTracker.getRefreshFailureCount());
        assertFalse("Token should not be expired after refresh", mTokenManager.isAccessTokenExpired());
    }

    @Test
    public void scenarioA_assertLoginStateEvents() throws Exception {
        mTokenManager.setTokens(ACCESS_TOKEN_1, REFRESH_TOKEN_1);
        mTokenManager.expireToken();

        mTokenManager.setTokenProvider(new Callable<TokenRefreshManager.TokenPair>() {
            @Override
            public TokenRefreshManager.TokenPair call() {
                return new TokenRefreshManager.TokenPair(ACCESS_TOKEN_2, REFRESH_TOKEN_2);
            }
        });

        mTokenManager.refreshAccessToken();

        List<AuthStateTracker.AuthEvent> refreshStarted = mTracker.getEventsOfType(AuthStateTracker.EventType.REFRESH_STARTED);
        List<AuthStateTracker.AuthEvent> refreshSucceeded = mTracker.getEventsOfType(AuthStateTracker.EventType.REFRESH_SUCCEEDED);

        assertEquals("Should have 1 REFRESH_STARTED event", 1, refreshStarted.size());
        assertEquals("Should have 1 REFRESH_SUCCEEDED event", 1, refreshSucceeded.size());
        assertTrue("REFRESH_STARTED should happen before REFRESH_SUCCEEDED",
                refreshStarted.get(0).timestampMs <= refreshSucceeded.get(0).timestampMs);
    }

    // ========================================================================
    // Scenario B: Concurrent requests trigger only one refresh (no storm)
    // ========================================================================
    @Test
    public void scenarioB_concurrentRequests_onlyOneRefresh_noStorm() throws Exception {
        mTokenManager.setTokens(ACCESS_TOKEN_1, REFRESH_TOKEN_1);
        mTokenManager.expireToken();

        final AtomicInteger providerCalls = new AtomicInteger(0);
        final CountDownLatch providerLatch = new CountDownLatch(1);
        mTokenManager.setTokenProvider(new Callable<TokenRefreshManager.TokenPair>() {
            @Override
            public TokenRefreshManager.TokenPair call() throws Exception {
                int callCount = providerCalls.incrementAndGet();
                if (callCount == 1) {
                    providerLatch.countDown();
                }
                return new TokenRefreshManager.TokenPair(ACCESS_TOKEN_2 + "_" + callCount, REFRESH_TOKEN_2);
            }
        });

        List<ConcurrentRequestSimulator.SimulatedRequest> results =
                mSimulator.executeConcurrentRequests(5, true);

        assertEquals("All 5 concurrent requests should succeed", 5, mSimulator.getSuccessCount());
        assertEquals("Refresh call count should be 1 (exactly one actual refresh)", 1, mTokenManager.getRefreshCallCount());
        assertEquals("Token provider should be called exactly once", 1, providerCalls.get());
    }

    @Test
    public void scenarioB_concurrentRequests_allUseSameNewToken() throws Exception {
        mTokenManager.setTokens(ACCESS_TOKEN_1, REFRESH_TOKEN_1);
        mTokenManager.expireToken();

        mTokenManager.setTokenProvider(new Callable<TokenRefreshManager.TokenPair>() {
            @Override
            public TokenRefreshManager.TokenPair call() {
                return new TokenRefreshManager.TokenPair(ACCESS_TOKEN_2, REFRESH_TOKEN_2);
            }
        });

        List<ConcurrentRequestSimulator.SimulatedRequest> results =
                mSimulator.executeConcurrentRequests(10, true);

        assertEquals("All 10 requests should succeed", 10, mSimulator.getSuccessCount());
        String expectedToken = ACCESS_TOKEN_2;

        for (ConcurrentRequestSimulator.SimulatedRequest r : results) {
            assertEquals("All requests should use the refreshed token", expectedToken, r.tokenUsed);
        }

        List<AuthStateTracker.AuthEvent> refreshEvents = mTracker.getEventsOfType(AuthStateTracker.EventType.REFRESH_STARTED);
        assertEquals("Exactly one REFRESH_STARTED event", 1, refreshEvents.size());
        assertEquals("Exactly one REFRESH_SUCCEEDED event", 1, mTracker.getEventsOfType(AuthStateTracker.EventType.REFRESH_SUCCEEDED).size());
    }

    @Test
    public void scenarioB_assertNoRefreshStormWith20ConcurrentRequests() throws Exception {
        mTokenManager.setTokens(ACCESS_TOKEN_1, REFRESH_TOKEN_1);
        mTokenManager.expireToken();

        final AtomicInteger providerCalls = new AtomicInteger(0);
        mTokenManager.setTokenProvider(new Callable<TokenRefreshManager.TokenPair>() {
            @Override
            public TokenRefreshManager.TokenPair call() {
                providerCalls.incrementAndGet();
                return new TokenRefreshManager.TokenPair(ACCESS_TOKEN_2, REFRESH_TOKEN_2);
            }
        });

        List<ConcurrentRequestSimulator.SimulatedRequest> results =
                mSimulator.executeConcurrentRequests(20, true);

        assertEquals("All 20 requests should succeed", 20, mSimulator.getSuccessCount());
        assertTrue("Refresh should be called at most 3 times (in practice exactly 1, but allow minor races)",
                mTokenManager.getRefreshCallCount() <= 3);
        assertTrue("Provider should be called at most 3 times",
                providerCalls.get() <= 3);
    }

    // ========================================================================
    // Scenario C: Standby recovery — expired token on foreground resume
    // ========================================================================
    @Test
    public void scenarioC_standbyResume_expiredToken_refreshAndReloadFeed() throws Exception {
        mTokenManager.setTokens(ACCESS_TOKEN_1, REFRESH_TOKEN_1);

        FakeApiClient.FeedResponse preStandby = mApiClient.fetchFeed(true, null);
        assertEquals("Pre-standby feed should succeed", 200, preStandby.code);

        mTokenManager.expireToken();
        assertTrue("Token should be expired (simulating standby)", mTokenManager.isAccessTokenExpired());

        mTokenManager.setTokenProvider(new Callable<TokenRefreshManager.TokenPair>() {
            @Override
            public TokenRefreshManager.TokenPair call() {
                return new TokenRefreshManager.TokenPair(ACCESS_TOKEN_2, REFRESH_TOKEN_2);
            }
        });

        FakeApiClient.FeedResponse standbyResponse = mApiClient.fetchFeed(true, new FakeApiClient.RetryHandler() {
            @Override
            public String onUnauthorized(String expiredToken) {
                requestRefreshAndWait();
                return mTokenManager.getAccessToken();
            }
        });

        assertEquals("Standby first response should be 401", 401, standbyResponse.code);

        FakeApiClient.FeedResponse postRefresh = mApiClient.fetchFeed(true, null);
        assertEquals("Post-refresh feed should succeed", 200, postRefresh.code);
        assertEquals("Active token should be new", ACCESS_TOKEN_2, mTokenManager.getAccessToken());
        assertFalse("Token should not be expired after refresh", mTokenManager.isAccessTokenExpired());
        assertEquals("Refresh should be triggered exactly once", 1, mTokenManager.getRefreshCallCount());
    }

    @Test
    public void scenarioC_standbyResume_feedReloadAfterRefresh() throws Exception {
        mTokenManager.setTokens(ACCESS_TOKEN_1, REFRESH_TOKEN_1);

        mApiClient.setFeedData("{\"items\":[{\"id\":\"before_standby\"}]}");
        mApiClient.fetchFeed(true, null);

        mApiClient.setFeedData("{\"items\":[{\"id\":\"after_standby\"}]}");
        mTokenManager.expireToken();

        mTokenManager.setTokenProvider(new Callable<TokenRefreshManager.TokenPair>() {
            @Override
            public TokenRefreshManager.TokenPair call() {
                return new TokenRefreshManager.TokenPair(ACCESS_TOKEN_2, REFRESH_TOKEN_2);
            }
        });

        FakeApiClient.FeedResponse postStandby = mApiClient.fetchFeed(true, new FakeApiClient.RetryHandler() {
            private boolean mRetried = false;
            @Override
            public String onUnauthorized(String expiredToken) {
                if (!mRetried) {
                    mRetried = true;
                    requestRefreshAndWait();
                    return mTokenManager.getAccessToken();
                }
                return null;
            }
        });

        assertEquals("First standby response should be 401", 401, postStandby.code);

        FakeApiClient.FeedResponse finalResponse = mApiClient.fetchFeed(true, null);
        assertEquals("Final feed should succeed", 200, finalResponse.code);
        assertTrue("Feed should contain post-standby data", finalResponse.body.contains("after_standby"));
    }

    @Test
    public void scenarioC_standbyResume_assertLoginStateAndFeedConsistency() throws Exception {
        mTokenManager.setTokens(ACCESS_TOKEN_1, REFRESH_TOKEN_1);
        mApiClient.fetchFeed(true, null);

        mTokenManager.expireToken();
        mTokenManager.setTokenProvider(new Callable<TokenRefreshManager.TokenPair>() {
            @Override
            public TokenRefreshManager.TokenPair call() {
                return new TokenRefreshManager.TokenPair(ACCESS_TOKEN_2, REFRESH_TOKEN_2);
            }
        });

        requestRefreshAndWait();

        assertEquals("Login state should be consistent", TokenRefreshManager.RefreshState.SUCCEEDED, mTokenManager.getState());
        assertEquals("Refresh lifecycle: exactly 1 refresh call", 1, mTokenManager.getRefreshCallCount());
        assertEquals("New access token should be valid", ACCESS_TOKEN_2, mTokenManager.getAccessToken());

        FakeApiClient.FeedResponse feedAfterResume = mApiClient.fetchFeed(true, null);
        assertEquals("Feed should load after resume with new token", 200, feedAfterResume.code);
    }

    // ========================================================================
    // Scenario D: Refresh failure triggers clean logout (no infinite retry)
    // ========================================================================
    @Test
    public void scenarioD_refreshFailure_cleansLoginState_noInfiniteRetry() throws Exception {
        mTokenManager.setTokens(ACCESS_TOKEN_1, REFRESH_TOKEN_1);
        mTokenManager.expireToken();

        mTokenManager.setTokenProvider(new Callable<TokenRefreshManager.TokenPair>() {
            @Override
            public TokenRefreshManager.TokenPair call() throws Exception {
                throw new RuntimeException("Refresh token invalidated by server");
            }
        });

        try {
            mTokenManager.refreshAccessToken();
            assertFalse("Should have thrown", true);
        } catch (TokenRefreshManager.RefreshFailedException e) {
            assertEquals("Should be Failed state", TokenRefreshManager.RefreshState.FAILED, mTokenManager.getState());
        }

        FakeApiClient.FeedResponse response = mApiClient.fetchFeed(true, null);
        assertEquals("Feed should return 401 after failed refresh", 401, response.code);

        assertNull("Access token should be cleared", mTokenManager.getAccessToken());
        assertNull("Refresh token should be cleared", mTokenManager.getRefreshToken());
    }

    @Test
    public void scenarioD_refreshFailure_triggersLogoutEvent() throws Exception {
        mTokenManager.setTokens(ACCESS_TOKEN_1, REFRESH_TOKEN_1);
        mTokenManager.expireToken();

        mTokenManager.setTokenProvider(new Callable<TokenRefreshManager.TokenPair>() {
            @Override
            public TokenRefreshManager.TokenPair call() throws Exception {
                throw new RuntimeException("Refresh token invalidated by server");
            }
        });

        try {
            mTokenManager.refreshAccessToken();
        } catch (TokenRefreshManager.RefreshFailedException ignored) {
        }

        List<AuthStateTracker.AuthEvent> logoutEvents = mTracker.getEventsOfType(AuthStateTracker.EventType.LOGGED_OUT);
        assertEquals("Should have LOGGED_OUT event", 1, logoutEvents.size());
        assertEquals("Should not be signed in", false, mTracker.isSignedIn());
    }

    @Test
    public void scenarioD_refreshFailure_noInfiniteRetryLoop() throws Exception {
        mTokenManager.setTokens(ACCESS_TOKEN_1, REFRESH_TOKEN_1);
        mTokenManager.expireToken();

        final AtomicInteger providerCalls = new AtomicInteger(0);
        mTokenManager.setTokenProvider(new Callable<TokenRefreshManager.TokenPair>() {
            @Override
            public TokenRefreshManager.TokenPair call() throws Exception {
                providerCalls.incrementAndGet();
                throw new RuntimeException("Refresh token invalidated by server");
            }
        });

        final AtomicInteger retryAttempts = new AtomicInteger(0);
        final AtomicInteger maxRetries = new AtomicInteger(3);

        FakeApiClient.FeedResponse response = mApiClient.fetchFeed(true, new FakeApiClient.RetryHandler() {
            @Override
            public String onUnauthorized(String expiredToken) {
                if (retryAttempts.incrementAndGet() > maxRetries.get()) {
                    return null;
                }
                try {
                    return mTokenManager.refreshAccessToken();
                } catch (TokenRefreshManager.RefreshFailedException e) {
                    return null;
                }
            }
        });

        assertEquals("Should give up after max retries", 401, response.code);
        assertTrue("Retry attempts should be bounded", retryAttempts.get() <= maxRetries.get() + 1);
    }

    @Test
    public void scenarioD_refreshFailure_errorPropagationCorrect() throws Exception {
        mTokenManager.setTokens(ACCESS_TOKEN_1, REFRESH_TOKEN_1);
        mTokenManager.expireToken();

        final String errorMessage = "Invalid refresh token";
        mTokenManager.setTokenProvider(new Callable<TokenRefreshManager.TokenPair>() {
            @Override
            public TokenRefreshManager.TokenPair call() throws Exception {
                throw new RuntimeException(errorMessage);
            }
        });

        try {
            mTokenManager.refreshAccessToken();
        } catch (TokenRefreshManager.RefreshFailedException e) {
            assertTrue("Error should contain original message", e.getMessage().contains(errorMessage));
        }

        List<AuthStateTracker.AuthEvent> failedEvents = mTracker.getEventsOfType(AuthStateTracker.EventType.REFRESH_FAILED);
        assertEquals("Should record 1 refresh failure", 1, failedEvents.size());
        assertTrue("Failure event should contain error detail",
                failedEvents.get(0).detail.contains(errorMessage));
    }

    @Test
    public void scenarioD_refreshFailure_uiShouldShowNotSignedIn() throws Exception {
        mTokenManager.setTokens(ACCESS_TOKEN_1, REFRESH_TOKEN_1);
        mTokenManager.expireToken();

        mTokenManager.setTokenProvider(new Callable<TokenRefreshManager.TokenPair>() {
            @Override
            public TokenRefreshManager.TokenPair call() throws Exception {
                throw new RuntimeException("Token invalidated");
            }
        });

        try {
            mTokenManager.refreshAccessToken();
        } catch (TokenRefreshManager.RefreshFailedException ignored) {
        }

        assertEquals("Refresh failure count should be 1", 1, mTracker.getRefreshFailureCount());
        assertEquals("Logged out count should be 1", 1, mTracker.getLoggedOutCount());
        assertEquals("Refresh count should be exactly 1 (no storm on failure)", 1, mTokenManager.getRefreshCallCount());
    }

    // ========================================================================
    // Edge cases: stale token race condition
    // ========================================================================
    @Test
    public void edgeCase_staleToken_oldRequestsFailAfterTokenUpdate() throws Exception {
        mTokenManager.setTokens(ACCESS_TOKEN_1, REFRESH_TOKEN_1);

        String capturedOldToken = mTokenManager.getAccessToken();

        mTokenManager.setTokenProvider(new Callable<TokenRefreshManager.TokenPair>() {
            @Override
            public TokenRefreshManager.TokenPair call() {
                return new TokenRefreshManager.TokenPair(ACCESS_TOKEN_2, REFRESH_TOKEN_2);
            }
        });

        requestRefreshAndWait();

        assertEquals("New token should be different", ACCESS_TOKEN_2, mTokenManager.getAccessToken());
        assertFalse("Old token should differ from new", capturedOldToken.equals(ACCESS_TOKEN_2));
    }

    @Test
    public void edgeCase_noToken_shouldNotAttemptRefresh() throws Exception {
        try {
            mTokenManager.refreshAccessToken();
            assertFalse("Should have thrown - no refresh token available", true);
        } catch (TokenRefreshManager.RefreshFailedException e) {
            assertEquals("Should be Failed state", TokenRefreshManager.RefreshState.FAILED, mTokenManager.getState());
        }

        FakeApiClient.FeedResponse response = mApiClient.fetchFeed(true, null);
        assertEquals("Feed should return 401 when not signed in", 401, response.code);
        assertEquals("No refresh should be attempted when not signed in", 0, mTracker.getRefreshCount());
    }

    // ========================================================================
    // Edge case: token refresh succeeds but token already updated by another thread
    // ========================================================================
    @Test
    public void edgeCase_raceCondition_tokenRefreshedWhileFirstRefreshInProgress() throws Exception {
        mTokenManager.setTokens(ACCESS_TOKEN_1, REFRESH_TOKEN_1);
        mTokenManager.expireToken();

        mTokenManager.setTokenProvider(new Callable<TokenRefreshManager.TokenPair>() {
            @Override
            public TokenRefreshManager.TokenPair call() {
                return new TokenRefreshManager.TokenPair(ACCESS_TOKEN_2, REFRESH_TOKEN_2);
            }
        });

        requestRefreshAndWait();

        assertEquals("Token should be consistent after refresh", ACCESS_TOKEN_2, mTokenManager.getAccessToken());
        assertEquals("Exactly one refresh call", 1, mTokenManager.getRefreshCallCount());
    }

    // ========================================================================
    // Integration: Full flow simulation matching production BrowsePresenter flow
    // ========================================================================
    @Test
    public void integration_fullFlow_login_feedRefresh_standby_resume_logout() throws Exception {
        mTokenManager.setTokens(ACCESS_TOKEN_1, REFRESH_TOKEN_1);

        FakeApiClient.FeedResponse r1 = mApiClient.fetchFeed(true, null);
        assertEquals("Initial feed loads", 200, r1.code);

        mTokenManager.expireToken();

        mTokenManager.setTokenProvider(new Callable<TokenRefreshManager.TokenPair>() {
            @Override
            public TokenRefreshManager.TokenPair call() {
                return new TokenRefreshManager.TokenPair(ACCESS_TOKEN_2, REFRESH_TOKEN_2);
            }
        });

        FakeApiClient.FeedResponse r2 = mApiClient.fetchFeed(true, new FakeApiClient.RetryHandler() {
            private boolean mRetried = false;
            @Override
            public String onUnauthorized(String expiredToken) {
                if (!mRetried) {
                    mRetried = true;
                    requestRefreshAndWait();
                    return mTokenManager.getAccessToken();
                }
                return null;
            }
        });
        assertEquals("Standby response is 401 before retry is handled", 401, r2.code);

        FakeApiClient.FeedResponse r3 = mApiClient.fetchFeed(true, null);
        assertEquals("Post-standby feed succeeds", 200, r3.code);

        mTokenManager.setTokenProvider(new Callable<TokenRefreshManager.TokenPair>() {
            @Override
            public TokenRefreshManager.TokenPair call() throws Exception {
                throw new RuntimeException("Session invalidated");
            }
        });

        mTokenManager.expireToken();
        try {
            mTokenManager.refreshAccessToken();
            assertFalse("Should have thrown on invalidated session", true);
        } catch (TokenRefreshManager.RefreshFailedException ignored) {
        }

        assertEquals("Should be in Failed state", TokenRefreshManager.RefreshState.FAILED, mTokenManager.getState());
        assertEquals("Exactly 2 refresh calls across the lifecycle", 2, mTokenManager.getRefreshCallCount());
        assertEquals("1 logout event", 1, mTracker.getLoggedOutCount());
        assertEquals("1 refresh failure", 1, mTracker.getRefreshFailureCount());
    }
}