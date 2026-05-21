package com.liskovsoft.smartyoutubetv2.common.auth.test;

import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Simulates an API client that validates tokens and returns 401 for expired/missing tokens.
 *
 * Used to test the interaction between the token refresh system and API requests,
 * including concurrent request handling, retry logic, and stale token scenarios.
 */
public class FakeApiClient {
    private final TokenRefreshManager mTokenManager;
    private final AuthStateTracker mTracker;
    private final AtomicInteger mTotalRequests = new AtomicInteger(0);
    private final AtomicInteger mAuthErrors = new AtomicInteger(0);
    private final AtomicInteger mSuccessResponses = new AtomicInteger(0);
    private final CopyOnWriteArrayList<RequestRecord> mRequestHistory = new CopyOnWriteArrayList<>();
    private final AtomicReference<String> mFeedData = new AtomicReference<>("[]");
    private final AtomicInteger mCurrentFailCount = new AtomicInteger(0);
    private final AtomicInteger mMaxFailBeforeSuccess = new AtomicInteger(0);

    public static class RequestRecord {
        public final long timestampMs;
        public final String tokenUsed;
        public final int responseCode;
        public final String responseBody;

        RequestRecord(long timestampMs, String tokenUsed, int responseCode, String responseBody) {
            this.timestampMs = timestampMs;
            this.tokenUsed = tokenUsed;
            this.responseCode = responseCode;
            this.responseBody = responseBody;
        }

        @Override
        public String toString() {
            return "Request{token=" + maskToken(tokenUsed) + ", code=" + responseCode + "}";
        }

        private static String maskToken(String t) {
            if (t == null || t.length() <= 8) return t;
            return t.substring(0, 4) + "...";
        }
    }

    public FakeApiClient(TokenRefreshManager tokenManager, AuthStateTracker tracker) {
        mTokenManager = tokenManager;
        mTracker = tracker;
    }

    public void setFeedData(String data) {
        mFeedData.set(data);
    }

    public void setMaxFailBeforeSuccess(int count) {
        mMaxFailBeforeSuccess.set(count);
    }

    public int getTotalRequests() {
        return mTotalRequests.get();
    }

    public int getAuthErrors() {
        return mAuthErrors.get();
    }

    public int getSuccessResponses() {
        return mSuccessResponses.get();
    }

    public CopyOnWriteArrayList<RequestRecord> getRequestHistory() {
        return mRequestHistory;
    }

    /**
     * Simulates a feed request. If the token is expired, returns 401.
     * If a retry handler is provided, it attempts token refresh and retries.
     */
    public FeedResponse fetchFeed(boolean withAuth, final RetryHandler retryHandler) {
        mTotalRequests.incrementAndGet();
        int tryCount = 0;

        while (true) {
            tryCount++;
            String currentToken = mTokenManager.getAccessToken();

            if (withAuth && currentToken == null) {
                return recordAndReturn(tryCount, currentToken, 401, "{\"error\": \"Not signed in\"}");
            }

            if (withAuth && mTokenManager.isAccessTokenExpired()) {
                mAuthErrors.incrementAndGet();
                mTracker.recordAuthError();
                mRequestHistory.add(new RequestRecord(System.currentTimeMillis(), currentToken, 401, ""));

                if (retryHandler != null) {
                    String newToken = retryHandler.onUnauthorized(currentToken);
                    if (newToken != null) {
                        mTracker.recordRetry();
                        continue;
                    }
                }
                return new FeedResponse(401, "{\"error\": \"Token expired\"}");
            }

            if (mCurrentFailCount.get() < mMaxFailBeforeSuccess.get()) {
                mCurrentFailCount.incrementAndGet();
                mAuthErrors.incrementAndGet();
                mTracker.recordAuthError();
                mRequestHistory.add(new RequestRecord(System.currentTimeMillis(), currentToken, 500, ""));
                return new FeedResponse(500, "{\"error\": \"Internal error\"}");
            }

            mSuccessResponses.incrementAndGet();
            mRequestHistory.add(new RequestRecord(System.currentTimeMillis(), currentToken, 200, mFeedData.get()));
            return new FeedResponse(200, mFeedData.get());
        }
    }

    private FeedResponse recordAndReturn(int tries, String token, int code, String body) {
        mRequestHistory.add(new RequestRecord(System.currentTimeMillis(), token, code, body));
        return new FeedResponse(code, body);
    }

    public void reset() {
        mTotalRequests.set(0);
        mAuthErrors.set(0);
        mSuccessResponses.set(0);
        mRequestHistory.clear();
        mCurrentFailCount.set(0);
        mMaxFailBeforeSuccess.set(0);
    }

    public static class FeedResponse {
        public final int code;
        public final String body;

        FeedResponse(int code, String body) {
            this.code = code;
            this.body = body;
        }

        public boolean isSuccess() {
            return code == 200;
        }

        public boolean isUnauthorized() {
            return code == 401;
        }

        @Override
        public String toString() {
            return "FeedResponse{code=" + code + ", body='" + body + "'}";
        }
    }

    public interface RetryHandler {
        String onUnauthorized(String expiredToken);
    }
}