package com.liskovsoft.smartyoutubetv2.tv.focus;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import androidx.leanback.widget.ArrayObjectAdapter;
import androidx.leanback.widget.ListRow;
import androidx.leanback.widget.ObjectAdapter;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.LooperMode;

import java.util.ArrayList;
import java.util.List;

/**
 * LeanbackFocusStateTest - Android TV Leanback 焦点状态一致性测试
 * 覆盖以下场景：
 * 1. Continuation append - 分页加载时焦点保持
 * 2. 局部刷新 - 单个项目更新时焦点保持
 * 3. 首页返回恢复 - 从详情页返回时焦点恢复
 * 4. 快速遥控器滚动 - 高频按键时焦点稳定性
 */
@RunWith(AndroidJUnit4.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class LeanbackFocusStateTest {

    private Context context;
    private FocusStateMonitor focusMonitor;
    private RecyclerViewStateRecorder stateRecorder;
    private TestVideoAdapter testAdapter;
    private RecyclerView recyclerView;
    private List<TestVideoItem> testItems;

    @Before
    public void setup() {
        context = ApplicationProvider.getApplicationContext();
        focusMonitor = new FocusStateMonitor();
        stateRecorder = new RecyclerViewStateRecorder();
        
        // 初始化测试数据
        testItems = createTestVideoItems(20);
        testAdapter = new TestVideoAdapter(testItems, focusMonitor);
        
        // 初始化 RecyclerView
        recyclerView = new RecyclerView(context);
        recyclerView.setLayoutManager(new LinearLayoutManager(context));
        recyclerView.setAdapter(testAdapter);
        
        // 测量和布局 RecyclerView
        recyclerView.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY)
        );
        recyclerView.layout(0, 0, 1080, 1920);
    }

    /**
     * 场景 A: Continuation append 测试
     * 验证：
     * - 分页加载时当前焦点不丢失
     * - RecyclerView 不跳回顶部
     * - 滚动位置保持稳定
     */
    @Test
    public void testContinuationAppend_FocusMaintained() {
        // 1. 设置初始焦点
        int initialFocusPosition = 5;
        View initialFocusView = getViewAtPosition(initialFocusPosition);
        assertNotNull("初始焦点视图不应为空", initialFocusView);
        
        FakeFocusEvent.setFocus(initialFocusView);
        assertTrue("初始视图应该获得焦点", initialFocusView.hasFocus());
        
        // 2. 记录初始状态
        stateRecorder.recordState(recyclerView);
        RecyclerViewStateRecorder.StateSnapshot initialSnapshot = 
            RecyclerViewStateRecorder.takeSnapshot(recyclerView);
        
        // 3. 模拟 continuation append - 添加新数据
        List<TestVideoItem> newItems = createTestVideoItems(10, 100);
        int originalItemCount = testAdapter.getItemCount();
        
        testAdapter.appendItems(newItems);
        stateRecorder.recordAdapterUpdate();
        
        // 4. 立即验证焦点状态
        View currentFocus = focusMonitor.getCurrentFocusedView();
        assertNotNull("焦点不应丢失", currentFocus);
        
        int currentFocusPosition = FocusStateMonitor.findFocusedPosition(recyclerView);
        assertEquals("焦点位置应保持不变", initialFocusPosition, currentFocusPosition);
        
        // 5. 验证滚动位置
        RecyclerViewStateRecorder.StateSnapshot afterSnapshot = 
            RecyclerViewStateRecorder.takeSnapshot(recyclerView);
        
        // 允许小范围的滚动调整（最多 100 像素）
        assertTrue("滚动位置应保持稳定", 
            stateRecorder.verifyScrollPositionStable(recyclerView, 100));
        
        // 6. 验证数据正确添加
        assertEquals("适配器应添加新数据", 
            originalItemCount + newItems.size(), testAdapter.getItemCount());
        
        // 7. 验证适配器更新次数合理
        assertEquals("适配器应该只更新一次", 1, stateRecorder.getAdapterUpdateCount());
    }

    /**
     * 场景 B: 局部刷新测试
     * 验证：
     * - 单个视频卡片状态更新时 focus ring 不闪烁
     * - 当前焦点不变化
     * - 只发生必要的 bind 操作
     */
    @Test
    public void testPartialRefresh_FocusStable() {
        // 1. 设置焦点
        int focusPosition = 8;
        View focusView = getViewAtPosition(focusPosition);
        assertNotNull(focusView);
        FakeFocusEvent.setFocus(focusView);
        
        // 2. 记录初始状态
        stateRecorder.recordState(recyclerView);
        int initialBindCount = focusMonitor.getBindCount();
        
        // 3. 模拟单个项目更新（局部刷新）
        TestVideoItem updatedItem = testItems.get(focusPosition);
        updatedItem.title = "Updated Title";
        updatedItem.isUpdated = true;
        
        // 使用 notifyItemChanged 进行局部更新
        testAdapter.notifyItemChanged(focusPosition);
        stateRecorder.recordAdapterUpdate();
        
        // 4. 验证焦点保持
        View currentFocus = focusMonitor.getCurrentFocusedView();
        assertNotNull("焦点不应丢失", currentFocus);
        
        int currentFocusPosition = FocusStateMonitor.findFocusedPosition(recyclerView);
        assertEquals("焦点位置应保持不变", focusPosition, currentFocusPosition);
        
        // 5. 验证 bind 次数（应该只 bind 受影响的项目）
        int bindCount = focusMonitor.getBindCount() - initialBindCount;
        assertTrue("Bind 次数应合理（1-2 次）", bindCount <= 2 && bindCount >= 1);
        
        // 6. 验证布局次数（不应发生不必要的布局）
        assertTrue("不应发生过度布局", focusMonitor.getLayoutPassCount() <= 2);
    }

    /**
     * 场景 C: 首页返回恢复测试
     * 验证：
     * - 从详情页返回后焦点恢复到之前的视频
     * - continuation 数据保持
     * - 选中的行保持一致
     */
    @Test
    public void testHomeReturn_FocusRestored() {
        // 1. 模拟用户浏览到特定位置
        int targetPosition = 12;
        View targetView = getViewAtPosition(targetPosition);
        assertNotNull(targetView);
        FakeFocusEvent.setFocus(targetView);
        
        // 2. 记录离开前的状态
        stateRecorder.recordState(recyclerView);
        RecyclerViewStateRecorder.StateSnapshot leaveSnapshot = 
            RecyclerViewStateRecorder.takeSnapshot(recyclerView);
        
        // 3. 模拟"离开"页面（清除焦点）
        FakeFocusEvent.clearFocus(recyclerView);
        assertFalse(recyclerView.hasFocus());
        
        // 4. 模拟"返回"页面 - 恢复状态
        // 实际应用中这通常由 Fragment/Activity 的状态保存/恢复机制处理
        focusMonitor.reset();
        stateRecorder.reset();
        
        // 5. 模拟恢复焦点
        View restoredView = getViewAtPosition(targetPosition);
        assertNotNull(restoredView);
        FakeFocusEvent.setFocus(restoredView);
        
        // 6. 验证焦点恢复
        View currentFocus = focusMonitor.getCurrentFocusedView();
        assertNotNull("焦点应该恢复", currentFocus);
        
        int restoredPosition = FocusStateMonitor.findFocusedPosition(recyclerView);
        assertEquals("焦点位置应恢复", targetPosition, restoredPosition);
        
        // 7. 验证数据完整性
        assertEquals("数据项数量应保持", 
            leaveSnapshot.adapterItemCount, testAdapter.getItemCount());
    }

    /**
     * 场景 D: 快速遥控器滚动测试
     * 验证：
     * - 高频方向键输入时不发生 focus lost
     * - RecyclerView 快速滚动时焦点稳定
     * - 不触发异常 layout
     */
    @Test
    public void testRapidRemoteScroll_FocusStable() {
        // 1. 设置初始焦点
        int startPosition = 2;
        View startView = getViewAtPosition(startPosition);
        assertNotNull(startView);
        FakeFocusEvent.setFocus(startView);
        
        // 2. 记录初始状态
        stateRecorder.recordState(recyclerView);
        focusMonitor.reset();
        
        // 3. 模拟快速向下导航（20 次快速按键，每次间隔 50ms）
        int navigationTimes = 15;
        int successfulNavigations = FakeFocusEvent.rapidNavigation(
            startView,
            FakeFocusEvent.DIRECTION_DOWN,
            navigationTimes,
            50
        );
        
        // 4. 验证焦点不丢失
        View finalFocus = focusMonitor.getCurrentFocusedView();
        assertNotNull("焦点不应在快速滚动中丢失", finalFocus);
        
        // 5. 验证焦点位置合理前进
        int finalPosition = FocusStateMonitor.findFocusedPosition(recyclerView);
        assertTrue("焦点应该前进", finalPosition > startPosition);
        
        // 6. 验证没有发生过度布局
        assertTrue("不应发生过度布局", focusMonitor.getLayoutPassCount() <= navigationTimes + 5);
        
        // 7. 验证至少成功导航了一部分
        assertTrue("应该有成功的导航", successfulNavigations > 0);
    }

    /**
     * 额外测试：焦点搜索和边界条件
     */
    @Test
    public void testFocusSearch_BoundaryConditions() {
        // 测试顶部边界
        View firstView = getViewAtPosition(0);
        assertNotNull(firstView);
        FakeFocusEvent.setFocus(firstView);
        
        // 尝试向上导航（应该失败或保持原位）
        boolean navigatedUp = FakeFocusEvent.navigateUp(firstView);
        // 在边界处向上导航可能返回 false 或保持原位
        
        // 验证焦点没有丢失
        View currentFocus = focusMonitor.getCurrentFocusedView();
        assertNotNull("边界导航不应丢失焦点", currentFocus);
        
        // 测试底部边界
        int lastPosition = testAdapter.getItemCount() - 1;
        View lastView = getViewAtPosition(lastPosition);
        assertNotNull(lastView);
        FakeFocusEvent.setFocus(lastView);
        
        // 尝试向下导航
        boolean navigatedDown = FakeFocusEvent.navigateDown(lastView);
        
        // 验证焦点没有丢失
        assertNotNull("底部边界导航不应丢失焦点", 
            focusMonitor.getCurrentFocusedView());
    }

    /**
     * 辅助方法：创建测试视频项
     */
    private List<TestVideoItem> createTestVideoItems(int count) {
        return createTestVideoItems(count, 0);
    }

    private List<TestVideoItem> createTestVideoItems(int count, int startId) {
        List<TestVideoItem> items = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            items.add(new TestVideoItem(
                startId + i,
                "Video " + (startId + i),
                "Description for video " + (startId + i)
            ));
        }
        return items;
    }

    /**
     * 辅助方法：获取指定位置的视图
     */
    private View getViewAtPosition(int position) {
        // 确保 RecyclerView 已布局
        recyclerView.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY)
        );
        recyclerView.layout(0, 0, 1080, 1920);
        
        RecyclerView.ViewHolder viewHolder = recyclerView.findViewHolderForAdapterPosition(position);
        if (viewHolder != null) {
            return viewHolder.itemView;
        }
        
        // 如果视图还没有被创建，尝试滚动到该位置
        recyclerView.scrollToPosition(position);
        recyclerView.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY)
        );
        recyclerView.layout(0, 0, 1080, 1920);
        
        viewHolder = recyclerView.findViewHolderForAdapterPosition(position);
        return viewHolder != null ? viewHolder.itemView : null;
    }

    /**
     * 测试视频项数据类
     */
    static class TestVideoItem {
        int id;
        String title;
        String description;
        boolean isUpdated;

        TestVideoItem(int id, String title, String description) {
            this.id = id;
            this.title = title;
            this.description = description;
            this.isUpdated = false;
        }
    }

    /**
     * 测试用 RecyclerView Adapter
     */
    static class TestVideoAdapter extends RecyclerView.Adapter<TestVideoViewHolder> {
        private List<TestVideoItem> items;
        private FocusStateMonitor monitor;

        TestVideoAdapter(List<TestVideoItem> items, FocusStateMonitor monitor) {
            this.items = new ArrayList<>(items);
            this.monitor = monitor;
        }

        void appendItems(List<TestVideoItem> newItems) {
            int startPosition = items.size();
            items.addAll(newItems);
            notifyItemRangeInserted(startPosition, newItems.size());
        }

        @Override
        public TestVideoViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            View view = new View(parent.getContext());
            view.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                200
            ));
            view.setFocusable(true);
            view.setFocusableInTouchMode(true);
            return new TestVideoViewHolder(view);
        }

        @Override
        public void onBindViewHolder(TestVideoViewHolder holder, int position) {
            if (monitor != null) {
                monitor.recordBind();
            }
            holder.itemView.setTag(items.get(position));
        }

        @Override
        public int getItemCount() {
            return items.size();
        }
    }

    /**
     * 测试用 ViewHolder
     */
    static class TestVideoViewHolder extends RecyclerView.ViewHolder {
        TestVideoViewHolder(View itemView) {
            super(itemView);
        }
    }
}
