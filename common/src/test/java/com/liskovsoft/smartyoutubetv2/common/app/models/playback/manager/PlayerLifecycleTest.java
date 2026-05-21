package com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager;

import android.content.Context;

import com.google.android.exoplayer2.Player;
import com.google.android.exoplayer2.SimpleExoPlayer;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.controller.ExoPlayerController;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.MockitoJUnitRunner;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@RunWith(MockitoJUnitRunner.class)
public class PlayerLifecycleTest {

    @Mock
    private Context mockContext;

    @Mock
    private PlayerEventListener mockEventListener;

    @Mock
    private SimpleExoPlayer mockPlayer;

    private ExoPlayerController exoPlayerController;
    private int playerInstanceCount = 0;
    private int surfaceAttachCount = 0;

    @Before
    public void setUp() {
        exoPlayerController = new ExoPlayerController(mockContext, mockEventListener);
        when(mockPlayer.getPlaybackState()).thenReturn(Player.STATE_IDLE);
    }

    @Test
    public void testPlayerCreation() {
        exoPlayerController.setPlayer(mockPlayer);
        assertNotNull(exoPlayerController);
        verify(mockPlayer, times(1)).addListener(exoPlayerController);
    }

    @Test
    public void testPlayerRelease() {
        exoPlayerController.setPlayer(mockPlayer);
        
        exoPlayerController.release();
        
        verify(mockPlayer, times(1)).removeListener(exoPlayerController);
        verify(mockPlayer, times(1)).stop(true);
        verify(mockPlayer, times(1)).release();
    }

    @Test
    public void testMultiplePlayerReleases() {
        exoPlayerController.setPlayer(mockPlayer);
        
        exoPlayerController.release();
        exoPlayerController.release();
        
        verify(mockPlayer, times(1)).release();
    }

    @Test
    public void testPlayerStateReset() {
        exoPlayerController.setPlayer(mockPlayer);
        when(mockPlayer.getPlaybackState()).thenReturn(Player.STATE_READY);
        
        exoPlayerController.resetPlayerState();
        
        verify(mockPlayer, times(1)).stop(true);
    }

    @Test
    public void testPlayPauseState() {
        exoPlayerController.setPlayer(mockPlayer);
        
        exoPlayerController.setPlayWhenReady(true);
        verify(mockPlayer, times(1)).setPlayWhenReady(true);
        
        exoPlayerController.setPlayWhenReady(false);
        verify(mockPlayer, times(1)).setPlayWhenReady(false);
    }

    @Test
    public void testSeekPosition() {
        exoPlayerController.setPlayer(mockPlayer);
        when(mockPlayer.getDuration()).thenReturn(10000L);
        
        exoPlayerController.setPositionMs(5000L);
        verify(mockPlayer, times(1)).seekTo(5000L);
        
        exoPlayerController.setPositionMs(-1L);
        exoPlayerController.setPositionMs(15000L);
        verify(mockPlayer, never()).seekTo(-1L);
        verify(mockPlayer, never()).seekTo(15000L);
    }

    @Test
    public void testVideoSetAndGet() {
        Video mockVideo = mock(Video.class);
        
        exoPlayerController.setVideo(mockVideo);
        
        assertEquals(mockVideo, exoPlayerController.getVideo());
    }

    @Test
    public void testPlayerStateIdleByDefault() {
        exoPlayerController.setPlayer(mockPlayer);
        
        assertFalse(exoPlayerController.containsMedia());
    }

    @Test
    public void testPlayerStateChanged() {
        exoPlayerController.setPlayer(mockPlayer);
        
        exoPlayerController.onPlayerStateChanged(true, Player.STATE_BUFFERING);
        verify(mockEventListener, times(1)).onBuffering();
        
        exoPlayerController.onPlayerStateChanged(true, Player.STATE_READY);
        verify(mockEventListener, times(1)).onPlay();
        
        exoPlayerController.onPlayerStateChanged(false, Player.STATE_READY);
        verify(mockEventListener, times(1)).onPause();
        
        exoPlayerController.onPlayerStateChanged(true, Player.STATE_ENDED);
        verify(mockEventListener, times(1)).onPlayEnd();
    }

    @Test
    public void testVolumeControl() {
        exoPlayerController.setPlayer(mockPlayer);
        
        exoPlayerController.setVolume(0.5f);
        verify(mockPlayer, times(1)).setVolume(0.5f);
        
        exoPlayerController.setVolume(2.0f);
        verify(mockPlayer, times(1)).setVolume(1.0f);
    }

    @Test
    public void testPlaybackSpeed() {
        exoPlayerController.setPlayer(mockPlayer);
        when(mockPlayer.getPlaybackParameters()).thenReturn(new com.google.android.exoplayer2.PlaybackParameters(1.0f, 1.0f));
        
        exoPlayerController.setSpeed(1.5f);
        verify(mockPlayer, atLeastOnce()).setPlaybackParameters(any(com.google.android.exoplayer2.PlaybackParameters.class));
    }

    @Test
    public void testPositionDiscontinuity() {
        exoPlayerController.setPlayer(mockPlayer);
        
        exoPlayerController.onPositionDiscontinuity(Player.DISCONTINUITY_REASON_PERIOD_TRANSITION);
        verify(mockPlayer, times(1)).stop();
        verify(mockEventListener, times(1)).onPlayEnd();
    }
}
