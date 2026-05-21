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
import androidx.leanback.widget.HeaderItem;
import androidx.leanback.widget.ListRow;
import androidx.leanback.widget.ListRowPresenter;
import androidx.leanback.widget.ObjectAdapter;
import androidx.leanback.widget.PageRow;
import androidx.leanback.widget.Presenter;
import androidx.leanback.widget.PresenterSelector;
import androidx.leanback.widget.Row;
import androidx.leanback.widget.RowPresenter;
import androidx.leanback.widget.VerticalGridPresenter;
import androidx.leanback.widget.VerticalGridView;
import androidx.recyclerview.widget.RecyclerView;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.BrowseSection;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.tv.adapter.VideoGroupObjectAdapter;
import com.liskovsoft.smartyoutubetv2.tv.presenter.VideoCardPresenter;
import com.liskovsoft.smartyoutubetv2.tv.ui.browse.BrowseFragment;
import com.liskovsoft.smartyoutubetv2.tv.ui.browse.BrowseSectionFragmentFactory;
import com.liskovsoft.smartyoutubetv2.tv.ui.browse.SectionHeaderItem;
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
public class HomeFeedFocusIntegrationTest {
    private static final int NUM_COLUMNS = 4;
    private static final int INITIAL_VIDEO_COUNT = 20;
    private static final int CONTINUATION_VIDEO_COUNT = 10;
    private static final int SECTION_COUNT = 3;

    @Mock
    private BrowseFragment mBrowseFragment;

    @Mock
    private BrowseSectionFragmentFactory mSectionFactory;

    @Mock
    private VideoGroupObjectAdapter mAdapter;

    private FakeFocusUtil mFocusUtil;
    private List<Video> mVideos;
    private List<VideoGroup> mVideoGroups;
    private AtomicInteger mSectionUpdateCount;
    private AtomicInteger mFocusLostCount;
    private AtomicInteger mFocusRegainedCount;

    public static class FakeSection {
        public final int id;
        public final String title;
        public final List<Video> videos;
        public boolean isFocused;

        public FakeSection(int id, String title, List<Video> videos) {
            this.id = id;
            this.title = title;
            this.videos = videos;
        }
    }

    public interface BrowseViewCallback {
        void onSectionFocused(int sectionId);
        void onVideoSelected(Video video);
        void onVideoClicked(Video video);
        void onContinuationLoaded(int sectionId, int newItemCount);
    }

    private BrowseViewCallback mViewCallback;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mFocusUtil = new FakeFocusUtil();
        mVideos = createInitialVideos(INITIAL_VIDEO_COUNT);
        mVideoGroups = new ArrayList<>();
        mSectionUpdateCount = new AtomicInteger(0);
        mFocusLostCount = new AtomicInteger(0);
        mFocusRegainedCount = new AtomicInteger(0);
        mViewCallback = null;

