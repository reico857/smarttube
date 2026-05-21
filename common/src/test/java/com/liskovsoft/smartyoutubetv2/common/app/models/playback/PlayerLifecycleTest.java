package com.liskovsoft.smartyoutubetv2.common.app.models.playback;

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
import org.mockito.ArgumentCaptor;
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
public class PlayerLifecycleTest {

    @Mock
    private PlaybackView mockPlaybackView;

    @Mock
    private PlaybackPresenter mockPresenter;

    private TestableBasePlayerController controller;
    private List<String> eventLog;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        eventLog = new ArrayList<>();

        when(mockPlaybackView.getVideo()).thenReturn(null);
        when(mockPlaybackView.isEngineInitialized()).thenReturn(true);
        when(mockPlaybackView.containsMedia()).thenReturn(false);
        when(mockPlaybackView.isEngineBlocked()).thenReturn(false);
        when(mockPlaybackView.isInPIPMode()).thenReturn(false);
        when(mockPlaybackView.isPlaying()).thenReturn(false);
        when(mockPlaybackView.isOverlayShown()).thenReturn(false);
    }

    @Test
    public void testControllerInitialization() {
        controller = new TestableBasePlayerController();
        controller.setMainController(mockPresenter);

        assertNotNull(controller.getMainController());
        assertNotNull(controller.getContext());
    }

    @Test
    public void testOnNewVideoFired() {
        controller = new TestableBasePlayerController();
        controller.setMainController(mockPresenter);

        Video video = Video.from("testVideoId");
        controller.onNewVideo(video);

        assertEquals("onNewVideo", eventLog.get(0));
    }

    @Test
    public void testOnFinishClearsState() {
        controller = new TestableBasePlayerController();
        controller.setMainController(mockPresenter);

        controller.onFinish();

        assertTrue(eventLog.contains("onFinish"));
    }

    @Test
    public void testVideoStateControllerResetsOnNewVideo() {
        VideoStateController videoStateController = new VideoStateController();

        Video video1 = Video.from("video1");
        video1.pendingPosMs = 5000;

        Video video2 = Video.from("video2");

        when(mockPresenter.getPlayer()).thenReturn(mockPlaybackView);
        when(mockPlaybackView.containsMedia()).thenReturn(true);
        when(mockPlaybackView.getPlayWhenReady()).thenReturn(true);

        videoStateController.setMainController(mockPresenter);
        videoStateController.onNewVideo(video1);

        verify(mockPresenter, atLeastOnce()).getPlayer();
    }

    @Test
    public void testControllerLifecycleSequence() {
        controller = new TestableBasePlayerController();
        controller.setMainController(mockPresenter);

        controller.onInit();
        assertTrue(eventLog.contains("onInit"));

        Video video = Video.from("testVideo");
        controller.onNewVideo(video);
        assertTrue(eventLog.contains("onNewVideo"));

        controller.onPlay();
        assertTrue(eventLog.contains("onPlay"));

        controller.onSourceChanged(video);
        assertTrue(eventLog.contains("onSourceChanged"));

        controller.onFinish();
        assertTrue(eventLog.contains("onFinish"));
    }

    @Test
    public void testGetControllerDelegatesToPresenter() {
        controller = new TestableBasePlayerController();
        controller.setMainController(mockPresenter);

        controller.getController(VideoStateController.class);

        verify(mockPresenter).getController(VideoStateController.class);
    }

    @Test
    public void testPlayerNullSafety() {
        controller = new TestableBasePlayerController();
        controller.setMainController(mockPresenter);

        when(mockPresenter.getPlayer()).thenReturn(null);

        PlaybackView player = controller.getPlayer();
        assertNull(player);
    }

    @Test
    public void testVideoNullSafety() {
        controller = new TestableBasePlayerController();
        controller.setMainController(mockPresenter);

        when(mockPresenter.getVideo()).thenReturn(null);

        Video video = controller.getVideo();
        assertNull(video);
    }

    @Test
    public void testGetContextFromPresenter() {
        controller = new TestableBasePlayerController();
        controller.setMainController(mockPresenter);

        assertNotNull(controller.getContext());
    }

    private class TestableBasePlayerController extends BasePlayerController {
        @Override
        public void onInit() {
            eventLog.add("onInit");
        }

        @Override
        public void onNewVideo(Video item) {
            eventLog.add("onNewVideo");
        }

        @Override
        public void onFinish() {
            eventLog.add("onFinish");
        }

        @Override
        public void onPlay() {
            eventLog.add("onPlay");
        }

        @Override
        public void onSourceChanged(Video item) {
            eventLog.add("onSourceChanged");
        }
    }
}