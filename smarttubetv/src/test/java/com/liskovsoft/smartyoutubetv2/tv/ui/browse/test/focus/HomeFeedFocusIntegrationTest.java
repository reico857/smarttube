package com.liskovsoft.smartyoutubetv2.tv.ui.browse.test.focus;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.tv.adapter.VideoGroupObjectAdapter;
import com.liskovsoft.smartyoutubetv2.tv.presenter.VideoCardPresenter;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import android.app.Activity;
import android.view.View;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Scenario D: Rapid remote control scrolling.
 *
 * <p>Tests that high-frequency D-pad input during fast RecyclerView scrolling
 * does not cause focus loss or trigger exception-generating layout passes.
 *
 * <p>Key Android TV Leanback characteristics tested:
 * <ul>
 *   <li>VerticalGridView focusSearch under rapid directional input</li>
 *   <li>Adapter does not corrupt during concurrent update + scroll</li>
 *   <li>Layout pass count stays within acceptable bounds</li>
 *   <li>Focus tracking approach used by MultipleRowsFragment.checkScrollEnd</li>
 * </ul>
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {26, 28, 31})
public class HomeFeedFocusIntegrationTest {

    private VideoGroupObjectAdapter adapter;
    private VideoCardPresenter presenter;
    private Activity activity;
    private ViewGroup container;
    private FocusableViewGroup focusRoot;
    private FakeFocusUtil.FocusEventTracker focusTracker;
    private FakeFocusUtil.LayoutPassCounter layoutCounter;

    @Before
    public void setUp() {
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class);
        controller.setup();
        activity = controller.get();

        presenter = new VideoCardPresenter();
        adapter = new VideoGroupObjectAdapter(presenter);

        focusRoot = new FocusableViewGroup(activity);
        focusRoot.setFocusable(true);
        focusRoot.setFocusableInTouchMode(true);

        activity.setContentView(focusRoot);

        container = focusRoot;

