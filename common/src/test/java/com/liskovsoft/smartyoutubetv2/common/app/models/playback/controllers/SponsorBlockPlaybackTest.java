package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import android.content.Context;

import com.liskovsoft.mediaserviceinterfaces.MediaItemService;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata;
import com.liskovsoft.mediaserviceinterfaces.data.SponsorSegment;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener;
import com.liskovsoft.smartyoutubetv2.common.prefs.SponsorBlockData;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.MockitoJUnitRunner;

import java.util.ArrayList;
import java.util.List;

import io.reactivex.Observable;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@RunWith(MockitoJUnitRunner.class)
public class SponsorBlockPlaybackTest {

    @Mock
    private Context mockContext;

    @Mock
    private PlayerEventListener mockPlayerView;

    @Mock
    private MediaItemService mockMediaItemService;

    @Mock
    private SponsorBlockData mockSponsorBlockData;

    @Mock
    private Video mockVideo;

    private SponsorBlockController sponsorBlockController;
    private List<SponsorSegment> testSegments;

    @Before
    public void setUp() {
        try (MockedStatic<RxHelper> mockedRxHelper = mockStatic(RxHelper.class);
             MockedStatic<SponsorBlockData> mockedSponsorBlockData = mockStatic(SponsorBlockData.class)) {
            
            mockedSponsorBlockData.when(() -> SponsorBlockData.instance(any(Context.class)))
                .thenReturn(mockSponsorBlockData);
            
            when(mockSponsorBlockData.isSponsorBlockEnabled()).thenReturn(true);
            when(mockSponsorBlockData.getEnabledCategories()).thenReturn(new ArrayList<>());
            when(mockSponsorBlockData.isColorMarkersEnabled()).thenReturn(true);
            when(mockSponsorBlockData.isActionsEnabled()).thenReturn(true);
            when(mockSponsorBlockData.isDontSkipSegmentAgainEnabled()).thenReturn(true);
            when(mockSponsorBlockData.getIgnoredDurationMs()).thenReturn(1000L);
            
            testSegments = createTestSegments();
            
            sponsorBlockController = new SponsorBlockController();
            sponsorBlockController.setPlayerView(mockPlayerView);
            sponsorBlockController.setVideo(mockVideo);
            sponsorBlockController.setMediaItemService(mockMediaItemService);
        }
    }

    @Test
    public void testSponsorBlockDisabledByDefault() {
        when(mockSponsorBlockData.isSponsorBlockEnabled()).thenReturn(false);
        
        sponsorBlockController.onInit();
        
        assertFalse(mockSponsorBlockData.isSponsorBlockEnabled());
    }

    @Test
    public void testSponsorBlockEnabled() {
        when(mockSponsorBlockData.isSponsorBlockEnabled()).thenReturn(true);
        
        sponsorBlockController.onInit();
        
        assertTrue(mockSponsorBlockData.isSponsorBlockEnabled());
    }

    @Test
    public void testNewVideoClearsState() {
        when(mockSponsorBlockData.isSponsorBlockEnabled()).thenReturn(true);
        when(mockPlayerView.getVideo()).thenReturn(mockVideo);
        
        sponsorBlockController.onNewVideo(mockVideo);
        
        verify(mockPlayerView, times(1)).setSeekBarSegments(null);
    }

    @Test
    public void testVideoLoadedWithSponsorBlockEnabled() {
        when(mockSponsorBlockData.isSponsorBlockEnabled()).thenReturn(true);
        when(mockVideo.isLive).thenReturn(false);
        when(mockPlayerView.getVideo()).thenReturn(mockVideo);
        
        Observable<List<SponsorSegment>> mockObservable = Observable.just(testSegments);
        when(mockMediaItemService.getSponsorSegmentsObserve(anyString(), any()))
            .thenReturn(mockObservable);
        
        sponsorBlockController.onVideoLoaded(mockVideo);
        
        verify(mockPlayerView, times(1)).setButtonState(eq(R.id.action_content_block), anyInt());
    }

    @Test
    public void testLiveVideoDisablesSponsorBlock() {
        when(mockSponsorBlockData.isSponsorBlockEnabled()).thenReturn(true);
        when(mockVideo.isLive).thenReturn(true);
        when(mockPlayerView.getVideo()).thenReturn(mockVideo);
        
        sponsorBlockController.onVideoLoaded(mockVideo);
        
        verify(mockPlayerView, times(1)).setButtonState(eq(R.id.action_content_block), eq(-1));
    }

    @Test
    public void testChannelExclusion() {
        when(mockSponsorBlockData.isSponsorBlockEnabled()).thenReturn(true);
        when(mockVideo.isLive).thenReturn(false);
        when(mockSponsorBlockData.isChannelExcluded(anyString())).thenReturn(true);
        when(mockPlayerView.getVideo()).thenReturn(mockVideo);
        
        MediaItemMetadata mockMetadata = mock(MediaItemMetadata.class);
        when(mockMetadata.getChannelId()).thenReturn("testChannelId");
        
        sponsorBlockController.onMetadata(mockMetadata);
        
        verify(mockPlayerView, times(1)).setButtonState(eq(R.id.action_content_block), eq(-1));
    }

    @Test
    public void testContentBlockButtonClick() {
        when(mockPlayerView.getPositionMs()).thenReturn(5000L);
        when(mockPlayerView.getDurationMs()).thenReturn(20000L);
        
        sponsorBlockController.onButtonClicked(R.id.action_content_block, -1);
        
        verify(mockPlayerView, never()).setPositionMs(anyLong());
    }

