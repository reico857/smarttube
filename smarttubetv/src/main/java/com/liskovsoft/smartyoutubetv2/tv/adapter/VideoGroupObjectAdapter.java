package com.liskovsoft.smartyoutubetv2.tv.adapter;

import androidx.leanback.widget.ObjectAdapter;
import androidx.leanback.widget.Presenter;
import androidx.leanback.widget.PresenterSelector;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.misc.WeakHashSet;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;

import java.util.ArrayList;
import java.util.List;

public class VideoGroupObjectAdapter extends ObjectAdapter {
    private static final String TAG = "VideoGroupObjectAdapter";
    private static final WeakHashSet<VideoGroupObjectAdapter> sAdapterRegistry = new WeakHashSet<>();
    private final List<Video> mVideoItems = new ArrayList<>();
    private final List<VideoGroup> mVideoGroups = new ArrayList<>();
    private static final int TYPE_ADD = 0;
    private static final int TYPE_REMOVE = 1;
    private static final int TYPE_SYNC = 2;
    
    // 性能监控
    private long mLastBindTime = 0;
    private int mBindCount = 0;
    private int mNotifyCount = 0;

    public VideoGroupObjectAdapter(VideoGroup videoGroup, Presenter presenter) {
        super(presenter);

        initData(videoGroup);
        Log.d(TAG, "VideoGroupObjectAdapter created");
    }

    public VideoGroupObjectAdapter(VideoGroup videoGroup, PresenterSelector presenter) {
        super(presenter);

        initData(videoGroup);
        Log.d(TAG, "VideoGroupObjectAdapter created with PresenterSelector");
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

        long startTime = System.currentTimeMillis();

        if (group.getAction() == VideoGroup.ACTION_PREPEND) {
            prepend(group); // add at the begin of the existing group
        } else {
            append(group); // add at the end of the the existing group
        }

        Log.d(TAG, "add VideoGroup took: " + (System.currentTimeMillis() - startTime) + "ms, size: " + mVideoItems.size());
        
        // 优化：只在真正需要时才通知其他适配器
        if (group.shouldNotifyOtherAdapters()) {
            notifyOtherAdapters(group, TYPE_ADD);
        }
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

        // Fix double item blinking by specifying exact range
        notifyItemRangeInserted(0, mVideoItems.size() - begin);
        mNotifyCount++;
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

        // Fix double item blinking by specifying exact range
        notifyItemRangeInserted(begin, mVideoItems.size() - begin);
        mNotifyCount++;
    }

    /**
     * Compare by reference. Because there may be multiple same videos.
     */
    public int indexOf(Video item) {
        // Compare by reference. Because there may be multiple same videos.
        int index = -1;

        for (Video video : mVideoItems) {
            index++;
            if (video == item) {
                return index;
            }
        }

        return -1;
    }

    /**
     * Regular compare. Use with caution!<br/>
     * UI may consists of multiple rows with same video or even multiple videos in the same row.
     */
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

    /**
     * Clear takes some time. Do not call it immediately before the add or you'll get an exception!
     * IndexOutOfBoundsException: Invalid item position... GridLayoutManager.getViewForPosition
     */
    public void clear() {
        int itemCount = mVideoItems.size();
        if (itemCount == 0) {
            return;
        }
        
        long startTime = System.currentTimeMillis();
        mVideoItems.clear();
        mVideoGroups.clear();
        
        // NOTE: Crashes RecycleView IndexOutOfBoundsException when doing add immediately after clear
        notifyItemRangeRemoved(0, itemCount);
        mNotifyCount++;
        
        Log.d(TAG, "clear took: " + (System.currentTimeMillis() - startTime) + "ms, items: " + itemCount);
    }

    public void remove(VideoGroup group) {
        long startTime = System.currentTimeMillis();
        int removedCount = 0;
        
        for (Video video : group.getVideos()) {
            while (true) { // remove all occurrences of the same element (if present)
                int index = mVideoItems.indexOf(video);
                if (index != -1) {
                    mVideoItems.remove(index);
                    notifyItemRangeRemoved(index, 1);
                    removedCount++;
                    mNotifyCount++;
                    removeFromGroup(video);
                } else {
                    break;
                }
            }
        }

        Log.d(TAG, "remove took: " + (System.currentTimeMillis() - startTime) + "ms, removed: " + removedCount);
        
        if (group.shouldNotifyOtherAdapters()) {
            notifyOtherAdapters(group, TYPE_REMOVE);
        }
    }

    public void removeAuthor(VideoGroup group) {
        String author = group.getVideos().get(0).getAuthor(); // assume same author
        List<Video> result = Helpers.filter(mVideoItems, video -> Helpers.equals(author, video.getAuthor()));
        if (result != null) {
            remove(VideoGroup.from(result));
        }
    }

    public void sync(VideoGroup group) {
        long startTime = System.currentTimeMillis();
        int syncCount = 0;
        
        for (Video video : group.getVideos()) {
            // Search for multiple occurrences (e.g. History section)
            for (int i = 0; i < mVideoItems.size(); i++) {
                Video origin = mVideoItems.get(i);
                if (origin.equals(video)) {
                    origin.sync(video);
                    notifyItemRangeChanged(i, 1);
                    syncCount++;
                    mNotifyCount++;
                }
            }
        }

        Log.d(TAG, "sync took: " + (System.currentTimeMillis() - startTime) + "ms, synced: " + syncCount);
        
        if (group.shouldNotifyOtherAdapters()) {
            notifyOtherAdapters(group, TYPE_SYNC);
        }
    }

    public boolean isEmpty() {
        return size() == 0;
    }

    private void removeFromGroup(Video video) {
        if (video != null && video.getGroup() != null) {
            video.getGroup().remove(video);
        }
    }

    private void notifyOtherAdapters(VideoGroup group, int type) {
        long startTime = System.currentTimeMillis();
        int notifiedCount = 0;
        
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
                        adapter.sync(group);
                        break;
                }
                notifiedCount++;
                sAdapterRegistry.stopForEach();
            }
        });
        
        if (notifiedCount > 0) {
            Log.d(TAG, "notifyOtherAdapters took: " + (System.currentTimeMillis() - startTime) + "ms, notified: " + notifiedCount);
        }
    }
    
    public void logStats() {
        Log.d(TAG, "Stats - notifyCount: " + mNotifyCount + ", itemCount: " + mVideoItems.size() + ", groupCount: " + mVideoGroups.size());
    }
}
