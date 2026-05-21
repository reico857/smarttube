package com.liskovsoft.smartyoutubetv2.common.auth.test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Simulates concurrent API requests to test refresh storm behavior.
 *
 * Mirrors the scenario where multiple RxJava network calls simultaneously
 * encounter 401 responses, all attempting to trigger a token refresh.
 */
public class ConcurrentRequestSimulator {
    private final FakeApiClient mApiClient;
    private final TokenRefreshManager mTokenManager;
    private final AuthStateTracker mTracker;
    private final AtomicInteger mRequestIdSeq = new AtomicInteger(0);
    private final List<SimulatedRequest> mResults = new ArrayList<>();

    public static class SimulatedRequest {
        public final int requestId;
        public final boolean success;
        public final int attemptsBeforeSuccess;
        public final String tokenUsed;
        public final String error;

        SimulatedRequest(int id, boolean success, int attempts, String token, String error) {
            this.requestId = id;
            this.success = success;
            this.attemptsBeforeSuccess = attempts;
            this.tokenUsed = token;
            this.error = error;
        }
    }

    public ConcurrentRequestSimulator(FakeApiClient apiClient,
                                      TokenRefreshManager tokenManager,
                                      AuthStateTracker tracker) {
        mApiClient = apiClient;
        mTokenManager = tokenManager;
        mTracker = tracker;
    }

    /**
     * Simulates N concurrent feed requests, all encountering 401 due to expired tokens.
     *
     * Each request independently attempts token refresh and retry.
     * The test verifies that only ONE refresh is actually performed,
     * while other waiters receive the refreshed token.
     */
    public List<SimulatedRequest> executeConcurrentRequests(int numRequests, boolean tokenExpired)
            throws InterruptedException {
        mResults.clear();
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(numRequests);
        ExecutorService executor = Executors.newFixedThreadPool(numRequests);

        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < numRequests; i++) {
            final int requestId = mRequestIdSeq.incrementAndGet();
            Future<?> future = executor.submit(new Runnable() {
                @Override
                public void run() {
                    try {
                        startLatch.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    }

                    int attempts = 0;
                    while (true) {
                        attempts++;
                        String currentToken = mTokenManager.getAccessToken();

                        if (currentToken == null || (tokenExpired && mTokenManager.isAccessTokenExpired())) {
                            mTracker.recordAuthError();

                            try {
                                String newToken = mTokenManager.refreshAccessToken();
                                mTracker.recordRetry();
                                currentToken = newToken;
                                continue;
                            } catch (TokenRefreshManager.RefreshFailedException e) {
                                synchronized (mResults) {
                                    mResults.add(new SimulatedRequest(requestId, false, attempts, currentToken, e.getMessage()));
                                }
                                doneLatch.countDown();
                                return;
                            }
                        }

                        FakeApiClient.FeedResponse response = mApiClient.fetchFeed(true, null);
                        synchronized (mResults) {
                            mResults.add(new SimulatedRequest(
                                    requestId,
                                    response.isSuccess(),
                                    attempts,
                                    currentToken,
                                    response.isSuccess() ? null : response.body
                            ));
                        }
                        doneLatch.countDown();
                        return;
                    }
                }
            });
            futures.add(future);
        }

        startLatch.countDown();
        doneLatch.await(30, TimeUnit.SECONDS);
        executor.shutdownNow();

        return new ArrayList<>(mResults);
    }

    public List<SimulatedRequest> getResults() {
        return mResults;
    }

    public int getSuccessCount() {
        int count = 0;
        for (SimulatedRequest r : mResults) {
            if (r.success) count++;
        }
        return count;
    }

    public int getFailureCount() {
        return mResults.size() - getSuccessCount();
    }
}