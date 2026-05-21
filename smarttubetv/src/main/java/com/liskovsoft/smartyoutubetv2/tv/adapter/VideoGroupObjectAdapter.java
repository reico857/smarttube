package com.liskovsoft.smartyoutubetv2.tv.adapter;

import androidx.leanback.widget.ObjectAdapter;
import androidx.leanback.widget.Presenter;
import androidx.leanback.widget.PresenterSelector;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.misc.WeakHashSet;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.tv.presenter.VideoCardPresenter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public class VideoGroupObjectAdapter extends ObjectAdapter {
    private static final String TAG = VideoGroupObjectAdapter.class.getSimpleName();
    private static final WeakHashSet<VideoGroupObjectAdapter> sAdapterRegistry = new WeakHashSet<>();
    private static final int MAX_ITEMS = 500;
    private static final int TRIM_TARGET = 400;
    private final List<Video> mVideoItems = new ArrayList<>();
    private final List<VideoGroup> mVideoGroups = new CopyOnWriteArrayList<>();
    private static final int TYPE_ADD = 0;
    private static final int TYPE_REMOVE = 1;
    private static final int TYPE_SYNC = 2;
    private int mSyncCount;
    private int mAddCount;
    private long mLastAddTimeMs;

    public VideoGroupObjectAdapter(VideoGroup videoGroup, Presenter presenter) {
        super(presenter);

        initData(videoGroup);
    }

    public VideoGroupObjectAdapter(VideoGroup videoGroup, PresenterSelector presenter) {
        super(presenter);

        initData(videoGroup);
    }

    public VideoGroupObjectAdapter(Presenter presenter) {
        this(null, presenter);
    }

    public VideoGroupObjectAdapter(PresenterSelector presenter) {
        this(null, presenter);
    }

    private void initData(VideoGroup videoGroup) {
        sAdapterRegistry.add(this);

        if (videoGroup != null) {
            add(videoGroup);
        }
    }

    @Override
    public int size() {
        return mVideoItems.size();
    }

    @Override
    public Object get(int index) {
        if (index < 0 || index >= mVideoItems.size()) {
            return null;
        }

        return mVideoItems.get(index);
    }

    public List<Video> getAll() {
        return mVideoItems;
    }

    public List<VideoGroup> getAllGroups() {
        return mVideoGroups;
    }

    public void add(VideoGroup group) {
        if (group == null || group.getVideos() == null) {
            return;
        }

        mAddCount++;
        long now = System.currentTimeMillis();
        if (mAddCount % 50 == 0) {
            Log.d(TAG, "Add count: %d, sync count: %d, items: %d, groups: %d, time since last add: %dms",
                    mAddCount, mSyncCount, mVideoItems.size(), mVideoGroups.size(), now - mLastAddTimeMs);
            ViewUtil.logMemoryStats();
        }
        mLastAddTimeMs = now;

        if (group.getAction() == VideoGroup.ACTION_PREPEND) {
            prepend(group);
        } else {
            append(group);
        }

        trimIfNeeded();

        notifyOtherAdapters(group, TYPE_ADD);
    }

    public void add(List<Video> videos) {
        if (videos == null || videos.isEmpty()) {
            return;
        }

        add(VideoGroup.from(videos));
    }

    private void prepend(VideoGroup group) {
        int begin = mVideoItems.size();

        if (mVideoGroups.contains(group)) {
            mVideoItems.addAll(0, group.getVideos().subList(begin, group.getVideos().size()));
        } else {
            mVideoItems.addAll(0, group.getVideos());
            mVideoGroups.add(0, group);
        }

        notifyItemRangeInserted(0, mVideoItems.size() - begin);
    }

    private void append(VideoGroup group) {
        int begin = mVideoItems.size();

        if (mVideoGroups.contains(group)) {
            int end = group.getVideos().size();
            if (begin > end) {
                mVideoItems.addAll(group.getVideos());
            } else {
                mVideoItems.addAll(group.getVideos().subList(begin, end));
            }
        } else {
            mVideoItems.addAll(group.getVideos());
            mVideoGroups.add(group);
        }

        notifyItemRangeInserted(begin, mVideoItems.size() - begin);
    }

    public int indexOf(Video item) {
        int index = -1;

        for (Video video : mVideoItems) {
            index++;
            if (video == item) {
                return index;
            }
        }

        return -1;
    }

    public int indexOfAlt(Video item) {
        int index = -1;

        for (Video video : mVideoItems) {
            index++;
            if (video.equals(item)) {
                return index;
            }
        }

        return -1;
    }

    public void clear() {
        int itemCount = mVideoItems.size();
        mVideoItems.clear();
        mVideoGroups.clear();
        if (itemCount != 0) {
            notifyItemRangeRemoved(0, itemCount);
        }
    }

    public void remove(VideoGroup group) {
        for (Video video : group.getVideos()) {
            while (true) {
                int index = mVideoItems.indexOf(video);
                if (index != -1) {
                    mVideoItems.remove(video);
                    notifyItemRangeRemoved(index, 1);
                    removeFromGroup(video);
                } else {
                    break;
                }
            }
        }

        notifyOtherAdapters(group, TYPE_REMOVE);
    }

    public void removeAuthor(VideoGroup group) {
        String author = group.getVideos().get(0).getAuthor();
        List<Video> result = Helpers.filter(mVideoItems, video -> Helpers.equals(author, video.getAuthor()));
        if (result != null) {
            remove(VideoGroup.from(result));
        }
    }

    public void sync(VideoGroup group) {
        mSyncCount++;

        for (Video video : group.getVideos()) {
            for (int i = 0; i < mVideoItems.size(); i++) {
                Video origin = mVideoItems.get(i);
                if (origin.equals(video)) {
                    boolean changed = origin.sync(video);
                    if (changed) {
                        notifyItemRangeChanged(i, 1, VideoCardPresenter.PAYLOAD_SYNC);
                    }
                }
            }
        }

        notifyOtherAdapters(group, TYPE_SYNC);
    }

    public boolean isEmpty() {
        return size() == 0;
    }

    private void removeFromGroup(Video video) {
        if (video != null && video.getGroup() != null) {
            video.getGroup().remove(video);
        }
    }

    private void trimIfNeeded() {
        if (mVideoItems.size() <= MAX_ITEMS) {
            return;
        }

        int trimCount = mVideoItems.size() - TRIM_TARGET;
        if (trimCount <= 0) {
            return;
        }

        Log.d(TAG, "Trimming adapter from %d to %d items", mVideoItems.size(), TRIM_TARGET);

        for (int i = 0; i < trimCount && !mVideoItems.isEmpty(); i++) {
            mVideoItems.remove(0);
        }

        while (!mVideoGroups.isEmpty()) {
            VideoGroup firstGroup = mVideoGroups.get(0);
            int groupSize = firstGroup.getVideos() != null ? firstGroup.getVideos().size() : 0;
            if (trimCount >= groupSize) {
                mVideoGroups.remove(0);
                trimCount -= groupSize;
            } else {
                break;
            }
            if (trimCount <= 0) {
                break;
            }
        }

        notifyItemRangeRemoved(0, trimCount);
    }

    private void notifyOtherAdapters(VideoGroup group, int type) {
        sAdapterRegistry.forEach(adapter -> {
            if (adapter == this || adapter.isEmpty()) {
                return;
            }

            List<VideoGroup> groups = adapter.getAllGroups();

            if (groups.isEmpty()) {
                return;
            }

            VideoGroup lastGroup = groups.get(groups.size() - 1);
            boolean adapterFound = lastGroup.getId() == group.getId();

            if (adapterFound) {
                switch (type) {
                    case TYPE_ADD:
                        adapter.add(group);
                        break;
                    case TYPE_REMOVE:
                        adapter.remove(group);
                        break;
                    case TYPE_SYNC:
                        adapter.syncInternal(group);
                        break;
                }
                sAdapterRegistry.stopForEach();
            }
        });
    }

    private void syncInternal(VideoGroup group) {
        for (Video video : group.getVideos()) {
            for (int i = 0; i < mVideoItems.size(); i++) {
                Video origin = mVideoItems.get(i);
                if (origin.equals(video)) {
                    boolean changed = origin.sync(video);
                    if (changed) {
                        notifyItemRangeChanged(i, 1, VideoCardPresenter.PAYLOAD_SYNC);
                    }
                }
            }
        }
    }
}
