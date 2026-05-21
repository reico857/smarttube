package com.liskovsoft.smartyoutubetv2.common.auth;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import io.reactivex.Single;
import io.reactivex.functions.Function;
import io.reactivex.observers.TestObserver;
import io.reactivex.schedulers.TestScheduler;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

public class AuthStateConsistencyTest {
    private static final long REFRESH_DELAY_MS = 1_000;
    private TestScheduler mScheduler;
    private FakeTokenStore mTokenStore;
    private FakeSessionUi mSessionUi;
    private FakeAuthBackend mAuthBackend;
    private FakeApiBackend mApiBackend;
    private AuthSessionCoordinator mCoordinator;

    @Before
    public void setUp() {
        mScheduler = new TestScheduler();
        mTokenStore = new FakeTokenStore();
        mSessionUi = new FakeSessionUi();
        mAuthBackend = new FakeAuthBackend(mScheduler, REFRESH_DELAY_MS);
        mApiBackend = new FakeApiBackend();
        mCoordinator = new AuthSessionCoordinator(mTokenStore, mSessionUi, mAuthBackend);
    }

    @Test
    public void scenarioA_expiredTokenAutomaticallyRefreshesAndRetriesOriginalRequest() {
        TokenBundle expiredToken = new TokenBundle("access_v1", "refresh_v1", true);
        TokenBundle refreshedToken = new TokenBundle("access_v2", "refresh_v2", false);
        mTokenStore.set(expiredToken);
        mSessionUi.onSignedIn(expiredToken.accessToken);
        mApiBackend.expire(expiredToken.accessToken);
        mAuthBackend.enqueueSuccess(refreshedToken);

        TestObserver<String> observer = mCoordinator.executeAuthorized("home", mApiBackend.request("home")).test();

        observer.assertNotComplete();
        assertEquals(1, mApiBackend.attempts("home"));
        assertEquals(1, mAuthBackend.refreshCallCount);
        assertEquals(0, mApiBackend.retries("home"));
        assertEquals(Arrays.asList("SIGNED_IN:access_v1", "REFRESH_STARTED"), mSessionUi.events);

        mScheduler.advanceTimeBy(REFRESH_DELAY_MS, TimeUnit.MILLISECONDS);

        observer.assertComplete();
        observer.assertValue("ok:home:access_v2");
        assertEquals(1, mAuthBackend.refreshCallCount);
        assertEquals(2, mApiBackend.attempts("home"));
        assertEquals(1, mApiBackend.retries("home"));
        assertEquals("access_v2", mTokenStore.activeAccessToken());
        assertEquals(Arrays.asList("SIGNED_IN:access_v1", "REFRESH_STARTED", "SIGNED_IN:access_v2"), mSessionUi.events);
        assertEquals(Arrays.asList(
                "refresh:start:refresh_v1",
                "refresh:success:access_v2",
                "retry:home:access_v2"
        ), mCoordinator.lifecycle);
    }

    @Test
    public void scenarioB_concurrentUnauthorizedRequestsShareSingleRefresh() {
        TokenBundle expiredToken = new TokenBundle("access_v1", "refresh_v1", true);
        TokenBundle refreshedToken = new TokenBundle("access_v2", "refresh_v2", false);
        mTokenStore.set(expiredToken);
        mSessionUi.onSignedIn(expiredToken.accessToken);
        mApiBackend.expire(expiredToken.accessToken);
        mAuthBackend.enqueueSuccess(refreshedToken);

        TestObserver<String> first = mCoordinator.executeAuthorized("feed", mApiBackend.request("feed")).test();
        TestObserver<String> second = mCoordinator.executeAuthorized("history", mApiBackend.request("history")).test();
        TestObserver<String> third = mCoordinator.executeAuthorized("subscriptions", mApiBackend.request("subscriptions")).test();

        first.assertNotComplete();
        second.assertNotComplete();
        third.assertNotComplete();
        assertEquals(1, mAuthBackend.refreshCallCount);
        assertEquals(1, mAuthBackend.maxConcurrentRefreshCount);
        assertEquals(2, mCoordinator.maxQueuedRequests);
        assertEquals(1, mApiBackend.attempts("feed"));
        assertEquals(1, mApiBackend.attempts("history"));
        assertEquals(1, mApiBackend.attempts("subscriptions"));

        mScheduler.advanceTimeBy(REFRESH_DELAY_MS, TimeUnit.MILLISECONDS);

        first.assertValue("ok:feed:access_v2");
        second.assertValue("ok:history:access_v2");
        third.assertValue("ok:subscriptions:access_v2");
        first.assertComplete();
        second.assertComplete();
        third.assertComplete();

        assertEquals(1, mAuthBackend.refreshCallCount);
        assertEquals(1, mApiBackend.retries("feed"));
        assertEquals(1, mApiBackend.retries("history"));
        assertEquals(1, mApiBackend.retries("subscriptions"));
        assertEquals(Arrays.asList("access_v1", "access_v2"), mTokenStore.accessTokenHistory);
        assertEquals(Arrays.asList(
                "refresh:start:refresh_v1",
                "refresh:joined",
                "refresh:joined",
                "refresh:success:access_v2",
                "retry:feed:access_v2",
                "retry:history:access_v2",
                "retry:subscriptions:access_v2"
        ), mCoordinator.lifecycle);
    }

