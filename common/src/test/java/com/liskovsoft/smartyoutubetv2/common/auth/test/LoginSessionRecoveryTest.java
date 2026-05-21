package com.liskovsoft.smartyoutubetv2.common.auth.test;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Login session recovery tests for Android TV long-lifecycle scenarios.
 *
 * Simulates the real-world behaviors observed on Android TV devices where:
 * - Apps are rarely killed, staying in memory for weeks
 * - Network changes (WiFi to Ethernet, VPN on/off) trigger re-auth
 * - System hibernation clears in-memory state but retains SharedPreferences
 * - Multiple fragments/activities reference stale auth state
 *
 * These tests focus on the state machine transitions that must be correct
 * for the app to recover without user-visible errors.
 */
public class LoginSessionRecoveryTest {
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
        mTracker.reset();
    }

    @Test
    public void recovery_longStandby_tokenExpired_autoRefreshOnNextRequest() throws Exception {
        mTokenManager.setTokens("access_pre_standby", "refresh_pre_standby");
        mTokenManager.setTokenExpiryMs(60_000);

        FakeApiClient.FeedResponse r1 = mApiClient.fetchFeed(true, null);
        assertEquals("Feed before standby succeeds", 200, r1.code);

        mTokenManager.expireToken();

        mTokenManager.setTokenProvider(new Callable<TokenRefreshManager.TokenPair>() {
            @Override
            public TokenRefreshManager.TokenPair call() {
                return new TokenRefreshManager.TokenPair("access_post_standby", "refresh_post_standby");
            }
        });

        FakeApiClient.FeedResponse r2 = mApiClient.fetchFeed(true, new FakeApiClient.RetryHandler() {
            private boolean mRetried = false;
            @Override
            public String onUnauthorized(String expiredToken) {
                if (!mRetried) {
                    mRetried = true;
                    try {
                        return mTokenManager.refreshAccessToken();
                    } catch (TokenRefreshManager.RefreshFailedException e) {
                        return null;
                    }
                }
                return null;
            }
        });

        assertEquals("First post-standby request gets 401", 401, r2.code);

        FakeApiClient.FeedResponse r3 = mApiClient.fetchFeed(true, null);
        assertEquals("Second post-standby request succeeds with new token", 200, r3.code);

        assertEquals("Exactly 1 refresh triggered", 1, mTokenManager.getRefreshCallCount());
        assertEquals("New token in use", "access_post_standby", mTokenManager.getAccessToken());
    }

    @Test
    public void recovery_networkSwitch_tokenValidAfterNetworkChange() throws Exception {
        mTokenManager.setTokens("access_net", "refresh_net");
        mTokenManager.setTokenExpiryMs(60_000);

        FakeApiClient.FeedResponse r1 = mApiClient.fetchFeed(true, null);
        assertEquals("Feed before network switch succeeds", 200, r1.code);

        mApiClient.setMaxFailBeforeSuccess(2);

        FakeApiClient.FeedResponse r2 = mApiClient.fetchFeed(true, null);
        assertEquals("First request after switch fails with 500", 500, r2.code);

        FakeApiClient.FeedResponse r3 = mApiClient.fetchFeed(true, null);
        assertEquals("Second request after switch fails with 500", 500, r3.code);

        FakeApiClient.FeedResponse r4 = mApiClient.fetchFeed(true, null);
        assertEquals("Third request after switch succeeds", 200, r4.code);

        assertEquals("Token unchanged - not an auth issue", "access_net", mTokenManager.getAccessToken());
        assertEquals("No refresh triggered - not an auth issue", 0, mTokenManager.getRefreshCallCount());
    }

    @Test
    public void recovery_networkSwitchAndTokenExpired_handlesBoth() throws Exception {
        mTokenManager.setTokens("access_old", "refresh_old");
        mTokenManager.expireToken();
        mApiClient.setMaxFailBeforeSuccess(1);

        mTokenManager.setTokenProvider(new Callable<TokenRefreshManager.TokenPair>() {
            @Override
            public TokenRefreshManager.TokenPair call() {
                return new TokenRefreshManager.TokenPair("access_new", "refresh_new");
            }
        });

        FakeApiClient.FeedResponse r1 = mApiClient.fetchFeed(true, new FakeApiClient.RetryHandler() {
            private boolean mRetried = false;
            @Override
            public String onUnauthorized(String expiredToken) {
                if (!mRetried) {
                    mRetried = true;
                    try {
                        return mTokenManager.refreshAccessToken();
                    } catch (TokenRefreshManager.RefreshFailedException e) {
                        return null;
                    }
                }
                return null;
            }
        });

        assertEquals("Token expired + network glitch = 401 then retry", 401, r1.code);
    }

    @Test
    public void recovery_statePersistence_tokenSurvives() throws Exception {
        mTokenManager.setTokens("access_persist", "refresh_persist");

        String savedAccess = mTokenManager.getAccessToken();
        String savedRefresh = mTokenManager.getRefreshToken();

        assertEquals("access_persist", savedAccess);
        assertEquals("refresh_persist", savedRefresh);

        mTokenManager.clearTokens();
        assertNull("Tokens cleared", mTokenManager.getAccessToken());

        mTokenManager.setTokens(savedAccess, savedRefresh);
        assertEquals("Tokens restored from storage", "access_persist", mTokenManager.getAccessToken());
        assertEquals("Refresh token restored", "refresh_persist", mTokenManager.getRefreshToken());
    }

    @Test
    public void recovery_appKilledAndRestarted_tokensReloaded_autoRefreshIfExpired() throws Exception {
        mTokenManager.setTokens("access_stored", "refresh_stored");
        mTokenManager.expireToken();
        mTokenManager.clearTokens();

        mTokenManager.setTokens("access_stored", "refresh_stored");
        assertTrue("Token expired after reload", mTokenManager.isAccessTokenExpired());

        mTokenManager.setTokenProvider(new Callable<TokenRefreshManager.TokenPair>() {
            @Override
            public TokenRefreshManager.TokenPair call() {
                return new TokenRefreshManager.TokenPair("access_restored", "refresh_restored");
            }
        });

        mTokenManager.refreshAccessToken();

        assertEquals("Token refreshed on restart", "access_restored", mTokenManager.getAccessToken());
        assertEquals(1, mTokenManager.getRefreshCallCount());
    }

    @Test
    public void recovery_multipleActivities_referenceSameTokenState() throws Exception {
        mTokenManager.setTokens("access_shared", "refresh_shared");

        FakeApiClient.FeedResponse activity1 = mApiClient.fetchFeed(true, null);
        FakeApiClient.FeedResponse activity2 = mApiClient.fetchFeed(true, null);

        assertEquals("Both activities use same token", 200, activity1.code);
        assertEquals("Both activities use same token", 200, activity2.code);
        assertEquals("access_shared", mApiClient.getRequestHistory().get(0).tokenUsed);
        assertEquals("access_shared", mApiClient.getRequestHistory().get(1).tokenUsed);
    }

    @Test
    public void recovery_tokenExpiresDuringUserBrowsing_retryTransparent() throws Exception {
        mTokenManager.setTokens("access_browse", "refresh_browse");

        FakeApiClient.FeedResponse r1 = mApiClient.fetchFeed(true, null);
        assertEquals(200, r1.code);

        mTokenManager.expireToken();

        mTokenManager.setTokenProvider(new Callable<TokenRefreshManager.TokenPair>() {
            @Override
            public TokenRefreshManager.TokenPair call() {
                return new TokenRefreshManager.TokenPair("access_browse_v2", "refresh_browse_v2");
            }
        });

        final AtomicBoolean refreshCalled = new AtomicBoolean(false);
        FakeApiClient.FeedResponse r2 = mApiClient.fetchFeed(true, new FakeApiClient.RetryHandler() {
            @Override
            public String onUnauthorized(String expiredToken) {
                if (!refreshCalled.getAndSet(true)) {
                    try {
                        return mTokenManager.refreshAccessToken();
                    } catch (TokenRefreshManager.RefreshFailedException e) {
                        return null;
                    }
                }
                return null;
            }
        });

        assertEquals(401, r2.code);
        assertTrue("Refresh was triggered", refreshCalled.get());

        FakeApiClient.FeedResponse r3 = mApiClient.fetchFeed(true, null);
        assertEquals("Next feed loads with new token", 200, r3.code);
        assertEquals("access_browse_v2", mTokenManager.getAccessToken());
    }

    @Test
    public void recovery_fragmentLifecycle_preservesAuthState() throws Exception {
        mTokenManager.setTokens("access_fragment", "refresh_fragment");

        FakeApiClient.FeedResponse r1 = mApiClient.fetchFeed(true, null);
        assertEquals(200, r1.code);

        mTokenManager.clearTokens();
        assertNull("Simulating fragment destroyed, token cleared from memory", mTokenManager.getAccessToken());

        mTokenManager.setTokens("access_fragment", "refresh_fragment");
        assertTrue("Token expired after fragment recreated", mTokenManager.isAccessTokenExpired());

        mTokenManager.setTokenProvider(new Callable<TokenRefreshManager.TokenPair>() {
            @Override
            public TokenRefreshManager.TokenPair call() {
                return new TokenRefreshManager.TokenPair("access_fragment_v2", "refresh_fragment_v2");
            }
        });

        mTokenManager.refreshAccessToken();
        assertEquals("Fragment lifecycle recovery succeeds", "access_fragment_v2", mTokenManager.getAccessToken());
    }

    @Test
    public void recovery_tvHibernates_tokenExpired_noCrashOnResume() throws Exception {
        mTokenManager.setTokens("access_hibernate", "refresh_hibernate");
        mTokenManager.expireToken();

        mTokenManager.setTokenProvider(new Callable<TokenRefreshManager.TokenPair>() {
            @Override
            public TokenRefreshManager.TokenPair call() {
                return new TokenRefreshManager.TokenPair("access_after_hibernate", "refresh_after_hibernate");
            }
        });

        FakeApiClient.FeedResponse r1 = mApiClient.fetchFeed(true, new FakeApiClient.RetryHandler() {
            @Override
            public String onUnauthorized(String expiredToken) {
                try {
                    return mTokenManager.refreshAccessToken();
                } catch (TokenRefreshManager.RefreshFailedException e) {
                    return null;
                }
            }
        });

        assertEquals(401, r1.code);
        assertEquals(1, mTokenManager.getRefreshCallCount());
        assertEquals("access_after_hibernate", mTokenManager.getAccessToken());
    }

    @Test
    public void recovery_tokenRefreshFailsDuringResume_crashFree() throws Exception {
        mTokenManager.setTokens("access_crash", "refresh_crash");
        mTokenManager.expireToken();

        mTokenManager.setTokenProvider(new Callable<TokenRefreshManager.TokenPair>() {
            @Override
            public TokenRefreshManager.TokenPair call() throws Exception {
                throw new RuntimeException("Server unreachable during resume");
            }
        });

        try {
            mTokenManager.refreshAccessToken();
            assertFalse("Should have thrown", true);
        } catch (TokenRefreshManager.RefreshFailedException e) {
        }

        assertEquals("App survives failed refresh on resume", TokenRefreshManager.RefreshState.FAILED, mTokenManager.getState());
        assertEquals("Exactly 1 refresh attempt, no infinite retry", 1, mTokenManager.getRefreshCallCount());
    }
}