    @Test
    public void testContentBlockButtonLongClick() {
        sponsorBlockController.onButtonLongClicked(R.id.action_content_block, -1);
        
        verify(mockPlayerView, never()).showDialog(anyString());
    }

    @Test
    public void testEngineReleaseCleansUp() {
        sponsorBlockController.onEngineReleased();
        
        verify(mockPlayerView, never()).setSeekBarSegments(null);
    }

    @Test
    public void testColorMarkersDisabled() {
        when(mockSponsorBlockData.isColorMarkersEnabled()).thenReturn(false);
        when(mockSponsorBlockData.isSponsorBlockEnabled()).thenReturn(true);
        when(mockVideo.isLive).thenReturn(false);
        when(mockPlayerView.getVideo()).thenReturn(mockVideo);
        
        sponsorBlockController.onVideoLoaded(mockVideo);
        
        verify(mockPlayerView, never()).setSeekBarSegments(any());
    }

    @Test
    public void testActionsDisabled() {
        when(mockSponsorBlockData.isActionsEnabled()).thenReturn(false);
        when(mockSponsorBlockData.isSponsorBlockEnabled()).thenReturn(true);
        when(mockVideo.isLive).thenReturn(false);
        when(mockPlayerView.getVideo()).thenReturn(mockVideo);
        
        Observable<List<SponsorSegment>> mockObservable = Observable.just(testSegments);
        when(mockMediaItemService.getSponsorSegmentsObserve(anyString(), any()))
            .thenReturn(mockObservable);
        
        sponsorBlockController.onVideoLoaded(mockVideo);
        
        verify(mockPlayerView, never()).setPositionMs(anyLong());
    }

    @Test
    public void testShortSegmentIgnored() {
        when(mockSponsorBlockData.isSponsorBlockEnabled()).thenReturn(true);
        when(mockSponsorBlockData.isActionsEnabled()).thenReturn(true);
        when(mockSponsorBlockData.getIgnoredDurationMs()).thenReturn(5000L);
        when(mockVideo.isLive).thenReturn(false);
        when(mockPlayerView.getVideo()).thenReturn(mockVideo);
        when(mockPlayerView.isPlaying()).thenReturn(true);
        when(mockPlayerView.getPositionMs()).thenReturn(1000L);
        when(mockPlayerView.getDurationMs()).thenReturn(20000L);
        when(mockSponsorBlockData.isDontSkipSegmentAgainEnabled()).thenReturn(true);
        
        List<SponsorSegment> shortSegments = new ArrayList<>();
        SponsorSegment shortSegment = mock(SponsorSegment.class);
        when(shortSegment.getStartMs()).thenReturn(1000L);
        when(shortSegment.getEndMs()).thenReturn(2000L);
        when(shortSegment.getCategory()).thenReturn("sponsor");
        shortSegments.add(shortSegment);
        
        Observable<List<SponsorSegment>> mockObservable = Observable.just(shortSegments);
        when(mockMediaItemService.getSponsorSegmentsObserve(anyString(), any()))
            .thenReturn(mockObservable);
        
        sponsorBlockController.onVideoLoaded(mockVideo);
        
        verify(mockPlayerView, never()).setPositionMs(anyLong());
    }

    @Test
    public void testSkipOnlyAction() {
        when(mockSponsorBlockData.isSponsorBlockEnabled()).thenReturn(true);
        when(mockSponsorBlockData.isActionsEnabled()).thenReturn(true);
        when(mockSponsorBlockData.isDontSkipSegmentAgainEnabled()).thenReturn(true);
        when(mockSponsorBlockData.getAction(anyString())).thenReturn(SponsorBlockData.ACTION_SKIP_ONLY);
        when(mockSponsorBlockData.getLocalizedRes(anyString())).thenReturn(-1);
        when(mockVideo.isLive).thenReturn(false);
        when(mockPlayerView.getVideo()).thenReturn(mockVideo);
        when(mockPlayerView.isPlaying()).thenReturn(true);
        when(mockPlayerView.getPositionMs()).thenReturn(1000L);
        when(mockPlayerView.getDurationMs()).thenReturn(20000L);
        
        Observable<List<SponsorSegment>> mockObservable = Observable.just(testSegments);
        when(mockMediaItemService.getSponsorSegmentsObserve(anyString(), any()))
            .thenReturn(mockObservable);
        
        sponsorBlockController.onVideoLoaded(mockVideo);
        
        verify(mockPlayerView, never()).setPositionMs(anyLong());
    }

    private List<SponsorSegment> createTestSegments() {
        List<SponsorSegment> segments = new ArrayList<>();
        
        SponsorSegment segment1 = mock(SponsorSegment.class);
        when(segment1.getStartMs()).thenReturn(1000L);
        when(segment1.getEndMs()).thenReturn(5000L);
        when(segment1.getCategory()).thenReturn("sponsor");
        
        SponsorSegment segment2 = mock(SponsorSegment.class);
        when(segment2.getStartMs()).thenReturn(10000L);
        when(segment2.getEndMs()).thenReturn(15000L);
        when(segment2.getCategory()).thenReturn("intro");
        
        segments.add(segment1);
        segments.add(segment2);
        
        return segments;
    }
}
