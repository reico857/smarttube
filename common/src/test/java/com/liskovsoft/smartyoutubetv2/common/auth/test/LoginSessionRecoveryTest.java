package com.liskovsoft.smartyoutubetv2.common.auth.test;

import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.mediaserviceinterfaces.oauth.TokenPair;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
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
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class LoginSessionRecoveryTest {

    private FakeSignInService mSignInService;
    private SessionRecoveryManager mRecoveryManager;
    private FeedLoader mFeedLoader;

    @Before
    public void setUp() {
        mSignInService = new FakeSignInService();
        mRecoveryManager = new SessionRecoveryManager(mSignInService);
        mFeedLoader = new FeedLoader(mRecoveryManager);
    }

    @Test
    public void scenarioC_standbyRecovery_tokenExpired_autoRefresh() throws InterruptedException {
        Account testAccount = new Account("test_user", "Test User", "test@example.com");
        TokenPair validToken = new TokenPair("valid_access", "valid_refresh", System.currentTimeMillis() + 3600_000);

        mSignInService.setSignedIn(true);
        mSignInService.setSelectedAccount(testAccount);
        mSignInService.setActiveToken(validToken);

        mRecoveryManager.onAppForeground();

        CountDownLatch recoveryComplete = new CountDownLatch(1);
        AtomicBoolean isRecovered = new AtomicBoolean(false);

        Disposable recoverySubscription = mRecoveryManager.observeRecoveryState()
                .filter(state -> state == SessionRecoveryManager.RecoveryState.RECOVERED)
                .subscribe(state -> {
                    isRecovered.set(true);
                    recoveryComplete.countDown();
                });

        assertTrue("Recovery should complete", recoveryComplete.await(5, TimeUnit.SECONDS));
        assertTrue("Should be in recovered state", isRecovered.get());
        assertTrue("Should still be signed in", mSignInService.isSigned());
        assertEquals("No refresh needed for valid token", 0, mSignInService.getRefreshTokenCallCount());

        recoverySubscription.dispose();
    }

    @Test
    public void scenarioC_standbyRecovery_tokenExpired_refreshOnForeground() throws InterruptedException {
        Account testAccount = new Account("test_user", "Test User", "test@example.com");
        TokenPair expiredToken = new TokenPair("expired_access", "valid_refresh", System.currentTimeMillis() - 1000);

        mSignInService.setSignedIn(true);
        mSignInService.setSelectedAccount(testAccount);
        mSignInService.setActiveToken(expiredToken);

        CountDownLatch refreshCompleted = new CountDownLatch(1);
        AtomicReference<TokenPair> refreshedToken = new AtomicReference<>();

        Disposable tokenSubscription = mRecoveryManager.observeTokenState()
                .filter(token -> token != null && token.getAccessToken().startsWith("new_access"))
                .subscribe(token -> {
                    refreshedToken.set(token);
                    refreshCompleted.countDown();
                });

        mRecoveryManager.onAppForeground();

        assertTrue("Token should be refreshed on foreground", refreshCompleted.await(5, TimeUnit.SECONDS));
        assertNotNull("Should have a new token", refreshedToken.get());
        assertEquals("Refresh should be called once", 1, mSignInService.getRefreshTokenCallCount());
        assertTrue("Should remain signed in", mSignInService.isSigned());

        tokenSubscription.dispose();
    }

    @Test
    public void scenarioC_feedReloadAfterRecovery() throws InterruptedException {
        Account testAccount = new Account("test_user", "Test User", "test@example.com");
        TokenPair expiredToken = new TokenPair("expired_access", "valid_refresh", System.currentTimeMillis() - 1000);

        mSignInService.setSignedIn(true);
        mSignInService.setSelectedAccount(testAccount);
        mSignInService.setActiveToken(expiredToken);

        CountDownLatch feedLoaded = new CountDownLatch(1);
        AtomicInteger feedLoadCount = new AtomicInteger(0);
        AtomicBoolean feedLoadSuccess = new AtomicBoolean(false);

        mFeedLoader.setFeedLoadCallback(() -> {
            feedLoadCount.incrementAndGet();
            feedLoadSuccess.set(true);
            feedLoaded.countDown();
        });

        Disposable recoverySubscription = mRecoveryManager.observeRecoveryState()
                .filter(state -> state == SessionRecoveryManager.RecoveryState.RECOVERED)
                .subscribe(state -> mFeedLoader.loadFeed());

        mRecoveryManager.onAppForeground();

        assertTrue("Feed should load after recovery", feedLoaded.await(5, TimeUnit.SECONDS));
        assertEquals("Feed should load exactly once", 1, feedLoadCount.get());
        assertTrue("Feed load should succeed", feedLoadSuccess.get());

        recoverySubscription.dispose();
    }

    @Test
    public void scenarioC_loginStateSyncAfterRecovery() throws InterruptedException {
        Account testAccount = new Account("test_user", "Test User", "test@example.com");
        TokenPair expiredToken = new TokenPair("expired_access", "valid_refresh", System.currentTimeMillis() - 1000);

        mSignInService.setSignedIn(true);
        mSignInService.setSelectedAccount(testAccount);
        mSignInService.setActiveToken(expiredToken);

        CountDownLatch stateSynced = new CountDownLatch(1);
        AtomicBoolean authStateMatches = new AtomicBoolean(false);

        Disposable authSubscription = mRecoveryManager.observeAuthState()
                .filter(auth -> auth)
                .subscribe(isAuthenticated -> {
                    boolean matches = isAuthenticated == mSignInService.isSigned();
                    authStateMatches.set(matches);
                    if (matches) {
                        stateSynced.countDown();
                    }
                });

        mRecoveryManager.onAppForeground();

        assertTrue("Auth state should sync", stateSynced.await(5, TimeUnit.SECONDS));
        assertTrue("Auth state should match SignInService state", authStateMatches.get());

        authSubscription.dispose();
    }

    @Test
    public void scenarioC_refreshLifecycle_onForeground() throws InterruptedException {
        Account testAccount = new Account("test_user", "Test User", "test@example.com");
        TokenPair expiredToken = new TokenPair("expired_access", "valid_refresh", System.currentTimeMillis() - 1000);

        mSignInService.setSignedIn(true);
        mSignInService.setSelectedAccount(testAccount);
        mSignInService.setActiveToken(expiredToken);

        CountDownLatch lifecycleComplete = new CountDownLatch(1);
        List<SessionRecoveryManager.LifecycleEvent> events = new ArrayList<>();

        Disposable lifecycleSubscription = mRecoveryManager.observeLifecycleEvents()
                .subscribe(event -> {
                    synchronized (events) {
                        events.add(event);
                    }
                    if (event == SessionRecoveryManager.LifecycleEvent.RECOVERY_COMPLETE) {
                        lifecycleComplete.countDown();
                    }
                });

        mRecoveryManager.onAppForeground();

        assertTrue("Lifecycle should complete", lifecycleComplete.await(5, TimeUnit.SECONDS));

        synchronized (events) {
            assertTrue("Should have FOREGROUND event",
                    events.contains(SessionRecoveryManager.LifecycleEvent.APP_FOREGROUND));
            assertTrue("Should have TOKEN_CHECK event",
                    events.contains(SessionRecoveryManager.LifecycleEvent.TOKEN_CHECK));
            assertTrue("Should have TOKEN_REFRESH event",
                    events.contains(SessionRecoveryManager.LifecycleEvent.TOKEN_REFRESH));
            assertTrue("Should have RECOVERY_COMPLETE event",
                    events.contains(SessionRecoveryManager.LifecycleEvent.RECOVERY_COMPLETE));
        }

        lifecycleSubscription.dispose();
    }

    @Test
    public void scenarioC_feedRequestStatusAfterRecovery() throws InterruptedException {
        Account testAccount = new Account("test_user", "Test User", "test@example.com");
        TokenPair expiredToken = new TokenPair("expired_access", "valid_refresh", System.currentTimeMillis() - 1000);

        mSignInService.setSignedIn(true);
        mSignInService.setSelectedAccount(testAccount);
        mSignInService.setActiveToken(expiredToken);

        CountDownLatch feedCompleted = new CountDownLatch(1);
        AtomicReference<FeedLoader.FeedState> finalState = new AtomicReference<>();

        Disposable feedSubscription = mFeedLoader.observeFeedState()
                .filter(state -> state != FeedLoader.FeedState.LOADING)
                .subscribe(state -> {
                    finalState.set(state);
                    feedCompleted.countDown();
                });

        mRecoveryManager.onAppForeground();
        mFeedLoader.loadFeed();

        assertTrue("Feed should complete", feedCompleted.await(5, TimeUnit.SECONDS));
        assertEquals("Feed should be in loaded state", FeedLoader.FeedState.LOADED, finalState.get());

        feedSubscription.dispose();
    }

    @Test
    public void scenarioC_standbyRecovery_refreshFailure_gracefulDegradation() throws InterruptedException {
        Account testAccount = new Account("test_user", "Test User", "test@example.com");
        TokenPair expiredToken = new TokenPair("expired_access", "expired_refresh", System.currentTimeMillis() - 1000);

        mSignInService.setSignedIn(true);
        mSignInService.setSelectedAccount(testAccount);
        mSignInService.setActiveToken(expiredToken);
        mSignInService.setRefreshShouldFail(true);

        CountDownLatch recoveryFailed = new CountDownLatch(1);
        AtomicBoolean isLoggedOut = new AtomicBoolean(false);

        Disposable authSubscription = mRecoveryManager.observeAuthState()
                .filter(auth -> !auth)
                .subscribe(isAuthenticated -> {
                    isLoggedOut.set(true);
                    recoveryFailed.countDown();
                });

        mRecoveryManager.onAppForeground();

        assertTrue("Should detect auth failure", recoveryFailed.await(5, TimeUnit.SECONDS));
        assertTrue("Should be logged out", isLoggedOut.get());
        assertFalse("SignInService should report signed out", mSignInService.isSigned());
        assertNull("Token should be cleared", mSignInService.getActiveToken());

        authSubscription.dispose();
    }

    public static class SessionRecoveryManager {
        private final FakeSignInService mSignInService;
        private final BehaviorSubject<RecoveryState> mRecoveryStateSubject = BehaviorSubject.createDefault(RecoveryState.IDLE);
        private final BehaviorSubject<TokenPair> mTokenStateSubject = BehaviorSubject.create();
        private final BehaviorSubject<Boolean> mAuthStateSubject = BehaviorSubject.createDefault(false);
        private final BehaviorSubject<LifecycleEvent> mLifecycleSubject = BehaviorSubject.create();
        private final AtomicBoolean mIsRecovering = new AtomicBoolean(false);

        public enum RecoveryState {
            IDLE, RECOVERING, RECOVERED, FAILED
        }

        public enum LifecycleEvent {
            APP_FOREGROUND, TOKEN_CHECK, TOKEN_REFRESH, TOKEN_VALID, RECOVERY_COMPLETE, RECOVERY_FAILED
        }

        public SessionRecoveryManager(FakeSignInService signInService) {
            mSignInService = signInService;
            mAuthStateSubject.onNext(signInService.isSigned());
            if (signInService.getActiveToken() != null) {
                mTokenStateSubject.onNext(signInService.getActiveToken());
            }
        }

        public Observable<RecoveryState> observeRecoveryState() {
            return mRecoveryStateSubject.distinctUntilChanged();
        }

        public Observable<TokenPair> observeTokenState() {
            return mTokenStateSubject;
        }

        public Observable<Boolean> observeAuthState() {
            return mAuthStateSubject.distinctUntilChanged();
        }

        public Observable<LifecycleEvent> observeLifecycleEvents() {
            return mLifecycleSubject;
        }

        public void onAppForeground() {
            mLifecycleSubject.onNext(LifecycleEvent.APP_FOREGROUND);
            mLifecycleSubject.onNext(LifecycleEvent.TOKEN_CHECK);

            TokenPair currentToken = mSignInService.getActiveToken();

            if (currentToken == null || isTokenExpired(currentToken)) {
                mLifecycleSubject.onNext(LifecycleEvent.TOKEN_REFRESH);
                attemptRefresh();
            } else {
                mLifecycleSubject.onNext(LifecycleEvent.TOKEN_VALID);
                mRecoveryStateSubject.onNext(RecoveryState.RECOVERED);
                mLifecycleSubject.onNext(LifecycleEvent.RECOVERY_COMPLETE);
            }
        }

        private void attemptRefresh() {
            if (mIsRecovering.compareAndSet(false, true)) {
                mRecoveryStateSubject.onNext(RecoveryState.RECOVERING);

                mSignInService.refreshTokenObserve()
                        .subscribeOn(Schedulers.io())
                        .subscribe(
                                newToken -> {
                                    mIsRecovering.set(false);
                                    mTokenStateSubject.onNext(newToken);
                                    mAuthStateSubject.onNext(true);
                                    mRecoveryStateSubject.onNext(RecoveryState.RECOVERED);
                                    mLifecycleSubject.onNext(LifecycleEvent.RECOVERY_COMPLETE);
                                },
                                error -> {
                                    mIsRecovering.set(false);
                                    if (error instanceof FakeSignInService.TokenRefreshException) {
                                        FakeSignInService.TokenRefreshException refreshEx =
                                                (FakeSignInService.TokenRefreshException) error;
                                        if (refreshEx.isPermanent()) {
                                            mSignInService.signOut();
                                            mTokenStateSubject.onNext(null);
                                            mAuthStateSubject.onNext(false);
                                            mRecoveryStateSubject.onNext(RecoveryState.FAILED);
                                            mLifecycleSubject.onNext(LifecycleEvent.RECOVERY_FAILED);
                                        }
                                    }
                                }
                        );
            }
        }

        private boolean isTokenExpired(TokenPair token) {
            return token.getExpiresAt() <= System.currentTimeMillis();
        }
    }

    public static class FeedLoader {
        private final SessionRecoveryManager mRecoveryManager;
        private final BehaviorSubject<FeedState> mFeedStateSubject = BehaviorSubject.createDefault(FeedState.IDLE);
        private Runnable mFeedLoadCallback;

        public enum FeedState {
            IDLE, LOADING, LOADED, ERROR
        }

        public FeedLoader(SessionRecoveryManager recoveryManager) {
            mRecoveryManager = recoveryManager;
        }

        public void setFeedLoadCallback(Runnable callback) {
            mFeedLoadCallback = callback;
        }

        public Observable<FeedState> observeFeedState() {
            return mFeedStateSubject.distinctUntilChanged();
        }

        public void loadFeed() {
            mFeedStateSubject.onNext(FeedState.LOADING);

            mRecoveryManager.observeAuthState()
                    .first(true)
                    .subscribeOn(Schedulers.io())
                    .subscribe(
                            isAuthenticated -> {
                                if (isAuthenticated) {
                                    mFeedStateSubject.onNext(FeedState.LOADED);
                                    if (mFeedLoadCallback != null) {
                                        mFeedLoadCallback.run();
                                    }
                                } else {
                                    mFeedStateSubject.onNext(FeedState.ERROR);
                                }
                            },
                            error -> mFeedStateSubject.onNext(FeedState.ERROR)
                    );
        }
    }
}
