package com.liskovsoft.smartyoutubetv2.common.auth.test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Tracks and records auth state events for test assertions.
 *
 * Captures:
 * - Login state transitions
 * - Refresh attempts and results
 * - Token updates
 * - Retry events
 *
 * All events are timestamped for verification of ordering.
 */
public class AuthStateTracker implements TokenRefreshManager.RefreshListener {
    private final List<AuthEvent> mEvents = new CopyOnWriteArrayList<>();
    private final AtomicBoolean mSignedIn = new AtomicBoolean(false);
    private final AtomicInteger mRefreshCount = new AtomicInteger(0);
    private final AtomicInteger mRefreshSuccessCount = new AtomicInteger(0);
    private final AtomicInteger mRefreshFailureCount = new AtomicInteger(0);
    private final AtomicInteger mRetryCount = new AtomicInteger(0);
    private final AtomicInteger mLoggedOutCount = new AtomicInteger(0);

    public enum EventType {
        LOGGED_IN,
        LOGGED_OUT,
        REFRESH_STARTED,
        REFRESH_SUCCEEDED,
        REFRESH_FAILED,
        TOKEN_UPDATED,
        RETRY_REQUESTED,
        AUTH_ERROR_RECEIVED
    }

    public static class AuthEvent {
        public final EventType type;
        public final long timestampMs;
        public final String detail;

        AuthEvent(EventType type, String detail) {
            this.type = type;
            this.timestampMs = System.currentTimeMillis();
            this.detail = detail;
        }

        @Override
        public String toString() {
            return "AuthEvent{" + type + " @ " + timestampMs + ", detail='" + detail + "'}";
        }
    }

    public void recordSignIn() {
        mSignedIn.set(true);
        mEvents.add(new AuthEvent(EventType.LOGGED_IN, ""));
    }

    public void recordSignOut() {
        mSignedIn.set(false);
        mLoggedOutCount.incrementAndGet();
        mEvents.add(new AuthEvent(EventType.LOGGED_OUT, ""));
    }

    public void recordRetry() {
        mRetryCount.incrementAndGet();
        mEvents.add(new AuthEvent(EventType.RETRY_REQUESTED, "retry#" + mRetryCount.get()));
    }

    public void recordAuthError() {
        mEvents.add(new AuthEvent(EventType.AUTH_ERROR_RECEIVED, ""));
    }

    public void recordTokenUpdated(String token) {
        mEvents.add(new AuthEvent(EventType.TOKEN_UPDATED, maskToken(token)));
    }

    @Override
    public void onRefreshStarted() {
        mRefreshCount.incrementAndGet();
        mEvents.add(new AuthEvent(EventType.REFRESH_STARTED, ""));
    }

    @Override
    public void onRefreshSucceeded(String newAccessToken) {
        mRefreshSuccessCount.incrementAndGet();
        mEvents.add(new AuthEvent(EventType.REFRESH_SUCCEEDED, maskToken(newAccessToken)));
    }

    @Override
    public void onRefreshFailed(Throwable error) {
        mRefreshFailureCount.incrementAndGet();
        mEvents.add(new AuthEvent(EventType.REFRESH_FAILED, error.getMessage()));
    }

    @Override
    public void onLoggedOut() {
        mSignedIn.set(false);
        mLoggedOutCount.incrementAndGet();
        mEvents.add(new AuthEvent(EventType.LOGGED_OUT, "refresh_failed"));
    }

    public boolean isSignedIn() {
        return mSignedIn.get();
    }

    public int getRefreshCount() {
        return mRefreshCount.get();
    }

    public int getRefreshSuccessCount() {
        return mRefreshSuccessCount.get();
    }

    public int getRefreshFailureCount() {
        return mRefreshFailureCount.get();
    }

    public int getRetryCount() {
        return mRetryCount.get();
    }

    public int getLoggedOutCount() {
        return mLoggedOutCount.get();
    }

    public List<AuthEvent> getEvents() {
        return mEvents;
    }

    public List<AuthEvent> getEventsOfType(EventType type) {
        List<AuthEvent> result = new java.util.ArrayList<>();
        for (AuthEvent event : mEvents) {
            if (event.type == type) {
                result.add(event);
            }
        }
        return result;
    }

    public void reset() {
        mEvents.clear();
        mSignedIn.set(false);
        mRefreshCount.set(0);
        mRefreshSuccessCount.set(0);
        mRefreshFailureCount.set(0);
        mRetryCount.set(0);
        mLoggedOutCount.set(0);
    }

    private static String maskToken(String token) {
        if (token == null || token.length() <= 8) {
            return token;
        }
        return token.substring(0, 4) + "..." + token.substring(token.length() - 4);
    }
}