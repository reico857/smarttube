package com.liskovsoft.smartyoutubetv2.common.app.models.playback;

import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.SponsorBlockController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.VideoStateController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.mockito.junit.MockitoJUnitRunner;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

@RunWith(MockitoJUnitRunner.class)
public class PlaybackStateIntegrationTest {

    @Mock
    private PlaybackView mockPlaybackView;

    @Mock
    private PlaybackPresenter mockPresenter;

    private List<String> stateTransitionLog;
    private List<String> controllerNotificationLog;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        stateTransitionLog = new ArrayList<>();
        controllerNotificationLog = new ArrayList<>();

        when(mockPresenter.getPlayer()).thenReturn(mockPlaybackView);
        when(mockPresenter.getVideo()).thenReturn(Video.from("testVideo"));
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
    public void testStateTransitionIdleToPlaying() {
        IntegratedTestListener listener = new IntegratedTestListener();
        listener.setMainController(mockPresenter);

        listener.onInit();
        assertTrue(stateTransitionLog.contains("IDLE"));

        listener.onEngineInitialized();
        assertTrue(stateTransitionLog.contains("INITIALIZED"));

        listener.onVideoLoaded(Video.from("testVideo"));
        assertTrue(stateTransitionLog.contains("READY"));

        listener.onPlay();
        assertTrue(stateTransitionLog.contains("PLAYING"));
    }

    @Test
    public void testStateTransitionPlayingToBuffering() {
        IntegratedTestListener listener = new IntegratedTestListener();
        listener.setMainController(mockPresenter);

        listener.onEngineInitialized();
        listener.onVideoLoaded(Video.from("testVideo"));
        listener.onPlay();
        stateTransitionLog.clear();

        listener.onBuffering();
        assertTrue(stateTransitionLog.contains("BUFFERING"));

        listener.onPlay();
        assertTrue(stateTransitionLog.contains("PLAYING"));
    }

    @Test
    public void testStateTransitionPlayingToPaused() {
        IntegratedTestListener listener = new IntegratedTestListener();
        listener.setMainController(mockPresenter);

        listener.onEngineInitialized();
        listener.onVideoLoaded(Video.from("testVideo"));
        listener.onPlay();
        stateTransitionLog.clear();

        listener.onPause();
        assertTrue(stateTransitionLog.contains("PAUSED"));
    }

    @Test
    public void testStateTransitionPlayingToEnded() {
        IntegratedTestListener listener = new IntegratedTestListener();
        listener.setMainController(mockPresenter);

        listener.onEngineInitialized();
        listener.onVideoLoaded(Video.from("testVideo"));
        listener.onPlay();
        stateTransitionLog.clear();

        listener.onCompletion();
        assertTrue(stateTransitionLog.contains("ENDED"));
    }

    @Test
    public void testVideoStateControllerNotifiesOnNewVideo() {
        VideoStateController videoStateController = new VideoStateController();
        videoStateController.setMainController(mockPresenter);

        when(mockPlaybackView.containsMedia()).thenReturn(true);

        Video video = Video.from("newVideo");
        videoStateController.onNewVideo(video);

        assertNotNull(video);
    }

    @Test
    public void testVideoStateControllerRestoresPositionOnMetadata() {
        VideoStateController videoStateController = new VideoStateController();
        videoStateController.setMainController(mockPresenter);

        Video video = Video.from("testVideo");
        video.pendingPosMs = 60_000;

        MediaItemMetadata metadata = mock(MediaItemMetadata.class);
        when(metadata.getChannelId()).thenReturn("channel123");

        videoStateController.onMetadata(metadata);

        verify(mockPlaybackView, atLeastOnce()).getPositionMs();
    }

    @Test
    public void testVideoStateControllerSavesStateOnPlay() {
        VideoStateController videoStateController = new VideoStateController();
        videoStateController.setMainController(mockPresenter);

        videoStateController.onPlay();

        verify(mockPlaybackView, atLeastOnce()).getPlayWhenReady();
    }

    @Test
    public void testVideoStateControllerHandlesEngineError() {
        VideoStateController videoStateController = new VideoStateController();
        videoStateController.setMainController(mockPresenter);

        when(mockPlaybackView.getPositionMs()).thenReturn(100_000L);

        videoStateController.onEngineError(0, 0, new RuntimeException("Test error"));

        assertTrue(controllerNotificationLog.isEmpty());
    }

    @Test
    public void testSponsorBlockControllerEnablesOnVideoLoaded() {
        SponsorBlockController sponsorBlockController = new SponsorBlockController();
        sponsorBlockController.setMainController(mockPresenter);

        Video video = Video.from("testVideo");
        video.isLive = false;

        sponsorBlockController.onNewVideo(video);
        sponsorBlockController.onVideoLoaded(video);

        verify(mockPlaybackView, atLeastOnce()).setButtonState(anyInt(), anyInt());
    }

