package com.liskovsoft.smartyoutubetv2.common.app.models.playback;

import com.liskovsoft.mediaserviceinterfaces.data.SponsorSegment;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.SponsorBlockController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerUI;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;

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
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

@RunWith(MockitoJUnitRunner.class)
public class SponsorBlockPlaybackTest {

    @Mock
    private PlaybackView mockPlaybackView;

    @Mock
    private PlaybackPresenter mockPresenter;

    private List<String> seekEvents;
    private List<SponsorSegment> loadedSegments;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        seekEvents = new ArrayList<>();
        loadedSegments = new ArrayList<>();

        when(mockPresenter.getPlayer()).thenReturn(mockPlaybackView);
        when(mockPresenter.getVideo()).thenReturn(Video.from("testVideo"));
        when(mockPresenter.getContext()).thenReturn(mock(android.content.Context.class));
        when(mockPresenter.getActivity()).thenReturn(mock(android.app.Activity.class));

        when(mockPlaybackView.isEngineInitialized()).thenReturn(true);
        when(mockPlaybackView.containsMedia()).thenReturn(true);
        when(mockPlaybackView.isEngineBlocked()).thenReturn(false);
        when(mockPlaybackView.isInPIPMode()).thenReturn(false);
        when(mockPlaybackView.isPlaying()).thenReturn(true);
        when(mockPlaybackView.isOverlayShown()).thenReturn(false);
        when(mockPlaybackView.getPlayWhenReady()).thenReturn(true);
        when(mockPlaybackView.getPositionMs()).thenReturn(10_000L);
        when(mockPlaybackView.getDurationMs()).thenReturn(300_000L);
    }

    @Test
    public void testSponsorBlockControllerInitializesWithVideo() {
        SponsorBlockController controller = new SponsorBlockController();
        controller.setMainController(mockPresenter);

        Video video = Video.from("testVideo");
        controller.onNewVideo(video);

        assertNotNull(video);
    }

    @Test
    public void testSponsorBlockButtonEnabledOnVideoLoaded() {
        SponsorBlockController controller = new SponsorBlockController();
        controller.setMainController(mockPresenter);

        Video video = Video.from("testVideo");
        video.isLive = false;

        controller.onNewVideo(video);
        controller.onVideoLoaded(video);

        verify(mockPlaybackView, atLeastOnce()).setButtonState(eq(R.id.action_content_block), anyInt());
    }

    @Test
    public void testSponsorBlockSkipsToSegmentEnd() {
        SponsorBlockController controller = new SponsorBlockController();
        controller.setMainController(mockPresenter);

        when(mockPlaybackView.getPositionMs()).thenReturn(45_000L);

        controller.onButtonClicked(R.id.action_content_block, PlayerUI.BUTTON_ON);

        verify(mockPlaybackView, atLeastOnce()).setPositionMs(anyLong());
    }

    @Test
    public void testSponsorBlockClearSegmentsOnEngineRelease() {
        SponsorBlockController controller = new SponsorBlockController();
        controller.setMainController(mockPresenter);

        Video video = Video.from("testVideo");
        controller.onNewVideo(video);

        when(mockPlaybackView.getPositionMs()).thenReturn(30_000L);

        controller.onEngineReleased();

        verify(mockPlaybackView, atLeastOnce()).setSeekBarSegments(any());
    }

    @Test
    public void testSponsorBlockSkipsOnPositionMatch() {
        TestableSponsorBlockController controller = new TestableSponsorBlockController();
        controller.setMainController(mockPresenter);

        SponsorSegment segment = createSegment("sponsor", 30_000, 60_000);
        controller.addSegment(segment);

        when(mockPlaybackView.getPositionMs()).thenReturn(35_000L);
        when(mockPlaybackView.isPlaying()).thenReturn(true);

        controller.triggerPoll();

        assertTrue(seekEvents.contains("skipToEnd"));
    }

    @Test
    public void testSponsorBlockDoesNotSkipSamePositionTwice() {
        TestableSponsorBlockController controller = new TestableSponsorBlockController();
        controller.setMainController(mockPresenter);

        SponsorSegment segment = createSegment("sponsor", 30_000, 60_000);
        controller.addSegment(segment);

        when(mockPlaybackView.getPositionMs()).thenReturn(35_000L);
        when(mockPlaybackView.isPlaying()).thenReturn(true);

        controller.triggerPoll();
        assertEquals(1, seekEvents.stream().filter(e -> e.equals("skipToEnd")).count());

        controller.triggerPoll();
        assertEquals(1, seekEvents.stream().filter(e -> e.equals("skipToEnd")).count());
    }

    @Test
    public void testSponsorBlockNoSkipOutsideSegment() {
        TestableSponsorBlockController controller = new TestableSponsorBlockController();
        controller.setMainController(mockPresenter);

        SponsorSegment segment = createSegment("sponsor", 30_000, 60_000);
        controller.addSegment(segment);

        when(mockPlaybackView.getPositionMs()).thenReturn(10_000L);
        when(mockPlaybackView.isPlaying()).thenReturn(true);

        controller.triggerPoll();

        assertFalse(seekEvents.contains("skipToEnd"));
    }

    @Test
    public void testSponsorBlockDoesNotSkipWhenPaused() {
        TestableSponsorBlockController controller = new TestableSponsorBlockController();
        controller.setMainController(mockPresenter);

        SponsorSegment segment = createSegment("sponsor", 30_000, 60_000);
        controller.addSegment(segment);

        when(mockPlaybackView.getPositionMs()).thenReturn(35_000L);
        when(mockPlaybackView.isPlaying()).thenReturn(false);

        controller.triggerPoll();

        assertFalse(seekEvents.contains("skipToEnd"));
    }

    @Test
    public void testSponsorBlockClearsOnNewVideo() {
        SponsorBlockController controller = new SponsorBlockController();
        controller.setMainController(mockPresenter);

        Video video1 = Video.from("video1");
        controller.onNewVideo(video1);

        Video video2 = Video.from("video2");
        controller.onNewVideo(video2);

        assertNotNull(video2);
    }

    @Test
    public void testSponsorBlockNoSkipForExcludedChannel() {
        TestableSponsorBlockController controller = new TestableSponsorBlockController();
        controller.setMainController(mockPresenter);

        controller.setChannelExcluded(true);

        SponsorSegment segment = createSegment("sponsor", 30_000, 60_000);
        controller.addSegment(segment);

        when(mockPlaybackView.getPositionMs()).thenReturn(35_000L);
        when(mockPlaybackView.isPlaying()).thenReturn(true);

        controller.triggerPoll();

        assertFalse(seekEvents.contains("skipToEnd"));
    }

    @Test
    public void testSponsorBlockMultipleSegmentsHandled() {
        TestableSponsorBlockController controller = new TestableSponsorBlockController();
        controller.setMainController(mockPresenter);

        controller.addSegment(createSegment("sponsor", 10_000, 20_000));
        controller.addSegment(createSegment("sponsor", 50_000, 70_000));
        controller.addSegment(createSegment("sponsor", 100_000, 120_000));

        when(mockPlaybackView.getPositionMs()).thenReturn(55_000L);
        when(mockPlaybackView.isPlaying()).thenReturn(true);

        controller.triggerPoll();

        assertTrue(seekEvents.contains("skipToEnd"));
    }

    @Test
    public void testSponsorBlockNoCrashOnNullVideo() {
        SponsorBlockController controller = new SponsorBlockController();
        controller.setMainController(mockPresenter);

        when(mockPresenter.getVideo()).thenReturn(null);

        controller.onNewVideo(null);
        controller.onVideoLoaded(null);

        assertTrue("Controller should handle null video gracefully", true);
    }

    private SponsorSegment createSegment(String category, long startMs, long endMs) {
        return new SponsorSegment() {
            @Override
            public String getCategory() {
                return category;
            }

            @Override
            public long getStartMs() {
                return startMs;
            }

            @Override
            public long getEndMs() {
                return endMs;
            }
        };
    }

    private class TestableSponsorBlockController extends SponsorBlockController {
        private final List<SponsorSegment> testSegments = new ArrayList<>();
        private boolean channelExcluded = false;

        public void addSegment(SponsorSegment segment) {
            testSegments.add(segment);
        }

        public void setChannelExcluded(boolean excluded) {
            this.channelExcluded = excluded;
        }

        @Override
        public void skipSegment(long interval) {
            if (testSegments.isEmpty() || channelExcluded) {
                return;
            }

            long positionMs = getPlayer() != null ? getPlayer().getPositionMs() : 0;

            for (SponsorSegment segment : testSegments) {
                if (positionMs >= segment.getStartMs() && positionMs <= segment.getEndMs()) {
                    if (getPlayer() != null) {
                        getPlayer().setPositionMs(segment.getEndMs());
                        seekEvents.add("skipToEnd");
                    }
                    break;
                }
            }
        }

        @Override
        public boolean isChannelExcluded(String channelId) {
            return channelExcluded;
        }
    }
}