package com.liskovsoft.smartyoutubetv2.common.auth.test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public class FakeApiService {
    private final FakeSignInService signInService;
    private final FakeTokenStore tokenStore;
    private final AtomicInteger requestCount = new AtomicInteger(0);
    private final AtomicInteger retryCount = new AtomicInteger(0);
    private final List<String> requestTokens = new ArrayList<>();
    private boolean shouldReturn401 = false;

    public FakeApiService(FakeSignInService signInService, FakeTokenStore tokenStore) {
        this.signInService = signInService;
        this.tokenStore = tokenStore;
    }

    public static class ApiResponse {
        public final boolean success;
        public final int statusCode;
        public final String data;

        public ApiResponse(boolean success, int statusCode, String data) {
            this.success = success;
            this.statusCode = statusCode;
            this.data = data;
        }
    }

    public ApiResponse makeApiRequest(String endpoint) {
        return makeApiRequest(endpoint, true);
    }

    public ApiResponse makeApiRequest(String endpoint, boolean autoRetry) {
        requestCount.incrementAndGet();
        String currentToken = tokenStore.getAccessToken();
        requestTokens.add(currentToken);

        // Check if token is expired or we should force 401
        if (shouldReturn401 || (currentToken != null && tokenStore.isAccessTokenExpired())) {
            if (autoRetry) {
                retryCount.incrementAndGet();
                
                // Try to refresh token
                boolean refreshSuccess = signInService.refreshToken();
                
                if (refreshSuccess) {
                    // Retry the request with new token
                    String newToken = tokenStore.getAccessToken();
                    requestTokens.add(newToken);
                    return new ApiResponse(true, 200, "Data from " + endpoint);
                } else {
                    // Refresh failed
                    return new ApiResponse(false, 401, "Unauthorized - Refresh failed");
                }
            } else {
                return new ApiResponse(false, 401, "Unauthorized");
            }
        }

        if (currentToken == null) {
            return new ApiResponse(false, 401, "Unauthorized - No token");
        }

        return new ApiResponse(true, 200, "Data from " + endpoint);
    }

    public void setShouldReturn401(boolean shouldReturn401) {
        this.shouldReturn401 = shouldReturn401;
    }

    public int getRequestCount() {
        return requestCount.get();
    }

    public int getRetryCount() {
        return retryCount.get();
    }

    public List<String> getRequestTokens() {
        return new ArrayList<>(requestTokens);
    }

    public void resetStats() {
        requestCount.set(0);
        retryCount.set(0);
        requestTokens.clear();
        shouldReturn401 = false;
    }
}
