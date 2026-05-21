package com.liskovsoft.smartyoutubetv2.tv.focus;

import android.view.View;
import androidx.recyclerview.widget.RecyclerView;
import androidx.annotation.NonNull;

/**
 * RecyclerViewStateRecorder - 用于记录和验证 RecyclerView 状态
 */
public class RecyclerViewStateRecorder {

    private int lastFocusedPosition = -1;
    private int lastScrollOffset = -1;
    private int lastFirstVisiblePosition = -1;
    private int lastLastVisiblePosition = -1;
    private int adapterUpdateCount = 0;

    public RecyclerViewStateRecorder() {}

    /**
     * 记录当前 RecyclerView 状态
     */
    public void recordState(@NonNull RecyclerView recyclerView) {
        lastFocusedPosition = FocusStateMonitor.findFocusedPosition(recyclerView);
        
        View firstChild = recyclerView.getChildAt(0);
        if (firstChild != null) {
            lastScrollOffset = recyclerView.getLayoutManager() != null ?
                recyclerView.getLayoutManager().getDecoratedTop(firstChild) : 0;
            lastFirstVisiblePosition = recyclerView.getChildAdapterPosition(firstChild);
        }
        
        int childCount = recyclerView.getChildCount();
        if (childCount > 0) {
            View lastChild = recyclerView.getChildAt(childCount - 1);
            if (lastChild != null) {
                lastLastVisiblePosition = recyclerView.getChildAdapterPosition(lastChild);
            }
        }
    }

    /**
     * 记录适配器更新
     */
    public void recordAdapterUpdate() {
        adapterUpdateCount++;
    }

    /**
     * 验证焦点位置是否保持不变
     */
    public boolean verifyFocusPositionUnchanged(@NonNull RecyclerView recyclerView) {
        int currentFocusedPosition = FocusStateMonitor.findFocusedPosition(recyclerView);
        return currentFocusedPosition == lastFocusedPosition;
    }

    /**
     * 验证滚动位置是否保持合理
     */
    public boolean verifyScrollPositionStable(@NonNull RecyclerView recyclerView, int maxJumpPixels) {
        View firstChild = recyclerView.getChildAt(0);
        if (firstChild == null || lastScrollOffset == -1) {
            return true;
        }
        
        int currentOffset = recyclerView.getLayoutManager() != null ?
            recyclerView.getLayoutManager().getDecoratedTop(firstChild) : 0;
        
        return Math.abs(currentOffset - lastScrollOffset) <= maxJumpPixels;
    }

    /**
     * 获取适配器更新次数
     */
    public int getAdapterUpdateCount() {
        return adapterUpdateCount;
    }

    /**
     * 获取最后记录的焦点位置
     */
    public int getLastFocusedPosition() {
        return lastFocusedPosition;
    }

    /**
     * 重置记录器状态
     */
    public void reset() {
        lastFocusedPosition = -1;
        lastScrollOffset = -1;
        lastFirstVisiblePosition = -1;
        lastLastVisiblePosition = -1;
        adapterUpdateCount = 0;
    }

    /**
     * 创建一个简单的状态快照
     */
    public static class StateSnapshot {
        public final int focusedPosition;
        public final int firstVisiblePosition;
        public final int lastVisiblePosition;
        public final int scrollOffset;
        public final int adapterItemCount;

        public StateSnapshot(int focusedPosition, int firstVisiblePosition, 
                            int lastVisiblePosition, int scrollOffset, int adapterItemCount) {
            this.focusedPosition = focusedPosition;
            this.firstVisiblePosition = firstVisiblePosition;
            this.lastVisiblePosition = lastVisiblePosition;
            this.scrollOffset = scrollOffset;
            this.adapterItemCount = adapterItemCount;
        }

        @NonNull
        @Override
        public String toString() {
            return String.format("StateSnapshot[focus=%d, first=%d, last=%d, offset=%d, items=%d]",
                focusedPosition, firstVisiblePosition, lastVisiblePosition, scrollOffset, adapterItemCount);
        }
    }

    /**
     * 拍摄当前状态快照
     */
    public static StateSnapshot takeSnapshot(@NonNull RecyclerView recyclerView) {
        int focusedPosition = FocusStateMonitor.findFocusedPosition(recyclerView);
        int firstVisiblePosition = -1;
        int lastVisiblePosition = -1;
        int scrollOffset = 0;
        int adapterItemCount = recyclerView.getAdapter() != null ? recyclerView.getAdapter().getItemCount() : 0;

        View firstChild = recyclerView.getChildAt(0);
        if (firstChild != null) {
            firstVisiblePosition = recyclerView.getChildAdapterPosition(firstChild);
            scrollOffset = recyclerView.getLayoutManager() != null ?
                recyclerView.getLayoutManager().getDecoratedTop(firstChild) : 0;
        }

        int childCount = recyclerView.getChildCount();
        if (childCount > 0) {
            View lastChild = recyclerView.getChildAt(childCount - 1);
            if (lastChild != null) {
                lastVisiblePosition = recyclerView.getChildAdapterPosition(lastChild);
            }
        }

        return new StateSnapshot(
            focusedPosition,
            firstVisiblePosition,
            lastVisiblePosition,
            scrollOffset,
            adapterItemCount
        );
    }
}
