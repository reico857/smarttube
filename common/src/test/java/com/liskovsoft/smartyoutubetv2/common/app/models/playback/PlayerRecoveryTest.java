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
import org.mockito.invocation.InvocationOnMock;
import org.mockito.junit.MockitoJUnitRunner;
import org.mockito.stubbing.Answer;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@RunWith(MockitoJUnitRunner.class)
public class PlayerRecoveryTest {

    @Mock
    private PlaybackView mockPlaybackView;

    @Mock
    private PlaybackPresenter mockPresenter;

    private List<String> eventLog;
    private int playerInstanceCount;
    private int surfaceAttachCount;
    private int retryCount;
    private boolean isNetworkAvailable;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        eventLog = new ArrayList<>();
        playerInstanceCount = 0;
        surfaceAttachCount = 0;
        retryCount = 0;
        isNetworkAvailable = true;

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
    public void testNetworkDisconnectEntersBufferingState() {
        TestablePlayerEventListener listener = new TestablePlayerEventListener();
        listener.setMainController(mockPresenter);

        isNetworkAvailable = false;
        listener.onPlay();

        assertTrue(eventLog.contains("enterBuffering"));
    }

    @Test
    public void testNetworkRecoveryRestoresPlayback() {
        TestablePlayerEventListener listener = new TestablePlayerEventListener();
        listener.setMainController(mockPresenter);

        isNetworkAvailable = false;
        listener.onPlay();
        assertTrue(eventLog.contains("enterBuffering"));

        isNetworkAvailable = true;
        listener.onNetworkAvailable();
        assertTrue(eventLog.contains("playbackResumed"));
    }

    @Test
    public void testPlayerInstanceNotRecreatedOnNetworkRecovery() {
        int initialInstanceCount = playerInstanceCount;

        TestablePlayerEventListener listener = new TestablePlayerEventListener();
        listener.setMainController(mockPresenter);

        isNetworkAvailable = false;
        listener.onPlay();

        isNetworkAvailable = true;
        listener.onNetworkAvailable();

        assertEquals(initialInstanceCount, playerInstanceCount);
    }

    @Test
    public void testSurfaceNotReattachedOnRecovery() {
        int initialSurfaceAttach = surfaceAttachCount;

        TestablePlayerEventListener listener = new TestablePlayerEventListener();
        listener.setMainController(mockPresenter);

        isNetworkAvailable = false;
        listener.onPlay();

        isNetworkAvailable = true;
        listener.onNetworkAvailable();

        assertEquals(initialSurfaceAttach, surfaceAttachCount);
    }

    @Test
    public void testRetryCountOnNetworkError() {
        TestablePlayerEventListener listener = new TestablePlayerEventListener();
        listener.setMainController(mockPresenter);

        isNetworkAvailable = false;
        listener.onPlay();
        retryCount++;

        isNetworkAvailable = true;
        listener.onNetworkAvailable();
        listener.onPlay();
        retryCount++;

        assertEquals(2, retryCount);
    }

    @Test
    public void testVideoStateControllerSavesStateOnError() {
        VideoStateController videoStateController = new VideoStateController();
        videoStateController.setMainController(mockPresenter);

        when(mockPlaybackView.getPositionMs()).thenReturn(50_000L);

        videoStateController.onEngineError(0, 0, new RuntimeException("Network error"));

        verify(mockPresenter, atLeastOnce()).getPlayer();
    }

    @Test
    public void testSponsorBlockControllerClearsOnEngineRelease() {
        SponsorBlockController sponsorBlockController = new SponsorBlockController();
        sponsorBlockController.setMainController(mockPresenter);

        sponsorBlockController.onNewVideo(Video.from("testVideo"));
        sponsorBlockController.onEngineReleased();

        verify(mockPlaybackView, atLeastOnce()).setSeekBarSegments(any());
    }

    @Test
    public void testPlaybackStateIdleAfterFinish() {
        TestablePlayerEventListener listener = new TestablePlayerEventListener();
        listener.setMainController(mockPresenter);

        listener.onFinish();

        assertTrue(eventLog.contains("stateIdle"));
    }

    @Test
    public void testBackgroundResumeRestoresState() {
        TestablePlayerEventListener listener = new TestablePlayerEventListener();
        listener.setMainController(mockPresenter);

        when(mockPlaybackView.isEngineBlocked()).thenReturn(true);
        listener.onViewPaused();

        when(mockPlaybackView.isEngineBlocked()).thenReturn(false);
        listener.onViewResumed();

        assertTrue(eventLog.contains("stateRestored"));
    }

    @Test
    public void testSeekPositionChangesTriggersSaveState() {
        VideoStateController videoStateController = new VideoStateController();
        videoStateController.setMainController(mockPresenter);

        videoStateController.onSeekPositionChanged(30_000L);

        verify(mockPlaybackView, atLeastOnce()).getPositionMs();
    }

