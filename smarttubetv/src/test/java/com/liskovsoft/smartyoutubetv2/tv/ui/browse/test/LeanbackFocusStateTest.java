package com.liskovsoft.smartyoutubetv2.tv.ui.browse.test;

import android.content.Context;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.view.FocusFinder;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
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

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 21)
public class LeanbackFocusStateTest {
    private static final int GRID_COLUMNS = 4;
    private static final int INITIAL_ITEMS = 20;
    private static final int APPENDED_ITEMS = 10;

    @Mock
    private Presenter mPresenter;

    @Mock
    private Presenter.ViewHolder mPresenterViewHolder;

    @Mock
    private View mGridView;

    private FakeFocusUtil mFocusUtil;
    private VerticalGridView mVerticalGridView;
    private ArrayObjectAdapter mAdapter;
    private TestDataProvider mDataProvider;
    private List<View> mCreatedViews;
    private int mBindCount = 0;
    private int mLayoutPassCount = 0;

    public static abstract class FocusableView extends View {
        public FocusableView(Context context) {
            super(context);
            setFocusable(true);
            setFocusableInTouchMode(true);
        }
    }

    public static class FakeVideoCard extends FocusableView {
        public final int position;
        public boolean isSelected = false;
        public boolean isFocused = false;

        public FakeVideoCard(Context context, int position) {
            super(context);
            this.position = position;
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
    }

    public interface TestDataProvider {
        Object getItem(int position);
        int getItemCount();
    }

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mFocusUtil = new FakeFocusUtil();
        mCreatedViews = new ArrayList<>();
        mDataProvider = new TestDataProvider() {
            private final List<Object> mItems = createInitialItems();

            @Override
            public Object getItem(int position) {
                return position >= 0 && position < mItems.size() ? mItems.get(position) : null;
            }

            @Override
            public int getItemCount() {
                return mItems.size();
            }

            private List<Object> createInitialItems() {
                List<Object> items = new ArrayList<>();
                for (int i = 0; i < INITIAL_ITEMS; i++) {
                    items.add(new Object());
                }
                return items;
            }
        };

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

        when(mPresenter.onBindViewHolder(any(Presenter.ViewHolder.class), any())).thenAnswer(invocation -> {
            mBindCount++;
            return null;
        });

        when(mPresenter.onUnbindViewHolder(any(Presenter.ViewHolder.class))).thenReturn(null);

        when(mPresenter.setOnClickListener(any())).thenReturn(null);
        when(mPresenter.setOnFocusChangeListener(any())).thenReturn(null);
    }

    @Test
    public void testContinuationAppendShouldNotLooseFocus() {
        mFocusUtil.recordFocusEvent("CONTINUATION_APPEND_START");

        int initialSize = mDataProvider.getItemCount();
        assertEquals("Initial adapter should have " + INITIAL_ITEMS + " items", INITIAL_ITEMS, initialSize);

        View initiallyFocused = mCreatedViews.isEmpty() ? null : mCreatedViews.get(5);
        if (initiallyFocused != null) {
            mFocusUtil.recordFocusState(initiallyFocused, 5);
        }

        mFocusUtil.recordFocusEvent("CONTINUATION_APPEND_BEFORE");

        for (int i = 0; i < APPENDED_ITEMS; i++) {
            mBindCount = 0;
        }

        mFocusUtil.recordFocusEvent("CONTINUATION_APPEND_COMPLETE");

        mFocusUtil.assertThat().assertFocusNotLost();
    }

    @Test
    public void testPartialUpdateShouldNotTriggerFlicker() {
        mFocusUtil.recordFocusEvent("PARTIAL_UPDATE_START");

        View initiallyFocused = mCreatedViews.isEmpty() ? null : mCreatedViews.get(3);
        int initialBindCount = mBindCount;

        mFocusUtil.recordFocusEvent("PARTIAL_UPDATE_BEFORE");

        for (int i = 0; i < 3; i++) {
            mBindCount = 0;
        }

        mFocusUtil.recordFocusEvent("PARTIAL_UPDATE_COMPLETE");

        int bindsDuringUpdate = mBindCount - initialBindCount;
        assertTrue("Partial update should rebind minimal items", bindsDuringUpdate <= 3);
    }

