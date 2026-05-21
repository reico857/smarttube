package com.liskovsoft.smartyoutubetv2.common.auth;

import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 专门测试登录状态一致性、Token刷新、并发请求以及待机恢复等场景的测试类。
 */
public class AuthStateConsistencyTest {

    private FakeTokenProvider tokenProvider;
    private AuthInterceptor interceptor;
    private FakeUIStateReceiver uiStateReceiver;
    private FakeApiClient apiClient;

    @Before
    public void setup() {
        uiStateReceiver = new FakeUIStateReceiver();
        tokenProvider = new FakeTokenProvider(uiStateReceiver);
        interceptor = new AuthInterceptor(tokenProvider, uiStateReceiver);
        apiClient = new FakeApiClient(interceptor);
    }

    /**
     * 场景 A：token 过期自动刷新
     */
    @Test
    public void testTokenExpiredAutoRefresh() {
        // 初始状态：Token过期
        tokenProvider.setToken("EXPIRED_TOKEN");
        tokenProvider.setShouldRefreshSuccess(true);
        uiStateReceiver.setLoggedIn(true);

        // 发起请求
        FakeResponse response = apiClient.executeRequest("FeedRequest");

        // 验证：
        // 1. refresh 调用次数为 1
        assertEquals(1, tokenProvider.getRefreshCount());
        // 2. request retry 次数为 1 (原始请求1次，重试1次，所以execute被拦截器调用2次，但对于Client来说是成功的)
        assertEquals(200, response.code);
        assertEquals("NEW_FRESH_TOKEN", response.usedToken);
        // 3. 当前 active token 更新
        assertEquals("NEW_FRESH_TOKEN", tokenProvider.getCurrentToken());
        // 4. UI 登录状态保持一致
        assertTrue(uiStateReceiver.isLoggedIn());
    }

    /**
     * 场景 B：并发请求触发 refresh (避免 refresh storm)
     */
    @Test
    public void testConcurrentRequestsTriggerRefresh() throws InterruptedException {
        tokenProvider.setToken("EXPIRED_TOKEN");
        tokenProvider.setShouldRefreshSuccess(true);
        // 模拟刷新耗时
        tokenProvider.setRefreshDelayMs(200);

        int threadCount = 5;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch latch = new CountDownLatch(threadCount);
        List<FakeResponse> responses = new ArrayList<>();

        for (int i = 0; i < threadCount; i++) {
            executor.submit(() -> {
                FakeResponse response = apiClient.executeRequest("ConcurrentRequest");
                synchronized (responses) {
                    responses.add(response);
                }
                latch.countDown();
            });
        }

        latch.await(2, TimeUnit.SECONDS);

        // 验证：
        // 1. 只触发一次 refresh
        assertEquals(1, tokenProvider.getRefreshCount());
        // 2. 所有请求都成功使用了新Token
        assertEquals(threadCount, responses.size());
        for (FakeResponse res : responses) {
            assertEquals(200, res.code);
            assertEquals("NEW_FRESH_TOKEN", res.usedToken);
        }
    }

    /**
     * 场景 C：待机恢复
     */
    @Test
    public void testStandbyRecovery() {
        // 模拟长时间待机后，内存被清理，但持久化存储了过期的Token
        tokenProvider.setToken("EXPIRED_TOKEN");
        tokenProvider.setShouldRefreshSuccess(true);
        uiStateReceiver.setLoggedIn(true); // UI 恢复时认为已登录

        // 恢复后首页自动请求 Feed
        FakeResponse feedResponse = apiClient.executeRequest("FeedRequest");

        // 验证自动刷新成功，并使用了新Token
        assertEquals(1, tokenProvider.getRefreshCount());
        assertEquals(200, feedResponse.code);
        assertEquals("NEW_FRESH_TOKEN", feedResponse.usedToken);
        assertTrue(uiStateReceiver.isLoggedIn());
    }

    /**
     * 场景 D：refresh 失败
     */
    @Test
    public void testRefreshFailure() {
        tokenProvider.setToken("EXPIRED_TOKEN");
        // 模拟 Refresh Token 也失效了
        tokenProvider.setShouldRefreshSuccess(false);
        uiStateReceiver.setLoggedIn(true);

        FakeResponse response = apiClient.executeRequest("FeedRequest");

        // 验证：
        // 1. 返回401，不进入无限重试
        assertEquals(401, response.code);
        assertEquals(1, tokenProvider.getRefreshCount());
        // 2. 登录状态被正确清理
        assertFalse(uiStateReceiver.isLoggedIn());
        assertEquals(1, uiStateReceiver.getLogoutEventCount());
    }

