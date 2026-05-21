package com.liskovsoft.smartyoutubetv2.tv.focus;

import android.view.View;
import android.view.ViewGroup;
import androidx.recyclerview.widget.RecyclerView;
import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.List;

/**
 * FocusStateMonitor - 用于监控和记录焦点状态变化的工具类
 * 用于验证焦点行为是否符合预期
 */
public class FocusStateMonitor {

    private final List<FocusChangeRecord> focusChangeHistory = new ArrayList<>();
    private View currentFocusedView;
    private int layoutPassCount = 0;
    private int bindCount = 0;
    private int focusSearchCount = 0;
    private final Object lock = new Object();

    public FocusStateMonitor() {}

    /**
     * 记录焦点变化
     */
    public void recordFocusChange(View oldFocus, View newFocus) {
        synchronized (lock) {
            FocusChangeRecord record = new FocusChangeRecord(
                System.currentTimeMillis(),
                oldFocus,
                newFocus
            );
            focusChangeHistory.add(record);
            currentFocusedView = newFocus;
        }
    }

    /**
     * 记录布局过程
     */
    public void recordLayoutPass() {
        synchronized (lock) {
            layoutPassCount++;
        }
    }

    /**
     * 记录绑定过程
     */
    public void recordBind() {
        synchronized (lock) {
            bindCount++;
        }
    }

    /**
     * 记录焦点搜索
     */
    public void recordFocusSearch() {
        synchronized (lock) {
            focusSearchCount++;
        }
    }

    /**
     * 获取当前焦点视图
     */
    public View getCurrentFocusedView() {
        synchronized (lock) {
            return currentFocusedView;
        }
    }

    /**
     * 获取焦点变化历史
     */
    public List<FocusChangeRecord> getFocusChangeHistory() {
        synchronized (lock) {
            return new ArrayList<>(focusChangeHistory);
        }
    }

    /**
     * 获取布局次数
     */
    public int getLayoutPassCount() {
        synchronized (lock) {
            return layoutPassCount;
        }
    }

    /**
     * 获取绑定次数
     */
    public int getBindCount() {
        synchronized (lock) {
            return bindCount;
        }
    }

    /**
     * 获取焦点搜索次数
     */
    public int getFocusSearchCount() {
        synchronized (lock) {
            return focusSearchCount;
        }
    }

    /**
     * 检查焦点是否丢失
     */
    public boolean hasFocusLost() {
        synchronized (lock) {
            return currentFocusedView == null && !focusChangeHistory.isEmpty();
        }
    }

    /**
     * 检查焦点是否发生了意外变化
     */
    public boolean hasUnexpectedFocusChange(View expectedFocus) {
        synchronized (lock) {
            return currentFocusedView != expectedFocus;
        }
    }

    /**
     * 重置监控状态
     */
    public void reset() {
        synchronized (lock) {
            focusChangeHistory.clear();
            currentFocusedView = null;
            layoutPassCount = 0;
            bindCount = 0;
            focusSearchCount = 0;
        }
    }

    /**
     * 查找 RecyclerView 中的焦点位置
     */
    public static int findFocusedPosition(RecyclerView recyclerView) {
        if (recyclerView == null) {
            return -1;
        }
        
        View focusedChild = recyclerView.findFocus();
        if (focusedChild != null) {
            RecyclerView.ViewHolder viewHolder = recyclerView.getChildViewHolder(focusedChild);
            if (viewHolder != null) {
                return viewHolder.getAdapterPosition();
            }
        }
        
        return -1;
    }

    /**
     * 在 ViewGroup 中查找聚焦的子视图
     */
    public static View findFocusedChild(ViewGroup viewGroup) {
        if (viewGroup == null) {
            return null;
        }
        
        if (viewGroup.hasFocus()) {
            return viewGroup;
        }
        
        for (int i = 0; i < viewGroup.getChildCount(); i++) {
            View child = viewGroup.getChildAt(i);
            if (child.hasFocus()) {
                return child;
            }
            if (child instanceof ViewGroup) {
                View focused = findFocusedChild((ViewGroup) child);
                if (focused != null) {
                    return focused;
                }
            }
        }
        
        return null;
    }

    /**
     * 焦点变化记录
     */
    public static class FocusChangeRecord {
        public final long timestamp;
        public final View oldFocus;
        public final View newFocus;

        public FocusChangeRecord(long timestamp, View oldFocus, View newFocus) {
            this.timestamp = timestamp;
            this.oldFocus = oldFocus;
            this.newFocus = newFocus;
        }

        @NonNull
        @Override
        public String toString() {
            return String.format("FocusChange[t=%d, old=%s, new=%s]",
                timestamp,
                oldFocus != null ? oldFocus.getClass().getSimpleName() : "null",
                newFocus != null ? newFocus.getClass().getSimpleName() : "null");
        }
    }
}
