package com.liskovsoft.smartyoutubetv2.common.auth.test;

import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.mediaserviceinterfaces.oauth.TokenPair;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import io.reactivex.Observable;
import io.reactivex.schedulers.Schedulers;

public class FakeSignInService {

    public interface OnAccountChange {
        void onAccountChanged(Account account);
    }

    private final AtomicReference<Account> mSelectedAccount = new AtomicReference<>();
    private final AtomicReference<TokenPair> mActiveToken = new AtomicReference<>();
    private final AtomicBoolean mIsSigned = new AtomicBoolean(false);
    private final CopyOnWriteArrayList<OnAccountChange> mAccountListeners = new CopyOnWriteArrayList<>();
    private final AtomicInteger mRefreshTokenCallCount = new AtomicInteger(0);
    private final AtomicInteger mSignInCallCount = new AtomicInteger(0);
    private final AtomicInteger mSignOutCallCount = new AtomicInteger(0);
    private final AtomicInteger mGetAccountsCallCount = new AtomicInteger(0);
    private final AtomicInteger mConcurrentRefreshCount = new AtomicInteger(0);
    private final AtomicInteger mMaxConcurrentRefresh = new AtomicInteger(0);
    private final AtomicInteger mRequestRetryCount = new AtomicInteger(0);

    private final List<Account> mAccounts = new ArrayList<>();
    private volatile boolean mRefreshShouldFail = false;
    private volatile long mRefreshDelayMs = 0;
    private volatile boolean mSignInShouldFail = false;
    private volatile long mSignInDelayMs = 0;
    private final List<LoginStateEvent> mLoginStateEvents = new CopyOnWriteArrayList<>();

    public void reset() {
        mSelectedAccount.set(null);
        mActiveToken.set(null);
        mIsSigned.set(false);
        mAccountListeners.clear();
        mRefreshTokenCallCount.set(0);
        mSignInCallCount.set(0);
        mSignOutCallCount.set(0);
        mGetAccountsCallCount.set(0);
        mConcurrentRefreshCount.set(0);
        mMaxConcurrentRefresh.set(0);
        mRequestRetryCount.set(0);
        mAccounts.clear();
        mRefreshShouldFail = false;
        mRefreshDelayMs = 0;
        mSignInShouldFail = false;
        mSignInDelayMs = 0;
        mLoginStateEvents.clear();
    }

    public void setSignedIn(boolean signedIn) {
        mIsSigned.set(signedIn);
        mLoginStateEvents.add(new LoginStateEvent(LoginStateEventType.SIGN_IN_STATE_CHANGED, signedIn));
    }

    public boolean isSigned() {
        return mIsSigned.get();
    }

    public void setActiveToken(TokenPair token) {
        mActiveToken.set(token);
        mLoginStateEvents.add(new LoginStateEvent(LoginStateEventType.TOKEN_UPDATED, token));
    }

    public TokenPair getActiveToken() {
        return mActiveToken.get();
    }

    public void setSelectedAccount(Account account) {
        mSelectedAccount.set(account);
        mLoginStateEvents.add(new LoginStateEvent(LoginStateEventType.ACCOUNT_CHANGED, account));
        if (account != null) {
            for (OnAccountChange listener : mAccountListeners) {
                listener.onAccountChanged(account);
            }
        }
    }

    public Account getSelectedAccount() {
        return mSelectedAccount.get();
    }

    public void addAccount(Account account) {
        mAccounts.add(account);
    }

    public List<Account> getAccounts() {
        mGetAccountsCallCount.incrementAndGet();
        return Collections.unmodifiableList(mAccounts);
    }

    public void addOnAccountChange(OnAccountChange listener) {
        if (!mAccountListeners.contains(listener)) {
            mAccountListeners.add(listener);
        }
    }

    public void removeOnAccountChange(OnAccountChange listener) {
        mAccountListeners.remove(listener);
    }

    public Observable<UserCode> signInObserve() {
        mSignInCallCount.incrementAndGet();
        return Observable.create(emitter -> {
            if (mSignInDelayMs > 0) {
                Thread.sleep(mSignInDelayMs);
            }
            if (mSignInShouldFail) {
                emitter.onError(new RuntimeException("Sign in failed"));
            } else {
                UserCode code = new UserCode("ABC-1234", "https://youtube.com/activate");
                emitter.onNext(code);
                emitter.onComplete();
            }
        }).subscribeOn(Schedulers.io());
    }

