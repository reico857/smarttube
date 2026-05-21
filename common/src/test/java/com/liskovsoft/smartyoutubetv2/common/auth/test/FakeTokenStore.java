package com.liskovsoft.smartyoutubetv2.common.auth.test;

import java.util.concurrent.atomic.AtomicInteger;

public class FakeTokenStore {
    private String accessToken;
    private String refreshToken;
    private long accessTokenExpiryTimeMs;
    private final AtomicInteger refreshCallCount = new AtomicInteger(0);
    private final AtomicInteger accessTokenUpdateCount = new AtomicInteger(0);
    private boolean refreshShouldFail = false;

    public FakeTokenStore() {
        // Default: no token
    }

    public void setTokens(String accessToken, String refreshToken, long validityDurationMs) {
        this.accessToken = accessToken;
        this.refreshToken = refreshToken;
        this.accessTokenExpiryTimeMs = System.currentTimeMillis() + validityDurationMs;
        accessTokenUpdateCount.incrementAndGet();
    }

    public String getAccessToken() {
        return accessToken;
    }

    public String getRefreshToken() {
        return refreshToken;
    }

    public boolean isAccessTokenExpired() {
        return System.currentTimeMillis() >= accessTokenExpiryTimeMs;
    }

    public void expireAccessTokenImmediately() {
        this.accessTokenExpiryTimeMs = System.currentTimeMillis() - 1000;
    }

    public int getRefreshCallCount() {
        return refreshCallCount.get();
    }

    public int getAccessTokenUpdateCount() {
        return accessTokenUpdateCount.get();
    }

    public void setRefreshShouldFail(boolean shouldFail) {
        this.refreshShouldFail = shouldFail;
    }

    public boolean refreshToken() {
        refreshCallCount.incrementAndGet();
        
        if (refreshShouldFail) {
            return false;
        }
        
        // Refresh success: generate new tokens
        this.accessToken = "new_access_token_" + refreshCallCount.get();
        this.accessTokenExpiryTimeMs = System.currentTimeMillis() + 3600000; // 1 hour
        accessTokenUpdateCount.incrementAndGet();
        return true;
    }

    public void clearTokens() {
        this.accessToken = null;
        this.refreshToken = null;
        this.accessTokenExpiryTimeMs = 0;
    }
}