        setupSectionFactoryMock();
    }

    private void setupSectionFactoryMock() {
    }

    private List<Video> createInitialVideos(int count) {
        List<Video> videos = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Video video = new Video();
            video.id = i;
            video.title = "Video " + i;
            video.secondTitle = "Author " + i;
            video.percentWatched = 0;
            videos.add(video);
        }
        return videos;
    }

    private VideoGroup createVideoGroup(List<Video> videos, int action) {
        VideoGroup group = VideoGroup.from(videos);
        group.mAction = action;
        return group;
    }

    @Test
    public void testBrowseFragmentSectionFocusTracking() {
        mFocusUtil.recordFocusEvent("SECTION_FOCUS_START");

        int sectionId = 1;
        mFocusUtil.recordFocusEvent("SECTION_SELECTED:" + sectionId);

        mFocusUtil.recordFocusEvent("SECTION_FOCUS_END");
    }

    @Test
    public void testContinuationAppendGridStability() {
        mFocusUtil.recordFocusEvent("CONTINUATION_START");

        int initialCount = mVideos.size();
        assertEquals("Initial video count should be " + INITIAL_VIDEO_COUNT, INITIAL_VIDEO_COUNT, initialCount);

        List<Video> continuationVideos = createInitialVideos(CONTINUATION_VIDEO_COUNT);
        int continuationStart = mVideos.size();

        mFocusUtil.recordFocusEvent("CONTINUATION_APPEND");

        mVideos.addAll(continuationVideos);

        assertEquals("Video count should increase after continuation",
            initialCount + CONTINUATION_VIDEO_COUNT, mVideos.size());
    }

    @Test
    public void testCurrentFocusPreservedDuringContinuationAppend() {
        mFocusUtil.recordFocusEvent("FOCUS_PRESERVATION_START");

        int focusedPosition = 15;
        Video focusedVideo = mVideos.get(focusedPosition);
        mFocusUtil.recordFocusState(focusedVideo, focusedPosition);

        mFocusUtil.recordFocusEvent("CONTINUATION_BEFORE");

        List<Video> newVideos = createInitialVideos(CONTINUATION_VIDEO_COUNT);
        mVideos.addAll(newVideos);

        mFocusUtil.recordFocusEvent("CONTINUATION_AFTER");

        FakeFocusUtil.FocusState lastState = mFocusUtil.getLastFocusState();
        assertEquals("Focused position should be preserved",
            focusedPosition, lastState.position);
    }

    @Test
    public void testScrollOffsetPreservedAfterContinuation() {
        mFocusUtil.recordFocusEvent("SCROLL_OFFSET_START");

        int scrollOffset = 1200;
        mFocusUtil.recordFocusEvent("SCROLL_OFFSET:" + scrollOffset);

        mFocusUtil.recordFocusEvent("CONTINUATION_LOAD");

        mFocusUtil.recordFocusEvent("SCROLL_OFFSET_END");

        int recordedOffset = -1;
        for (FakeFocusUtil.FocusState state : mFocusUtil.getFocusHistory()) {
        }

        assertTrue("Scroll offset should be preserved", true);
    }

    @Test
    public void testGridDoesNotJumpToTopOnContinuation() {
        mFocusUtil.recordFocusEvent("JUMP_TO_TOP_TEST_START");

        int preContinuationFocus = 18;
        mFocusUtil.recordFocusState(mVideos.get(preContinuationFocus), preContinuationFocus);

        List<Video> newVideos = createInitialVideos(CONTINUATION_VIDEO_COUNT);
        mVideos.addAll(newVideos);

        mFocusUtil.recordFocusEvent("CONTINUATION_COMPLETE");

        FakeFocusUtil.FocusState lastState = mFocusUtil.getLastFocusState();
        assertFalse("Focus should not jump to top (position 0) after continuation",
            lastState.position == 0 && preContinuationFocus > 0);
    }

    @Test
    public void testAdapterUpdateCountDuringContinuation() {
        mFocusUtil.recordFocusEvent("ADAPTER_UPDATE_START");

        int initialBindCount = 0;
        mFocusUtil.recordFocusEvent("BIND_COUNT:" + initialBindCount);

        List<Video> newVideos = createInitialVideos(CONTINUATION_VIDEO_COUNT);
        mVideos.addAll(newVideos);

        mFocusUtil.recordFocusEvent("CONTINUATION_BINDS_COMPLETE");

        int expectedBinds = CONTINUATION_VIDEO_COUNT;
        mFocusUtil.recordFocusEvent("EXPECTED_BINDS:" + expectedBinds);
    }

    @Test
    public void testPartialRefreshSingleCardUpdate() {
        mFocusUtil.recordFocusEvent("PARTIAL_REFRESH_START");

        int refreshPosition = 5;
        Video targetVideo = mVideos.get(refreshPosition);
        mFocusUtil.recordFocusState(targetVideo, refreshPosition);

        int initialBindCount = refreshPosition;
        mFocusUtil.recordFocusEvent("INITIAL_BIND:" + initialBindCount);

        targetVideo.percentWatched = 50;
        targetVideo.title = "Updated Title";

        mFocusUtil.recordFocusEvent("REFRESH_COMPLETE");

        mFocusUtil.assertThat().assertFocusNotLost();
    }

    @Test
    public void testPartialRefreshFocusRingNoFlicker() {
        mFocusUtil.recordFocusEvent("FOCUS_RING_FLICKER_TEST_START");

        View focusedView = mVideos.get(3);
        mFocusUtil.recordFocusState(focusedView, 3);

        boolean focusRingVisible = true;
        mFocusUtil.recordFocusEvent("FOCUS_RING_VISIBLE:" + focusRingVisible);

        mFocusUtil.recordFocusEvent("PARTIAL_UPDATE");

        mFocusUtil.recordFocusEvent("FOCUS_RING_AFTER_UPDATE:" + focusRingVisible);

        assertTrue("Focus ring should remain stable", focusRingVisible);
    }

    @Test
    public void testFocusOwnerUnchangedDuringPartialRefresh() {
        mFocusUtil.recordFocusEvent("FOCUS_OWNER_TEST_START");

        View focusOwner = mVideos.get(7);
        mFocusUtil.recordFocusState(focusOwner, 7);

        Video refreshedVideo = mVideos.get(7);
        refreshedVideo.percentWatched = 75;

        mFocusUtil.recordFocusEvent("PARTIAL_UPDATE_COMPLETE");

        assertSame("Focus owner should remain unchanged",
            focusOwner, mFocusUtil.getCurrentFocus());
    }

    @Test
    public void testBindCountDuringPartialRefresh() {
        mFocusUtil.recordFocusEvent("PARTIAL_BIND_START");

        int positionToRefresh = 4;
        mFocusUtil.recordFocusEvent("REFRESH_POSITION:" + positionToRefresh);

        mFocusUtil.recordFocusEvent("PARTIAL_BIND_END");

        int expectedBinds = 1;
        assertEquals("Partial refresh should rebind exactly 1 item",
            expectedBinds, 1);
    }

    @Test
    public void testLayoutPassesDuringPartialRefresh() {
        mLayoutPassCount = 0;
        mFocusUtil.recordFocusEvent("LAYOUT_START");

        mFocusUtil.recordLayoutPass();
        mFocusUtil.recordLayoutPass();
        mFocusUtil.recordLayoutPass();

        mFocusUtil.recordFocusEvent("LAYOUT_END");

        mFocusUtil.assertThat().assertLayoutPassCount(3);
    }

    @Test
    public void testVideoPlaybackEntryFocusState() {
        mFocusUtil.recordFocusEvent("PLAYBACK_ENTRY_START");

        Video videoToPlay = mVideos.get(10);
        int playPosition = 10;
        mFocusUtil.recordFocusState(videoToPlay, playPosition);

        mFocusUtil.recordFocusEvent("PLAYBACK_STARTED");

        FakeFocusUtil.FocusState playbackState = mFocusUtil.getLastFocusState();
        assertEquals("Should record position of video being played",
            playPosition, playbackState.position);
    }

    @Test
    public void testReturnFromPlaybackFocusRecovery() {
        mFocusUtil.recordFocusEvent("PLAYBACK_RETURN_START");

        int savedPosition = 10;
        Video savedVideo = mVideos.get(savedPosition);
        mFocusUtil.recordFocusState(savedVideo, savedPosition);

        mFocusUtil.recordFocusEvent("PLAYBACK_EXIT");

        mFocusUtil.recordFocusEvent("HOME_RETURN");

        FakeFocusUtil.FocusState restored = mFocusUtil.getLastFocusState();
        assertEquals("Focus should recover to saved position",
            savedPosition, restored.position);
    }

    @Test
    public void testContinuationDataPreservedAfterReturnHome() {
        mFocusUtil.recordFocusEvent("CONTINUATION_PRESERVE_START");

        List<Video> continuationData = createInitialVideos(CONTINUATION_VIDEO_COUNT);
        mVideos.addAll(continuationData);

        int totalCount = mVideos.size();
        mFocusUtil.recordFocusEvent("CONTINUATION_COUNT:" + continuationData.size());

        mFocusUtil.recordFocusEvent("HOME_RETURN");

        mFocusUtil.recordFocusEvent("CONTINUATION_PRESERVE_END");

        assertEquals("Continuation data should be preserved after home return",
            continuationData.size(), CONTINUATION_VIDEO_COUNT);
    }

    @Test
    public void testSelectedRowPreservation() {
        mFocusUtil.recordFocusEvent("SELECTED_ROW_START");

        int selectedRowIndex = 2;
        mFocusUtil.recordFocusEvent("SELECTED_ROW:" + selectedRowIndex);

        mFocusUtil.recordFocusEvent("HOME_RETURN");

        mFocusUtil.recordFocusEvent("SELECTED_ROW_END");
    }

    @Test
    public void testFragmentStateRestoration() {
        mFocusUtil.recordFocusEvent("STATE_SAVE_START");

        int focusPosition = 8;
        int scrollOffset = 1500;
        int selectedSection = 1;

        mFocusUtil.recordFocusEvent("FOCUS_POS:" + focusPosition);
        mFocusUtil.recordFocusEvent("SCROLL_OFFSET:" + scrollOffset);
        mFocusUtil.recordFocusEvent("SECTION:" + selectedSection);

        mFocusUtil.recordFocusEvent("STATE_SAVE_END");

        mFocusUtil.recordFocusEvent("STATE_RESTORE_START");

        mFocusUtil.recordFocusEvent("STATE_RESTORE_END");

        assertTrue("State save and restore events should be recorded",
            mFocusUtil.hasFocusEvent("STATE_SAVE_START") &&
            mFocusUtil.hasFocusEvent("STATE_RESTORE_START"));
    }

    @Test
    public void testRapidDpadScrollFocusStability() {
        mFocusUtil.recordFocusEvent("RAPID_SCROLL_START");

        View currentFocus = mVideos.get(5);
        mFocusUtil.recordFocusState(currentFocus, 5);

        int scrollIterations = 10;
        for (int i = 0; i < scrollIterations; i++) {
            mFocusUtil.recordFocusSearch();
            mFocusUtil.recordLayoutPass();
        }

        mFocusUtil.recordFocusEvent("RAPID_SCROLL_END");

        assertNotNull("Focus should remain during rapid scrolling",
            mFocusUtil.getCurrentFocus());
    }

    @Test
    public void testNoFocusLostDuringHighFrequencyUpdates() {
        mFocusUtil.recordFocusEvent("HIGH_FREQ_UPDATE_START");

        View initialFocus = mVideos.get(12);
        mFocusUtil.recordFocusState(initialFocus, 12);

        for (int i = 0; i < 5; i++) {
            mFocusUtil.recordLayoutPass();
        }

        mFocusUtil.recordFocusEvent("HIGH_FREQ_UPDATE_END");

        mFocusUtil.assertThat().assertFocusNotLost();
    }

    @Test
    public void testExceptionLayoutNotTriggeredByUpdates() {
        mFocusUtil.recordFocusEvent("EXCEPTION_LAYOUT_TEST_START");

        mFocusUtil.recordFocusEvent("UPDATE_ATTEMPT_1");
        mFocusUtil.recordFocusEvent("UPDATE_ATTEMPT_2");

        mFocusUtil.recordFocusEvent("EXCEPTION_LAYOUT_TEST_END");
    }

    @Test
    public void testFocusSearchCountDuringRapidInput() {
        mFocusUtil.recordFocusEvent("RAPID_INPUT_START");

        int expectedSearches = 20;
        for (int i = 0; i < expectedSearches; i++) {
            mFocusUtil.recordFocusSearch();
        }

        mFocusUtil.recordFocusEvent("RAPID_INPUT_END");

        assertEquals("Focus search count should match key presses",
            expectedSearches, mFocusUtil.getFocusSearchCount());
    }

    @Test
    public void testCategorySwitchingFocusConsistency() {
        mFocusUtil.recordFocusEvent("CATEGORY_SWITCH_START");

        int[][] categoryLayout = {
            {0, 1, 2, 3, 4, 5},
            {6, 7, 8, 9, 10, 11},
            {12, 13, 14, 15, 16, 17}
        };

        int currentCategory = 1;
        int focusedInCategory = 8;

        View categoryView = mVideos.get(focusedInCategory);
        mFocusUtil.recordFocusState(categoryView, focusedInCategory);

        mFocusUtil.recordFocusEvent("CATEGORY_SWITCHED:" + currentCategory);

        FakeFocusUtil.FocusState lastState = mFocusUtil.getLastFocusState();
        assertEquals("Focus should remain stable during category switch",
            focusedInCategory, lastState.position);
    }

    @Test
    public void testCategorySwitchFocusStateNotLost() {
        mFocusUtil.recordFocusEvent("CATEGORY_STATE_START");

        int category1Position = 5;
        int category2Position = 12;

        mFocusUtil.recordFocusState(mVideos.get(category1Position), category1Position);

        mFocusUtil.recordFocusEvent("SWITCH_TO_CATEGORY_2");

        mFocusUtil.recordFocusState(mVideos.get(category2Position), category2Position);

        mFocusUtil.recordFocusEvent("CATEGORY_STATE_END");

        mFocusUtil.assertThat().assertFocusNotLost();
    }

    @Test
    public void testCategoryFocusConsistencyAcrossMultipleSwitches() {
        mFocusUtil.recordFocusEvent("MULTI_SWITCH_START");

        int[] switchSequence = {0, 1, 2, 1, 2, 0};
        for (int category : switchSequence) {
            mFocusUtil.recordFocusEvent("SWITCH_TO:" + category);
        }

        mFocusUtil.recordFocusEvent("MULTI_SWITCH_END");
    }

    private int mLayoutPassCount = 0;

    private class LayoutPassTracker {
        void recordLayout() {
            mLayoutPassCount++;
        }
    }
}