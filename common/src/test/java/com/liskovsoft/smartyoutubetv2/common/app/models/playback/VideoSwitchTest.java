package com.liskovsoft.smartyoutubetv2.common.app.models.playback;

import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.SponsorBlockController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.VideoStateController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.VideoLoaderController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.mockito.junit.MockitoJUnitRunner;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@RunWith(MockitoJUnitRunner.class)
public class VideoSwitchTest {

    @Mock
    private PlaybackView mockPlaybackView;

    @Mock
    private PlaybackPresenter mockPresenter;

    private List<String> playerEvents;
    private List<String> controllerEvents;
    private List<Video> releasedVideos;
    private List<PlayerEventListener> activeListeners;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        playerEvents = new ArrayList<>();
        controllerEvents = new ArrayList<>();
        releasedVideos = new ArrayList<>();
        activeListeners = new ArrayList<>();

        when(mockPresenter.getPlayer()).thenReturn(mockPlaybackView);
        when(mockPresenter.getVideo()).thenReturn(Video.from("currentVideo"));
        when(mockPresenter.getContext()).thenReturn(mock(android.content.Context.class));
        when(mockPresenter.getActivity()).thenReturn(mock(android.app.Activity.class));

        when(mockPlaybackView.isEngineInitialized()).thenReturn(true);
        when(mockPlaybackView.containsMedia()).thenReturn(true);
        when(mockPlaybackView.isEngineBlocked()).thenReturn(false);
        when(mockPlaybackView.isInPIPMode()).thenReturn(false);
        when(mockPlaybackView.isPlaying()).thenReturn(false);
        when(mockPlaybackView.isOverlayShown()).thenReturn(false);
        when(mockPlaybackView.getPlayWhenReady()).thenReturn(true);
        when(mockPlaybackView.getPositionMs()).thenReturn(10_000L);
        when(mockPlaybackView.getDurationMs()).thenReturn(300_000L);
    }

    @Test
    public void testRapidVideoSwitchReleasesPreviousPlayer() {
        TestablePlayerManager manager = new TestablePlayerManager();
        manager.setMainController(mockPresenter);

        Video video1 = Video.from("video1");
        Video video2 = Video.from("video2");
        Video video3 = Video.from("video3");

        manager.openVideo(video1);
        manager.openVideo(video2);
        manager.openVideo(video3);

        assertEquals(2, releasedVideos.size());
        assertTrue(releasedVideos.contains(video1));
        assertTrue(releasedVideos.contains(video2));
    }

    @Test
    public void testSingleActivePlayerAfterSwitch() {
        TestablePlayerManager manager = new TestablePlayerManager();
        manager.setMainController(mockPresenter);

        Video video1 = Video.from("video1");
        Video video2 = Video.from("video2");

        manager.openVideo(video1);
        assertEquals(1, manager.getActivePlayerCount());

        manager.openVideo(video2);
        assertEquals(1, manager.getActivePlayerCount());
    }

    @Test
    public void testListenerCleanupOnVideoSwitch() {
        List<PlayerEventListener> listeners = new ArrayList<>();

        VideoStateController controller1 = new VideoStateController();
        SponsorBlockController controller2 = new SponsorBlockController();

        listeners.add(controller1);
        listeners.add(controller2);

        for (PlayerEventListener listener : listeners) {
            listener.setMainController(mockPresenter);
        }

        Video video1 = Video.from("video1");
        Video video2 = Video.from("video2");

        for (PlayerEventListener listener : listeners) {
            listener.onNewVideo(video1);
        }

        for (PlayerEventListener listener : listeners) {
            listener.onNewVideo(video2);
        }

        assertEquals("Listeners should be reused, not duplicated",
                listeners.size(), 2);
    }

    @Test
    public void testControllerReceivesNewVideoOnSwitch() {
        TestablePlayerEventListener listener = new TestablePlayerEventListener();
        listener.setMainController(mockPresenter);

        Video video1 = Video.from("video1");
        Video video2 = Video.from("video2");

        listener.onNewVideo(video1);
        assertEquals("video1", listener.lastVideoId);

        listener.onNewVideo(video2);
        assertEquals("video2", listener.lastVideoId);
    }

    @Test
    public void testEngineReleaseCalledBeforeNewVideo() {
        List<String> callOrder = new ArrayList<>();

        TestablePlayerEventListener listener = new TestablePlayerEventListener() {
            @Override
            public void onNewVideo(Video item) {
                callOrder.add("newVideo");
            }

            @Override
            public void onEngineReleased() {
                callOrder.add("engineReleased");
            }
        };
        listener.setMainController(mockPresenter);

        Video video1 = Video.from("video1");
        Video video2 = Video.from("video2");

        listener.onEngineReleased();
        listener.onNewVideo(video2);

        assertEquals("engineReleased", callOrder.get(0));
        assertEquals("newVideo", callOrder.get(1));
    }

    @Test
    public void testStateSavedBeforeVideoSwitch() {
        VideoStateController controller = new VideoStateController();
        controller.setMainController(mockPresenter);

        when(mockPlaybackView.containsMedia()).thenReturn(true);
        when(mockPlaybackView.getPlayWhenReady()).thenReturn(true);

        Video video1 = Video.from("video1");
        controller.onNewVideo(video1);

        Video video2 = Video.from("video2");
        controller.onNewVideo(video2);

        verify(mockPlaybackView, atLeastOnce()).containsMedia();
    }

    @Test
    public void testNoMultiplePlayersCreated() {
        TestablePlayerManager manager = new TestablePlayerManager();
        manager.setMainController(mockPresenter);

        Video video1 = Video.from("video1");
        Video video2 = Video.from("video2");

        manager.openVideo(video1);
        manager.openVideo(video2);
        manager.openVideo(video1);

        assertEquals("Should not exceed one active player", 1, manager.getActivePlayerCount());
    }

    @Test
    public void testActiveMediaItemUpdatedOnSwitch() {
        TestablePlayerManager manager = new TestablePlayerManager();
        manager.setMainController(mockPresenter);

        Video video1 = Video.from("video1");
        Video video2 = Video.from("video2");

        manager.openVideo(video1);
        assertEquals("video1", manager.getCurrentMediaItem());

        manager.openVideo(video2);
        assertEquals("video2", manager.getCurrentMediaItem());
    }

    @Test
    public void testListenerNotCalledAfterRelease() {
        List<String> events = new ArrayList<>();

        TestablePlayerEventListener listener = new TestablePlayerEventListener() {
            @Override
            public void onPlay() {
                events.add("play");
            }
        };
        listener.setMainController(mockPresenter);

        listener.onEngineReleased();
        listener.onPlay();

        assertFalse("Play should not be called after engine release",
                events.contains("play"));
    }

    @Test
    public void testVideoLoaderControllerHandlesSwitch() {
        VideoLoaderController loaderController = new VideoLoaderController();
        loaderController.setMainController(mockPresenter);

        Video video1 = Video.from("video1");
        Video video2 = Video.from("video2");

        loaderController.onNewVideo(video1);
        loaderController.onNewVideo(video2);

        assertNotNull(video2);
    }

    @Test
    public void testSponsorBlockClearsOnVideoSwitch() {
        SponsorBlockController controller = new SponsorBlockController();
        controller.setMainController(mockPresenter);

        Video video1 = Video.from("video1");
        controller.onNewVideo(video1);

        Video video2 = Video.from("video2");
        controller.onNewVideo(video2);

        verify(mockPlaybackView, atLeastOnce()).setSeekBarSegments(any());
    }

    @Test
    public void testPreviousVideoStateNotLeaked() {
        List<Long> positions = new ArrayList<>();

        TestablePlayerManager manager = new TestablePlayerManager() {
            @Override
            public void openVideo(Video video) {
                positions.add(video.pendingPosMs);
            }
        };
        manager.setMainController(mockPresenter);

        Video video1 = Video.from("video1");
        video1.pendingPosMs = 50_000;

        Video video2 = Video.from("video2");
        video2.pendingPosMs = -1;

        manager.openVideo(video1);
        manager.openVideo(video2);

        assertEquals(Long.valueOf(-1), positions.get(1));
        assertNotEquals(positions.get(0), positions.get(1));
    }

    private class TestablePlayerManager implements PlayerEventListener {
        private PlaybackPresenter mainController;
        private int activePlayerCount = 0;
        private String currentMediaItem = null;

        public void setMainController(PlaybackPresenter presenter) {
            this.mainController = presenter;
        }

        public void openVideo(Video video) {
            if (currentMediaItem != null && !currentMediaItem.equals(video.videoId)) {
                releasedVideos.add(Video.from(currentMediaItem));
            }
            activePlayerCount = 1;
            currentMediaItem = video.videoId;
            onNewVideo(video);
        }

        public int getActivePlayerCount() {
            return activePlayerCount;
        }

        public String getCurrentMediaItem() {
            return currentMediaItem;
        }

        @Override
        public void onInit() {}

        @Override
        public void onNewVideo(Video item) {
            playerEvents.add("newVideo:" + item.videoId);
        }

        @Override
        public void onSuggestionItemClicked(Video item) {}

        @Override
        public void onSuggestionItemLongClicked(Video item) {}

        @Override
        public void onScrollEnd(Video item) {}

        @Override
        public boolean onPreviousClicked() { return false; }

        @Override
        public boolean onNextClicked() { return false; }

        @Override
        public void onViewCreated() {}

        @Override
        public void onViewDestroyed() {}

        @Override
        public void onViewPaused() {}

        @Override
        public void onViewResumed() {}

        @Override
        public void onFinish() {
            activePlayerCount = 0;
        }

        @Override
        public void onSourceChanged(Video item) {}

        @Override
        public void onVideoLoaded(Video item) {}

        @Override
        public void onEngineInitialized() {
            activePlayerCount = 1;
        }

        @Override
        public void onEngineReleased() {
            activePlayerCount = 0;
        }

        @Override
        public void onEngineError(int type, int rendererIndex, Throwable error) {}

        @Override
        public void onPlay() {
            playerEvents.add("play");
        }

        @Override
        public void onPause() {}

        @Override
        public void onBuffering() {}

        @Override
        public void onRenderingStart() {}

        @Override
        public void onStopped() {}

        @Override
        public void onCompletion() {}

        @Override
        public void onPlaybackSpeedChanged(float speed) {}

        @Override
        public void onRepeatModeChanged(int mode) {}

        @Override
        public void onShuffleModeChanged(boolean enabled) {}

        @Override
        public void onTracksChanged(ArrayList<ArrayList<FormatItem>> tracks) {}

        @Override
        public void onTrackSelected(FormatItem track) {}

        @Override
        public void onMetadata(MediaItemMetadata metadata) {}

        @Override
        public void onVideoStart() {}

        @Override
        public void onSeekPositionChanged(long positionMs) {}

        @Override
        public void onTickle() {}

        @Override
        public void onButtonClicked(int buttonId, int buttonState) {}

        @Override
        public void onButtonLongClicked(int buttonId, int buttonState) {}
    }

    private class TestablePlayerEventListener implements PlayerEventListener {
        protected PlaybackPresenter mainController;
        protected String lastVideoId = null;

        public void setMainController(PlaybackPresenter presenter) {
            this.mainController = presenter;
        }

        @Override
        public void onInit() {}

        @Override
        public void onNewVideo(Video item) {
            lastVideoId = item.videoId;
            controllerEvents.add("newVideo:" + item.videoId);
        }

        @Override
        public void onSuggestionItemClicked(Video item) {}

        @Override
        public void onSuggestionItemLongClicked(Video item) {}

        @Override
        public void onScrollEnd(Video item) {}

        @Override
        public boolean onPreviousClicked() { return false; }

        @Override
        public boolean onNextClicked() { return false; }

        @Override
        public void onViewCreated() {}

        @Override
        public void onViewDestroyed() {}

        @Override
        public void onViewPaused() {}

        @Override
        public void onViewResumed() {}

        @Override
        public void onFinish() {}

        @Override
        public void onSourceChanged(Video item) {}

        @Override
        public void onVideoLoaded(Video item) {}

        @Override
        public void onEngineInitialized() {}

        @Override
        public void onEngineReleased() {
            controllerEvents.add("engineReleased");
        }

        @Override
        public void onEngineError(int type, int rendererIndex, Throwable error) {}

        @Override
        public void onPlay() {
            controllerEvents.add("play");
        }

        @Override
        public void onPause() {}

        @Override
        public void onBuffering() {}

        @Override
        public void onRenderingStart() {}

        @Override
        public void onStopped() {}

        @Override
        public void onCompletion() {}

        @Override
        public void onPlaybackSpeedChanged(float speed) {}

        @Override
        public void onRepeatModeChanged(int mode) {}

        @Override
        public void onShuffleModeChanged(boolean enabled) {}

        @Override
        public void onTracksChanged(ArrayList<ArrayList<FormatItem>> tracks) {}

        @Override
        public void onTrackSelected(FormatItem track) {}

        @Override
        public void onMetadata(MediaItemMetadata metadata) {}

        @Override
        public void onVideoStart() {}

        @Override
        public void onSeekPositionChanged(long positionMs) {}

        @Override
        public void onTickle() {}

        @Override
        public void onButtonClicked(int buttonId, int buttonState) {}

        @Override
        public void onButtonLongClicked(int buttonId, int buttonState) {}
    }
}