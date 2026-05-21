package com.liskovsoft.smartyoutubetv2.common.auth.test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public class FakeFeedService {
    private final FakeApiService apiService;
    private final FakeSignInService signInService;
    private final AtomicBoolean feedLoaded = new AtomicBoolean(false);
    private final AtomicInteger feedLoadCount = new AtomicInteger(0);
    private final List<String> loadedFeeds = new ArrayList<>();

    public interface FeedLoadListener {
        void onFeedLoaded(List<String> items);
        void onFeedError(String error);
    }

    public FakeFeedService(FakeApiService apiService, FakeSignInService signInService) {
        this.apiService = apiService;
        this.signInService = signInService;
    }

    public void loadFeed(FeedLoadListener listener) {
        feedLoadCount.incrementAndGet();
        
        FakeApiService.ApiResponse response = apiService.makeApiRequest("/feed");
        
        if (response.success) {
            List<String> items = new ArrayList<>();
            items.add("Video 1");
            items.add("Video 2");
            items.add("Video 3");
            feedLoaded.set(true);
            loadedFeeds.add("feed_" + feedLoadCount.get());
            listener.onFeedLoaded(items);
        } else {
            feedLoaded.set(false);
            listener.onFeedError(response.data);
        }
    }

    public void loadFeedAsync(FeedLoadListener listener) {
        new Thread(() -> loadFeed(listener)).start();
    }

    public boolean isFeedLoaded() {
        return feedLoaded.get();
    }

    public int getFeedLoadCount() {
        return feedLoadCount.get();
    }

    public List<String> getLoadedFeeds() {
        return new ArrayList<>(loadedFeeds);
    }

    public void reset() {
        feedLoaded.set(false);
        feedLoadCount.set(0);
        loadedFeeds.clear();
    }
}
