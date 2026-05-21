package com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager;

import android.content.Context;

import com.google.android.exoplayer2.ExoPlaybackException;
import com.google.android.exoplayer2.Player;
import com.google.android.exoplayer2.SimpleExoPlayer;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.controller.ExoPlayerController;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@RunWith(MockitoJUnitRunner.class)
public class PlayerRecoveryTest {

    @Mock
    private Context mockContext;

    @Mock
    private PlayerEventListener mockEventListener;

    @Mock
    private SimpleExoPlayer mockPlayer;

    private ExoPlayerController exoPlayerController;
    private AtomicInteger retryCount = new AtomicInteger(0);

    @Before
    public void setUp() {
        exoPlayerController = new ExoPlayerController(mockContext, mockEventListener);
        when(mockPlayer.getPlaybackState()).thenReturn(Player.STATE_IDLE);
    }

    @Test
    public void testPlayerEntersBufferingOnNetworkIssue() {
        exoPlayerController.setPlayer(mockPlayer);
        
        exoPlayerController.onPlayerStateChanged(true, Player.STATE_BUFFERING);
        
        verify(mockEventListener, times(1)).onBuffering();
    }

    @Test
    public void testPlayerErrorHandling() {
        exoPlayerController.setPlayer(mockPlayer);
        
        ExoPlaybackException mockException = mock(ExoPlaybackException.class);
        when(mockException.type).thenReturn(ExoPlaybackException.TYPE_SOURCE);
        when(mockException.getCause()).thenReturn(new RuntimeException("Network error"));
        
        exoPlayerController.onPlayerError(mockException);
        
        verify(mockEventListener, times(1)).onEngineError(eq(ExoPlaybackException.TYPE_SOURCE), eq(-1), any(Throwable.class));
    }

    @Test
    public void testPlaybackResumesFromBuffering() {
        exoPlayerController.setPlayer(mockPlayer);
        
        exoPlayerController.onPlayerStateChanged(true, Player.STATE_BUFFERING);
        exoPlayerController.onPlayerStateChanged(true, Player.STATE_READY);
        
        verify(mockEventListener, times(1)).onBuffering();
        verify(mockEventListener, times(1)).onPlay();
    }

    @Test
    public void testMultipleBufferingTransitions() {
        exoPlayerController.setPlayer(mockPlayer);
        
        for (int i = 0; i < 3; i++) {
            exoPlayerController.onPlayerStateChanged(true, Player.STATE_BUFFERING);
            exoPlayerController.onPlayerStateChanged(true, Player.STATE_READY);
        }
        
        verify(mockEventListener, times(3)).onBuffering();
        verify(mockEventListener, times(3)).onPlay();
    }

    @Test
    public void testPlayerNotRecreatedOnRecovery() {
        exoPlayerController.setPlayer(mockPlayer);
        
        exoPlayerController.onPlayerStateChanged(true, Player.STATE_BUFFERING);
        exoPlayerController.onPlayerStateChanged(true, Player.STATE_READY);
        
        verify(mockPlayer, never()).release();
    }

    @Test
    public void testPlaybackStateConsistency() {
        exoPlayerController.setPlayer(mockPlayer);
        
        when(mockPlayer.getPlayWhenReady()).thenReturn(true);
        assertTrue(exoPlayerController.getPlayWhenReady());
        
        when(mockPlayer.getPlaybackState()).thenReturn(Player.STATE_READY);
        assertTrue(exoPlayerController.isPlaying());
    }

    @Test
    public void testPositionConservedAfterNetworkRecovery() {
        exoPlayerController.setPlayer(mockPlayer);
        when(mockPlayer.getCurrentPosition()).thenReturn(5000L);
        when(mockPlayer.getDuration()).thenReturn(10000L);
        
        long positionBefore = exoPlayerController.getPositionMs();
        
        exoPlayerController.onPlayerStateChanged(true, Player.STATE_BUFFERING);
        exoPlayerController.onPlayerStateChanged(true, Player.STATE_READY);
        
        long positionAfter = exoPlayerController.getPositionMs();
        assertEquals(positionBefore, positionAfter);
    }

    @Test
    public void testTracksChangedAfterRecovery() {
        exoPlayerController.setPlayer(mockPlayer);
        Video mockVideo = mock(Video.class);
        exoPlayerController.setVideo(mockVideo);
        
        when(mockPlayer.getPlaybackState()).thenReturn(Player.STATE_READY);
        
        exoPlayerController.onTracksChanged(
            mock(com.google.android.exoplayer2.source.TrackGroupArray.class),
            mock(com.google.android.exoplayer2.trackselection.TrackSelectionArray.class)
        );
        
        verify(mockEventListener, times(1)).onVideoLoaded(mockVideo);
    }

    @Test
    public void testPlayerStateAfterMultipleErrors() {
        exoPlayerController.setPlayer(mockPlayer);
        
        for (int i = 0; i < 3; i++) {
            ExoPlaybackException mockException = mock(ExoPlaybackException.class);
            when(mockException.type).thenReturn(ExoPlaybackException.TYPE_SOURCE);
            exoPlayerController.onPlayerError(mockException);
        }
        
        verify(mockEventListener, times(3)).onEngineError(anyInt(), anyInt(), any(Throwable.class));
    }

    @Test
    public void testSeekAfterNetworkRecovery() {
        exoPlayerController.setPlayer(mockPlayer);
        when(mockPlayer.getDuration()).thenReturn(10000L);
        
        exoPlayerController.onPlayerStateChanged(true, Player.STATE_BUFFERING);
        exoPlayerController.onPlayerStateChanged(true, Player.STATE_READY);
        
        exoPlayerController.setPositionMs(3000L);
        verify(mockPlayer, times(1)).seekTo(3000L);
    }

    @Test
    public void testPlayPauseAfterNetworkRecovery() {
        exoPlayerController.setPlayer(mockPlayer);
        
        exoPlayerController.onPlayerStateChanged(true, Player.STATE_BUFFERING);
        exoPlayerController.onPlayerStateChanged(true, Player.STATE_READY);
        
        exoPlayerController.setPlayWhenReady(false);
        verify(mockPlayer, times(1)).setPlayWhenReady(false);
        
        exoPlayerController.setPlayWhenReady(true);
        verify(mockPlayer, times(1)).setPlayWhenReady(true);
    }
}