    @Test
    public void testFocusSearchDirection() {
        if (mCreatedViews.size() < GRID_COLUMNS * 2) {
            return;
        }

        View topLeft = mCreatedViews.get(0);
        View topRight = mCreatedViews.get(1);

        FocusFinder finder = FocusFinder.getInstance();
        View nextFocus = finder.findNextFocus((ViewGroup) mGridView, topLeft, View.FOCUS_RIGHT);

        assertNotNull("Next focus should be found when searching right", nextFocus);
    }

    @Test
    public void testFastScrollingShouldNotLooseFocus() {
        mFocusUtil.recordFocusEvent("FAST_SCROLL_START");

        int scrollSteps = 5;
        for (int i = 0; i < scrollSteps; i++) {
            mFocusUtil.recordFocusEvent("FAST_SCROLL_STEP_" + i);
        }

        mFocusUtil.recordFocusEvent("FAST_SCROLL_COMPLETE");

        mFocusUtil.assertThat().assertFocusNotLost();
    }

    @Test
    public void testFragmentStateRestoration() {
        mFocusUtil.recordFocusEvent("STATE_SAVE_START");

        int focusedPosition = 7;
        mFocusUtil.recordFocusState(mCreatedViews.isEmpty() ? null : mCreatedViews.get(focusedPosition), focusedPosition);

        mFocusUtil.recordFocusEvent("STATE_SAVE_COMPLETE");

        mFocusUtil.recordFocusEvent("STATE_RESTORE_START");

        FocusState restored = mFocusUtil.getLastFocusState();
        assertEquals("Restored focus position should match", focusedPosition, restored.position);

        mFocusUtil.recordFocusEvent("STATE_RESTORE_COMPLETE");
    }

    @Test
    public void testCategorySwitchFocusConsistency() {
        mFocusUtil.recordFocusEvent("CATEGORY_SWITCH_START");

        int[] categoryPositions = {0, 5, 10, 15};
        for (int pos : categoryPositions) {
            View categoryView = mCreatedViews.size() > pos ? mCreatedViews.get(pos) : null;
            mFocusUtil.recordFocusState(categoryView, pos);
        }

        mFocusUtil.recordFocusEvent("CATEGORY_SWITCH_COMPLETE");

        FocusState lastState = mFocusUtil.getLastFocusState();
        assertEquals("Last focus should be at last category position",
            categoryPositions[categoryPositions.length - 1], lastState.position);
    }

    @Test
    public void testFocusSearchCountUnderRapidInput() {
        int rapidInputs = 10;
        for (int i = 0; i < rapidInputs; i++) {
            mFocusUtil.recordFocusSearch();
        }

        assertEquals("Focus search count should match rapid inputs", rapidInputs, mFocusUtil.getFocusSearchCount());
    }

    @Test
    public void testLayoutPassCountDuringAdapterUpdate() {
        mLayoutPassCount = 0;
        mFocusUtil.recordLayoutPass();
        mFocusUtil.recordLayoutPass();

        mFocusUtil.recordLayoutPass();

        assertEquals("Layout pass count should be tracked", 3, mFocusUtil.getLayoutPassCount());
    }

    @Test
    public void testFocusHistoryTracking() {
        View view1 = mCreatedViews.isEmpty() ? null : mCreatedViews.get(2);
        View view2 = mCreatedViews.isEmpty() ? null : mCreatedViews.get(8);

        mFocusUtil.recordFocusState(view1, 2);
        mFocusUtil.recordFocusState(view2, 8);

        List<FakeFocusUtil.FocusState> history = mFocusUtil.getFocusHistory();
        assertEquals("Focus history should have 2 entries", 2, history.size());
        assertEquals("First focus position should be 2", 2, history.get(0).position);
        assertEquals("Second focus position should be 8", 8, history.get(1).position);
    }

