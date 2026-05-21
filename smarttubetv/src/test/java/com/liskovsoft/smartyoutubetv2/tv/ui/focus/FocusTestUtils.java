package com.liskovsoft.smartyoutubetv2.tv.ui.focus;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.leanback.widget.ArrayObjectAdapter;
import androidx.leanback.widget.ListRow;
import androidx.leanback.widget.ListRowPresenter;
import androidx.leanback.widget.Presenter;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.interfaces.VideoGroupPresenter;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.adapter.VideoGroupObjectAdapter;
import com.liskovsoft.smartyoutubetv2.tv.presenter.ShortsCardPresenter;
import com.liskovsoft.smartyoutubetv2.tv.presenter.VideoCardPresenter;
import com.liskovsoft.smartyoutubetv2.tv.ui.browse.video.MultipleRowsFragment;

import org.robolectric.Robolectric;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

public final class FocusTestUtils {
    public static final int CONTAINER_ID = 0x1801;

    private FocusTestUtils() {
    }

    public static TestHostActivity startActivity() {
        ActivityController<TestHostActivity> controller = Robolectric.buildActivity(TestHostActivity.class);
        TestHostActivity activity = controller.setup().get();
        idleAndLayout(activity);
        return activity;
    }

    public static <T extends Fragment> T attachFragment(TestHostActivity activity, T fragment) {
        activity.getSupportFragmentManager()
                .beginTransaction()
                .replace(CONTAINER_ID, fragment, fragment.getClass().getSimpleName())
                .commitNow();
        idleAndLayout(activity);
        return fragment;
    }

    public static void detachFragment(TestHostActivity activity, Fragment fragment) {
        activity.getSupportFragmentManager()
                .beginTransaction()
                .remove(fragment)
                .commitNow();
        idleAndLayout(activity);
    }

