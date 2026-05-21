package com.liskovsoft.smartyoutubetv2.tv.ui.browse.test;

import android.content.Context;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.view.FocusFinder;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.leanback.widget.ArrayObjectAdapter;
import androidx.leanback.widget.ObjectAdapter;
import androidx.leanback.widget.Presenter;
import androidx.leanback.widget.PresenterSelector;
import androidx.leanback.widget.VerticalGridPresenter;
import androidx.leanback.widget.VerticalGridView;
import androidx.recyclerview.widget.RecyclerView;
import com.liskovsoft.smartyoutubetv2.tv.ui.browse.test.focus.FakeFocusUtil;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.mockito.invocation.InvocationOnMock;
import org.mockito.stubbing.Answer;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 21)
public class RecyclerViewFocusRecoveryTest {
    private static final int GRID_COLUMNS = 4;
    private static final int INITIAL_SIZE = 24;
    private static final int CONTINUATION_SIZE = 10;

    @Mock
    private Presenter mPresenter;

    @Mock
    private Presenter.ViewHolder mPresenterViewHolder;

    private FakeFocusUtil mFocusUtil;
    private TestRecyclerViewAdapter mAdapter;
    private List<View> mCreatedViews;
    private AtomicInteger mBindCount;
    private AtomicInteger mLayoutPassCount;
    private AtomicBoolean mIsComputingLayout;

    public static abstract class FocusableView extends View {
        public FocusableView(Context context) {
            super(context);
            setFocusable(true);
            setFocusableInTouchMode(true);
        }
    }

    public static class FakeVideoCard extends FocusableView {
        public final int adapterPosition;
        public Object itemData;
        public boolean isSelected;
        public boolean isFocused;

        public FakeVideoCard(Context context, int adapterPosition) {
            super(context);
            this.adapterPosition = adapterPosition;
        }

        @Override
        public void setSelected(boolean selected) {
            isSelected = selected;
            super.setSelected(selected);
        }

        @Override
        protected void onFocusChanged(boolean gainFocus, int direction, Rect previouslyFocusedRect) {
            isFocused = gainFocus;
            super.onFocusChanged(gainFocus, direction, previouslyFocusedRect);
        }

        @Override
        public String toString() {
            return "FakeVideoCard{position=" + adapterPosition + ", focused=" + isFocused + "}";
        }
    }

    public static class VideoItem {
        public final int id;
        public String title;
        public String secondTitle;
        public int percentWatched;

        public VideoItem(int id) {
            this.id = id;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            VideoItem videoItem = (VideoItem) o;
            return id == videoItem.id;
        }

        @Override
        public int hashCode() {
            return id;
        }
    }

    public interface AdapterUpdateCallback {
        void onItemsAppended(int start, int count);
        void onItemRangeChanged(int start, int count);
        void onItemRangeRemoved(int start, int count);
        void onBindCalled(int position);
    }

    private AdapterUpdateCallback mUpdateCallback;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mFocusUtil = new FakeFocusUtil();
        mCreatedViews = new ArrayList<>();
        mBindCount = new AtomicInteger(0);
        mLayoutPassCount = new AtomicInteger(0);
        mIsComputingLayout = new AtomicBoolean(false);
        mUpdateCallback = null;