    @Test
    public void scenarioC_foregroundRecoveryRefreshesSessionBeforeReloadingHomeFeed() {
        TokenBundle expiredToken = new TokenBundle("access_v1", "refresh_v1", true);
        TokenBundle refreshedToken = new TokenBundle("access_v2", "refresh_v2", false);
        mTokenStore.set(expiredToken);
        mSessionUi.onSignedIn(expiredToken.accessToken);
        mApiBackend.expire(expiredToken.accessToken);
        mAuthBackend.enqueueSuccess(refreshedToken);
        LoginSessionRecoveryController recoveryController = new LoginSessionRecoveryController(mCoordinator, mApiBackend);

        TestObserver<String> observer = recoveryController.onForeground().test();

        observer.assertNotComplete();
        assertEquals(1, mAuthBackend.refreshCallCount);
        assertEquals(0, mApiBackend.homeFeedAttempts);
        assertEquals(Arrays.asList("SIGNED_IN:access_v1", "REFRESH_STARTED"), mSessionUi.events);

        mScheduler.advanceTimeBy(REFRESH_DELAY_MS, TimeUnit.MILLISECONDS);

        observer.assertComplete();
        observer.assertValue("ok:home_feed:access_v2");
        assertEquals(1, mApiBackend.homeFeedAttempts);
        assertEquals(Arrays.asList("access_v2"), mApiBackend.homeFeedTokens);
        assertEquals(Arrays.asList("SIGNED_IN:access_v1", "REFRESH_STARTED", "SIGNED_IN:access_v2"), mSessionUi.events);
        assertEquals(Arrays.asList(
                "refresh:start:refresh_v1",
                "refresh:success:access_v2"
        ), mCoordinator.lifecycle);
        assertEquals(Arrays.asList("foreground:feed:access_v2"), recoveryController.lifecycle);
    }

    @Test
    public void scenarioD_refreshFailureClearsLoginStateAndDoesNotLoopRetries() {
        TokenBundle expiredToken = new TokenBundle("access_v1", "refresh_v1", true);
        mTokenStore.set(expiredToken);
        mSessionUi.onSignedIn(expiredToken.accessToken);
        mApiBackend.expire(expiredToken.accessToken);
        mAuthBackend.enqueueFailure(new RefreshFailure("invalid_grant"));

        TestObserver<String> observer = mCoordinator.executeAuthorized("library", mApiBackend.request("library")).test();

        observer.assertNotComplete();
        assertEquals(1, mApiBackend.attempts("library"));
        assertEquals(1, mAuthBackend.refreshCallCount);

        mScheduler.advanceTimeBy(REFRESH_DELAY_MS, TimeUnit.MILLISECONDS);

        observer.assertError(RefreshFailure.class);
        assertEquals(1, mAuthBackend.refreshCallCount);
        assertEquals(1, mApiBackend.attempts("library"));
        assertEquals(0, mApiBackend.retries("library"));
        assertNull(mTokenStore.currentToken());
        assertFalse(mSessionUi.signedIn);
        assertEquals(Arrays.asList("SIGNED_IN:access_v1", "REFRESH_STARTED", "SIGNED_OUT:invalid_grant"), mSessionUi.events);
        assertEquals(Arrays.asList(
                "refresh:start:refresh_v1",
                "refresh:error:invalid_grant"
        ), mCoordinator.lifecycle);
    }