    public Observable<TokenPair> refreshTokenObserve() {
        mRefreshTokenCallCount.incrementAndGet();
        return Observable.create(emitter -> {
            int current = mConcurrentRefreshCount.incrementAndGet();
            int max = mMaxConcurrentRefresh.get();
            while (current > max && !mMaxConcurrentRefresh.compareAndSet(max, current)) {
                max = mMaxConcurrentRefresh.get();
            }

            try {
                if (mRefreshDelayMs > 0) {
                    Thread.sleep(mRefreshDelayMs);
                }
                if (mRefreshShouldFail) {
                    emitter.onError(new TokenRefreshException("Refresh token expired", true));
                } else {
                    TokenPair newToken = new TokenPair(
                            "new_access_token_" + System.currentTimeMillis(),
                            "new_refresh_token_" + System.currentTimeMillis(),
                            System.currentTimeMillis() + 3600_000
                    );
                    mActiveToken.set(newToken);
                    mLoginStateEvents.add(new LoginStateEvent(LoginStateEventType.TOKEN_REFRESHED, newToken));
                    emitter.onNext(newToken);
                    emitter.onComplete();
                }
            } finally {
                mConcurrentRefreshCount.decrementAndGet();
            }
        }).subscribeOn(Schedulers.io());
    }

    public void signOut() {
        mSignOutCallCount.incrementAndGet();
        mIsSigned.set(false);
        mActiveToken.set(null);
        mLoginStateEvents.add(new LoginStateEvent(LoginStateEventType.SIGN_OUT, null));
        Account previous = mSelectedAccount.getAndSet(null);
        if (previous != null) {
            for (OnAccountChange listener : mAccountListeners) {
                listener.onAccountChanged(null);
            }
        }
    }

    public String printDebugInfo() {
        return "FakeSignInService{signed=" + mIsSigned.get() + ", account=" + mSelectedAccount.get() + "}";
    }

    public int getRefreshTokenCallCount() {
        return mRefreshTokenCallCount.get();
    }

    public int getSignInCallCount() {
        return mSignInCallCount.get();
    }

    public int getSignOutCallCount() {
        return mSignOutCallCount.get();
    }

    public int getGetAccountsCallCount() {
        return mGetAccountsCallCount.get();
    }

    public int getMaxConcurrentRefresh() {
        return mMaxConcurrentRefresh.get();
    }

    public int getRequestRetryCount() {
        return mRequestRetryCount.get();
    }

    public void incrementRequestRetryCount() {
        mRequestRetryCount.incrementAndGet();
    }

    public List<LoginStateEvent> getLoginStateEvents() {
        return Collections.unmodifiableList(mLoginStateEvents);
    }

    public void setRefreshShouldFail(boolean shouldFail) {
        mRefreshShouldFail = shouldFail;
    }

    public void setRefreshDelayMs(long delayMs) {
        mRefreshDelayMs = delayMs;
    }

    public void setSignInShouldFail(boolean shouldFail) {
        mSignInShouldFail = shouldFail;
    }

    public void setSignInDelayMs(long delayMs) {
        mSignInDelayMs = delayMs;
    }

    public enum LoginStateEventType {
        SIGN_IN_STATE_CHANGED,
        TOKEN_UPDATED,
        TOKEN_REFRESHED,
        ACCOUNT_CHANGED,
        SIGN_OUT
    }

    public static class LoginStateEvent {
        private final LoginStateEventType mType;
        private final Object mData;
        private final long mTimestamp;

        public LoginStateEvent(LoginStateEventType type, Object data) {
            mType = type;
            mData = data;
            mTimestamp = System.currentTimeMillis();
        }

        public LoginStateEventType getType() {
            return mType;
        }

        public Object getData() {
            return mData;
        }

        public long getTimestamp() {
            return mTimestamp;
        }

        @Override
        public String toString() {
            return "LoginStateEvent{type=" + mType + ", data=" + mData + ", time=" + mTimestamp + "}";
        }
    }

    public static class UserCode {
        private final String mSignInCode;
        private final String mSignInUrl;

        public UserCode(String signInCode, String signInUrl) {
            mSignInCode = signInCode;
            mSignInUrl = signInUrl;
        }

        public String getSignInCode() {
            return mSignInCode;
        }

        public String getSignInUrl() {
            return mSignInUrl;
        }
    }

    public static class TokenRefreshException extends RuntimeException {
        private final boolean mIsPermanent;

        public TokenRefreshException(String message, boolean isPermanent) {
            super(message);
            mIsPermanent = isPermanent;
        }

        public boolean isPermanent() {
            return mIsPermanent;
        }
    }
}
