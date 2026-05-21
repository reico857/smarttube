package com.liskovsoft.smartyoutubetv2.common.app.models.playback;

import android.app.Activity;
import android.content.Context;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;

import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.List;

public class PlayerTestUtils {

    public static Video createTestVideo(String videoId) {
        return Video.from(videoId);
    }

    public static Video createTestVideo(String videoId, long pendingPosMs) {
        Video video = Video.from(videoId);
        video.pendingPosMs = pendingPosMs;
        return video;
    }

    public static List<SponsorSegmentMock> createTestSponsorSegments() {
        List<SponsorSegmentMock> segments = new ArrayList<>();
        segments.add(new SponsorSegmentMock("sponsor", 10_000, 30_000));
        segments.add(new SponsorSegmentMock("sponsor", 60_000, 90_000));
        segments.add(new SponsorSegmentMock("sponsor", 150_000, 180_000));
        return segments;
    }

    public static class SponsorSegmentMock {
        private final String category;
        private final long startMs;
        private final long endMs;

        public SponsorSegmentMock(String category, long startMs, long endMs) {
            this.category = category;
            this.startMs = startMs;
            this.endMs = endMs;
        }

        public String getCategory() {
            return category;
        }

        public long getStartMs() {
            return startMs;
        }

        public long getEndMs() {
            return endMs;
        }
    }

    public static class SponsorSegmentAdapter implements com.liskovsoft.mediaserviceinterfaces.data.SponsorSegment {
        private final SponsorSegmentMock mock;

        public SponsorSegmentAdapter(SponsorSegmentMock mock) {
            this.mock = mock;
        }

        @Override
        public String getCategory() {
            return mock.getCategory();
        }

        @Override
        public long getStartMs() {
            return mock.getStartMs();
        }

        @Override
        public long getEndMs() {
            return mock.getEndMs();
        }
    }

    public static Context mockContext() {
        return Mockito.mock(Context.class);
    }

    public static Activity mockActivity() {
        return Mockito.mock(Activity.class);
    }

    public static PlaybackView mockPlaybackView() {
        return Mockito.mock(PlaybackView.class);
    }

    public static PlaybackPresenter mockPlaybackPresenter() {
        return Mockito.mock(PlaybackPresenter.class);
    }

    public static List<String> createEventLog() {
        return new ArrayList<>();
    }

    public static class PlaybackStateTracker {
        private final List<String> states = new ArrayList<>();
        private String currentState = "IDLE";

        public void transitionTo(String newState) {
            states.add(currentState + " -> " + newState);
            currentState = newState;
        }

        public String getCurrentState() {
            return currentState;
        }

        public List<String> getTransitions() {
            return states;
        }

        public boolean hasTransition(String from, String to) {
            String transition = from + " -> " + to;
            return states.contains(transition);
        }
    }

    public static class PlayerInstanceTracker {
        private int instanceCount = 0;
        private int releaseCount = 0;
        private int surfaceAttachCount = 0;

        public int getInstanceCount() {
            return instanceCount;
        }

        public int getReleaseCount() {
            return releaseCount;
        }

        public int getSurfaceAttachCount() {
            return surfaceAttachCount;
        }

        public void onPlayerCreated() {
            instanceCount++;
        }

        public void onPlayerReleased() {
            releaseCount++;
        }

        public void onSurfaceAttached() {
            surfaceAttachCount++;
        }

        public void onSurfaceDetached() {
            surfaceAttachCount--;
        }

        public void reset() {
            instanceCount = 0;
            releaseCount = 0;
            surfaceAttachCount = 0;
        }
    }
}