    private interface AuthorizedCall {
        Single<String> invoke(String accessToken);
    }

    private static final class LoginSessionRecoveryController {
        private final AuthSessionCoordinator coordinator;
        private final FakeApiBackend apiBackend;
        private final List<String> lifecycle = new ArrayList<>();

        private LoginSessionRecoveryController(AuthSessionCoordinator coordinator, FakeApiBackend apiBackend) {
            this.coordinator = coordinator;
            this.apiBackend = apiBackend;
        }

        private Single<String> onForeground() {
            return coordinator.ensureValidSession()
                    .flatMap(token -> {
                        lifecycle.add("foreground:feed:" + token.accessToken);
                        return apiBackend.homeFeed(token.accessToken);
                    });
        }
    }

    private static final class AuthSessionCoordinator {
        private final FakeTokenStore tokenStore;
        private final FakeSessionUi sessionUi;
        private final FakeAuthBackend authBackend;
        private final List<String> lifecycle = new ArrayList<>();
        private Single<TokenBundle> refreshInFlight;
        private int queuedRequests;
        private int maxQueuedRequests;

        private AuthSessionCoordinator(FakeTokenStore tokenStore, FakeSessionUi sessionUi, FakeAuthBackend authBackend) {
            this.tokenStore = tokenStore;
            this.sessionUi = sessionUi;
            this.authBackend = authBackend;
        }

        private Single<String> executeAuthorized(String requestId, AuthorizedCall call) {
            return executeAuthorized(requestId, call, 0);
        }

        private Single<String> executeAuthorized(String requestId, AuthorizedCall call, int retryCount) {
            TokenBundle token = tokenStore.currentToken();
            return call.invoke(token.accessToken)
                    .onErrorResumeNext((Function<Throwable, Single<String>>) error -> {
                        if (!(error instanceof UnauthorizedException) || retryCount >= 1) {
                            return Single.error(error);
                        }

                        return refreshToken()
                                .flatMap(refreshedToken -> {
                                    lifecycle.add("retry:" + requestId + ":" + refreshedToken.accessToken);
                                    return executeAuthorized(requestId, call, retryCount + 1);
                                });
                    });
        }

        private Single<TokenBundle> ensureValidSession() {
            TokenBundle token = tokenStore.currentToken();
            if (token == null) {
                return Single.error(new RefreshFailure("signed_out"));
            }
            if (!token.expired) {
                return Single.just(token);
            }
            return refreshToken();
        }

        private synchronized Single<TokenBundle> refreshToken() {
            if (refreshInFlight != null) {
                queuedRequests++;
                maxQueuedRequests = Math.max(maxQueuedRequests, queuedRequests);
                lifecycle.add("refresh:joined");
                return refreshInFlight.doFinally(() -> queuedRequests--);
            }

            sessionUi.onRefreshStarted();
            lifecycle.add("refresh:start:" + tokenStore.currentRefreshToken());

            refreshInFlight = authBackend.refresh(tokenStore.currentRefreshToken())
                    .doOnSuccess(token -> {
                        tokenStore.set(token);
                        sessionUi.onSignedIn(token.accessToken);
                        lifecycle.add("refresh:success:" + token.accessToken);
                    })
                    .doOnError(error -> {
                        tokenStore.clear();
                        sessionUi.onSignedOut(error.getMessage());
                        lifecycle.add("refresh:error:" + error.getMessage());
                    })
                    .doFinally(() -> {
                        synchronized (AuthSessionCoordinator.this) {
                            refreshInFlight = null;
                        }
                    })
                    .cache();

            return refreshInFlight;
        }
    }

    private static final class FakeAuthBackend {
        private final TestScheduler scheduler;
        private final long refreshDelayMs;
        private final Deque<Object> refreshResponses = new ArrayDeque<>();
        private int activeRefreshCount;
        private int refreshCallCount;
        private int maxConcurrentRefreshCount;

