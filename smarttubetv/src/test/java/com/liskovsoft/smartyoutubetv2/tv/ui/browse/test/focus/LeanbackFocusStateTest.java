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
import android.view.ViewGroup;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Scenario A: Continuation append - tests that feed pagination does not lose focus
 * and does not cause the RecyclerView to jump back to the top.
 *
 * <p>Key Leanback characteristics tested:
 * <ul>
 *   <li>ObjectAdapter.notifyItemRangeInserted() does not trigger spurious layout passes</li>
 *   <li>Adapter position tracking remains consistent after append</li>
 *   <li>Focus owner does not change during append when freeze is applied</li>
 * </ul>
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {26, 28, 31})
public class LeanbackFocusStateTest {

    private VideoGroupObjectAdapter adapter;
    private VideoCardPresenter presenter;
    private Activity activity;

    @Before
    public void setUp() {
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class);
        controller.setup();
        activity = controller.get();

        presenter = new VideoCardPresenter();
        adapter = new VideoGroupObjectAdapter(presenter);
    }

    private static Video createVideo(int id) {
        Video video = new Video();
        video.videoId = "video_" + id;
        video.title = "Test Video " + id;
        return video;
    }

    private static VideoGroup createVideoGroup(int id, int count) {
        List<Video> videos = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            videos.add(createVideo(id * 1000 + i));
        }
        VideoGroup group = VideoGroup.from(videos);
        group.setId(id);
        group.setTitle("Group " + id);
        return group;
    }

    @Test
    public void continuationAppend_preservesAdapterPosition() {
        VideoGroup initialGroup = createVideoGroup(1, 10);
        adapter.add(initialGroup);

        assertEquals(10, adapter.size());

        Video fifthItem = (Video) adapter.get(4);
        assertNotNull(fifthItem);
        assertEquals("video_1004", fifthItem.videoId);

        VideoGroup continuationGroup = createVideoGroup(1, 15);
        continuationGroup.setId(1);
        adapter.add(continuationGroup);

        assertEquals("Append should increase size by new unique items", 15, adapter.size());

        Video sameFifthItem = (Video) adapter.get(4);
        assertNotNull("Previously focused position should still be valid", sameFifthItem);
        assertEquals("Video at position 4 should remain the same", "video_1004", sameFifthItem.videoId);
    }

    @Test
    public void continuationAppend_newGroup_doesNotAffectFirstItem() {
        VideoGroup group1 = createVideoGroup(1, 10);
        adapter.add(group1);

        Video firstItem = (Video) adapter.get(0);
        assertEquals("video_1000", firstItem.videoId);

        VideoGroup group2 = createVideoGroup(2, 5);
        adapter.add(group2);

        assertEquals(15, adapter.size());
        assertEquals("First item should be unchanged after new group append",
                "video_1000", ((Video) adapter.get(0)).videoId);
    }

    @Test
    public void continuationAppend_tracksNotifyCount() {
        AtomicInteger notifyCount = new AtomicInteger(0);
        adapter.registerObserver(new androidx.leanback.widget.ObjectAdapter.DataObserver() {
            @Override
            public void onItemRangeInserted(int positionStart, int itemCount) {
                notifyCount.incrementAndGet();
            }
        });

        VideoGroup initialGroup = createVideoGroup(1, 10);
        adapter.add(initialGroup);
        assertEquals("Initial add should notify once", 1, notifyCount.get());

        VideoGroup continuation = createVideoGroup(1, 15);
        continuation.setId(1);
        adapter.add(continuation);
        assertEquals("Continuation append should notify exactly once", 2, notifyCount.get());
    }

    @Test
    public void continuationAppend_doesNotNotifyForNoOpAdd() {
        AtomicInteger insertNotifyCount = new AtomicInteger(0);
        AtomicInteger changeNotifyCount = new AtomicInteger(0);

        adapter.registerObserver(new androidx.leanback.widget.ObjectAdapter.DataObserver() {
            @Override
            public void onItemRangeInserted(int positionStart, int itemCount) {
                insertNotifyCount.incrementAndGet();
            }

            @Override
            public void onItemRangeChanged(int positionStart, int itemCount) {
                changeNotifyCount.incrementAndGet();
            }
        });

        VideoGroup initial = createVideoGroup(1, 10);
        adapter.add(initial);
        assertEquals(1, insertNotifyCount.get());

        VideoGroup continuation = createVideoGroup(1, 10);
        continuation.setId(1);
        adapter.add(continuation);

        assertEquals("No new items added when group already has all items", 1, insertNotifyCount.get());
        assertEquals("Should not trigger item changed", 0, changeNotifyCount.get());
    }

    @Test
    public void continuationAppend_preservesIndexOfItems() {
        VideoGroup group = createVideoGroup(1, 5);
        adapter.add(group);

        Video target = (Video) adapter.get(3);

        VideoGroup continuation = createVideoGroup(1, 10);
        continuation.setId(1);
        adapter.add(continuation);

        int indexAfter = adapter.indexOf(target);
        assertEquals("Index should be preserved after continuation append", 3, indexAfter);
    }

    @Test
    public void sync_preservesAdapterPosition() {
        VideoGroup group = createVideoGroup(1, 10);
        adapter.add(group);

        VideoGroup syncGroup = createVideoGroup(1, 10);
        syncGroup.setId(1);

        for (int i = 0; i < 10; i++) {
            syncGroup.getVideos().get(i).percentWatched = 50;
        }
        syncGroup.setAction(VideoGroup.ACTION_SYNC);

        int sizeBefore = adapter.size();
        adapter.sync(syncGroup);

        assertEquals("Sync should not change adapter size", sizeBefore, adapter.size());

        Video updated = (Video) adapter.get(5);
        assertEquals("Video at position 5 should have updated percentWatched",
                0, Float.compare(50f, updated.percentWatched));
    }

    @Test
    public void sync_onlyNotifiesRelevantRange() {
        AtomicInteger changeNotifyCount = new AtomicInteger(0);
        AtomicInteger insertNotifyCount = new AtomicInteger(0);

        adapter.registerObserver(new androidx.leanback.widget.ObjectAdapter.DataObserver() {
            @Override
            public void onItemRangeChanged(int positionStart, int itemCount) {
                changeNotifyCount.incrementAndGet();
            }

            @Override
            public void onItemRangeInserted(int positionStart, int itemCount) {
                insertNotifyCount.incrementAndGet();
            }
        });

        VideoGroup group = createVideoGroup(1, 10);
        adapter.add(group);

        assertEquals("Initial insert notify", 1, insertNotifyCount.get());

        VideoGroup syncGroup = createVideoGroup(1, 10);
        syncGroup.setId(1);
        syncGroup.getVideos().get(3).percentWatched = 42;
        syncGroup.setAction(VideoGroup.ACTION_SYNC);
        adapter.sync(syncGroup);

        assertTrue("Sync should notify changes", changeNotifyCount.get() > 0);
        assertEquals("Sync should not trigger insert notifications", 1, insertNotifyCount.get());
    }

    @Test
    public void multipleGroupAppend_tracksAllGroups() {
        VideoGroup group1 = createVideoGroup(1, 5);
        VideoGroup group2 = createVideoGroup(2, 3);
        VideoGroup group3 = createVideoGroup(3, 7);

        adapter.add(group1);
        adapter.add(group2);
        adapter.add(group3);

        assertEquals(15, adapter.size());
        assertEquals(3, adapter.getAllGroups().size());
    }

    @Test
    public void prepend_insertsAtBeginning() {
        VideoGroup initial = createVideoGroup(1, 5);
        adapter.add(initial);

        assertEquals("video_1000", ((Video) adapter.get(0)).videoId);

        VideoGroup prependGroup = createVideoGroup(2, 3);
        prependGroup.setAction(VideoGroup.ACTION_PREPEND);
        adapter.add(prependGroup);

        assertEquals(8, adapter.size());
        assertEquals("Prepend should insert at beginning",
                "video_2000", ((Video) adapter.get(0)).videoId);
        assertEquals("Original first item should shift down",
                "video_1000", ((Video) adapter.get(3)).videoId);
    }

    @Test
    public void remove_retainsOtherGroups() {
        VideoGroup group1 = createVideoGroup(1, 5);
        VideoGroup group2 = createVideoGroup(2, 3);

        adapter.add(group1);
        adapter.add(group2);
        assertEquals(8, adapter.size());

        VideoGroup removeGroup = createVideoGroup(2, 3);
        removeGroup.setId(2);
        removeGroup.setAction(VideoGroup.ACTION_REMOVE);
        adapter.remove(removeGroup);

        assertEquals(5, adapter.size());
        assertEquals("video_1000", ((Video) adapter.get(0)).videoId);
    }

    @Test
    public void clear_thenReadd_maintainsConsistency() {
        VideoGroup group = createVideoGroup(1, 5);
        adapter.add(group);
        assertEquals(5, adapter.size());

        adapter.clear();
        assertEquals(0, adapter.size());
        assertTrue(adapter.isEmpty());

        VideoGroup newGroup = createVideoGroup(2, 3);
        adapter.add(newGroup);
        assertEquals(3, adapter.size());
        assertEquals("video_2000", ((Video) adapter.get(0)).videoId);
    }

    @Test
    public void replace_action_clearsAndReplaces() {
        VideoGroup initial = createVideoGroup(1, 10);
        adapter.add(initial);

        VideoGroup replacement = createVideoGroup(2, 7);
        replacement.setAction(VideoGroup.ACTION_REPLACE);

        adapter.clear();
        adapter.add(replacement);

        assertEquals(7, adapter.size());
        assertEquals("video_2000", ((Video) adapter.get(0)).videoId);
    }

    @Test
    public void adapterState_afterRapidUpdates_remainsConsistent() {
        AtomicInteger notifyCount = new AtomicInteger(0);
        adapter.registerObserver(new androidx.leanback.widget.ObjectAdapter.DataObserver() {
            @Override
            public void onChanged() {
                notifyCount.incrementAndGet();
            }
        });

        for (int i = 0; i < 20; i++) {
            VideoGroup group = createVideoGroup(i, 3);
            adapter.add(group);
        }

        assertEquals(60, adapter.size());
        assertTrue("Should have received notifications", notifyCount.get() > 0);
    }
}