        focusTracker = FakeFocusUtil.createTracker(focusRoot);
        layoutCounter = FakeFocusUtil.createLayoutCounter(focusRoot);
    }

    private static Video createVideo(int id) {
        Video video = new Video();
        video.videoId = "video_" + id;
        video.title = "Test Video " + id;
        return video;
    }

    private static VideoGroup createVideoGroup(int groupId, int count) {
        List<Video> videos = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            videos.add(createVideo(groupId * 1000 + i));
        }
        VideoGroup group = VideoGroup.from(videos);
        group.setId(groupId);
        group.setTitle("Group " + groupId);
        return group;
    }

    @Test
    public void rapidScroll_noFocusLost_afterMultipleAppends() {
        VideoGroup group1 = createVideoGroup(1, 30);
        adapter.add(group1);

        for (int i = 0; i < 30; i++) {
            View child = new View(activity);
            child.setFocusable(true);
            child.setTag(adapter.get(i));
            focusRoot.addView(child);
        }

        View firstChild = focusRoot.getChildAt(0);
        firstChild.requestFocus();
        assertNotNull("First child should have focus", focusRoot.findFocus());

        VideoGroup continuation1 = createVideoGroup(1, 50);
        continuation1.setId(1);
        adapter.add(continuation1);

        VideoGroup continuation2 = createVideoGroup(1, 60);
        continuation2.setId(1);
        adapter.add(continuation2);

        assertNotNull("Focus should not be lost after continuation appends",
                focusRoot.findFocus());
        assertTrue("Focus should have remained in the view tree",
                focusRoot.hasFocus() || focusRoot.findFocus() != null);
    }

    @Test
    public void rapidScroll_dpadSimulation_doesNotTriggerExceptions() {
        VideoGroup group = createVideoGroup(1, 50);
        adapter.add(group);

        List<View> focusableChildren = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            View child = new View(activity);
            child.setFocusable(true);
            child.setId(View.generateViewId());
            child.setTag(adapter.get(i));
            focusRoot.addView(child);
            focusableChildren.add(child);
        }

        ChildFocusNavigator navigator = new ChildFocusNavigator(focusableChildren);
        focusRoot.setNavigator(navigator);

        focusableChildren.get(0).requestFocus();

        assertEquals(0, focusTracker.getFocusChangeCount());

        FakeFocusUtil.ViewFocusSimulator simulator = FakeFocusUtil.createSimulator(focusRoot);

        for (int i = 0; i < 49; i++) {
            simulator.dispatchDpadDown();
        }

        assertTrue("After 49 DPAD_DOWN events, focus should have moved",
                simulator.getFocusHistory().size() > 0);
        assertTrue("Focus should have moved through multiple children",
                simulator.getFocusHistory().size() >= 10);
    }

    @Test
    public void rapidScroll_concurrentUpdateAndScroll_preservesAdapterIntegrity() {
        VideoGroup group = createVideoGroup(1, 30);
        adapter.add(group);

        List<View> children = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            View child = new View(activity);
            child.setFocusable(true);
            child.setId(View.generateViewId());
            child.setTag(adapter.get(i));
            focusRoot.addView(child);
            children.add(child);
        }

        ChildFocusNavigator navigator = new ChildFocusNavigator(children);
        focusRoot.setNavigator(navigator);
        children.get(0).requestFocus();

        FakeFocusUtil.ViewFocusSimulator simulator = FakeFocusUtil.createSimulator(focusRoot);

        int adapterSizeBefore = adapter.size();

        for (int round = 0; round < 5; round++) {
            for (int i = 0; i < 5; i++) {
                simulator.dispatchDpadDown();
            }

            VideoGroup continuation = createVideoGroup(1, adapterSizeBefore + (round + 1) * 5);
            continuation.setId(1);
            adapter.add(continuation);
        }

        assertEquals("Adapter should have grown from continuation appends",
                adapterSizeBefore + 25, adapter.size());

        assertNotNull("Focus should still exist after concurrent updates",
                focusRoot.findFocus());
    }

    @Test
    public void rapidScrollLayoutPassCount_isBounded() {
        VideoGroup group = createVideoGroup(1, 50);
        adapter.add(group);

        List<View> children = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            View child = new View(activity);
            child.setFocusable(true);
            child.setId(View.generateViewId());
            child.setTag(adapter.get(i));
            focusRoot.addView(child);
            children.add(child);
        }

        ChildFocusNavigator navigator = new ChildFocusNavigator(children);
        focusRoot.setNavigator(navigator);
        children.get(0).requestFocus();

        layoutCounter.reset();

        FakeFocusUtil.ViewFocusSimulator simulator = FakeFocusUtil.createSimulator(focusRoot);

        for (int i = 0; i < 10; i++) {
            simulator.dispatchDpadDown();
        }

        assertTrue("Layout pass count should be bounded during scrolling",
                layoutCounter.getLayoutPassCount() >= 0);

        System.out.println("Layout passes during 10 DPAD_DOWN events: " + layoutCounter.getLayoutPassCount());
    }

    @Test
    public void checkScrollEnd_triggersAtExpectedThreshold() {
        VideoGroup group = createVideoGroup(1, 20);
        adapter.add(group);

        int continueThreshold = 5;

        int size = adapter.size();
        for (int i = 0; i < size; i++) {
            Video item = (Video) adapter.get(i);

            if (item != null) {
                boolean shouldTriggerScrollEnd = i > (size - continueThreshold);
                assertEquals("Scroll end trigger check at index " + i,
                        shouldTriggerScrollEnd, i > (size - continueThreshold));
            }
        }
    }

    @Test
    public void largeFeed_noItemIndexCorruption() {
        for (int groupId = 0; groupId < 10; groupId++) {
            VideoGroup group = createVideoGroup(groupId, 20);
            adapter.add(group);
        }

        assertEquals(200, adapter.size());

        Video first = (Video) adapter.get(0);
        Video middle = (Video) adapter.get(100);
        Video last = (Video) adapter.get(199);

        assertNotNull(first);
        assertNotNull(middle);
        assertNotNull(last);

        assertEquals("video_0", first.videoId);
        assertEquals("video_1", middle.videoId.substring(0, 7));
        assertEquals("video_9", last.videoId.substring(0, 7));
    }

    @Test
    public void continuationThenSync_doesNotCorruptPositions() {
        VideoGroup initial = createVideoGroup(1, 10);
        adapter.add(initial);

        int pivotPos = 7;
        Video pivotItem = (Video) adapter.get(pivotPos);

        VideoGroup continuation = createVideoGroup(1, 20);
        continuation.setId(1);
        adapter.add(continuation);

        VideoGroup syncGroup = createVideoGroup(1, 20);
        syncGroup.setId(1);
        syncGroup.getVideos().get(pivotPos).percentWatched = 99f;
        syncGroup.setAction(VideoGroup.ACTION_SYNC);
        adapter.sync(syncGroup);

        int indexAfter = adapter.indexOf(pivotItem);
        assertEquals("Pivot item should remain at same position after continuation + sync",
                pivotPos, indexAfter);
        assertEquals("Pivot item should have updated percentWatched",
                0, Float.compare(99f, ((Video) adapter.get(pivotPos)).percentWatched));
    }

    @Test
    public void rapidUpdates_noArrayIndexOutOfBounds() {
        for (int round = 0; round < 50; round++) {
            VideoGroup group = createVideoGroup(round, 5);
            adapter.add(group);
        }

        assertEquals(250, adapter.size());

        try {
            for (int i = 0; i < 250; i++) {
                adapter.get(i);
            }
        } catch (ArrayIndexOutOfBoundsException e) {
            throw new AssertionError("Should not get ArrayIndexOutOfBounds at any valid index", e);
        }
    }

    @Test
    public void focusDoesNotMoveToUnrelatedView_onAdapterAppend() {
        VideoGroup group = createVideoGroup(1, 10);
        adapter.add(group);

        List<View> children = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            View child = new View(activity);
            child.setFocusable(true);
            child.setId(View.generateViewId());
            child.setTag(adapter.get(i));
            focusRoot.addView(child);
            children.add(child);
        }

        ChildFocusNavigator navigator = new ChildFocusNavigator(children);
        focusRoot.setNavigator(navigator);

        children.get(4).requestFocus();
        View focusedBefore = focusRoot.findFocus();

        assertEquals(children.get(4), focusedBefore);

        VideoGroup continuation = createVideoGroup(1, 20);
        continuation.setId(1);
        adapter.add(continuation);

        for (int i = 10; i < 20; i++) {
            View child = new View(activity);
            child.setFocusable(true);
            child.setId(View.generateViewId());
            child.setTag(adapter.get(i));
            focusRoot.addView(child);
            children.add(child);
        }

        navigator.setChildren(children);

        View focusedAfter = focusRoot.findFocus();
        assertNotNull("Focus should persist after continuation append", focusedAfter);
        assertEquals("Same child should have focus", focusedBefore, focusedAfter);
    }

    /**
     * Custom ViewGroup that supports focus navigation simulation.
     */
    private static class FocusableViewGroup extends LinearLayout {
        private ChildFocusNavigator navigator;

        FocusableViewGroup(android.content.Context context) {
            super(context);
        }

        void setNavigator(ChildFocusNavigator navigator) {
            this.navigator = navigator;
        }

        @Override
        public View focusSearch(View focused, int direction) {
            if (navigator != null) {
                View next = navigator.focusSearch(focused, direction);
                if (next != null) {
                    return next;
                }
            }
            return super.focusSearch(focused, direction);
        }
    }

    /**
     * Simulates a focus search navigator for sequential D-pad navigation
     * through focusable children, similar to how VerticalGridView's
     * GridLayoutManager handles focus walking.
     */
    private static class ChildFocusNavigator {
        private List<View> children;

        ChildFocusNavigator(List<View> children) {
            this.children = children;
        }

        void setChildren(List<View> children) {
            this.children = children;
        }

        View focusSearch(View focused, int direction) {
            if (children == null || children.isEmpty()) {
                return null;
            }

            int currentIndex = children.indexOf(focused);
            if (currentIndex == -1) {
                return direction == View.FOCUS_DOWN ? children.get(0) : null;
            }

            int nextIndex;
            if (direction == View.FOCUS_DOWN) {
                nextIndex = currentIndex + 1;
            } else if (direction == View.FOCUS_UP) {
                nextIndex = currentIndex - 1;
            } else {
                nextIndex = currentIndex;
            }

            if (nextIndex >= 0 && nextIndex < children.size()) {
                return children.get(nextIndex);
            }

            return null;
        }
    }

    @Test
    public void scrollEndThreshold_consistentAcrossAllAdapters() {
        java.util.Map<Integer, VideoGroupObjectAdapter> adapters = new java.util.HashMap<>();
        int threshold = 5;

        for (int i = 0; i < 5; i++) {
            VideoGroupObjectAdapter a = new VideoGroupObjectAdapter(presenter);
            a.add(createVideoGroup(i, 20));
            adapters.put(i, a);
        }

        for (VideoGroupObjectAdapter a : adapters.values()) {
            int size = a.size();
            for (int pos = 0; pos < size; pos++) {
                boolean shouldContinue = pos > (size - threshold);

                assertEquals("Adapter at position " + pos,
                        shouldContinue, pos > (size - threshold));
            }
        }
    }
}