        private FakeAuthBackend(TestScheduler scheduler, long refreshDelayMs) {
            this.scheduler = scheduler;
            this.refreshDelayMs = refreshDelayMs;
        }

        private void enqueueSuccess(TokenBundle token) {
            refreshResponses.addLast(token);
        }

        private void enqueueFailure(Throwable error) {
            refreshResponses.addLast(error);
        }

        private Single<TokenBundle> refresh(String refreshToken) {
            refreshCallCount++;
            activeRefreshCount++;
            maxConcurrentRefreshCount = Math.max(maxConcurrentRefreshCount, activeRefreshCount);

            Object next = refreshResponses.removeFirst();
            Single<TokenBundle> refreshSingle;
            if (next instanceof Throwable) {
                Throwable error = (Throwable) next;
                refreshSingle = Single.timer(refreshDelayMs, TimeUnit.MILLISECONDS, scheduler)
                        .flatMap(ignored -> Single.error(error));
            } else {
                TokenBundle token = (TokenBundle) next;
                refreshSingle = Single.timer(refreshDelayMs, TimeUnit.MILLISECONDS, scheduler)
                        .map(ignored -> token);
            }

            return refreshSingle.doFinally(() -> activeRefreshCount--);
        }
    }

    private static final class FakeApiBackend {
        private final List<String> expiredTokens = new ArrayList<>();
        private final Map<String, Integer> requestAttempts = new LinkedHashMap<>();
        private int homeFeedAttempts;
        private final List<String> homeFeedTokens = new ArrayList<>();

        private void expire(String accessToken) {
            expiredTokens.add(accessToken);
        }

        private AuthorizedCall request(String requestId) {
            return accessToken -> {
                requestAttempts.put(requestId, attempts(requestId) + 1);
                if (expiredTokens.contains(accessToken)) {
                    return Single.error(new UnauthorizedException(requestId, accessToken));
                }
                return Single.just("ok:" + requestId + ":" + accessToken);
            };
        }

        private Single<String> homeFeed(String accessToken) {
            homeFeedAttempts++;
            homeFeedTokens.add(accessToken);
            if (expiredTokens.contains(accessToken)) {
                return Single.error(new UnauthorizedException("home_feed", accessToken));
            }
            return Single.just("ok:home_feed:" + accessToken);
        }

        private int attempts(String requestId) {
            Integer attempts = requestAttempts.get(requestId);
            return attempts != null ? attempts : 0;
        }

        private int retries(String requestId) {
            return Math.max(0, attempts(requestId) - 1);
        }
    }

    private static final class FakeSessionUi {
        private final List<String> events = new ArrayList<>();
        private boolean signedIn;

        private void onSignedIn(String accessToken) {
            signedIn = true;
            events.add("SIGNED_IN:" + accessToken);
        }

        private void onRefreshStarted() {
            events.add("REFRESH_STARTED");
        }

        private void onSignedOut(String reason) {
            signedIn = false;
            events.add("SIGNED_OUT:" + reason);
        }
    }

    private static final class FakeTokenStore {
        private final List<String> accessTokenHistory = new ArrayList<>();
        private TokenBundle currentToken;

        private void set(TokenBundle token) {
            currentToken = token;
            accessTokenHistory.add(token.accessToken);
        }

        private void clear() {
            currentToken = null;
        }

        private TokenBundle currentToken() {
            return currentToken;
        }

        private String currentRefreshToken() {
            return currentToken != null ? currentToken.refreshToken : null;
        }

        private String activeAccessToken() {
            return currentToken != null ? currentToken.accessToken : null;
        }
    }

    private static final class TokenBundle {
        private final String accessToken;
        private final String refreshToken;
        private final boolean expired;

        private TokenBundle(String accessToken, String refreshToken, boolean expired) {
            this.accessToken = accessToken;
            this.refreshToken = refreshToken;
            this.expired = expired;
        }
    }

    private static final class UnauthorizedException extends RuntimeException {
        private UnauthorizedException(String requestId, String accessToken) {
            super(requestId + ":" + accessToken);
        }
    }

    private static final class RefreshFailure extends RuntimeException {
        private RefreshFailure(String message) {
            super(message);
        }
    }
}
