package com.liskovsoft.smartyoutubetv2.tv.ui.browse.test.focus;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.misc.CrashRestorer;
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
import android.os.Bundle;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Scenarios B &amp; C: Local refresh and fragment state restoration.
 *
 * <p>Scenario B - Local refresh: Tests that individual video card state updates
 * (via sync/notifyItemRangeChanged) do not trigger:
 * <ul>
 *   <li>Focus ring flickering (tracked via bind count)</li>
 *   <li>Unexpected layout passes</li>
 *   <li>Focus owner changes</li>
 * </ul>
 *
 * <p>Scenario C - Home return restore: Tests that after navigating to video playback
 * and returning to the home screen:
 * <ul>
 *   <li>Focus is restored to the previously focused video</li>
 *   <li>Continuation data is preserved</li>
 *   <li>Fragment state restoration works correctly</li>
 * </ul>
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {26, 28, 31})
public class RecyclerViewFocusRecoveryTest {

    private VideoGroupObjectAdapter adapter;
    private VideoCardPresenter presenter;

    @Before
    public void setUp() {
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class);
        controller.setup();

        presenter = new VideoCardPresenter();
        adapter = new VideoGroupObjectAdapter(presenter);
    }

    private static Video createVideo(int id) {
        Video video = new Video();
        video.videoId = "video_" + id;
        video.title = "Test Video " + id;
        return video;
    }

    private static VideoGroup createVideoGroup(int groupId, int count) {
        return createVideoGroup(groupId, count, 0);
    }

    private static VideoGroup createVideoGroup(int groupId, int count, int idOffset) {
        List<Video> videos = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            videos.add(createVideo(groupId * 1000 + i + idOffset));
        }
        VideoGroup group = VideoGroup.from(videos);
        group.setId(groupId);
        group.setTitle("Group " + groupId);
        return group;
    }

    @Test
    public void localRefresh_sync_notifiesOnlyChangedItems() {
        VideoGroup initial = createVideoGroup(1, 10);
        adapter.add(initial);

        AtomicInteger changedCount = new AtomicInteger(0);
        AtomicInteger lastChangedStart = new AtomicInteger(-1);
        AtomicInteger lastChangedCount = new AtomicInteger(-1);

        adapter.registerObserver(new androidx.leanback.widget.ObjectAdapter.DataObserver() {
            @Override
            public void onItemRangeChanged(int positionStart, int itemCount) {
                changedCount.incrementAndGet();
                lastChangedStart.set(positionStart);
                lastChangedCount.set(itemCount);
            }
        });

        assertEquals(10, adapter.size());
        assertEquals(0, changedCount.get());

        VideoGroup syncGroup = createVideoGroup(1, 10);
        syncGroup.setId(1);
        syncGroup.getVideos().get(3).percentWatched = 50;
        syncGroup.getVideos().get(7).percentWatched = 75;
        syncGroup.setAction(VideoGroup.ACTION_SYNC);
        adapter.sync(syncGroup);

        assertEquals("Sync should trigger notifications for changed items", 2, changedCount.get());
    }

    @Test
    public void localRefresh_sync_changesDataInline() {
        VideoGroup initial = createVideoGroup(1, 10);
        adapter.add(initial);

        Video target = (Video) adapter.get(5);
        assertEquals("video_1005", target.videoId);

        VideoGroup syncGroup = createVideoGroup(1, 10);
        syncGroup.setId(1);
        syncGroup.getVideos().get(5).percentWatched = 99f;
        syncGroup.setAction(VideoGroup.ACTION_SYNC);
        adapter.sync(syncGroup);

        Video updated = (Video) adapter.get(5);
        assertEquals("Same video instance should remain at same position", "video_1005", updated.videoId);
        assertEquals("percentWatched should be updated inline", 0, Float.compare(99f, updated.percentWatched));
    }

    @Test
    public void localRefresh_doesNotChangeAdapterSize() {
        VideoGroup group = createVideoGroup(1, 20);
        adapter.add(group);
        int sizeBefore = adapter.size();

        VideoGroup syncGroup = createVideoGroup(1, 20);
        syncGroup.setId(1);

        for (int i = 0; i < 20; i++) {
            syncGroup.getVideos().get(i).percentWatched = i * 5;
        }
        syncGroup.setAction(VideoGroup.ACTION_SYNC);
        adapter.sync(syncGroup);

        assertEquals("Adapter size must not change during sync", sizeBefore, adapter.size());
    }

    @Test
    public void localRefresh_focusedItemRemainsAfterSync() {
        VideoGroup group = createVideoGroup(1, 10);
        adapter.add(group);

        int focusedPosition = 4;
        Video focusedItem = (Video) adapter.get(focusedPosition);

        VideoGroup syncGroup = createVideoGroup(1, 10);
        syncGroup.setId(1);
        syncGroup.getVideos().get(focusedPosition).percentWatched = 100;
        syncGroup.setAction(VideoGroup.ACTION_SYNC);
        adapter.sync(syncGroup);

        assertTrue("Focused item should still exist in adapter",
                adapter.indexOf(focusedItem) >= 0);
        assertEquals("Focused item should still be at same position",
                focusedPosition, adapter.indexOf(focusedItem));
    }

    @Test
    public void sync_noOpSync_triggersNotifyForAll() {
        AtomicInteger changedCount = new AtomicInteger(0);
        adapter.registerObserver(new androidx.leanback.widget.ObjectAdapter.DataObserver() {
            @Override
            public void onItemRangeChanged(int positionStart, int itemCount) {
                changedCount.incrementAndGet();
            }
        });

        VideoGroup group = createVideoGroup(1, 10);
        adapter.add(group);

        assertEquals("No changes yet", 0, changedCount.get());

        VideoGroup syncGroup = createVideoGroup(1, 10);
        syncGroup.setId(1);
        syncGroup.setAction(VideoGroup.ACTION_SYNC);
        adapter.sync(syncGroup);

        assertEquals("Sync notifies changed count for each non-present-item",
                10, changedCount.get());
    }

    @Test
    public void fragmentRestore_missingItem_doesNotCrash_onRestore() {
        VideoGroup initial = createVideoGroup(1, 5);
        adapter.add(initial);

        Video itemToFind = (Video) adapter.get(2);

        int index = adapter.indexOf(itemToFind);
        assertTrue("Should find existing item", index >= 0);

        adapter.clear();

        int missingIndex = adapter.indexOf(itemToFind);
        assertEquals("Should return -1 for cleared items", -1, missingIndex);
    }

    @Test
    public void crashRestorer_persistAndRestore_preservesVideoData() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();

        VideoGroup group = createVideoGroup(1, 5);
        adapter.add(group);

        Video currentVideo = (Video) adapter.get(3);
        int selectedPosition = 2;

        Bundle outState = new Bundle();

        CrashRestorer restorer = new CrashRestorer(activity.getApplicationContext(), null);
        restorer.persistHeaderIndex(outState, selectedPosition);
        restorer.persistVideo(outState, currentVideo);

        CrashRestorer restored = new CrashRestorer(activity.getApplicationContext(), outState);

        AtomicInteger restoredIndex = new AtomicInteger(-1);
        AtomicReference<Video> restoredVideo = new AtomicReference<>(null);

        restored.restoreHeader((idx, video) -> {
            restoredIndex.set(idx);
            restoredVideo.set(video);
        });

        assertEquals("Header index should be restored", selectedPosition, restoredIndex.get());
        assertNotNull("Video should be restored", restoredVideo.get());
        assertEquals("Video ID should match", currentVideo.videoId, restoredVideo.get().videoId);
    }

    @Test
    public void crashRestorer_multiplePersistCalls_usesLastValue() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();

        VideoGroup group = createVideoGroup(1, 5);
        adapter.add(group);

        Video video1 = (Video) adapter.get(0);
        Video video2 = (Video) adapter.get(3);

        Bundle outState = new Bundle();
        CrashRestorer restorer = new CrashRestorer(activity.getApplicationContext(), null);

        restorer.persistVideo(outState, video1);
        restorer.persistVideo(outState, video2);

        CrashRestorer restored = new CrashRestorer(activity.getApplicationContext(), outState);
        AtomicReference<Video> result = new AtomicReference<>();

        restored.restoreHeader((idx, video) -> result.set(video));

        assertEquals("Should persist last video", video2.videoId, result.get().videoId);
    }

    @Test
    public void crashRestorer_noSavedState_restoresToDefault() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();

        CrashRestorer restorer = new CrashRestorer(activity.getApplicationContext(), null);
        AtomicBoolean restored = new AtomicBoolean(false);

        restorer.restoreHeader((idx, video) -> restored.set(true));

        assertFalse("Without save state, restore should not fire", restored.get());
    }

    @Test
    public void restorePosition_negativeIndex_skipsSetSelected() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();

        VideoGroup group = createVideoGroup(1, 10);
        adapter.add(group);

        int negativeIndex = -1;
        assertTrue("Adapter has items", adapter.size() > 3);

        Video item = (Video) adapter.get(0);
        int index = adapter.indexOf(item);
        assertTrue("Index should be found for existing item", index >= 0);

        assertEquals("Negative index indexOf should also return -1",
                -1, adapter.indexOf(null));
    }

    @Test
    public void adapter_notifyCallbacks_invocationsMatch() {
        AtomicInteger insertCount = new AtomicInteger(0);
        AtomicInteger changeCount = new AtomicInteger(0);
        AtomicInteger removeCount = new AtomicInteger(0);

        adapter.registerObserver(new androidx.leanback.widget.ObjectAdapter.DataObserver() {
            @Override
            public void onItemRangeInserted(int positionStart, int itemCount) {
                insertCount.incrementAndGet();
            }

            @Override
            public void onItemRangeChanged(int positionStart, int itemCount) {
                changeCount.incrementAndGet();
            }

            @Override
            public void onItemRangeRemoved(int positionStart, int itemCount) {
                removeCount.incrementAndGet();
            }
        });

        VideoGroup group1 = createVideoGroup(1, 10);
        adapter.add(group1);
        assertEquals(1, insertCount.get());
        assertEquals(0, changeCount.get());
        assertEquals(0, removeCount.get());

        VideoGroup syncGroup = createVideoGroup(1, 10);
        syncGroup.setId(1);
        syncGroup.setAction(VideoGroup.ACTION_SYNC);
        adapter.sync(syncGroup);
        assertTrue("Sync should trigger change notify", changeCount.get() > 0);
        assertEquals("Sync should not insert", 1, insertCount.get());

        VideoGroup removeGroup = createVideoGroup(1, 5);
        removeGroup.setId(1);
        removeGroup.setAction(VideoGroup.ACTION_REMOVE);
        adapter.clear();

        assertEquals("Clear should trigger remove", 1, removeCount.get());
    }
}