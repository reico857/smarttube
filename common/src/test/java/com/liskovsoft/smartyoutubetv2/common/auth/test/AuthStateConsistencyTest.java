package com.liskovsoft.smartyoutubetv2.common.auth.test;

import org.junit.Before;
import org.junit.Test;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;

public class AuthStateConsistencyTest {

    private FakeTokenStore tokenStore;
    private FakeSignInService signInService;
    private FakeApiService apiService;
    private FakeFeedService feedService;
    private FakeAccount testAccount;

    @Before
    public void setUp() {
        tokenStore = new FakeTokenStore();
        signInService = new FakeSignInService(tokenStore);
        apiService = new FakeApiService(signInService, tokenStore);
        feedService = new FakeFeedService(apiService, signInService);
        
        testAccount = new FakeAccount("1", "Test User", "test@example.com");
        signInService.addAccount(testAccount);
    }

    @Test
    public void testScenarioA_TokenExpiredAutoRefresh() {
        System.out.println("=== 测试场景 A: Token 过期自动刷新 ===");
        
        // 1. 登录并设置初始 token
        signInService.selectAccount(testAccount);
        tokenStore.setTokens("initial_token", "refresh_token_123", 1000); // 1秒有效期
        
        assertTrue("应该已登录", signInService.isSigned());
        assertEquals("初始 token 更新计数应为 1", 1, tokenStore.getAccessTokenUpdateCount());
        
        // 2. 让 token 过期
        tokenStore.expireAccessTokenImmediately();
        assertTrue("Token 应该已过期", tokenStore.isAccessTokenExpired());
        
        // 3. 发起 API 请求
        FakeApiService.ApiResponse response = apiService.makeApiRequest("/test");
        
        // 4. 验证结果
        assertTrue("API 请求应该成功", response.success);
        assertEquals("状态码应该是 200", 200, response.statusCode);
        assertEquals("Refresh 应该被调用一次", 1, tokenStore.getRefreshCallCount());
        assertEquals("应该有 1 次重试", 1, apiService.getRetryCount());
        assertEquals("Token 应该被更新", 2, tokenStore.getAccessTokenUpdateCount());
        assertFalse("新 Token 不应该过期", tokenStore.isAccessTokenExpired());
        
        // 5. 验证请求使用的 token 顺序
        List<String> tokens = apiService.getRequestTokens();
        assertEquals("应该有 2 个 token 记录", 2, tokens.size());
        assertEquals("第一个请求应该使用旧 token", "initial_token", tokens.get(0));
        assertNotEquals("第二个请求应该使用新 token", "initial_token", tokens.get(1));
        assertTrue("新 token 应该包含 'new_access_token'", tokens.get(1).startsWith("new_access_token_"));
        
        System.out.println("✓ 场景 A 测试通过: Token 过期自动刷新成功");
    }

    @Test
    public void testScenarioB_ConcurrentRequestsPreventRefreshStorm() throws InterruptedException {
        System.out.println("=== 测试场景 B: 并发请求防止 Refresh Storm ===");
        
        // 1. 设置过期 token
        signInService.selectAccount(testAccount);
        tokenStore.setTokens("initial_token", "refresh_token_123", 1000);
        tokenStore.expireAccessTokenImmediately();
        
        int concurrentRequests = 10;
        CountDownLatch latch = new CountDownLatch(concurrentRequests);
        List<FakeApiService.ApiResponse> responses = new ArrayList<>();
        AtomicInteger successCount = new AtomicInteger(0);
        
        // 2. 同时发起多个请求
        for (int i = 0; i < concurrentRequests; i++) {
            final int requestId = i;
            new Thread(() -> {
                try {
                    FakeApiService.ApiResponse response = apiService.makeApiRequest("/request_" + requestId);
                    synchronized (responses) {
                        responses.add(response);
                    }
                    if (response.success) {
                        successCount.incrementAndGet();
                    }
                } finally {
                    latch.countDown();
                }
            }).start();
        }
        
        // 3. 等待所有请求完成
        assertTrue("所有请求应该在 5 秒内完成", latch.await(5, TimeUnit.SECONDS));
        
        // 4. 验证结果
        assertEquals("所有请求应该成功", concurrentRequests, successCount.get());
        assertEquals("Refresh 应该只被调用一次", 1, tokenStore.getRefreshCallCount());
        assertEquals("Token 应该被更新", 2, tokenStore.getAccessTokenUpdateCount());
        
        System.out.println("✓ 场景 B 测试通过: 成功防止了 Refresh Storm");
        System.out.println("  - 并发请求数: " + concurrentRequests);
        System.out.println("  - 成功请求数: " + successCount.get());
        System.out.println("  - Refresh 调用次数: " + tokenStore.getRefreshCallCount());
    }