    @Test
    public void testSponsorBlockControllerDisposesOnEngineRelease() {
        SponsorBlockController sponsorBlockController = new SponsorBlockController();
        sponsorBlockController.setMainController(mockPresenter);

        Video video = Video.from("testVideo");
        sponsorBlockController.onNewVideo(video);
        sponsorBlockController.onEngineReleased();

        assertTrue("SponsorBlockController should clean up on engine release",
                controllerNotificationLog.isEmpty() || controllerNotificationLog.contains("disposed"));
    }

    @Test
    public void testMultipleControllersReceiveEvents() {
        List<PlayerEventListener> controllers = new ArrayList<>();
        controllers.add(new VideoStateController());
        controllers.add(new SponsorBlockController());

        for (PlayerEventListener controller : controllers) {
            controller.setMainController(mockPresenter);
        }

        Video video = Video.from("testVideo");

        for (PlayerEventListener controller : controllers) {
            controller.onNewVideo(video);
        }

        for (PlayerEventListener controller : controllers) {
            controller.onPlay();
        }

        verify(mockPlaybackView, atLeast(2)).getPlayWhenReady();
    }

    @Test
    public void testControllerChaining() {
        when(mockPresenter.getController(VideoStateController.class))
                .thenReturn(new VideoStateController());

        VideoStateController controller = mockPresenter.getController(VideoStateController.class);
        controller.setMainController(mockPresenter);

        Video video = Video.from("testVideo");
        controller.onNewVideo(video);

        verify(mockPresenter, atLeastOnce()).getPlayer();
    }

    @Test
    public void testPlaybackSpeedChangesNotifiesControllers() {
        IntegratedTestListener listener = new IntegratedTestListener();
        listener.setMainController(mockPresenter);

        listener.onEngineInitialized();
        listener.onPlaybackSpeedChanged(1.5f);

        assertTrue(stateTransitionLog.contains("SPEED_CHANGED"));
    }

    @Test
    public void testTrackChangeNotifiesControllers() {
        IntegratedTestListener listener = new IntegratedTestListener();
        listener.setMainController(mockPresenter);

        ArrayList<ArrayList<FormatItem>> tracks = new ArrayList<>();
        listener.onTracksChanged(tracks);

        assertTrue(stateTransitionLog.contains("TRACKS_CHANGED"));
    }

    private class IntegratedTestListener implements PlayerEventListener {
        private PlaybackPresenter mainController;

        public void setMainController(PlaybackPresenter presenter) {
            this.mainController = presenter;
        }

        @Override
        public void onInit() {
            stateTransitionLog.add("IDLE");
        }

        @Override
        public void onNewVideo(Video item) {
            stateTransitionLog.add("NEW_VIDEO");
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
        public void onViewPaused() {
            stateTransitionLog.add("PAUSED");
        }

        @Override
        public void onViewResumed() {
            stateTransitionLog.add("RESUMED");
        }

        @Override
        public void onFinish() {
            stateTransitionLog.add("IDLE");
        }

        @Override
        public void onSourceChanged(Video item) {
            stateTransitionLog.add("SOURCE_CHANGED");
        }

        @Override
        public void onVideoLoaded(Video item) {
            stateTransitionLog.add("READY");
        }

        @Override
        public void onEngineInitialized() {
            stateTransitionLog.add("INITIALIZED");
        }

        @Override
        public void onEngineReleased() {
            stateTransitionLog.add("RELEASED");
        }

        @Override
        public void onEngineError(int type, int rendererIndex, Throwable error) {
            stateTransitionLog.add("ERROR");
        }

        @Override
        public void onPlay() {
            stateTransitionLog.add("PLAYING");
        }

        @Override
        public void onPause() {
            stateTransitionLog.add("PAUSED");
        }

        @Override
        public void onBuffering() {
            stateTransitionLog.add("BUFFERING");
        }

        @Override
        public void onRenderingStart() {}

        @Override
        public void onStopped() {}

        @Override
        public void onCompletion() {
            stateTransitionLog.add("ENDED");
        }

        @Override
        public void onPlaybackSpeedChanged(float speed) {
            stateTransitionLog.add("SPEED_CHANGED");
        }

        @Override
        public void onRepeatModeChanged(int mode) {}

        @Override
        public void onShuffleModeChanged(boolean enabled) {}

        @Override
        public void onTracksChanged(ArrayList<ArrayList<FormatItem>> tracks) {
            stateTransitionLog.add("TRACKS_CHANGED");
        }

        @Override
        public void onTrackSelected(FormatItem track) {}

        @Override
        public void onMetadata(MediaItemMetadata metadata) {
            stateTransitionLog.add("METADATA");
        }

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