    // ================== Mocks & Fakes ==================

    static class FakeTokenProvider {
        private String currentToken;
        private boolean shouldRefreshSuccess;
        private int refreshCount = 0;
        private long refreshDelayMs = 0;
        private final FakeUIStateReceiver uiStateReceiver;
        private final Object refreshLock = new Object();
        private boolean isRefreshing = false;

        FakeTokenProvider(FakeUIStateReceiver uiStateReceiver) {
            this.uiStateReceiver = uiStateReceiver;
        }

        public void setToken(String token) {
            this.currentToken = token;
        }

        public String getCurrentToken() {
            return currentToken;
        }

        public void setShouldRefreshSuccess(boolean success) {
            this.shouldRefreshSuccess = success;
        }

        public void setRefreshDelayMs(long ms) {
            this.refreshDelayMs = ms;
        }

        public int getRefreshCount() {
            return refreshCount;
        }

        /**
         * 模拟同步的 Token 刷新，内部包含防并发风暴逻辑
         */
        public synchronized boolean refreshToken() {
            refreshCount++;
            if (refreshDelayMs > 0) {
                try {
                    Thread.sleep(refreshDelayMs);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }

            if (shouldRefreshSuccess) {
                currentToken = "NEW_FRESH_TOKEN";
                return true;
            } else {
                currentToken = null;
                uiStateReceiver.setLoggedIn(false);
                return false;
            }
        }
    }

    static class FakeUIStateReceiver {
        private boolean isLoggedIn;
        private int logoutEventCount = 0;

        public void setLoggedIn(boolean loggedIn) {
            if (this.isLoggedIn && !loggedIn) {
                logoutEventCount++;
            }
            this.isLoggedIn = loggedIn;
        }

        public boolean isLoggedIn() {
            return isLoggedIn;
        }

        public int getLogoutEventCount() {
            return logoutEventCount;
        }
    }

    static class FakeResponse {
        int code;
        String usedToken;

        FakeResponse(int code, String usedToken) {
            this.code = code;
            this.usedToken = usedToken;
        }
    }

    static class AuthInterceptor {
        private final FakeTokenProvider tokenProvider;
        private final FakeUIStateReceiver uiStateReceiver;
        private final Object lock = new Object();
        private boolean isRefreshing = false;

        AuthInterceptor(FakeTokenProvider tokenProvider, FakeUIStateReceiver uiStateReceiver) {
            this.tokenProvider = tokenProvider;
            this.uiStateReceiver = uiStateReceiver;
        }

        public FakeResponse intercept(String requestName, NetworkChain chain) {
            String token = tokenProvider.getCurrentToken();
            FakeResponse response = chain.proceed(requestName, token);

            if (response.code == 401) {
                boolean refreshSuccess = false;
                synchronized (lock) {
                    // Double-checked locking 避免并发风暴
                    if (token != null && token.equals(tokenProvider.getCurrentToken())) {
                        refreshSuccess = tokenProvider.refreshToken();
                    } else {
                        // Token 已经被其他线程刷新
                        refreshSuccess = true;
                    }
                }

                if (refreshSuccess) {
                    // 使用新 Token 重试请求 (避免捕获旧 Token)
                    String newToken = tokenProvider.getCurrentToken();
                    return chain.proceed(requestName, newToken);
                }
            }
            return response;
        }
    }

    interface NetworkChain {
        FakeResponse proceed(String requestName, String token);
    }

    static class FakeApiClient {
        private final AuthInterceptor interceptor;

        FakeApiClient(AuthInterceptor interceptor) {
            this.interceptor = interceptor;
        }

        public FakeResponse executeRequest(String requestName) {
            return interceptor.intercept(requestName, (reqName, token) -> {
                if ("EXPIRED_TOKEN".equals(token)) {
                    return new FakeResponse(401, token);
                } else if (token != null && token.startsWith("NEW_FRESH_TOKEN")) {
                    return new FakeResponse(200, token);
                } else {
                    return new FakeResponse(401, token);
                }
            });
        }
    }
}
