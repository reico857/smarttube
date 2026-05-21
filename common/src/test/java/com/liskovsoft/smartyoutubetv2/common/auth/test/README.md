# 认证状态一致性测试

## 概述

本文档描述了针对 Smart YouTube TV 应用中认证状态一致性问题的测试实现。这些测试覆盖了实际使用中常见的问题场景，包括 token 刷新、并发请求处理、应用恢复等。

## 问题背景

用户反馈了以下问题：
1. **UI 显示已登录，但 API 请求返回 401** - 认证状态不同步
2. **Token 过期后没有自动刷新** - 缺少自动刷新机制
3. **多个请求同时触发 token refresh** - 产生 refresh storm
4. **Refresh 成功后部分请求仍使用旧 token** - token 更新不同步
5. **登录恢复后首页数据不刷新** - 应用生命周期事件处理不当
6. **部分请求进入无限 retry** - 错误处理不完善

## 测试架构

### Mock 类

我们创建了以下 mock 类来模拟真实系统的行为：

1. **FakeAccount** - 模拟用户账户
2. **FakeTokenStore** - 模拟 token 存储，支持过期控制和刷新统计
3. **FakeSignInService** - 模拟登录服务，支持账户管理和并发控制
4. **FakeApiService** - 模拟 API 服务，支持 401 响应和自动重试
5. **FakeFeedService** - 模拟首页 feed 服务

### 关键特性

- 线程安全的并发控制
- 可配置的 token 过期时间
- 详细的调用统计
- 支持模拟各种失败场景
- 无 sleep-based 测试，确保稳定性

## 测试场景

### 场景 A: Token 过期自动刷新

**目标**: 验证当 access token 过期时，系统能够自动刷新并使用新 token 重试请求。

**测试步骤**:
1. 用户已登录，持有有效 token
2. Token 过期
3. 发起 API 请求
4. 验证：
   - Refresh token 被调用
   - 请求被重试
   - 使用新 token 成功完成请求
   - UI 状态保持一致

**关键断言**:
- `refreshCallCount == 1`
- `retryCount == 1`
- 新 token 与旧 token 不同
- 最终请求成功

**为什么线上容易出现问题**:
- Token 刷新与请求重试之间可能存在竞态条件
- 多个组件可能独立检查 token 状态，导致不一致
- 网络延迟可能导致 token 检查和实际请求之间的状态变化

### 场景 B: 并发请求防止 Refresh Storm

**目标**: 验证当多个并发请求同时收到 401 时，只有一个 refresh 被触发。

**测试步骤**:
1. 设置过期的 token
2. 同时发起 10 个并发请求
3. 验证：
   - 只有一个 refresh 调用
   - 所有请求最终都成功
   - 没有并发问题

**关键断言**:
- `refreshCallCount == 1`
- 所有 10 个请求都成功
- 没有数据竞争

**为什么线上容易出现问题**:
- 缺少适当的同步机制
- 使用单例模式但没有正确的并发控制
- 多个请求同时检测到 401，各自触发 refresh
- 可能导致 rate limiting 或账户锁定

**解决方案**:
- 使用 `AtomicBoolean.compareAndSet()` 确保只有一个 refresh 进行
- 其他请求等待 refresh 完成后再继续

### 场景 C: 待机恢复自动刷新

**目标**: 验证应用从后台待机恢复后，能自动处理过期 token 并刷新数据。

**测试步骤**:
1. 用户登录并加载 feed
2. 应用进入后台，token 过期
3. 应用回到前台
4. 验证：
   - Token 被自动刷新
   - Feed 正常重新加载
   - 登录状态保持一致

**关键断言**:
- `refreshCallCount == 1`
- Feed 重新加载成功
- 账户状态正确

**为什么线上容易出现问题**:
- `onResume()` 处理不当，没有检查 token 状态
- 长时间待机导致 token 过期，但 UI 仍显示已登录
- 缺少生命周期感知的认证检查
- Feed 缓存策略没有考虑 token 状态

### 场景 D: Refresh 失败正确处理

**目标**: 验证当 refresh token 也失效时，系统能正确清理状态并引导用户重新登录。

**测试步骤**:
1. 设置过期的 access token 和无效的 refresh token
2. 发起 API 请求
3. 验证：
   - Refresh 被调用一次
   - 请求失败
   - 用户被登出
   - 没有无限重试

**关键断言**:
- `refreshCallCount == 1` (不是无限)
- 用户已登出
- Token 被清除
- UI 状态更新

