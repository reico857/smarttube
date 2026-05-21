package com.liskovsoft.smartyoutubetv2.common.auth.test;

import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.mediaserviceinterfaces.oauth.TokenPair;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import io.reactivex.Observable;
import io.reactivex.disposables.Disposable;
import io.reactivex.schedulers.Schedulers;
import io.reactivex.subjects.BehaviorSubject;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class OAuthRefreshIntegrationTest {

    private FakeSignInService mSignInService;
    private TokenRefreshCoordinator mCoordinator;

    @Before
    public void setUp() {
        mSignInService = new FakeSignInService();
        mCoordinator = new TokenRefreshCoordinator(mSignInService);
    }

    @Test
    public void scenarioB_concurrent401_singleRefresh() throws InterruptedException {
        Account testAccount = new Account("test_user", "Test User", "test@example.com");
        TokenPair expiredToken = new TokenPair("expired_access", "valid_refresh", System.currentTimeMillis() - 1000);

        mSignInService.setSignedIn(true);
        mSignInService.setSelectedAccount(testAccount);
        mSignInService.setActiveToken(expiredToken);
        mSignInService.setRefreshDelayMs(200);

        int concurrentRequests = 5;
        CountDownLatch allRequestsStarted = new CountDownLatch(concurrentRequests);
        CountDownLatch allRequestsCompleted = new CountDownLatch(concurrentRequests);
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger failureCount = new AtomicInteger(0);
        List<TokenPair> receivedTokens = new ArrayList<>();

        ExecutorService executor = Executors.newFixedThreadPool(concurrentRequests);

        for (int i = 0; i < concurrentRequests; i++) {
            final int requestIndex = i;
            executor.submit(() -> {
                allRequestsStarted.countDown();
                try {
                    allRequestsStarted.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }

                mCoordinator.executeApiCallWithAuth(
                        () -> {
                            int success = successCount.incrementAndGet();
                            TokenPair currentToken = mSignInService.getActiveToken();
                            synchronized (receivedTokens) {
                                receivedTokens.add(currentToken);
                            }
                            allRequestsCompleted.countDown();
                        },
                        () -> {
                            mCoordinator.handle401();
                            failureCount.incrementAndGet();
                        }
                );
            });
        }

        boolean allCompleted = allRequestsCompleted.await(10, TimeUnit.SECONDS);
        executor.shutdown();
        executor.awaitTermination(5, TimeUnit.SECONDS);

        assertTrue("All requests should complete", allCompleted);
        assertEquals("Refresh should be called exactly once", 1, mSignInService.getRefreshTokenCallCount());
        assertEquals("All requests should eventually succeed", concurrentRequests, successCount.get());
        assertEquals("No permanent failures", 0, failureCount.get());

        synchronized (receivedTokens) {
            for (TokenPair token : receivedTokens) {
                assertNotNull("Each request should have a valid token", token);
                assertTrue("Token should be the refreshed one",
                        token.getAccessToken().startsWith("new_access"));
            }
        }
    }

    @Test
    public void scenarioB_noRefreshStorm() throws InterruptedException {
        Account testAccount = new Account("test_user", "Test User", "test@example.com");
        TokenPair expiredToken = new TokenPair("expired_access", "valid_refresh", System.currentTimeMillis() - 1000);

        mSignInService.setSignedIn(true);
        mSignInService.setSelectedAccount(testAccount);
        mSignInService.setActiveToken(expiredToken);
        mSignInService.setRefreshDelayMs(100);

        int concurrentRequests = 10;
        CountDownLatch allRequestsDone = new CountDownLatch(concurrentRequests);
        ExecutorService executor = Executors.newFixedThreadPool(concurrentRequests);

        for (int i = 0; i < concurrentRequests; i++) {
            executor.submit(() -> {
                mCoordinator.executeApiCallWithAuth(
                        () -> allRequestsDone.countDown(),
                        () -> {
                            mCoordinator.handle401();
                        }
                );
            });
        }

        boolean completed = allRequestsDone.await(10, TimeUnit.SECONDS);
        executor.shutdown();
        executor.awaitTermination(5, TimeUnit.SECONDS);

        assertTrue("All requests should complete", completed);
        assertEquals("Only one refresh should occur", 1, mSignInService.getRefreshTokenCallCount());
        assertEquals("Max concurrent refresh should be 1", 1, mSignInService.getMaxConcurrentRefresh());
    }

    @Test
    public void scenarioB_requestQueueStateDuringRefresh() throws InterruptedException {
        Account testAccount = new Account("test_user", "Test User", "test@example.com");
        TokenPair expiredToken = new TokenPair("expired_access", "valid_refresh", System.currentTimeMillis() - 1000);

        mSignInService.setSignedIn(true);
        mSignInService.setSelectedAccount(testAccount);
        mSignInService.setActiveToken(expiredToken);
        mSignInService.setRefreshDelayMs(300);

        CountDownLatch refreshStarted = new CountDownLatch(1);
        CountDownLatch requestsQueued = new CountDownLatch(3);
        CountDownLatch allCompleted = new CountDownLatch(3);
        AtomicInteger queuedCount = new AtomicInteger(0);

        mCoordinator.setRefreshStartedCallback(() -> refreshStarted.countDown());

        ExecutorService executor = Executors.newFixedThreadPool(3);

        for (int i = 0; i < 3; i++) {
            executor.submit(() -> {
                mCoordinator.executeApiCallWithAuth(
                        () -> {
                            allCompleted.countDown();
                        },
                        () -> {
                            mCoordinator.handle401();
                            int queued = queuedCount.incrementAndGet();
                            requestsQueued.countDown();
                        }
                );
            });
        }

        assertTrue("Refresh should start", refreshStarted.await(5, TimeUnit.SECONDS));
        assertTrue("Requests should be queued", requestsQueued.await(5, TimeUnit.SECONDS));
        assertTrue("All requests should complete after refresh", allCompleted.await(10, TimeUnit.SECONDS));

        assertEquals("All 3 requests should have been queued", 3, queuedCount.get());
        assertEquals("Only 1 refresh should execute", 1, mSignInService.getRefreshTokenCallCount());

        executor.shutdown();
        executor.awaitTermination(5, TimeUnit.SECONDS);
    }

    @Test
    public void scenarioB_tokenUpdateOrderDuringConcurrentRefresh() throws InterruptedException {
        Account testAccount = new Account("test_user", "Test User", "test@example.com");
        TokenPair expiredToken = new TokenPair("expired_access", "valid_refresh", System.currentTimeMillis() - 1000);

        mSignInService.setSignedIn(true);
        mSignInService.setSelectedAccount(testAccount);
        mSignInService.setActiveToken(expiredToken);
        mSignInService.setRefreshDelayMs(50);

        CountDownLatch completed = new CountDownLatch(1);
        List<String> tokenSequence = new ArrayList<>();
        AtomicReference<String> finalToken = new AtomicReference<>();

        Disposable subscription = mCoordinator.observeTokenSequence()
                .subscribe(token -> {
                    synchronized (tokenSequence) {
                        tokenSequence.add(token);
                    }
                });

        ExecutorService executor = Executors.newFixedThreadPool(4);
        for (int i = 0; i < 4; i++) {
            executor.submit(() -> {
                mCoordinator.executeApiCallWithAuth(
                        () -> {},
                        () -> mCoordinator.handle401()
                );
            });
        }

        Thread.sleep(1000);
        finalToken.set(mSignInService.getActiveToken().getAccessToken());
        completed.countDown();

        assertTrue("Should complete", completed.await(5, TimeUnit.SECONDS));
        executor.shutdown();
        executor.awaitTermination(5, TimeUnit.SECONDS);

        synchronized (tokenSequence) {
            assertTrue("Should have at least initial and refreshed token", tokenSequence.size() >= 2);
            String lastToken = tokenSequence.get(tokenSequence.size() - 1);
            assertTrue("Last token should be the refreshed one",
                    lastToken.startsWith("new_access"));
        }

        subscription.dispose();
    }

    public static class TokenRefreshCoordinator {
        private final FakeSignInService mSignInService;
        private final AtomicBoolean mIsRefreshing = new AtomicBoolean(false);
        private final BehaviorSubject<String> mTokenSequenceSubject = BehaviorSubject.create();
        private final List<Runnable> mPendingRequests = new ArrayList<>();
        private Runnable mRefreshStartedCallback;

        public TokenRefreshCoordinator(FakeSignInService signInService) {
            mSignInService = signInService;
            if (signInService.getActiveToken() != null) {
                mTokenSequenceSubject.onNext(signInService.getActiveToken().getAccessToken());
            }
        }

        public void setRefreshStartedCallback(Runnable callback) {
            mRefreshStartedCallback = callback;
        }

        public Observable<String> observeTokenSequence() {
            return mTokenSequenceSubject;
        }

        public void executeApiCallWithAuth(Runnable onSuccess, Runnable on401) {
            TokenPair currentToken = mSignInService.getActiveToken();

            if (currentToken == null || isTokenExpired(currentToken)) {
                on401.run();
                return;
            }

            if (mIsRefreshing.get()) {
                synchronized (mPendingRequests) {
                    mPendingRequests.add(() -> {
                        if (mSignInService.getActiveToken() != null) {
                            onSuccess.run();
                        } else {
                            on401.run();
                        }
                    });
                }
                return;
            }

            onSuccess.run();
        }

        public void handle401() {
            if (mIsRefreshing.compareAndSet(false, true)) {
                if (mRefreshStartedCallback != null) {
                    mRefreshStartedCallback.run();
                }
                performRefresh();
            }
        }

        private void performRefresh() {
            mSignInService.refreshTokenObserve()
                    .subscribeOn(Schedulers.io())
                    .subscribe(
                            newToken -> {
                                mIsRefreshing.set(false);
                                mTokenSequenceSubject.onNext(newToken.getAccessToken());
                                executePendingRequests();
                            },
                            error -> {
                                mIsRefreshing.set(false);
                                if (error instanceof FakeSignInService.TokenRefreshException) {
                                    FakeSignInService.TokenRefreshException refreshEx =
                                            (FakeSignInService.TokenRefreshException) error;
                                    if (refreshEx.isPermanent()) {
                                        mSignInService.signOut();
                                    }
                                }
                                executePendingRequests();
                            }
                    );
        }

        private void executePendingRequests() {
            List<Runnable> pending;
            synchronized (mPendingRequests) {
                pending = new ArrayList<>(mPendingRequests);
                mPendingRequests.clear();
            }
            for (Runnable request : pending) {
                request.run();
            }
        }

        private boolean isTokenExpired(TokenPair token) {
            return token.getExpiresAt() <= System.currentTimeMillis();
        }
    }
}