    @Test
    public void testScenarioC_StandbyRecoveryAutoRefresh() throws InterruptedException {
        System.out.println("=== 测试场景 C: 待机恢复自动刷新 ===");
        
        final AtomicBoolean accountChangedEvent = new AtomicBoolean(false);
        final AtomicBoolean feedLoadedEvent = new AtomicBoolean(false);
        
        // 1. 添加账户变更监听器
        signInService.addAccountChangeListener(account -> {
            if (account != null) {
                accountChangedEvent.set(true);
            }
        });
        
        // 2. 登录并加载 feed
        signInService.selectAccount(testAccount);
        tokenStore.setTokens("initial_token", "refresh_token_123", 3600000); // 1小时
        
        // 初始加载 feed
        CountDownLatch initialFeedLatch = new CountDownLatch(1);
        feedService.loadFeed(new FakeFeedService.FeedLoadListener() {
            @Override
            public void onFeedLoaded(List<String> items) {
                feedLoadedEvent.set(true);
                initialFeedLatch.countDown();
            }
            
            @Override
            public void onFeedError(String error) {
                initialFeedLatch.countDown();
            }
        });
        
        assertTrue("初始 feed 应该加载成功", initialFeedLatch.await(2, TimeUnit.SECONDS));
        assertTrue("Feed 应该已加载", feedService.isFeedLoaded());
        assertEquals("应该有 1 次 feed 加载", 1, feedService.getFeedLoadCount());
        
        // 3. 模拟待机（token 过期）
        System.out.println("  模拟待机状态...");
        tokenStore.expireAccessTokenImmediately();
        feedService.reset();
        apiService.resetStats();
        feedLoadedEvent.set(false);
        
        // 4. 模拟应用恢复，重新加载 feed
        System.out.println("  应用恢复，重新加载 feed...");
        CountDownLatch recoveryLatch = new CountDownLatch(1);
        
        feedService.loadFeed(new FakeFeedService.FeedLoadListener() {
            @Override
            public void onFeedLoaded(List<String> items) {
                feedLoadedEvent.set(true);
                recoveryLatch.countDown();
            }
            
            @Override
            public void onFeedError(String error) {
                recoveryLatch.countDown();
            }
        });
        
        assertTrue("恢复时 feed 应该加载成功", recoveryLatch.await(2, TimeUnit.SECONDS));
        
        // 5. 验证结果
        assertTrue("Feed 应该已重新加载", feedService.isFeedLoaded());
        assertEquals("Refresh 应该被调用一次", 1, tokenStore.getRefreshCallCount());
        assertEquals("应该有 1 次重试", 1, apiService.getRetryCount());
        assertFalse("Token 不应该过期", tokenStore.isAccessTokenExpired());
        
        System.out.println("✓ 场景 C 测试通过: 待机恢复后自动刷新成功");
    }

