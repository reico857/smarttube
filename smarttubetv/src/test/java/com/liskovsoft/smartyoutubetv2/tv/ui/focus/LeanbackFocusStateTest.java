package com.liskovsoft.smartyoutubetv2.tv.ui.focus;

import android.app.Application;
import android.view.View;

import androidx.leanback.widget.ListRowPresenter;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.tv.adapter.VideoGroupObjectAdapter;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class LeanbackFocusStateTest {
    @Test
    public void continuationAppend_keepsFocusedCardAndVerticalPosition() {
        FocusTestUtils.TestHostActivity activity = FocusTestUtils.startActivity();
        FocusTestUtils.TrackingRowsFragment fragment = FocusTestUtils.attachFragment(activity, new FocusTestUtils.TrackingRowsFragment());
        List<VideoGroup> groups = FocusTestUtils.createGroups(6, 8);

        for (VideoGroup group : groups) {
            fragment.update(group);
        }
        FocusTestUtils.idleAndLayout(activity);

        View focusBefore = FocusTestUtils.focusVideo(activity, fragment, 4, 3);
        assertNotNull(focusBefore);

        ListRowPresenter.ViewHolder rowViewHolder = FocusTestUtils.getRowViewHolder(fragment, 4);
        int itemLeftBefore = FocusTestUtils.getSelectedItemView(fragment, 4).getLeft();
        int rowTopBefore = rowViewHolder.view.getTop();

        VideoGroupObjectAdapter rowAdapter = FocusTestUtils.getRowAdapter(fragment, 4);
        FocusTestUtils.CountingDataObserver observer = new FocusTestUtils.CountingDataObserver();
        rowAdapter.registerObserver(observer);

        fragment.update(FocusTestUtils.createContinuation(groups.get(4), 800, 4));
        FocusTestUtils.idleAndLayout(activity);

        assertSame(focusBefore, activity.getWindow().getDecorView().findFocus());
        assertEquals(4, fragment.getSelectedPosition());
        assertEquals(3, FocusTestUtils.getSelectedItemPosition(fragment, 4));
        assertEquals(itemLeftBefore, FocusTestUtils.getSelectedItemView(fragment, 4).getLeft());
        assertEquals(rowTopBefore, FocusTestUtils.getRowViewHolder(fragment, 4).view.getTop());
        assertEquals(1, observer.insertedCalls);
        assertEquals(4, observer.insertedItems);
    }

    @Test
    public void partialRefresh_syncDoesNotChangeFocusOwnerOrSelectionState() {
        FocusTestUtils.TestHostActivity activity = FocusTestUtils.startActivity();
        FocusTestUtils.TrackingRowsFragment fragment = FocusTestUtils.attachFragment(activity, new FocusTestUtils.TrackingRowsFragment());
        VideoGroup group = FocusTestUtils.createGroup(2001, "Subscriptions", 0, 8);

        fragment.update(group);
        FocusTestUtils.idleAndLayout(activity);

        View focusBefore = FocusTestUtils.focusVideo(activity, fragment, 0, 2);
        assertNotNull(focusBefore);

        Video focusedVideo = (Video) FocusTestUtils.getRowAdapter(fragment, 0).get(2);
        FocusTestUtils.TrackingVideoCardPresenter presenter = fragment.getTrackingPresenter();
        int bindBefore = presenter.getBindCount(focusedVideo);
        int layoutBefore = presenter.getLayoutCount();
        int selectionBefore = presenter.getSelectionChanges();

        VideoGroupObjectAdapter rowAdapter = FocusTestUtils.getRowAdapter(fragment, 0);
        FocusTestUtils.CountingDataObserver observer = new FocusTestUtils.CountingDataObserver();
        rowAdapter.registerObserver(observer);

        fragment.update(FocusTestUtils.createSyncGroup(group.getId(), focusedVideo));
        FocusTestUtils.idleAndLayout(activity);

        assertSame(focusBefore, activity.getWindow().getDecorView().findFocus());
        assertEquals(0, fragment.getSelectedPosition());
        assertEquals(2, FocusTestUtils.getSelectedItemPosition(fragment, 0));
        assertEquals(bindBefore + 1, presenter.getBindCount(focusedVideo));
        assertTrue(presenter.getLayoutCount() - layoutBefore <= 1);
        assertEquals(selectionBefore, presenter.getSelectionChanges());
        assertEquals(1, observer.changedCalls);
        assertEquals(1, observer.changedItems);
    }

    @Test
    public void homeReturn_restoresFocusedVideoAndContinuationData() {
        FocusTestUtils.TestHostActivity activity = FocusTestUtils.startActivity();
        FocusTestUtils.TrackingRowsFragment firstFragment = FocusTestUtils.attachFragment(activity, new FocusTestUtils.TrackingRowsFragment());
        List<VideoGroup> groups = FocusTestUtils.createGroups(3, 6);
        VideoGroup continuation = FocusTestUtils.createContinuation(groups.get(1), 600, 5);

        for (VideoGroup group : groups) {
            firstFragment.update(group);
        }
        firstFragment.update(continuation);
        FocusTestUtils.idleAndLayout(activity);

        View firstFocus = FocusTestUtils.focusVideo(activity, firstFragment, 1, 4);
        assertNotNull(firstFocus);

        FocusTestUtils.FocusSnapshot snapshot = FocusTestUtils.snapshot(firstFragment, 1);
        int sizeBefore = FocusTestUtils.getRowAdapter(firstFragment, 1).size();

        FocusTestUtils.detachFragment(activity, firstFragment);

        FocusTestUtils.TrackingRowsFragment restoredFragment = FocusTestUtils.attachFragment(activity, new FocusTestUtils.TrackingRowsFragment());
        restoredFragment.setPosition(snapshot.selectedRow);
        restoredFragment.selectItem(snapshot.selectedVideo);

        for (VideoGroup group : groups) {
            restoredFragment.update(group);
        }
        restoredFragment.update(continuation);
        FocusTestUtils.idleAndLayout(activity);

        View restoredFocus = FocusTestUtils.getSelectedItemView(restoredFragment, snapshot.selectedRow);
        if (restoredFocus != null) {
            restoredFocus.requestFocus();
        }
        FocusTestUtils.idleAndLayout(activity);

        assertEquals(snapshot.selectedRow, restoredFragment.getSelectedPosition());
        assertEquals(snapshot.selectedItemPosition, FocusTestUtils.getSelectedItemPosition(restoredFragment, snapshot.selectedRow));
        assertEquals(sizeBefore, FocusTestUtils.getRowAdapter(restoredFragment, snapshot.selectedRow).size());
        assertSame(restoredFocus, activity.getWindow().getDecorView().findFocus());
    }

    @Test
    public void rapidFakeFocusNavigation_keepsFocusAndAvoidsExcessiveRelayout() {
        FocusTestUtils.TestHostActivity activity = FocusTestUtils.startActivity();
        FocusTestUtils.TrackingRowsFragment fragment = FocusTestUtils.attachFragment(activity, new FocusTestUtils.TrackingRowsFragment());
        VideoGroup group = FocusTestUtils.createGroup(3001, "Home", 0, 18);

        fragment.update(group);
        FocusTestUtils.idleAndLayout(activity);

        View currentFocus = FocusTestUtils.focusVideo(activity, fragment, 0, 1);
        assertNotNull(currentFocus);

        FocusTestUtils.TrackingVideoCardPresenter presenter = fragment.getTrackingPresenter();
        int layoutBefore = presenter.getLayoutCount();
        int focusSearchBefore = presenter.getFocusSearchCount();

        for (int i = 0; i < 10; i++) {
            currentFocus = FocusTestUtils.moveFocus(activity, currentFocus, View.FOCUS_RIGHT);
            assertNotNull(currentFocus);
        }

        assertNotNull(activity.getWindow().getDecorView().findFocus());
        assertSame(currentFocus, activity.getWindow().getDecorView().findFocus());
        assertTrue(presenter.getFocusSearchCount() - focusSearchBefore >= 10);
        assertTrue(presenter.getLayoutCount() - layoutBefore < 80);
        assertEquals(0, fragment.getSelectedPosition());
        assertTrue(FocusTestUtils.getSelectedItemPosition(fragment, 0) >= 11);
    }
}
