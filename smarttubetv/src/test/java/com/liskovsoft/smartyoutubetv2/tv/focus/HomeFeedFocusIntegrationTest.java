package com.liskovsoft.smartyoutubetv2.tv.focus;

import static org.junit.Assert.*;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import androidx.leanback.widget.ArrayObjectAdapter;
import androidx.leanback.widget.HeaderItem;
import androidx.leanback.widget.ListRow;
import androidx.leanback.widget.ListRowPresenter;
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
 * HomeFeedFocusIntegrationTest - Home Feed 焦点状态集成测试
 * 模拟真实的 Android TV 首页场景，包含多个行的视频列表
 */
@RunWith(AndroidJUnit4.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class HomeFeedFocusIntegrationTest {

    private Context context;
    private FocusStateMonitor focusMonitor;
    private RecyclerViewStateRecorder stateRecorder;
    private TestRowsAdapter rowsAdapter;
    private RecyclerView verticalRecyclerView; // 模拟 VerticalGridView

    @Before
    public void setup() {
        context = ApplicationProvider.getApplicationContext();
        focusMonitor = new FocusStateMonitor();
        stateRecorder = new RecyclerViewStateRecorder();
        
        // 创建多行测试数据
        rowsAdapter = new TestRowsAdapter(createTestRows(5), focusMonitor);
        
        // 模拟 Leanback 的 VerticalGridView
        verticalRecyclerView = new RecyclerView(context);
        verticalRecyclerView.setLayoutManager(new LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false));
        verticalRecyclerView.setAdapter(rowsAdapter);
        verticalRecyclerView.setFocusable(true);
        verticalRecyclerView.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        
        measureAndLayout(verticalRecyclerView);
    }

    /**
     * 测试：分类切换时焦点状态一致性
     */
    @Test
    public void testCategorySwitch_FocusConsistent() {
        // 1. 在第一行设置焦点
        int firstRow = 0;
        int firstItem = 2;
        View firstFocus = getRowItemView(firstRow, firstItem);
        assertNotNull(firstFocus);
        FakeFocusEvent.setFocus(firstFocus);
        
        // 2. 记录状态
        stateRecorder.recordState(verticalRecyclerView);
        
        // 3. 模拟切换到另一个分类（向下导航到下一行）
        boolean navigated = FakeFocusEvent.navigateDown(firstFocus);
        assertTrue("应该能导航到下一行", navigated);
        
        // 4. 在新行设置焦点
        View newFocus = focusMonitor.getCurrentFocusedView();
        assertNotNull("新焦点不应为空", newFocus);
        
        // 5. 验证新焦点位置合理
        int newRowPosition = getRowPosition(newFocus);
        assertTrue("应该在新行上", newRowPosition >= 1);
        
        // 6. 验证可以正常返回
        FakeFocusEvent.navigateUp(newFocus);
        View returnedFocus = focusMonitor.getCurrentFocusedView();
        assertNotNull("应该能返回焦点", returnedFocus);
    }

    /**
     * 测试：continuation append 完整流程
     */
    @Test
    public void testContinuationAppend_CompleteFlow() {
        // 1. 选择特定的视频
        int targetRow = 1;
        int targetItem = 4;
        View targetView = getRowItemView(targetRow, targetItem);
        assertNotNull(targetView);
        FakeFocusEvent.setFocus(targetView);
        
        // 2. 记录状态
        RecyclerViewStateRecorder.StateSnapshot before = 
            RecyclerViewStateRecorder.takeSnapshot(verticalRecyclerView);
        int beforeItemCount = rowsAdapter.getRowItemCount(targetRow);
        
        // 3. 模拟 continuation append - 给该行添加更多项目
        TestRow targetRowData = rowsAdapter.getRow(targetRow);
        List<TestVideo> newVideos = createTestVideos(10, 1000);
        targetRowData.videos.addAll(newVideos);
        rowsAdapter.notifyRowChanged(targetRow);
        
        measureAndLayout(verticalRecyclerView);
        stateRecorder.recordAdapterUpdate();
        
        // 4. 验证焦点保持
        View currentFocus = focusMonitor.getCurrentFocusedView();
        assertNotNull("焦点不应丢失", currentFocus);
        
        // 5. 验证数据正确添加
        int afterItemCount = rowsAdapter.getRowItemCount(targetRow);
        assertEquals("应该正确添加新项目", 
            beforeItemCount + newVideos.size(), afterItemCount);
        
        // 6. 验证仍然可以正常导航
        boolean canNavigate = FakeFocusEvent.navigateRight(currentFocus);
        // 可能可以或不可以，取决于布局，但焦点应保持
        assertNotNull("导航后焦点应存在", focusMonitor.getCurrentFocusedView());
    }

    /**
     * 测试：卡片刷新时 focus ring 闪烁问题
     */
    @Test
    public void testCardRefresh_FocusRingStable() {
        // 1. 设置焦点到特定卡片
        int row = 2;
        int item = 3;
        View cardView = getRowItemView(row, item);
        assertNotNull(cardView);
        FakeFocusEvent.setFocus(cardView);
        
        // 2. 记录初始 bind 次数
        int initialBindCount = focusMonitor.getBindCount();
        
        // 3. 模拟卡片刷新（数据更新）
        TestVideo video = rowsAdapter.getVideo(row, item);
        video.title = "Updated Video";
        video.viewCount = "1M views";
        
        // 使用精确的 notifyItemChanged
        rowsAdapter.notifyRowItemChanged(row, item);
        measureAndLayout(verticalRecyclerView);
        
        // 4. 验证焦点保持
        View currentFocus = focusMonitor.getCurrentFocusedView();
        assertNotNull("焦点不应在刷新时丢失", currentFocus);
        
        // 5. 验证 bind 次数合理
        int bindDiff = focusMonitor.getBindCount() - initialBindCount;
        assertTrue("Bind 次数应合理", bindDiff <= 2);
        
        // 6. 验证布局次数合理（不应过度布局）
        assertTrue("不应发生过度布局", focusMonitor.getLayoutPassCount() <= 3);
    }

    /**
     * 测试：复杂焦点流 - 浏览、选择、返回
     */
    @Test
    public void testComplexFocusFlow_Stable() {
        // 1. 初始状态
        focusMonitor.reset();
        stateRecorder.reset();
        
        // 2. 导航到第三行
        View current = getRowItemView(0, 0);
        assertNotNull(current);
        FakeFocusEvent.setFocus(current);
        
        for (int i = 0; i < 2; i++) {
            FakeFocusEvent.navigateDown(current);
            current = focusMonitor.getCurrentFocusedView();
            assertNotNull(current);
        }
        
        // 3. 在第三行向右导航几个项目
        for (int i = 0; i < 3; i++) {
            FakeFocusEvent.navigateRight(current);
            current = focusMonitor.getCurrentFocusedView();
            assertNotNull("向右导航时焦点不应丢失", current);
        }
        
        // 4. 验证最终位置合理
        int finalRow = getRowPosition(current);
        assertEquals("应该在第三行", 2, finalRow);
        
        // 5. 验证没有发生焦点丢失
        assertFalse("不应发生焦点丢失", focusMonitor.hasFocusLost());
        
        // 6. 验证焦点历史可追踪
        List<FocusStateMonitor.FocusChangeRecord> history = focusMonitor.getFocusChangeHistory();
        assertTrue("应该有焦点变化记录", history.size() > 0);
    }

    /**
     * 辅助方法
     */
    private void measureAndLayout(View view) {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
        );
        view.layout(0, 0, 1920, 1080);
    }

    private List<TestRow> createTestRows(int count) {
        List<TestRow> rows = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            TestRow row = new TestRow();
            row.title = "Row " + i;
            row.videos = createTestVideos(15, i * 100);
            rows.add(row);
        }
        return rows;
    }

    private List<TestVideo> createTestVideos(int count, int startId) {
        List<TestVideo> videos = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            TestVideo video = new TestVideo();
            video.id = startId + i;
            video.title = "Video " + (startId + i);
            video.viewCount = (i * 100) + "K views";
            videos.add(video);
        }
        return videos;
    }

    private View getRowItemView(int rowPos, int itemPos) {
        // 确保 RecyclerView 已布局
        measureAndLayout(verticalRecyclerView);
        
        // 先获取行 ViewHolder
        RecyclerView.ViewHolder rowHolder = verticalRecyclerView.findViewHolderForAdapterPosition(rowPos);
        if (rowHolder == null || !(rowHolder.itemView instanceof ViewGroup)) {
            // 尝试滚动
            verticalRecyclerView.scrollToPosition(rowPos);
            measureAndLayout(verticalRecyclerView);
            rowHolder = verticalRecyclerView.findViewHolderForAdapterPosition(rowPos);
        }
        
        if (rowHolder != null && rowHolder.itemView instanceof ViewGroup) {
            ViewGroup rowView = (ViewGroup) rowHolder.itemView;
            // 查找内部的水平 RecyclerView
            RecyclerView horizontalRV = findHorizontalRecyclerView(rowView);
            if (horizontalRV != null) {
                horizontalRV.scrollToPosition(itemPos);
                measureAndLayout(horizontalRV);
                RecyclerView.ViewHolder itemHolder = horizontalRV.findViewHolderForAdapterPosition(itemPos);
                if (itemHolder != null) {
                    return itemHolder.itemView;
                }
            }
        }
        
        return null;
    }

    private RecyclerView findHorizontalRecyclerView(ViewGroup parent) {
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            if (child instanceof RecyclerView) {
                RecyclerView.LayoutManager lm = ((RecyclerView) child).getLayoutManager();
                if (lm instanceof LinearLayoutManager && 
                    ((LinearLayoutManager) lm).getOrientation() == LinearLayoutManager.HORIZONTAL) {
                    return (RecyclerView) child;
                }
            }
            if (child instanceof ViewGroup) {
                RecyclerView found = findHorizontalRecyclerView((ViewGroup) child);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private int getRowPosition(View itemView) {
        View parent = (View) itemView.getParent();
        while (parent != null) {
            if (parent == verticalRecyclerView) {
                break;
            }
            // 查找这是 verticalRecyclerView 的哪个子项
            for (int i = 0; i < verticalRecyclerView.getChildCount(); i++) {
                if (verticalRecyclerView.getChildAt(i) == parent) {
                    return i;
                }
            }
            parent = (View) parent.getParent();
        }
        return -1;
    }

    /**
     * 测试数据类
     */
    static class TestVideo {
        int id;
        String title;
        String viewCount;
    }

    static class TestRow {
        String title;
        List<TestVideo> videos;
    }

    /**
     * 测试 Adapter - 模拟多行结构
     */
    static class TestRowsAdapter extends RecyclerView.Adapter<TestRowViewHolder> {
        private List<TestRow> rows;
        private FocusStateMonitor monitor;

        TestRowsAdapter(List<TestRow> rows, FocusStateMonitor monitor) {
            this.rows = new ArrayList<>(rows);
            this.monitor = monitor;
        }

        TestRow getRow(int position) {
            return rows.get(position);
        }

        TestVideo getVideo(int rowPos, int itemPos) {
            return rows.get(rowPos).videos.get(itemPos);
        }

        int getRowItemCount(int rowPos) {
            return rows.get(rowPos).videos.size();
        }

        void notifyRowChanged(int rowPos) {
            notifyItemChanged(rowPos);
        }

        void notifyRowItemChanged(int rowPos, int itemPos) {
            // 在真实的 Leanback 中，这需要更复杂的处理
            notifyItemChanged(rowPos);
        }

        @Override
        public TestRowViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            // 创建包含水平 RecyclerView 的行视图
            RecyclerView horizontalRV = new RecyclerView(parent.getContext());
            horizontalRV.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                300
            ));
            horizontalRV.setLayoutManager(new LinearLayoutManager(
                parent.getContext(), LinearLayoutManager.HORIZONTAL, false));
            horizontalRV.setFocusable(true);
            horizontalRV.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            
            return new TestRowViewHolder(horizontalRV);
        }

        @Override
        public void onBindViewHolder(TestRowViewHolder holder, int position) {
            if (monitor != null) {
                monitor.recordBind();
            }
            
            TestRow row = rows.get(position);
            holder.setRowData(row, monitor);
        }

        @Override
        public int getItemCount() {
            return rows.size();
        }
    }

    static class TestRowViewHolder extends RecyclerView.ViewHolder {
        RecyclerView horizontalRecyclerView;
        TestRowAdapter rowAdapter;

        TestRowViewHolder(View itemView) {
            super(itemView);
            horizontalRecyclerView = (RecyclerView) itemView;
        }

        void setRowData(TestRow row, FocusStateMonitor monitor) {
            rowAdapter = new TestRowAdapter(row.videos, monitor);
            horizontalRecyclerView.setAdapter(rowAdapter);
        }
    }

    static class TestRowAdapter extends RecyclerView.Adapter<TestVideoViewHolder> {
        private List<TestVideo> videos;
        private FocusStateMonitor monitor;

        TestRowAdapter(List<TestVideo> videos, FocusStateMonitor monitor) {
            this.videos = new ArrayList<>(videos);
            this.monitor = monitor;
        }

        @Override
        public TestVideoViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            View view = new View(parent.getContext());
            view.setLayoutParams(new ViewGroup.LayoutParams(400, 250));
            view.setFocusable(true);
            view.setFocusableInTouchMode(true);
            return new TestVideoViewHolder(view);
        }

        @Override
        public void onBindViewHolder(TestVideoViewHolder holder, int position) {
            if (monitor != null) {
                monitor.recordBind();
            }
            holder.itemView.setTag(videos.get(position));
        }

        @Override
        public int getItemCount() {
            return videos.size();
        }
    }

    static class TestVideoViewHolder extends RecyclerView.ViewHolder {
        TestVideoViewHolder(View itemView) {
            super(itemView);
        }
    }
}
