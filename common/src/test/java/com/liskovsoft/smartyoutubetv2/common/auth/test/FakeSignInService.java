package com.liskovsoft.smartyoutubetv2.common.auth.test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public class FakeSignInService {
    private FakeAccount selectedAccount;
    private final List<FakeAccount> accounts = new ArrayList<>();
    private final List<AccountChangeListener> listeners = new CopyOnWriteArrayList<>();
    private final FakeTokenStore tokenStore;
    private final AtomicBoolean isRefreshing = new AtomicBoolean(false);
    private final AtomicInteger concurrentRefreshAttempts = new AtomicInteger(0);

    public interface AccountChangeListener {
        void onAccountChanged(FakeAccount account);
    }

    public FakeSignInService(FakeTokenStore tokenStore) {
        this.tokenStore = tokenStore;
    }

    public void addAccount(FakeAccount account) {
        accounts.add(account);
    }

    public List<FakeAccount> getAccounts() {
        return new ArrayList<>(accounts);
    }

    public void selectAccount(FakeAccount account) {
        this.selectedAccount = account;
        notifyAccountChanged(account);
    }

    public FakeAccount getSelectedAccount() {
        return selectedAccount;
    }

    public boolean isSigned() {
        return selectedAccount != null && tokenStore.getAccessToken() != null;
    }

    public void addAccountChangeListener(AccountChangeListener listener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public void removeAccountChangeListener(AccountChangeListener listener) {
        listeners.remove(listener);
    }

    private void notifyAccountChanged(FakeAccount account) {
        for (AccountChangeListener listener : listeners) {
            listener.onAccountChanged(account);
        }
    }

    public boolean refreshToken() {
        concurrentRefreshAttempts.incrementAndGet();
        
        // Use CAS to ensure only one refresh happens at a time
        if (!isRefreshing.compareAndSet(false, true)) {
            // Another refresh is already in progress
            concurrentRefreshAttempts.decrementAndGet();
            return waitForRefreshAndCheck();
        }

        try {
            // Simulate refresh delay
            Thread.sleep(100);
            return tokenStore.refreshToken();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } finally {
            isRefreshing.set(false);
            concurrentRefreshAttempts.decrementAndGet();
        }
    }

    private boolean waitForRefreshAndCheck() {
        // Wait for refresh to complete
        while (isRefreshing.get()) {
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return !tokenStore.isAccessTokenExpired();
    }

    public int getConcurrentRefreshAttempts() {
        return concurrentRefreshAttempts.get();
    }

    public boolean isRefreshing() {
        return isRefreshing.get();
    }

    public void signOut() {
        selectedAccount = null;
        tokenStore.clearTokens();
        notifyAccountChanged(null);
    }

    public String printDebugInfo() {
        return String.format("Signed: %s, Account: %s, Token Expired: %s",
                isSigned(),
                selectedAccount != null ? selectedAccount.getName() : "none",
                tokenStore.isAccessTokenExpired());
    }
}