    public static void idleAndLayout(Activity activity) {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        View decorView = activity.getWindow().getDecorView();
        int widthSpec = View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY);
        int heightSpec = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY);
        decorView.measure(widthSpec, heightSpec);
        decorView.layout(0, 0, 1920, 1080);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    public static List<VideoGroup> createGroups(int rowCount, int itemCount) {
        List<VideoGroup> groups = new ArrayList<>();
        for (int row = 0; row < rowCount; row++) {
            groups.add(createGroup(10_000 + row, "Row " + row, row * 100, itemCount));
        }
        return groups;
    }

    public static VideoGroup createGroup(int groupId, String title, int startIndex, int itemCount) {
        List<Video> videos = new ArrayList<>();
        for (int i = 0; i < itemCount; i++) {
            int index = startIndex + i;
            videos.add(createVideo("video-" + index, title + " Item " + index, "author-" + groupId));
        }
        VideoGroup group = VideoGroup.from(videos);
        group.setId(groupId);
        group.setTitle(title);
        return group;
    }

    public static VideoGroup createContinuation(VideoGroup baseGroup, int startIndex, int itemCount) {
        VideoGroup continuation = createGroup(baseGroup.getId(), baseGroup.getTitle(), startIndex, itemCount);
        continuation.setAction(VideoGroup.ACTION_APPEND);
        return continuation;
    }

    public static VideoGroup createSyncGroup(int groupId, Video baseVideo) {
        Video updated = Video.from(baseVideo);
        updated.percentWatched = Math.min(100, baseVideo.percentWatched + 25);
        updated.badge = "SYNC";
        VideoGroup syncGroup = VideoGroup.from(Collections.singletonList(updated));
        syncGroup.setId(groupId);
        syncGroup.setAction(VideoGroup.ACTION_SYNC);
        return syncGroup;
    }

    public static Video createVideo(String videoId, String title, String author) {
        Video video = Video.from(videoId);
        video.title = title;
        video.secondTitle = author;
        video.author = author;
        video.cardImageUrl = "https://example.com/" + videoId + ".jpg";
        video.bgImageUrl = video.cardImageUrl;
        return video;
    }

    public static VideoGroupObjectAdapter getRowAdapter(MultipleRowsFragment fragment, int rowIndex) {
        return (VideoGroupObjectAdapter) ((ListRow) ((ArrayObjectAdapter) fragment.getAdapter()).get(rowIndex)).getAdapter();
    }

    public static ListRowPresenter.ViewHolder getRowViewHolder(MultipleRowsFragment fragment, int rowIndex) {
        return (ListRowPresenter.ViewHolder) fragment.findRowViewHolderByPosition(rowIndex);
    }

    public static View getSelectedItemView(MultipleRowsFragment fragment, int rowIndex) {
        ListRowPresenter.ViewHolder rowViewHolder = getRowViewHolder(fragment, rowIndex);
        if (rowViewHolder == null || rowViewHolder.getSelectedItemViewHolder() == null) {
            return null;
        }
        return rowViewHolder.getSelectedItemViewHolder().view;
    }

    public static int getSelectedItemPosition(MultipleRowsFragment fragment, int rowIndex) {
        ListRowPresenter.ViewHolder rowViewHolder = getRowViewHolder(fragment, rowIndex);
        return rowViewHolder != null ? rowViewHolder.getGridView().getSelectedPosition() : -1;
    }

    public static View focusVideo(TestHostActivity activity, MultipleRowsFragment fragment, int rowIndex, int itemIndex) {
        Video target = (Video) getRowAdapter(fragment, rowIndex).get(itemIndex);
        fragment.setPosition(rowIndex);
        fragment.selectItem(target);
        idleAndLayout(activity);
        View selectedView = getSelectedItemView(fragment, rowIndex);
        if (selectedView != null) {
            selectedView.requestFocus();
        }
        idleAndLayout(activity);
        return selectedView;
    }

    public static View moveFocus(TestHostActivity activity, View currentFocus, int direction) {
        if (currentFocus == null) {
            return null;
        }
        View nextFocus = currentFocus.focusSearch(direction);
        if (nextFocus != null) {
            nextFocus.requestFocus();
            idleAndLayout(activity);
        }
        return nextFocus;
    }

    public static FocusSnapshot snapshot(MultipleRowsFragment fragment, int rowIndex) {
        ListRowPresenter.ViewHolder rowViewHolder = getRowViewHolder(fragment, rowIndex);
        Video selectedVideo = rowViewHolder != null && rowViewHolder.getSelectedItem() instanceof Video ?
                (Video) rowViewHolder.getSelectedItem() : null;
        return new FocusSnapshot(fragment.getSelectedPosition(), getSelectedItemPosition(fragment, rowIndex), selectedVideo);
    }

    public static final class FocusSnapshot {
        public final int selectedRow;
        public final int selectedItemPosition;
        public final Video selectedVideo;

        public FocusSnapshot(int selectedRow, int selectedItemPosition, Video selectedVideo) {
            this.selectedRow = selectedRow;
            this.selectedItemPosition = selectedItemPosition;
            this.selectedVideo = selectedVideo;
        }
    }

    public static final class CountingDataObserver extends androidx.leanback.widget.ObjectAdapter.DataObserver {
        public int insertedCalls;
        public int insertedItems;
        public int changedCalls;
        public int changedItems;

        @Override
        public void onItemRangeInserted(int positionStart, int itemCount) {
            insertedCalls++;
            insertedItems += itemCount;
        }

        @Override
        public void onItemRangeChanged(int positionStart, int itemCount) {
            changedCalls++;
            changedItems += itemCount;
        }
    }

    public static final class TrackingRowsFragment extends MultipleRowsFragment {
        private final TrackingVideoCardPresenter mVideoPresenter = new TrackingVideoCardPresenter();
        private final TrackingShortsCardPresenter mShortsPresenter = new TrackingShortsCardPresenter();
        private final VideoGroupPresenter mPresenter = new NoOpVideoGroupPresenter();

        @Override
        protected VideoGroupPresenter getMainPresenter() {
            return mPresenter;
        }

        @Override
        protected ListRowPresenter createRowPresenter() {
            return new ListRowPresenter();
        }

        @Override
        protected VideoCardPresenter createVideoCardPresenter() {
            return mVideoPresenter;
        }

        @Override
        protected ShortsCardPresenter createShortsCardPresenter() {
            return mShortsPresenter;
        }

        @Override
        protected com.liskovsoft.smartyoutubetv2.tv.ui.common.UriBackgroundManager createBackgroundManager() {
            return null;
        }

        public TrackingVideoCardPresenter getTrackingPresenter() {
            return mVideoPresenter;
        }
    }

    public static class TrackingVideoCardPresenter extends VideoCardPresenter {
        private final AtomicInteger mFocusSearchCount = new AtomicInteger();
        private final AtomicInteger mLayoutCount = new AtomicInteger();
        private final AtomicInteger mSelectionChanges = new AtomicInteger();
        private final Map<String, Integer> mBindCountByVideoId = new HashMap<>();

        @Override
        public Presenter.ViewHolder onCreateViewHolder(ViewGroup parent) {
            TrackingCardView view = new TrackingCardView(parent.getContext(), mFocusSearchCount, mLayoutCount, mSelectionChanges);
            return new Presenter.ViewHolder(view);
        }

        @Override
        public void onBindViewHolder(Presenter.ViewHolder viewHolder, Object item) {
            TrackingCardView view = (TrackingCardView) viewHolder.view;
            Video video = (Video) item;
            view.bind(video);
            String key = video.videoId != null ? video.videoId : String.valueOf(video.hashCode());
            mBindCountByVideoId.put(key, getBindCount(video) + 1);
        }

        @Override
        public void onUnbindViewHolder(Presenter.ViewHolder viewHolder) {
        }

        public int getBindCount(Video video) {
            String key = video.videoId != null ? video.videoId : String.valueOf(video.hashCode());
            return mBindCountByVideoId.containsKey(key) ? mBindCountByVideoId.get(key) : 0;
        }

        public int getFocusSearchCount() {
            return mFocusSearchCount.get();
        }

        public int getLayoutCount() {
            return mLayoutCount.get();
        }

        public int getSelectionChanges() {
            return mSelectionChanges.get();
        }
    }

    public static final class TrackingShortsCardPresenter extends ShortsCardPresenter {
        @Override
        public Presenter.ViewHolder onCreateViewHolder(ViewGroup parent) {
            return new TrackingVideoCardPresenter().onCreateViewHolder(parent);
        }

        @Override
        public void onBindViewHolder(Presenter.ViewHolder viewHolder, Object item) {
            ((TrackingCardView) viewHolder.view).bind((Video) item);
        }

        @Override
        public void onUnbindViewHolder(Presenter.ViewHolder viewHolder) {
        }
    }

    public static final class TrackingCardView extends FrameLayout {
        private final TextView mTitleView;
        private final AtomicInteger mFocusSearchCount;
        private final AtomicInteger mLayoutCount;
        private final AtomicInteger mSelectionChanges;
        private String mVideoId;

        public TrackingCardView(Context context, AtomicInteger focusSearchCount, AtomicInteger layoutCount, AtomicInteger selectionChanges) {
            super(context);
            mFocusSearchCount = focusSearchCount;
            mLayoutCount = layoutCount;
            mSelectionChanges = selectionChanges;
            setFocusable(true);
            setFocusableInTouchMode(true);
            setId(View.generateViewId());
            setLayoutParams(new ViewGroup.LayoutParams(
                    context.getResources().getDimensionPixelSize(R.dimen.card_width),
                    context.getResources().getDimensionPixelSize(R.dimen.card_height)));
            mTitleView = new TextView(context);
            mTitleView.setFocusable(false);
            addView(mTitleView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        }

        public void bind(Video video) {
            mVideoId = video.videoId;
            mTitleView.setText(video.title);
            setTag(video.videoId);
        }

        @Override
        public View focusSearch(int direction) {
            mFocusSearchCount.incrementAndGet();
            return super.focusSearch(direction);
        }

        @Override
        protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            mLayoutCount.incrementAndGet();
            super.onLayout(changed, left, top, right, bottom);
        }

        @Override
        public void setSelected(boolean selected) {
            if (isSelected() != selected) {
                mSelectionChanges.incrementAndGet();
            }
            super.setSelected(selected);
        }

        @NonNull
        @Override
        public String toString() {
            return "TrackingCardView{" + mVideoId + '}';
        }
    }

    public static final class NoOpVideoGroupPresenter implements VideoGroupPresenter {
        @Override
        public void onVideoItemSelected(Video item) {
        }

        @Override
        public void onVideoItemClicked(Video item) {
        }

        @Override
        public void onVideoItemLongClicked(Video item) {
        }

        @Override
        public void onScrollEnd(Video item) {
        }

        @Override
        public boolean hasPendingActions() {
            return false;
        }
    }

    public static class TestHostActivity extends FragmentActivity {
        @Override
        protected void onCreate(Bundle savedInstanceState) {
            setTheme(androidx.leanback.R.style.Theme_Leanback_Browse);
            super.onCreate(savedInstanceState);
            FrameLayout container = new FrameLayout(this);
            container.setId(CONTAINER_ID);
            container.setLayoutParams(new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT));
            setContentView(container);
        }
    }
}