    @Test
    public void testScenarioD_RefreshFailedProperHandling() throws InterruptedException {
        System.out.println("=== 测试场景 D: Refresh 失败时正确处理 ===");
        
        // 1. 登录并设置过期 token，配置 refresh 失败
        signInService.selectAccount(testAccount);
        tokenStore.setTokens("initial_token", "invalid_refresh_token", 1000);
        tokenStore.expireAccessTokenImmediately();
        tokenStore.setRefreshShouldFail(true);
        
        final AtomicBoolean signedOutEvent = new AtomicBoolean(false);
        
        // 2. 添加监听器监听登出事件
        signInService.addAccountChangeListener(account -> {
            if (account == null) {
                signedOutEvent.set(true);
            }
        });
        
        // 3. 发起 API 请求
        FakeApiService.ApiResponse response = apiService.makeApiRequest("/test");
        
        // 4. 验证请求失败
        assertFalse("API 请求应该失败", response.success);
        assertEquals("状态码应该是 401", 401, response.statusCode);
        assertEquals("Refresh 应该被调用一次", 1, tokenStore.getRefreshCallCount());
        
        // 5. 手动触发登出（模拟实际应用行为）
        System.out.println("  Refresh 失败，执行登出...");
        signInService.signOut();
        
        // 6. 验证登出状态
        assertFalse("应该已登出", signInService.isSigned());
        assertNull("不应该有选中的账户", signInService.getSelectedAccount());
        assertNull("Access token 应该被清除", tokenStore.getAccessToken());
        assertTrue("应该收到登出事件", signedOutEvent.get());
        
        // 7. 验证没有无限重试
        assertEquals("重试次数应该是 1，不是无限", 1, apiService.getRetryCount());
        
        System.out.println("✓ 场景 D 测试通过: Refresh 失败时正确处理");
    }

    @Test
    public void testLoginStateSyncAcrossComponents() {
        System.out.println("=== 测试: 登录状态在组件间同步 ===");
        
        List<FakeAccount> accountChangeHistory = new ArrayList<>();
        
        // 1. 添加多个监听器
        signInService.addAccountChangeListener(account -> {
            synchronized (accountChangeHistory) {
                accountChangeHistory.add(account);
            }
        });
        
        AtomicBoolean listener2Called = new AtomicBoolean(false);
        signInService.addAccountChangeListener(account -> {
            listener2Called.set(true);
        });
        
        // 2. 登录
        signInService.selectAccount(testAccount);
        
        // 3. 验证事件被正确传播
        assertEquals("应该收到一次账户变更事件", 1, accountChangeHistory.size());
        assertEquals("变更的账户应该是 testAccount", testAccount, accountChangeHistory.get(0));
        assertTrue("第二个监听器也应该被调用", listener2Called.get());
        
        // 4. 登出
        accountChangeHistory.clear();
        listener2Called.set(false);
        signInService.signOut();
        
        // 5. 验证登出事件也被传播
        assertEquals("登出也应该触发事件", 1, accountChangeHistory.size());
        assertNull("事件应该传递 null 账户", accountChangeHistory.get(0));
        assertTrue("第二个监听器在登出时也应该被调用", listener2Called.get());
        
        System.out.println("✓ 登录状态同步测试通过");
    }

    @Test
    public void testMultipleRefreshScenarios() {
        System.out.println("=== 测试: 多次 Refresh 场景 ===");
        
        signInService.selectAccount(testAccount);
        
        // 第一次 refresh
        tokenStore.setTokens("token_1", "refresh_1", 100);
        tokenStore.expireAccessTokenImmediately();
        apiService.makeApiRequest("/test1");
        assertEquals("第一次 refresh", 1, tokenStore.getRefreshCallCount());
        
        // 第二次 refresh
        tokenStore.expireAccessTokenImmediately();
        apiService.resetStats();
        apiService.makeApiRequest("/test2");
        assertEquals("第二次 refresh", 2, tokenStore.getRefreshCallCount());
        
        // 第三次 refresh
        tokenStore.expireAccessTokenImmediately();
        apiService.resetStats();
        apiService.makeApiRequest("/test3");
        assertEquals("第三次 refresh", 3, tokenStore.getRefreshCallCount());
        
        // 验证 token 更新次数是 4 (初始 + 3次 refresh)
        assertEquals("Token 更新次数", 4, tokenStore.getAccessTokenUpdateCount());
        
        System.out.println("✓ 多次 Refresh 测试通过");
    }
}
