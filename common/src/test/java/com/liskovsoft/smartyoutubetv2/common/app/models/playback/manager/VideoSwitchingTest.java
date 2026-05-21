package com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager;

import android.content.Context;

import com.google.android.exoplayer2.Player;
import com.google.android.exoplayer2.SimpleExoPlayer;
import com.google.android.exoplayer2.source.MediaSource;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.controller.ExoPlayerController;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@RunWith(MockitoJUnitRunner.class)
public class VideoSwitchingTest {

    @Mock
    private Context mockContext;

    @Mock
    private PlayerEventListener mockEventListener;

    @Mock
    private SimpleExoPlayer mockPlayer;

    private ExoPlayerController exoPlayerController;
    private List<Video> videoHistory = new ArrayList<>();

    @Before
    public void setUp() {
        exoPlayerController = new ExoPlayerController(mockContext, mockEventListener);
        when(mockPlayer.getPlaybackState()).thenReturn(Player.STATE_IDLE);
    }

    @Test
    public void testVideoSetAndChange() {
        Video video1 = createMockVideo("video1");
        Video video2 = createMockVideo("video2");
        
        exoPlayerController.setVideo(video1);
        assertEquals(video1, exoPlayerController.getVideo());
        
        exoPlayerController.setVideo(video2);
        assertEquals(video2, exoPlayerController.getVideo());
    }

    @Test
    public void testPlayerResetOnVideoSwitch() {
        exoPlayerController.setPlayer(mockPlayer);
        when(mockPlayer.getPlaybackState()).thenReturn(Player.STATE_READY);
        
        MediaItemFormatInfo mockFormat = mock(MediaItemFormatInfo.class);
        exoPlayerController.openSabr(mockFormat);
        
        verify(mockPlayer, times(1)).stop(true);
    }

    @Test
    public void testMultipleVideoSwitches() {
        exoPlayerController.setPlayer(mockPlayer);
        
        for (int i = 0; i < 5; i++) {
            Video video = createMockVideo("video" + i);
            exoPlayerController.setVideo(video);
            
            MediaItemFormatInfo mockFormat = mock(MediaItemFormatInfo.class);
            exoPlayerController.openSabr(mockFormat);
        }
        
        verify(mockPlayer, times(5)).stop(true);
        verify(mockPlayer, times(5)).prepare(any(MediaSource.class));
    }

    @Test
    public void testSourceChangedEvent() {
        exoPlayerController.setPlayer(mockPlayer);
        Video video = createMockVideo("testVideo");
        exoPlayerController.setVideo(video);
        
        MediaItemFormatInfo mockFormat = mock(MediaItemFormatInfo.class);
        exoPlayerController.openSabr(mockFormat);
        
        verify(mockEventListener, times(1)).onSourceChanged(video);
    }

    @Test
    public void testVideoLoadedEvent() {
        exoPlayerController.setPlayer(mockPlayer);
        Video video = createMockVideo("testVideo");
        exoPlayerController.setVideo(video);
        
        exoPlayerController.onTracksChanged(
            mock(com.google.android.exoplayer2.source.TrackGroupArray.class),
            mock(com.google.android.exoplayer2.trackselection.TrackSelectionArray.class)
        );
        
        verify(mockEventListener, times(1)).onVideoLoaded(video);
    }

    @Test
    public void testPositionResetOnNewVideo() {
        exoPlayerController.setPlayer(mockPlayer);
        Video video1 = createMockVideo("video1");
        Video video2 = createMockVideo("video2");
        
        exoPlayerController.setVideo(video1);
        when(mockPlayer.getCurrentPosition()).thenReturn(5000L);
        when(mockPlayer.getDuration()).thenReturn(10000L);
        
        exoPlayerController.setVideo(video2);
        MediaItemFormatInfo mockFormat = mock(MediaItemFormatInfo.class);
        exoPlayerController.openSabr(mockFormat);
        
        verify(mockPlayer, times(1)).stop(true);
    }

    @Test
    public void testUrlListPlayback() {
        exoPlayerController.setPlayer(mockPlayer);
        
        List<String> urls = new ArrayList<>();
        urls.add("http://example.com/video1.mp4");
        urls.add("http://example.com/video2.mp4");
        
        exoPlayerController.openUrlList(urls);
        
        verify(mockPlayer, times(1)).prepare(any(MediaSource.class));
    }

    @Test
    public void testHlsPlayback() {
        exoPlayerController.setPlayer(mockPlayer);
        
        String hlsUrl = "http://example.com/video.m3u8";
        exoPlayerController.openHlsUrl(hlsUrl);
        
        verify(mockPlayer, times(1)).prepare(any(MediaSource.class));
    }

    @Test
    public void testDashPlayback() {
        exoPlayerController.setPlayer(mockPlayer);
        
        String dashUrl = "http://example.com/video.mpd";
        exoPlayerController.openDashUrl(dashUrl);
        
        verify(mockPlayer, times(1)).prepare(any(MediaSource.class));
    }

    @Test
    public void testMergedPlayback() {
        exoPlayerController.setPlayer(mockPlayer);
        
        MediaItemFormatInfo mockFormat = mock(MediaItemFormatInfo.class);
        String hlsUrl = "http://example.com/video.m3u8";
        exoPlayerController.openMerged(mockFormat, hlsUrl);
        
        verify(mockPlayer, times(1)).prepare(any(MediaSource.class));
    }

    @Test
    public void testPlaybackStateAfterSwitch() {
        exoPlayerController.setPlayer(mockPlayer);
        
        Video video = createMockVideo("testVideo");
        exoPlayerController.setVideo(video);
        
        MediaItemFormatInfo mockFormat = mock(MediaItemFormatInfo.class);
        exoPlayerController.openSabr(mockFormat);
        
        exoPlayerController.setPlayWhenReady(true);
        verify(mockPlayer, times(1)).setPlayWhenReady(true);
    }

    @Test
    public void testQualityInfoReset() {
        exoPlayerController.setPlayer(mockPlayer);
        
        Video video = createMockVideo("testVideo");
        exoPlayerController.setVideo(video);
        
        MediaItemFormatInfo mockFormat = mock(MediaItemFormatInfo.class);
        exoPlayerController.openSabr(mockFormat);
        
        verify(mockPlayer, times(1)).stop(true);
    }

    @Test
    public void testNoLeakedListeners() {
        exoPlayerController.setPlayer(mockPlayer);
        exoPlayerController.release();
        
        verify(mockPlayer, times(1)).removeListener(exoPlayerController);
    }

    private Video createMockVideo(String id) {
        Video video = mock(Video.class);
        video.videoId = id;
        return video;
    }
}