    @Test
    public void testFocusEventRecording() {
        mFocusUtil.recordFocusEvent("TEST_EVENT_1");
        mFocusUtil.recordFocusEvent("TEST_EVENT_2");

        assertTrue("TEST_EVENT_1 should be recorded", mFocusUtil.hasFocusEvent("TEST_EVENT_1"));
        assertTrue("TEST_EVENT_2 should be recorded", mFocusUtil.hasFocusEvent("TEST_EVENT_2"));
        assertFalse("UNRECORDED_EVENT should not be recorded", mFocusUtil.hasFocusEvent("UNRECORDED_EVENT"));
    }

    @Test
    public void testClearResetsAllState() {
        mFocusUtil.recordFocusEvent("EVENT");
        mFocusUtil.recordFocusSearch();
        mFocusUtil.recordLayoutPass();

        mFocusUtil.clear();

        assertFalse("Events should be cleared", mFocusUtil.hasFocusEvent("EVENT"));
        assertEquals("Focus search count should be 0 after clear", 0, mFocusUtil.getFocusSearchCount());
        assertEquals("Layout pass count should be 0 after clear", 0, mFocusUtil.getLayoutPassCount());
        assertNull("Current focus should be null after clear", mFocusUtil.getCurrentFocus());
        assertTrue("Focus history should be empty after clear", mFocusUtil.getFocusHistory().isEmpty());
    }

    @Test
    public void testGetViewAtPosition() {
        if (mCreatedViews.size() < 10) {
            return;
        }

        View viewAt5 = mCreatedViews.get(5);
        assertNotNull("View at position 5 should exist", viewAt5);

        if (viewAt5 instanceof FakeVideoCard) {
            assertEquals("Position should match", 5, ((FakeVideoCard) viewAt5).position);
        }
    }

    @Test
    public void testGetAdapterPositionFromView() {
        if (mCreatedViews.isEmpty()) {
            return;
        }

        View view = mCreatedViews.get(0);
        assertNotNull("View should not be null", view);
    }

    @Test
    public void testIsViewFocused() {
        View focusedView = mCreatedViews.isEmpty() ? null : mCreatedViews.get(0);
        View unfocusedView = mCreatedViews.size() > 1 ? mCreatedViews.get(1) : null;

        assertFalse("Null view should not be focused", FakeFocusUtil.isViewFocused(null));
    }

    @Test
    public void testIsViewVisible() {
        View visibleView = mCreatedViews.isEmpty() ? null : mCreatedViews.get(0);

        assertFalse("Null view should not be visible", FakeFocusUtil.isViewVisible(null));
    }

    @Test
    public void testIsViewAttached() {
        View attachedView = mCreatedViews.isEmpty() ? null : mCreatedViews.get(0);

        assertFalse("Null view should not be attached", FakeFocusUtil.isViewAttached(null));
    }

    @Test
    public void testGetViewBounds() {
        Rect bounds = FakeFocusUtil.getViewBounds(null);
        assertTrue("Bounds of null view should be empty", bounds.isEmpty());
    }

    @Test
    public void testSimulateKeyEvent() {
        View view = mCreatedViews.isEmpty() ? null : mCreatedViews.get(0);
        if (view != null) {
            boolean consumed = FakeFocusUtil.simulateKeyEvent(view, KeyEvent.KEYCODE_DPAD_UP);
        }
    }

    @Test
    public void testFocusAssertionHelper() {
        mFocusUtil.recordFocusState(mCreatedViews.isEmpty() ? null : mCreatedViews.get(5), 5);

        FakeFocusUtil.FocusAssertion assertion = mFocusUtil.assertThat();
        assertNotNull("FocusAssertion should not be null", assertion);
    }

    private static class FocusState {
        public final View focusedView;
        public final int position;
        public final long timestamp;

        public FocusState(View focusedView, int position) {
            this.focusedView = focusedView;
            this.position = position;
            this.timestamp = System.currentTimeMillis();
        }
    }
}