**为什么线上容易出现问题**:
- 缺少重试次数限制
- 错误处理不完善，导致无限重试循环
- 登出流程没有正确清理所有状态
- 多个组件可能有自己的重试逻辑

## 代码问题分析

基于项目代码分析，发现以下潜在问题：

### 1. 并发控制不足

**问题位置**: `MediaServiceManager` 和相关服务类

**问题**: 
- 使用 `CopyOnWriteArrayList` 处理监听器，但这只能保证列表的线程安全，不能保证业务逻辑的原子性
- 缺少对关键操作（如 token refresh）的并发控制
- 单例模式下，多个线程可能同时修改状态

**建议**:
```java
// 使用 AtomicBoolean 防止 refresh storm
private final AtomicBoolean isRefreshing = new AtomicBoolean(false);

public boolean refreshToken() {
    if (!isRefreshing.compareAndSet(false, true)) {
        return waitForRefresh();
    }
    try {
        // 执行 refresh
        return doRefresh();
    } finally {
        isRefreshing.set(false);
    }
}
```

### 2. 状态同步问题

**问题**:
- 账户状态变更可能没有通知所有相关组件
- `BrowsePresenter` 实现了 `AccountChangeListener`，但其他组件可能没有
- Token 更新和 UI 更新之间可能存在延迟

**建议**:
- 确保所有需要感知认证状态的组件都注册了监听器
- 使用响应式编程（RxJava）更好地管理状态变更
- 在关键状态变更后进行一致性检查

### 3. 生命周期处理

**问题位置**: `BrowsePresenter.onResume()`

**问题**:
- 当前只在超过 3 小时才刷新，没有检查 token 有效性
- 没有处理从后台恢复时的认证状态检查

**建议**:
```java
@Override
public void onViewResumed() {
    super.onViewResumed();
    // 总是检查认证状态，而不仅仅是时间
    checkAuthAndRefreshIfNeeded();
    refreshIfNeeded();
}
```

### 4. 错误处理不完善

**问题**:
- 缺少统一的错误处理策略
- 可能存在无限重试的风险
- Refresh 失败后没有明确的状态清理流程

**建议**:
- 实现重试次数限制
- 对不同类型的错误有明确的处理策略
- Refresh 失败后自动登出并清理状态

### 5. 依赖注入缺失

**问题**:
- 服务类使用静态单例模式（`MediaServiceManager.instance()`）
- 难以进行单元测试
- 耦合度高，难以替换实现

**建议**:
- 考虑使用依赖注入框架
- 至少使用工厂模式，便于 mock
- 定义清晰的接口，便于测试

## 测试运行

### 环境要求

- JDK 8+
- Android SDK
- JUnit 4

### 运行测试

```bash
# 在项目根目录运行
./gradlew common:testDebugUnitTest --tests "com.liskovsoft.smartyoutubetv2.common.auth.test.AuthStateConsistencyTest"
```

### 测试覆盖

- ✅ Token 过期自动刷新
- ✅ 并发请求防止 refresh storm
- ✅ 待机恢复自动刷新
- ✅ Refresh 失败正确处理
- ✅ 登录状态同步
- ✅ 多次 refresh 场景

## 最佳实践建议

### 1. 认证流程设计

```
1. 请求拦截器检测 401
2. 检查是否已有 refresh 在进行
3. 如果没有，启动 refresh
4. 如果有，等待 refresh 完成
5. 使用新 token 重试原请求
6. 如果 refresh 失败，登出用户
```

### 2. Token 管理

- 使用 `ExpiringToken` 类封装 token 和过期时间
- 提前刷新（在过期前 5-10 分钟）
- 持久化 refresh token，但要安全存储

### 3. 状态同步

- 使用事件总线或 RxJava 进行状态同步
- 确保所有 UI 组件都响应状态变更
- 在关键操作后验证状态一致性

### 4. 错误处理

- 实现断路器模式，防止级联失败
- 区分临时错误和永久错误
- 提供清晰的用户反馈

### 5. 测试策略

- 编写更多的单元测试
- 添加集成测试
- 进行压力测试验证并发场景
- 使用 mock 网络层进行端到端测试

## 总结

这些测试提供了对认证状态一致性问题的全面覆盖。通过理解和解决这些问题，可以显著提高应用的稳定性和用户体验。关键是要：

1. 正确处理并发
2. 确保状态同步
3. 完善错误处理
4. 充分测试各种场景
5. 遵循最佳实践

通过实施这些建议，可以有效减少用户反馈的认证相关问题。
