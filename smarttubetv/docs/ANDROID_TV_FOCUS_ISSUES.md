# Android TV 焦点问题深度分析与解决方案

## 目录
1. [问题概述](#问题概述)
2. [为什么 Android TV 特别容易出现焦点问题](#为什么-android-tv-特别容易出现焦点问题)
3. [常见问题场景分析](#常见问题场景分析)
4. [现有代码分析](#现有代码分析)
5. [测试框架](#测试框架)
6. [建议的修复方案](#建议的修复方案)

---

## 问题概述

当前项目中用户反馈了以下焦点相关问题：

1. **首页快速滚动后焦点偶发丢失** - 快速用遥控器浏览时，有时会失去焦点
2. **Continuation 加载后焦点跳回顶部** - 分页加载更多内容后，焦点错误地跳回顶部
3. **RecyclerView 局部刷新后焦点错位** - 更新单个视频卡片后，焦点位置发生偏移
4. **返回首页后焦点恢复错误** - 从详情页返回首页时，焦点没有正确恢复到之前的位置
5. **分类切换时焦点状态不一致** - 在不同分类间切换时，焦点行为不可预测
6. **卡片刷新时出现 focus ring 闪烁** - 视频卡片更新时，焦点指示器出现不必要的闪烁

---

## 为什么 Android TV 特别容易出现焦点问题

### 1. D-Pad 导航 vs 触摸屏
- **手机/平板**：用户直接触摸屏幕，焦点是隐式的，由触摸事件驱动
- **Android TV**：完全依赖 D-Pad 导航，焦点是用户交互的核心
- **关键差异**：在 TV 上，失去焦点意味着用户无法继续操作

### 2. 复杂的 Leanback 组件层级
```
BrowseSupportFragment
├── HeadersSupportFragment (侧边栏)
└── RowsSupportFragment (主内容)
    ├── VerticalGridView (垂直滚动)
    │   ├── ListRow (每一行)
    │   │   └── HorizontalGridView (水平滚动)
    │   │       └── 卡片视图
```
- 多层嵌套的 RecyclerView
- 复杂的焦点分发逻辑
- 多个可聚焦区域需要协调

### 3. 异步数据加载与 UI 更新
- 视频数据异步加载
- 图片 Glide 异步加载
- 分页 continuation 加载
- 这些异步操作与焦点管理容易产生竞态条件

### 4. 焦点搜索算法的复杂性
- Android 的焦点搜索 (`focusSearch()`) 需要考虑：
  - 方向（上/下/左/右）
  - 焦点可用性
  - 最近距离算法
  - 在复杂布局中容易产生意外结果

### 5. RecyclerView 回收机制
- ViewHolder 的回收复用
- `notifyDataSetChanged()` 会重建所有可见视图
- 焦点可能绑定到被回收的视图上

---

## 常见问题场景分析

### 场景 A: Continuation Append - 分页加载时焦点跳回顶部

**问题根源**：
1. 在 `VideoGroupObjectAdapter.append()` 中调用了 `notifyItemRangeInserted()`
2. RecyclerView 接收到通知后重新布局
3. 如果没有正确保存和恢复焦点，焦点可能会丢失或跳回

**现有代码位置**：
- `/app/smarttubetv/src/main/java/com/liskovsoft/smartyoutubetv2/tv/adapter/VideoGroupObjectAdapter.java:111-128`

**问题分析**：
```java
private void append(VideoGroup group) {
    int begin = mVideoItems.size();
    // ... 添加数据 ...
    notifyItemRangeInserted(begin, mVideoItems.size() - begin);
    // ❌ 没有保存和恢复焦点！
}
```

**建议修复**：
1. 在更新前保存焦点位置
2. 更新后尝试恢复焦点到相同或相关位置
3. 使用 `View.requestFocus()` 或 `RecyclerView.scrollToPosition()`

### 场景 B: 局部刷新后焦点错位

**问题根源**：
1. 使用 `notifyItemChanged()` 时，对应位置的 ViewHolder 会重新 bind
2. 如果焦点正好在该位置，可能会短暂失去焦点
3. 重新 bind 后，焦点可能不会自动回到原位置

**现有代码位置**：
- `/app/smarttubetv/src/main/java/com/liskovsoft/smartyoutubetv2/tv/adapter/VideoGroupObjectAdapter.java:203-216` (sync 方法)

**问题分析**：
```java
public void sync(VideoGroup group) {
    for (Video video : group.getVideos()) {
        // ... 查找并更新 ...
        notifyItemRangeChanged(i, 1);
        // ❌ 没有处理焦点保持！
    }
}
```

### 场景 C: 返回首页后焦点恢复错误

**问题根源**：
1. Fragment 状态保存/恢复机制
2. `BrowseSupportFragment` 有自己的状态保存逻辑
3. 与自定义的焦点恢复逻辑可能冲突

**现有代码位置**：
- `/app/smarttubetv/src/main/java/com/liskovsoft/smartyoutubetv2/tv/ui/browse/BrowseFragment.java:84-91` (onSaveInstanceState)

### 场景 D: 快速滚动时焦点丢失

**问题根源**：
1. 快速 D-Pad 输入导致多个焦点变化事件排队
2. RecyclerView 的布局计算与焦点事件不同步
3. 某些中间状态下，可聚焦的 View 可能暂时不可用

**相关代码**：
- `/app/smarttubetv/src/main/java/com/liskovsoft/smartyoutubetv2/tv/ui/browse/video/MultipleRowsFragment.java`

---

## 现有代码分析

### 1. BrowseFragment.java

**关键逻辑**：
- 继承自 `BrowseSupportFragment`
- 使用 `ArrayObjectAdapter` 管理侧边栏分类
- 通过 `BrowseSectionFragmentFactory` 创建内容 Fragment

**焦点相关代码**：
```java
// L344-375 - 焦点设置
public void selectSection(int index, boolean focusOnContent) {
    mFocusOnContent = focusOnContent;
    // ...
    setSelectedPosition(...);
}

// L344-348 - 手动聚焦内容
public void focusOnContent() {
    startHeadersTransitionSafe(false);
    if (getMainFragment() != null && getMainFragment().getView() != null) {
        getMainFragment().getView().requestFocus();
    }
}
```

**潜在问题**：
- `focusOnContent()` 只是请求 Fragment 根视图聚焦，不能保证聚焦到具体卡片
- 没有处理 `getView()` 返回 null 的情况
- 没有延迟机制等待布局完成

### 2. MultipleRowsFragment.java

**关键逻辑**：
- 继承自 `RowsSupportFragment`
- 管理多行视频内容
- 有 `isComputingLayout()` 检查来避免在布局过程中更新

**焦点相关代码**：
```java
// L280-283 - 恢复位置
private void restorePosition() {
    setPosition(mSelectedRowIndex);
}

// L291-302 - 设置位置
public void setPosition(int index) {
    if (index < 0) return;
    if (mRowsAdapter != null && index < mRowsAdapter.size()) {
        setSelectedPosition(index, false);
        mSelectedRowIndex = -1;
    } else {
        mSelectedRowIndex = index;
    }
}
```

**潜在问题**：
- `restorePosition()` 只恢复行位置，不恢复行内的具体项目位置
- 没有保存具体的焦点视图信息
- `setSelectedPosition()` 的第二个参数是 `false`，可能不会触发焦点变化

### 3. VideoGroupObjectAdapter.java

**关键逻辑**：
- 继承自 `ObjectAdapter` (Leanback)
- 管理一组视频
- 支持 append, prepend, sync, remove 操作

**更新方法**：
```java
// L111-128 - append
private void append(VideoGroup group) {
    int begin = mVideoItems.size();
    // ... 添加数据 ...
    notifyItemRangeInserted(begin, mVideoItems.size() - begin);
}

// L203-216 - sync
public void sync(VideoGroup group) {
    // ... 更新数据 ...
    notifyItemRangeChanged(i, 1);
}
```

**问题**：
- 所有更新方法都没有考虑焦点保持
- 没有保存/恢复焦点位置的逻辑
- 没有防止不必要更新的机制

### 4. VideoCardPresenter.java

**关键逻辑**：
- 继承自 `LongClickPresenter`
- 创建和绑定视频卡片视图

**焦点处理**：
```java
// L70-91 - 创建视图
ComplexImageCardView cardView = new ComplexImageCardView(context) {
    @Override
    public void setSelected(boolean selected) {
        updateCardBackgroundColor(this, selected);
        super.setSelected(selected);
    }
};
cardView.setFocusable(true);
cardView.setFocusableInTouchMode(true);
```

**潜在问题**：
- 重写了 `setSelected()` 但没有处理焦点相关的状态
- 没有设置 `nextFocusUp/Down/Left/Right` 来控制焦点导航
- Glide 图片异步加载可能导致 focus ring 闪烁

---

## 测试框架

### 已创建的测试文件

1. **FakeFocusEvent.java** - 模拟焦点事件的工具类
   - `setFocus()`, `clearFocus()`
   - `navigateUp()/Down/Left/Right()`
   - `rapidNavigation()` - 模拟快速按键

2. **FocusStateMonitor.java** - 监控和记录焦点状态
   - 记录焦点变化历史
   - 统计 bind/layout/focusSearch 次数
   - 辅助验证断言

3. **RecyclerViewStateRecorder.java** - 记录 RecyclerView 状态
   - 状态快照
   - 验证位置和滚动稳定性

4. **LeanbackFocusStateTest.java** - 核心测试类
   - `testContinuationAppend_FocusMaintained()`
   - `testPartialRefresh_FocusStable()`
   - `testHomeReturn_FocusRestored()`
   - `testRapidRemoteScroll_FocusStable()`

5. **RecyclerViewFocusRecoveryTest.java** - RecyclerView 焦点恢复专项测试

6. **HomeFeedFocusIntegrationTest.java** - Home Feed 集成测试

### 如何运行测试

```bash
# 运行单元测试
./gradlew smarttubetv:testDebugUnitTest

# 运行特定测试类
./gradlew smarttubetv:testDebugUnitTest --tests "com.liskovsoft.smartyoutubetv2.tv.focus.LeanbackFocusStateTest"
```

---

## 建议的修复方案

### 1. 创建焦点管理辅助类

创建一个 `FocusManagerHelper` 类来统一处理焦点保存和恢复：

```java
public class FocusManagerHelper {
    private int savedFocusPosition = -1;
    private View savedFocusView = null;
    private WeakReference<RecyclerView> recyclerViewRef;

    public void saveFocus(RecyclerView recyclerView) {
        this.recyclerViewRef = new WeakReference<>(recyclerView);
        this.savedFocusPosition = FocusStateMonitor.findFocusedPosition(recyclerView);
        this.savedFocusView = recyclerView.findFocus();
    }

    public boolean restoreFocus() {
        RecyclerView recyclerView = recyclerViewRef.get();
        if (recyclerView == null) return false;

        // 先尝试恢复到保存的位置
        if (savedFocusPosition >= 0) {
            recyclerView.scrollToPosition(savedFocusPosition);
            
            // 延迟请求焦点，等待布局完成
            recyclerView.post(() -> {
                View view = findViewAtPosition(recyclerView, savedFocusPosition);
                if (view != null && view.isFocusable()) {
                    view.requestFocus();
                }
            });
            return true;
        }
        return false;
    }
}
```

### 2. 修改 VideoGroupObjectAdapter

在 `append()`, `sync()` 等方法中添加焦点保持逻辑：

```java
public class VideoGroupObjectAdapter extends ObjectAdapter {
    private FocusManagerHelper focusHelper = new FocusManagerHelper();

    public void append(VideoGroup group) {
        // 保存当前焦点
        RecyclerView recyclerView = findAttachedRecyclerView();
        if (recyclerView != null) {
            focusHelper.saveFocus(recyclerView);
        }

        // 原有更新逻辑
        int begin = mVideoItems.size();
        // ... 添加数据 ...
        notifyItemRangeInserted(begin, mVideoItems.size() - begin);

        // 恢复焦点
        if (recyclerView != null) {
            recyclerView.post(() -> focusHelper.restoreFocus());
        }
    }
}
```

### 3. 修改 MultipleRowsFragment

增强位置保存和恢复逻辑：

```java
public class MultipleRowsFragment extends RowsSupportFragment {
    private int mSelectedRowIndex = -1;
    private SparseIntArray mRowItemPositions = new SparseIntArray(); // 保存每一行的选中位置

    @Override
    public void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        // 保存当前选中的行
        outState.putInt("selectedRow", getSelectedPosition());
        // 保存每一行的选中位置
        saveAllRowItemPositions(outState);
    }

    @Override
    public void onViewStateRestored(Bundle savedInstanceState) {
        super.onViewStateRestored(savedInstanceState);
        if (savedInstanceState != null) {
            int row = savedInstanceState.getInt("selectedRow", -1);
            if (row >= 0) {
                setPosition(row);
                // 恢复该行的选中位置
                restoreRowItemPosition(row, savedInstanceState);
            }
        }
    }

    private void saveAllRowItemPositions(Bundle outState) {
        // 遍历所有行，保存各自的选中位置
    }

    private void restoreRowItemPosition(int row, Bundle savedInstanceState) {
        // 恢复特定行的选中位置
    }
}
```

### 4. 优化卡片刷新，避免 focus ring 闪烁

在 `VideoCardPresenter` 中：

```java
@Override
public void onBindViewHolder(Presenter.ViewHolder viewHolder, Object item) {
    // 检查数据是否真的变化了，避免不必要的更新
    if (isDataTheSame(viewHolder.itemView.getTag(), item)) {
        return;
    }

    // 原有绑定逻辑...
    
    // 使用 Glide 的 `dontAnimate()` 或 `placeholder()` 来避免图片加载导致的闪烁
    Glide.with(context)
        .load(url)
        .dontAnimate() // 禁用动画避免闪烁
        .into(imageView);
}

private boolean isDataTheSame(Object oldItem, Object newItem) {
    // 比较关键数据字段
    if (oldItem instanceof Video && newItem instanceof Video) {
        Video oldVideo = (Video) oldItem;
        Video newVideo = (Video) newItem;
        return Objects.equals(oldVideo.title, newVideo.title)
            && Objects.equals(oldVideo.cardImageUrl, newVideo.cardImageUrl);
    }
    return false;
}
```

### 5. 添加防抖动的焦点请求

创建一个 `FocusRequestDebouncer`：

```java
public class FocusRequestDebouncer {
    private static final long DEBOUNCE_DELAY = 100; // ms
    private Handler handler = new Handler(Looper.getMainLooper());
    private Runnable pendingFocusRequest;

    public void requestFocusDebounced(View view) {
        if (pendingFocusRequest != null) {
            handler.removeCallbacks(pendingFocusRequest);
        }
        
        pendingFocusRequest = () -> {
            if (view != null && view.isAttachedToWindow()) {
                view.requestFocus();
            }
            pendingFocusRequest = null;
        };
        
        handler.postDelayed(pendingFocusRequest, DEBOUNCE_DELAY);
    }
}
```

---

## 总结

Android TV 焦点问题的核心挑战在于：

1. **焦点是核心交互** - 失去焦点 = 用户无法操作
2. **复杂的组件层级** - Leanback 的多层嵌套结构
3. **异步操作与焦点的竞态** - 数据加载、图片加载、UI 更新都是异步的
4. **RecyclerView 的回收机制** - ViewHolder 复用会干扰焦点状态

通过上述的测试框架和修复方案，可以系统性地解决这些问题，提升用户体验。
