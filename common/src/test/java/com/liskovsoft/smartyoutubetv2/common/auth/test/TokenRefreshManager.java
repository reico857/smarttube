package com.liskovsoft.smartyoutubetv2.common.auth.test;

import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Core token refresh coordinator that prevents refresh storms.
 *
 * Mirrors the production token refresh flow found in YouTubeServiceManager/SignInService
 * implementation, but fully controllable for testing.
 *
 * Key design properties:
 * - Only one refresh may be in-flight at any time (storm protection)
 * - Concurrent callers are enqueued and notified when refresh completes
 * - Refresh failure triggers logout and error propagation
 * - All state transitions are observable
 */
public class TokenRefreshManager {
    private final Object mLock = new Object();
    private final AtomicReference<String> mAccessToken = new AtomicReference<>();
    private final AtomicReference<String> mRefreshToken = new AtomicReference<>();
    private final AtomicReference<RefreshState> mState = new AtomicReference<>(RefreshState.IDLE);
    private final AtomicInteger mRefreshCallCount = new AtomicInteger(0);
    private final AtomicInteger mSuccessCount = new AtomicInteger(0);
    private final AtomicInteger mFailureCount = new AtomicInteger(0);
    private final CopyOnWriteArrayList<RefreshListener> mListeners = new CopyOnWriteArrayList<>();

    private Callable<TokenPair> mTokenProvider;
    private long mTokenExpiryMs = 60_000;
    private long mTokenIssuedAtMs;

    public enum RefreshState {
        IDLE,
        IN_PROGRESS,
        SUCCEEDED,
        FAILED
    }

    public static class TokenPair {
        public final String accessToken;
        public final String refreshToken;

        public TokenPair(String accessToken, String refreshToken) {
            this.accessToken = accessToken;
            this.refreshToken = refreshToken;
        }
    }

    public interface RefreshListener {
        void onRefreshStarted();
        void onRefreshSucceeded(String newAccessToken);
        void onRefreshFailed(Throwable error);
        void onLoggedOut();
    }

    public void setTokenProvider(Callable<TokenPair> provider) {
        mTokenProvider = provider;
    }

    public void setTokenExpiryMs(long expiryMs) {
        mTokenExpiryMs = expiryMs;
    }

    public void setTokens(String accessToken, String refreshToken) {
        mAccessToken.set(accessToken);
        mRefreshToken.set(refreshToken);
        mTokenIssuedAtMs = System.currentTimeMillis();
        mState.set(RefreshState.IDLE);
    }

    public String getAccessToken() {
        return mAccessToken.get();
    }

    public String getRefreshToken() {
        return mRefreshToken.get();
    }

    public boolean isAccessTokenExpired() {
        String token = mAccessToken.get();
        if (token == null) {
            return true;
        }
        return System.currentTimeMillis() - mTokenIssuedAtMs > mTokenExpiryMs;
    }

    public boolean isRefreshTokenValid() {
        return mRefreshToken.get() != null;
    }

    public RefreshState getState() {
        return mState.get();
    }

    public int getRefreshCallCount() {
        return mRefreshCallCount.get();
    }

    public int getSuccessCount() {
        return mSuccessCount.get();
    }

    public int getFailureCount() {
        return mFailureCount.get();
    }

    public void addListener(RefreshListener listener) {
        mListeners.add(listener);
    }

    public void removeListener(RefreshListener listener) {
        mListeners.remove(listener);
    }

    /**
     * Request a token refresh. If a refresh is already in progress, this call
     * waits for it to complete. This prevents refresh storms from concurrent 401 responses.
     *
     * @return the new access token on success
     * @throws RefreshFailedException if the refresh fails
     */
    public String refreshAccessToken() throws RefreshFailedException {
        synchronized (mLock) {
            RefreshState currentState = mState.get();

            if (currentState == RefreshState.IN_PROGRESS) {
                try {
                    mLock.wait(10_000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new RefreshFailedException("Refresh interrupted while waiting", e);
                }
                currentState = mState.get();
            }

            if (currentState == RefreshState.SUCCEEDED) {
                return mAccessToken.get();
            }

            if (currentState == RefreshState.FAILED) {
                throw new RefreshFailedException("Previous refresh already failed");
            }

            if (!isRefreshTokenValid()) {
                mState.set(RefreshState.FAILED);
                fireLoggedOut();
                throw new RefreshFailedException("No refresh token available");
            }

            mState.set(RefreshState.IN_PROGRESS);
        }

        mRefreshCallCount.incrementAndGet();
        fireRefreshStarted();

        try {
            if (mTokenProvider == null) {
                throw new RefreshFailedException("No token provider configured");
            }

            TokenPair pair = mTokenProvider.call();
            mAccessToken.set(pair.accessToken);
            mRefreshToken.set(pair.refreshToken);
            mTokenIssuedAtMs = System.currentTimeMillis();
            mState.set(RefreshState.SUCCEEDED);
            mSuccessCount.incrementAndGet();
            fireRefreshSucceeded(pair.accessToken);

            synchronized (mLock) {
                mLock.notifyAll();
            }

            return pair.accessToken;
        } catch (Exception e) {
            mState.set(RefreshState.FAILED);
            mFailureCount.incrementAndGet();
            fireRefreshFailed(e);

            synchronized (mLock) {
                mLock.notifyAll();
            }

            if (!isRefreshTokenValid()) {
                clearTokens();
                fireLoggedOut();
            }

            if (e instanceof RefreshFailedException) {
                throw (RefreshFailedException) e;
            }
            throw new RefreshFailedException("Token refresh failed", e);
        }
    }

    public void clearTokens() {
        mAccessToken.set(null);
        mRefreshToken.set(null);
        mTokenIssuedAtMs = 0;
        mState.set(RefreshState.IDLE);
    }

    public void expireToken() {
        mTokenIssuedAtMs = 0;
    }

    private void fireRefreshStarted() {
        for (RefreshListener listener : mListeners) {
            listener.onRefreshStarted();
        }
    }

    private void fireRefreshSucceeded(String token) {
        for (RefreshListener listener : mListeners) {
            listener.onRefreshSucceeded(token);
        }
    }

    private void fireRefreshFailed(Throwable error) {
        for (RefreshListener listener : mListeners) {
            listener.onRefreshFailed(error);
        }
    }

    private void fireLoggedOut() {
        for (RefreshListener listener : mListeners) {
            listener.onLoggedOut();
        }
    }

    public static class RefreshFailedException extends Exception {
        public RefreshFailedException(String message) {
            super(message);
        }

        public RefreshFailedException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}