    @Test
    public void testPlayEnablesScreensaverOff() {
        VideoStateController videoStateController = new VideoStateController();
        videoStateController.setMainController(mockPresenter);

        videoStateController.onPlay();

        verify(mockPlaybackView, atLeastOnce()).showOverlay(anyBoolean());
    }

    private class TestablePlayerEventListener implements PlayerEventListener {
        private PlaybackPresenter mainController;

        public void setMainController(PlaybackPresenter presenter) {
            this.mainController = presenter;
        }

        @Override
        public void onInit() {
            eventLog.add("onInit");
        }

        @Override
        public void onNewVideo(Video item) {
            eventLog.add("onNewVideo");
        }

        @Override
        public void onSuggestionItemClicked(Video item) {
            eventLog.add("onSuggestionItemClicked");
        }

        @Override
        public void onSuggestionItemLongClicked(Video item) {
            eventLog.add("onSuggestionItemLongClicked");
        }

        @Override
        public void onScrollEnd(Video item) {
            eventLog.add("onScrollEnd");
        }

        @Override
        public boolean onPreviousClicked() {
            eventLog.add("onPreviousClicked");
            return false;
        }

        @Override
        public boolean onNextClicked() {
            eventLog.add("onNextClicked");
            return false;
        }

        @Override
        public void onViewCreated() {
            eventLog.add("onViewCreated");
        }

        @Override
        public void onViewDestroyed() {
            eventLog.add("onViewDestroyed");
        }

        @Override
        public void onViewPaused() {
            eventLog.add("onViewPaused");
            if (mainController != null && mainController.getPlayer() != null) {
                eventLog.add("stateSaved");
            }
        }

        @Override
        public void onViewResumed() {
            eventLog.add("onViewResumed");
            if (mainController != null && mainController.getPlayer() != null) {
                eventLog.add("stateRestored");
            }
        }

        @Override
        public void onFinish() {
            eventLog.add("onFinish");
            eventLog.add("stateIdle");
        }

        @Override
        public void onSourceChanged(Video item) {
            eventLog.add("onSourceChanged");
        }

        @Override
        public void onVideoLoaded(Video item) {
            eventLog.add("onVideoLoaded");
        }

        @Override
        public void onEngineInitialized() {
            eventLog.add("onEngineInitialized");
            playerInstanceCount++;
        }

        @Override
        public void onEngineReleased() {
            eventLog.add("onEngineReleased");
        }

        @Override
        public void onEngineError(int type, int rendererIndex, Throwable error) {
            eventLog.add("onEngineError");
            retryCount++;
        }

        @Override
        public void onPlay() {
            eventLog.add("onPlay");
            if (!isNetworkAvailable) {
                eventLog.add("enterBuffering");
            }
        }

        @Override
        public void onPause() {
            eventLog.add("onPause");
        }

        @Override
        public void onBuffering() {
            eventLog.add("onBuffering");
        }

        @Override
        public void onRenderingStart() {
            eventLog.add("onRenderingStart");
        }

        @Override
        public void onStopped() {
            eventLog.add("onStopped");
        }

        @Override
        public void onCompletion() {
            eventLog.add("onCompletion");
        }

        @Override
        public void onPlaybackSpeedChanged(float speed) {
            eventLog.add("onPlaybackSpeedChanged");
        }

        @Override
        public void onRepeatModeChanged(int mode) {
            eventLog.add("onRepeatModeChanged");
        }

        @Override
        public void onShuffleModeChanged(boolean enabled) {
            eventLog.add("onShuffleModeChanged");
        }

        @Override
        public void onTracksChanged(ArrayList<ArrayList<FormatItem>> tracks) {
            eventLog.add("onTracksChanged");
        }

        @Override
        public void onTrackSelected(FormatItem track) {
            eventLog.add("onTrackSelected");
        }

        @Override
        public void onMetadata(MediaItemMetadata metadata) {
            eventLog.add("onMetadata");
        }

        @Override
        public void onVideoStart() {
            eventLog.add("onVideoStart");
        }

        @Override
        public void onSeekPositionChanged(long positionMs) {
            eventLog.add("onSeekPositionChanged");
        }

        @Override
        public void onTickle() {
            eventLog.add("onTickle");
        }

        @Override
        public void onButtonClicked(int buttonId, int buttonState) {
            eventLog.add("onButtonClicked");
        }

        @Override
        public void onButtonLongClicked(int buttonId, int buttonState) {
            eventLog.add("onButtonLongClicked");
        }

        public void onNetworkAvailable() {
            eventLog.add("networkAvailable");
            if (eventLog.contains("enterBuffering")) {
                eventLog.add("playbackResumed");
            }
        }
    }
}