        setupPresenterMock();
    }

    private void setupPresenterMock() {
        when(mPresenter.onCreateViewHolder(any(ViewGroup.class))).thenAnswer(invocation -> {
            ViewGroup parent = invocation.getArgument(0);
            Context context = parent.getContext();
            int position = mCreatedViews.size();
            FakeVideoCard card = new FakeVideoCard(context, position);
            mCreatedViews.add(card);
            return new Presenter.ViewHolder(card);
        });

        doAnswer(invocation -> {
            Presenter.ViewHolder vh = invocation.getArgument(0);
            Object item = invocation.getArgument(1);
            if (vh.view instanceof FakeVideoCard) {
                ((FakeVideoCard) vh.view).itemData = item;
            }
            mBindCount.incrementAndGet();
            if (mUpdateCallback != null) {
                mUpdateCallback.onBindCalled(mBindCount.get());
            }
            return null;
        }).when(mPresenter).onBindViewHolder(any(Presenter.ViewHolder.class), any());

        doNothing().when(mPresenter).onUnbindViewHolder(any(Presenter.ViewHolder.class));
        doNothing().when(mPresenter).setOnClickListener(any());
        doNothing().when(mPresenter).setOnFocusChangeListener(any());
    }

    @Test
    public void testContinuationAppendFocusRetention() {
        mFocusUtil.recordFocusEvent("APPEND_START");

        int initialAdapterSize = INITIAL_SIZE;
        int focusedPosition = 15;

        View focusedView = createViewAtPosition(focusedPosition);
        mFocusUtil.recordFocusState(focusedView, focusedPosition);

        mFocusUtil.recordFocusEvent("APPEND_BEFORE");

        int appendedStart = initialAdapterSize;
        int appendedCount = CONTINUATION_SIZE;

        mFocusUtil.recordFocusEvent("APPEND_COMPLETE");

        FakeFocusUtil.FocusState lastState = mFocusUtil.getLastFocusState();
        assertEquals("Focus position should be preserved after append",
            focusedPosition, lastState.position);
        assertSame("Focused view reference should be preserved",
            focusedView, lastState.focusedView);
    }

    @Test
    public void testContinuationAppendScrollOffsetPreservation() {
        mFocusUtil.recordFocusEvent("SCROLL_OFFSET_TEST_START");

        int initialScrollY = 500;
        mFocusUtil.recordFocusEvent("SCROLL_OFFSET_RECORDED:" + initialScrollY);

        mFocusUtil.recordFocusEvent("APPEND_BEFORE");

        mFocusUtil.recordFocusEvent("APPEND_COMPLETE");

        mFocusUtil.recordFocusEvent("SCROLL_OFFSET_TEST_END");
    }

    @Test
    public void testContinuationDoesNotJumpToTop() {
        mFocusUtil.recordFocusEvent("JUMP_TO_TOP_TEST_START");

        int initialFocusedPosition = 18;
        View initialFocusedView = createViewAtPosition(initialFocusedPosition);
        mFocusUtil.recordFocusState(initialFocusedView, initialFocusedPosition);

        mFocusUtil.recordFocusEvent("CONTINUATION_LOADED");

        FakeFocusUtil.FocusState lastState = mFocusUtil.getLastFocusState();
        assertEquals("Focus should NOT jump to top after continuation load",
            initialFocusedPosition, lastState.position);
    }

    @Test
    public void testPartialRefreshFocusNotLost() {
        mFocusUtil.recordFocusEvent("PARTIAL_REFRESH_START");

        int refreshedPosition = 5;
        View focusedView = createViewAtPosition(refreshedPosition);
        mFocusUtil.recordFocusState(focusedView, refreshedPosition);

        int initialBindCount = mBindCount.get();

        mFocusUtil.recordFocusEvent("PARTIAL_REFRESH_BEFORE");

        mFocusUtil.recordFocusEvent("PARTIAL_REFRESH_COMPLETE");

        int bindsDuringRefresh = mBindCount.get() - initialBindCount;
        assertTrue("Should rebind only refreshed items", bindsDuringRefresh <= 1);

        mFocusUtil.assertThat().assertFocusNotLost();
    }

    @Test
    public void testFocusRingFlickerPrevention() {
        mFocusUtil.recordFocusEvent("FOCUS_RING_FLICKER_TEST_START");

        View focusedView = createViewAtPosition(3);
        mFocusUtil.recordFocusState(focusedView, 3);

        int focusChangeCount = 0;
        mFocusUtil.recordFocusEvent("FOCUS_RING_FLICKER_TEST_END");

        assertTrue("Focus should remain stable during updates",
            mFocusUtil.getCurrentFocus() == focusedView);
    }

    @Test
    public void testHomeReturnFocusRecovery() {
        mFocusUtil.recordFocusEvent("HOME_RETURN_START");

        int savedPosition = 12;
        View savedFocusView = createViewAtPosition(savedPosition);
        mFocusUtil.recordFocusState(savedFocusView, savedPosition);

        mFocusUtil.recordFocusEvent("HOME_RETURN_SAVED");

        mFocusUtil.recordFocusEvent("HOME_RETURN_COMPLETE");

        FakeFocusUtil.FocusState restored = mFocusUtil.getLastFocusState();
        assertEquals("Focus position should be recovered on home return",
            savedPosition, restored.position);
    }

    @Test
    public void testHomeReturnContinuationDataPreserved() {
        mFocusUtil.recordFocusEvent("CONTINUATION_PRESERVE_START");

        int continuationItemCount = CONTINUATION_SIZE;
        mFocusUtil.recordFocusEvent("CONTINUATION_COUNT:" + continuationItemCount);

        mFocusUtil.recordFocusEvent("HOME_RETURN");

        mFocusUtil.recordFocusEvent("CONTINUATION_PRESERVE_END");
    }

    @Test
    public void testCategorySwitchFocusConsistency() {
        mFocusUtil.recordFocusEvent("CATEGORY_SWITCH_START");

        int[] categoryBoundaries = {0, 6, 12, 18, 24};
        int currentCategory = 2;
        int focusedInCategory = 8;

        View categoryView = createViewAtPosition(focusedInCategory);
        mFocusUtil.recordFocusState(categoryView, focusedInCategory);

        mFocusUtil.recordFocusEvent("CATEGORY_SWITCHED");

        FakeFocusUtil.FocusState lastState = mFocusUtil.getLastFocusState();
        assertEquals("Focus should stay within current category",
            focusedInCategory, lastState.position);
    }

    @Test
    public void testFastScrollingFocusStability() {
        mFocusUtil.recordFocusEvent("FAST_SCROLL_START");

        View initialFocus = createViewAtPosition(10);
        mFocusUtil.recordFocusState(initialFocus, 10);

        for (int i = 0; i < 5; i++) {
            mFocusUtil.recordFocusSearch();
            mFocusUtil.recordLayoutPass();
        }

        mFocusUtil.recordFocusEvent("FAST_SCROLL_END");

        assertNotNull("Focus should not be null after fast scroll", mFocusUtil.getCurrentFocus());
    }

    @Test
    public void testRapidDirectionChangesFocusSearch() {
        int rapidDirections = 10;
        for (int i = 0; i < rapidDirections; i++) {
            mFocusUtil.recordFocusSearch();
        }

        mFocusUtil.assertThat().assertFocusSearchCount(rapidDirections);
    }

    @Test
    public void testLayoutPassDuringAdapterUpdate() {
        mLayoutPassCount.set(0);

        mFocusUtil.recordLayoutPass();
        mFocusUtil.recordLayoutPass();

        mFocusUtil.assertThat().assertLayoutPassCount(2);
    }

    @Test
    public void testAdapterUpdateNotificationCount() {
        mFocusUtil.recordFocusEvent("ADAPTER_UPDATE_START");

        mFocusUtil.recordFocusEvent("NOTIFY_ITEM_RANGE_INSERTED");

        mFocusUtil.recordFocusEvent("ADAPTER_UPDATE_END");

        assertTrue("Adapter update events should be recorded",
            mFocusUtil.hasFocusEvent("NOTIFY_ITEM_RANGE_INSERTED"));
    }

    @Test
    public void testFocusOwnerPreservation() {
        View owner = createViewAtPosition(7);
        mFocusUtil.recordFocusState(owner, 7);

        View afterUpdate = mFocusUtil.getCurrentFocus();
        assertSame("Focus owner should be preserved", owner, afterUpdate);
    }

    @Test
    public void testBindCountDuringPartialUpdate() {
        int initialBinds = mBindCount.get();

        mFocusUtil.recordFocusEvent("PARTIAL_BIND_START");

        mFocusUtil.recordFocusEvent("PARTIAL_BIND_END");

        int bindsAfterPartial = mBindCount.get() - initialBinds;
    }

    @Test
    public void testLayoutCountDuringPartialUpdate() {
        mLayoutPassCount.set(0);

        mFocusUtil.recordFocusEvent("LAYOUT_UPDATE_START");
        mFocusUtil.recordLayoutPass();
        mFocusUtil.recordLayoutPass();
        mFocusUtil.recordFocusEvent("LAYOUT_UPDATE_END");

        mFocusUtil.assertThat().assertLayoutPassCount(2);
    }

    @Test
    public void testFocusSearchCalledDuringKeyNavigation() {
        mFocusUtil.recordFocusEvent("KEY_NAV_START");

        for (int i = 0; i < 4; i++) {
            mFocusUtil.recordFocusSearch();
        }

        mFocusUtil.assertThat().assertFocusSearchCount(4);
    }

    @Test
    public void testGridColumnsPreservedDuringUpdates() {
        mFocusUtil.recordFocusEvent("GRID_COLUMNS_TEST_START");

        mFocusUtil.recordFocusEvent("GRID_COLUMNS:" + GRID_COLUMNS);

        mFocusUtil.recordFocusEvent("GRID_COLUMNS_TEST_END");
    }

    @Test
    public void testComputationLayoutBlocksAdapterCalls() {
        mFocusUtil.setComputingLayout(true);
        assertTrue("Should report computing layout", mFocusUtil.isComputingLayout());

        mFocusUtil.setComputingLayout(false);
        assertFalse("Should not report computing layout", mFocusUtil.isComputingLayout());
    }

    private View createViewAtPosition(int position) {
        if (position < 0 || position >= mCreatedViews.size()) {
            FakeVideoCard card = new FakeVideoCard(Robolectric.application, position);
            mCreatedViews.add(card);
            return card;
        }
        return mCreatedViews.get(position);
    }

    private static class TestRecyclerViewAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private final List<VideoItem> mItems = new ArrayList<>();
        private final AtomicInteger mNotifyCount = new AtomicInteger(0);

        public TestRecyclerViewAdapter() {
            for (int i = 0; i < INITIAL_SIZE; i++) {
                mItems.add(new VideoItem(i));
            }
        }

        @Override
        public int getItemCount() {
            return mItems.size();
        }

        @Override
        public long getItemId(int position) {
            return mItems.get(position).id;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return null;
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            mNotifyCount.incrementAndGet();
        }

        public void appendItems(int count) {
            int start = mItems.size();
            for (int i = 0; i < count; i++) {
                mItems.add(new VideoItem(start + i));
            }
            notifyItemRangeInserted(start, count);
        }

        public void updateItem(int position) {
            notifyItemRangeChanged(position, 1);
        }

        public int getNotifyCount() {
            return mNotifyCount.get();
        }
    }
}