package com.liskovsoft.smartyoutubetv2.common.auth.test;

import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.mediaserviceinterfaces.oauth.TokenPair;

import org.junit.Before;
import org.junit.Test;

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

public class AuthStateConsistencyTest {

    private FakeSignInService mSignInService;
    private AuthStateManager mAuthStateManager;

    @Before
    public void setUp() {
        mSignInService = new FakeSignInService();
        mAuthStateManager = new AuthStateManager(mSignInService);
    }

    @Test
    public void scenarioA_tokenExpired_autoRefreshAndRetry() throws InterruptedException {
        Account testAccount = new Account("test_user", "Test User", "test@example.com");
        TokenPair expiredToken = new TokenPair("expired_access", "valid_refresh", System.currentTimeMillis() - 1000);

        mSignInService.setSignedIn(true);
        mSignInService.setSelectedAccount(testAccount);
        mSignInService.setActiveToken(expiredToken);

        CountDownLatch refreshCompleted = new CountDownLatch(1);
        CountDownLatch requestRetried = new CountDownLatch(1);
        AtomicReference<TokenPair> finalToken = new AtomicReference<>();
        AtomicInteger retryCount = new AtomicInteger(0);

        Disposable refreshSubscription = mAuthStateManager.observeTokenState()
                .filter(token -> token != null && token.getAccessToken().startsWith("new_access"))
                .subscribe(token -> {
                    finalToken.set(token);
                    refreshCompleted.countDown();
                });

        simulateApiCallWith401(() -> {
            int retries = retryCount.incrementAndGet();
            if (retries <= 1) {
                mAuthStateManager.handle401Error();
            }
            if (retries >= 2) {
                requestRetried.countDown();
            }
        });

        assertTrue("Refresh should complete", refreshCompleted.await(5, TimeUnit.SECONDS));
        assertTrue("Request should retry after refresh", requestRetried.await(5, TimeUnit.SECONDS));

        assertEquals("Refresh should be called exactly once", 1, mSignInService.getRefreshTokenCallCount());
        assertEquals("Request should retry exactly once", 2, retryCount.get());
        assertNotNull("Active token should be updated", finalToken.get());
        assertTrue("New token should be different from expired",
                !finalToken.get().getAccessToken().equals("expired_access"));

        List<FakeSignInService.LoginStateEvent> events = mSignInService.getLoginStateEvents();
        boolean hasRefreshEvent = events.stream()
                .anyMatch(e -> e.getType() == FakeSignInService.LoginStateEventType.TOKEN_REFRESHED);
        assertTrue("Should have token refresh event", hasRefreshEvent);

        refreshSubscription.dispose();
    }

    @Test
    public void scenarioA_uiLoginStateConsistentAfterRefresh() throws InterruptedException {
        Account testAccount = new Account("test_user", "Test User", "test@example.com");
        TokenPair expiredToken = new TokenPair("expired_access", "valid_refresh", System.currentTimeMillis() - 1000);

        mSignInService.setSignedIn(true);
        mSignInService.setSelectedAccount(testAccount);
        mSignInService.setActiveToken(expiredToken);

        CountDownLatch stateConsistent = new CountDownLatch(1);
        AtomicBoolean uiShowsLoggedIn = new AtomicBoolean(true);
        AtomicReference<Boolean> finalAuthState = new AtomicReference<>();

        Disposable authSubscription = mAuthStateManager.observeAuthState()
                .subscribe(isAuthenticated -> {
                    finalAuthState.set(isAuthenticated);
                    uiShowsLoggedIn.set(isAuthenticated);
                    if (isAuthenticated) {
                        stateConsistent.countDown();
                    }
                });

        mAuthStateManager.handle401Error();

        assertTrue("Auth state should remain consistent", stateConsistent.await(5, TimeUnit.SECONDS));
        assertTrue("UI should show logged in after successful refresh", uiShowsLoggedIn.get());
        assertTrue("Auth state should be true", finalAuthState.get());
        assertTrue("SignInService should report signed in", mSignInService.isSigned());

        authSubscription.dispose();
    }

