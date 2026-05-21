package com.liskovsoft.smartyoutubetv2.tv.ui.browse.test.focus;

import android.graphics.Rect;
import android.view.FocusFinder;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.Nullable;
import androidx.leanback.widget.VerticalGridView;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class FakeFocusUtil {
    private final Set<String> mFocusEvents = new HashSet<>();
    private final List<FocusState> mFocusHistory = new ArrayList<>();
    private View mCurrentFocus;
    private int mFocusSearchCount = 0;
    private int mLayoutPassCount = 0;
    private boolean mIsComputingLayout = false;

    public static class FocusState {
        public final View focusedView;
        public final int position;
        public final long timestamp;

        public FocusState(View focusedView, int position) {
            this.focusedView = focusedView;
            this.position = position;
            this.timestamp = System.currentTimeMillis();
        }
    }

    public static class FakeFocusEvent {
        public final int focusDirection;
        public final View source;
        public final View result;

        public FakeFocusEvent(int focusDirection, View source, @Nullable View result) {
            this.focusDirection = focusDirection;
            this.source = source;
            this.result = result;
        }
    }

    public interface FocusCallback {
        void onFocusChanged(View focused, int direction, Rect previouslyFocusedRect);
        void onFocusSearch(View focused, int direction, View result);
        void onLayoutPass(int passCount);
    }

    private FocusCallback mCallback;

    public FakeFocusUtil() {
    }

    public void setCallback(FocusCallback callback) {
        mCallback = callback;
    }

    public void recordFocusEvent(String event) {
        mFocusEvents.add(event);
    }

    public void recordFocusState(View focusedView, int position) {
        mFocusHistory.add(new FocusState(focusedView, position));
        mCurrentFocus = focusedView;
    }

    public void recordFocusSearch() {
        mFocusSearchCount++;
    }

    public void recordLayoutPass() {
        mLayoutPassCount++;
        if (mCallback != null) {
            mCallback.onLayoutPass(mLayoutPassCount);
        }
    }

    public void setComputingLayout(boolean computing) {
        mIsComputingLayout = computing;
    }

    public boolean isComputingLayout() {
        return mIsComputingLayout;
    }

    public boolean hasFocusEvent(String event) {
        return mFocusEvents.contains(event);
    }

    public int getFocusSearchCount() {
        return mFocusSearchCount;
    }

    public int getLayoutPassCount() {
        return mLayoutPassCount;
    }

    public View getCurrentFocus() {
        return mCurrentFocus;
    }

    public List<FocusState> getFocusHistory() {
        return new ArrayList<>(mFocusHistory);
    }

    public FocusState getLastFocusState() {
        return mFocusHistory.isEmpty() ? null : mFocusHistory.get(mFocusHistory.size() - 1);
    }

    public void clear() {
        mFocusEvents.clear();
        mFocusHistory.clear();
        mCurrentFocus = null;
        mFocusSearchCount = 0;
        mLayoutPassCount = 0;
        mIsComputingLayout = false;
    }

    public View findNextFocus(VerticalGridView gridView, View focused, int direction) {
        recordFocusSearch();
        FocusFinder finder = FocusFinder.getInstance();
        View next = finder.findNextFocus((ViewGroup) gridView, focused, direction);
        if (mCallback != null) {
            mCallback.onFocusSearch(focused, direction, next);
        }
        return next;
    }

    public static View getViewAtPosition(VerticalGridView gridView, int position) {
        int firstVisible = gridView.getFirstVisiblePosition();
        int lastVisible = gridView.getLastVisiblePosition();
        if (position < firstVisible || position > lastVisible) {
            return null;
        }
        return gridView.getChildAt(position - firstVisible);
    }

    public static int getAdapterPositionFromView(View view, VerticalGridView gridView) {
        if (view == null) {
            return -1;
        }
        int firstVisible = gridView.getFirstVisiblePosition();
        int index = gridView.indexOfChild(view);
        if (index == -1) {
            return -1;
        }
        return firstVisible + index;
    }

    public static boolean simulateKeyEvent(View view, int keyCode) {
        if (view == null) {
            return false;
        }
        KeyEvent event = new KeyEvent(KeyEvent.ACTION_DOWN, keyCode);
        return view.onKeyDown(keyCode, event);
    }

    public static Rect getViewBounds(View view) {
        Rect rect = new Rect();
        if (view != null) {
            view.getBoundsOnScreen(rect);
        }
        return rect;
    }

    public static boolean isViewFocused(View view) {
        return view != null && view.hasFocus();
    }

    public static boolean isViewVisible(View view) {
        return view != null && view.getVisibility() == View.VISIBLE && view.getWindowVisibility() == View.VISIBLE;
    }

    public static boolean isViewAttached(View view) {
        return view != null && view.getParent() != null;
    }

    public static class FocusAssertion {
        private final FakeFocusUtil mUtil;

        public FocusAssertion(FakeFocusUtil util) {
            mUtil = util;
        }

        public void assertFocusNotLost() {
            assert mUtil.getCurrentFocus() != null : "Focus was lost unexpectedly";
        }

        public void assertFocusOnPosition(int expectedPosition) {
            FocusState lastState = mUtil.getLastFocusState();
            assert lastState != null : "No focus state recorded";
            assert lastState.position == expectedPosition :
                "Expected focus at position " + expectedPosition + " but was at " + lastState.position;
        }

        public void assertFocusSearchCount(int expected) {
            assert mUtil.getFocusSearchCount() == expected :
                "Expected " + expected + " focus searches but got " + mUtil.getFocusSearchCount();
        }

        public void assertLayoutPassCount(int expected) {
            assert mUtil.getLayoutPassCount() == expected :
                "Expected " + expected + " layout passes but got " + mUtil.getLayoutPassCount();
        }

        public void assertFocusEventRecorded(String event) {
            assert mUtil.hasFocusEvent(event) : "Expected focus event " + event + " was not recorded";
        }
    }

    public FocusAssertion assertThat() {
        return new FocusAssertion(this);
    }
}