    @Test
    public void scenarioD_refreshTokenExpired_logoutAndNoInfiniteRetry() throws InterruptedException {
        Account testAccount = new Account("test_user", "Test User", "test@example.com");
        TokenPair expiredToken = new TokenPair("expired_access", "expired_refresh", System.currentTimeMillis() - 1000);

        mSignInService.setSignedIn(true);
        mSignInService.setSelectedAccount(testAccount);
        mSignInService.setActiveToken(expiredToken);
        mSignInService.setRefreshShouldFail(true);

        CountDownLatch logoutCompleted = new CountDownLatch(1);
        AtomicInteger retryCount = new AtomicInteger(0);
        AtomicBoolean isInfiniteRetry = new AtomicBoolean(false);

        Disposable authSubscription = mAuthStateManager.observeAuthState()
                .filter(auth -> !auth)
                .subscribe(isAuthenticated -> {
                    if (!isAuthenticated) {
                        logoutCompleted.countDown();
                    }
                });

        Disposable tokenSubscription = mAuthStateManager.observeTokenState()
                .subscribe(token -> {
                    if (token == null) {
                        int retries = retryCount.incrementAndGet();
                        if (retries > 3) {
                            isInfiniteRetry.set(true);
                        }
                    }
                });

        mAuthStateManager.handle401Error();

        assertTrue("Logout should complete", logoutCompleted.await(5, TimeUnit.SECONDS));

        assertEquals("Refresh should be attempted once", 1, mSignInService.getRefreshTokenCallCount());
        assertEquals("SignOut should be called once", 1, mSignInService.getSignOutCallCount());
        assertFalse("Should not enter infinite retry", isInfiniteRetry.get());
        assertTrue("Retry count should be bounded", retryCount.get() <= 2);
        assertFalse("SignInService should report signed out", mSignInService.isSigned());
        assertNull("Selected account should be cleared", mSignInService.getSelectedAccount());
        assertNull("Active token should be cleared", mSignInService.getActiveToken());

        List<FakeSignInService.LoginStateEvent> events = mSignInService.getLoginStateEvents();
        boolean hasSignOutEvent = events.stream()
                .anyMatch(e -> e.getType() == FakeSignInService.LoginStateEventType.SIGN_OUT);
        assertTrue("Should have sign out event", hasSignOutEvent);

        authSubscription.dispose();
        tokenSubscription.dispose();
    }

    @Test
    public void scenarioD_errorPropagation_onRefreshFailure() throws InterruptedException {
        mSignInService.setSignedIn(true);
        mSignInService.setActiveToken(new TokenPair("access", "expired_refresh", 0));
        mSignInService.setRefreshShouldFail(true);

        CountDownLatch errorReceived = new CountDownLatch(1);
        AtomicReference<Throwable> capturedError = new AtomicReference<>();

        Disposable errorSubscription = mAuthStateManager.observeErrors()
                .subscribe(error -> {
                    capturedError.set(error);
                    errorReceived.countDown();
                });

        mAuthStateManager.handle401Error();

        assertTrue("Error should be propagated", errorReceived.await(5, TimeUnit.SECONDS));
        assertNotNull("Error should not be null", capturedError.get());
        assertTrue("Error should be permanent refresh failure",
                capturedError.get() instanceof FakeSignInService.TokenRefreshException);
        assertTrue("Error should indicate permanent failure",
                ((FakeSignInService.TokenRefreshException) capturedError.get()).isPermanent());

        errorSubscription.dispose();
    }

    private void simulateApiCallWith401(Runnable on401) {
        Observable.just(401)
                .subscribeOn(Schedulers.io())
                .subscribe(statusCode -> {
                    if (statusCode == 401) {
                        on401.run();
                    }
                });
    }

    public static class AuthStateManager {
        private final FakeSignInService mSignInService;
        private final BehaviorSubject<Boolean> mAuthStateSubject = BehaviorSubject.createDefault(false);
        private final BehaviorSubject<TokenPair> mTokenStateSubject = BehaviorSubject.create();
        private final BehaviorSubject<Throwable> mErrorSubject = BehaviorSubject.create();
        private final AtomicBoolean mIsRefreshing = new AtomicBoolean(false);
        private final AtomicInteger mRetryCount = new AtomicInteger(0);
        private static final int MAX_RETRY_COUNT = 2;

        public AuthStateManager(FakeSignInService signInService) {
            mSignInService = signInService;
            mAuthStateSubject.onNext(signInService.isSigned());
            if (signInService.getActiveToken() != null) {
                mTokenStateSubject.onNext(signInService.getActiveToken());
            }
        }

        public Observable<Boolean> observeAuthState() {
            return mAuthStateSubject.distinctUntilChanged();
        }

        public Observable<TokenPair> observeTokenState() {
            return mTokenStateSubject.distinctUntilChanged();
        }

        public Observable<Throwable> observeErrors() {
            return mErrorSubject;
        }

        public void handle401Error() {
            if (mIsRefreshing.compareAndSet(false, true)) {
                mRetryCount.set(0);
                attemptRefresh();
            } else {
                mTokenStateSubject.onNext(null);
            }
        }

        private void attemptRefresh() {
            mSignInService.refreshTokenObserve()
                    .subscribeOn(Schedulers.io())
                    .subscribe(
                            newToken -> {
                                mIsRefreshing.set(false);
                                mRetryCount.set(0);
                                mTokenStateSubject.onNext(newToken);
                                mAuthStateSubject.onNext(true);
                            },
                            error -> {
                                mIsRefreshing.set(false);
                                if (error instanceof FakeSignInService.TokenRefreshException) {
                                    FakeSignInService.TokenRefreshException refreshEx =
                                            (FakeSignInService.TokenRefreshException) error;
                                    if (refreshEx.isPermanent()) {
                                        mSignInService.signOut();
                                        mTokenStateSubject.onNext(null);
                                        mAuthStateSubject.onNext(false);
                                        mErrorSubject.onNext(error);
                                    } else if (mRetryCount.incrementAndGet() < MAX_RETRY_COUNT) {
                                        attemptRefresh();
                                    } else {
                                        mSignInService.signOut();
                                        mTokenStateSubject.onNext(null);
                                        mAuthStateSubject.onNext(false);
                                        mErrorSubject.onNext(error);
                                    }
                                } else {
                                    mErrorSubject.onNext(error);
                                }
                            }
                    );
        }
    }
}
