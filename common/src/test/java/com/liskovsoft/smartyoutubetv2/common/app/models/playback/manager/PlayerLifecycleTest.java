package com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager;

import android.content.Context;
import android.os.Looper;

import com.google.android.exoplayer2.Player;
import com.google.android.exoplayer2.SimpleExoPlayer;
import com.liskovsoft.mediaserviceinterfaces.data.SponsorSegment;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.BasePlayerController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.SponsorBlockController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.SuggestionsController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.VideoLoaderController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.controller.ExoPlayerController;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
import com.liskovsoft.smartyoutubetv2.common.prefs.SponsorBlockData;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mockito;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class PlayerLifecycleTest {
    private Context mContext;
    private PlayerData mPlayerData;
    private PlayerTweaksData mPlayerTweaksData;
    private GeneralData mGeneralData;
    private SponsorBlockData mSponsorBlockData;

    @Before
    public void setUp() {
        mContext = RuntimeEnvironment.getApplication();
        mPlayerData = PlayerData.instance(mContext);
        mPlayerTweaksData = PlayerTweaksData.instance(mContext);
        mGeneralData = GeneralData.instance(mContext);
        mSponsorBlockData = SponsorBlockData.instance(mContext);

        mPlayerData.setPlaybackMode(PlayerConstants.PLAYBACK_MODE_ALL);
        mPlayerData.setFormat(FormatItem.VIDEO_HD_AVC_30);
        mPlayerData.setFormat(FormatItem.SUBTITLE_NONE);
        mPlayerData.setSubtitlesPerChannelEnabled(false);
        mPlayerTweaksData.setNetworkErrorFixingDisabled(false);
        mPlayerTweaksData.setTextureViewEnabled(false);
        mPlayerTweaksData.setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_DEFAULT);
        mGeneralData.setChildModeEnabled(false);
        mSponsorBlockData.setSponsorBlockEnabled(true);
        mSponsorBlockData.setDontSkipSegmentAgainEnabled(true);
        mSponsorBlockData.setIgnoredDurationMs(0);
        mSponsorBlockData.setAction(SponsorSegment.CATEGORY_SPONSOR, SponsorBlockData.ACTION_SKIP_ONLY);

        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    @Test
    public void networkRecovery_repeatedErrorsCollapseIntoSingleRestart() {
        PlaybackViewState playerState = new PlaybackViewState();
        RecordingMainController mainController = new RecordingMainController(mContext);
        TestVideoLoaderController controller = new TestVideoLoaderController(mContext, playerState, mainController, new QueueSuggestionsController());
        controller.setCurrentVideo(Video.from("video-1"));

        IOException error = new IOException("Socket timeout");

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN, error);
        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN, error);

        Shadows.shadowOf(Looper.getMainLooper()).idleFor(999, TimeUnit.MILLISECONDS);

        assertEquals(0, playerState.restartEngineCount);
        assertSame(playerState.playbackView, controller.player());

        Shadows.shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.MILLISECONDS);

        assertEquals(1, playerState.restartEngineCount);
        assertEquals(0, playerState.resetPlayerStateCount);
    }

    @Test
    public void bufferingRecovery_recurrentBufferingLowersQualityWithoutRestart() throws Exception {
        PlaybackViewState playerState = new PlaybackViewState();
        playerState.videoFormats = Arrays.asList(
                FormatItem.VIDEO_HD_AVC_30,
                FormatItem.VIDEO_SD_AVC_30,
                FormatItem.VIDEO_SUB_SD_AVC_30
        );
        playerState.videoFormat = FormatItem.VIDEO_HD_AVC_30;
        RecordingMainController mainController = new RecordingMainController(mContext);
        TestVideoLoaderController controller = new TestVideoLoaderController(mContext, playerState, mainController, new QueueSuggestionsController());
        controller.setCurrentVideo(Video.from("video-1"));

        for (int i = 0; i < 6; i++) {
            invokePrivate(controller, "updateBufferingCountIfNeeded");
        }

        assertEquals(1, playerState.setFormatCount);
        assertSame(FormatItem.VIDEO_SD_AVC_30, playerState.videoFormat);
        assertEquals(0, playerState.restartEngineCount);
        assertEquals(0, mainController.playEndCount);
    }

    @Test
    public void continuousSwitching_nextClicksKeepOnlyLatestVideoActive() {
        PlaybackViewState playerState = new PlaybackViewState();
        RecordingMainController mainController = new RecordingMainController(mContext);
        QueueSuggestionsController suggestionsController = new QueueSuggestionsController(
                Video.from("next-1"),
                Video.from("next-2")
        );
        TestVideoLoaderController controller = new TestVideoLoaderController(mContext, playerState, mainController, suggestionsController);
        controller.setCurrentVideo(Video.from("current"));
        controller.onInit();

        assertTrue(controller.onNextClicked());
        assertTrue(controller.onNextClicked());

        assertEquals(Arrays.asList("next-1", "next-2"), mainController.videoIds());
        assertEquals("next-2", mainController.activeVideo.videoId);
        assertEquals(0, playerState.restartEngineCount);
    }

    @Test
    public void sponsorBlock_autoSeekSkipsAdjacentSegmentsOnlyOnce() throws Exception {
        PlaybackViewState playerState = new PlaybackViewState();
        playerState.positionMs = 1_500;
        playerState.durationMs = 20_000;
        playerState.playing = true;
        TestSponsorBlockController controller = new TestSponsorBlockController(mContext, playerState);
        Video video = Video.from("video-1");
        controller.setCurrentVideo(video);

        SponsorSegment first = mockSegment(SponsorSegment.CATEGORY_SPONSOR, 1_000, 4_000);
        SponsorSegment second = mockSegment(SponsorSegment.CATEGORY_SPONSOR, 7_000, 9_000);

        setPrivateField(controller, "mVideoId", "video-1");
        setPrivateField(controller, "mActiveSegments", new ArrayList<>(Arrays.asList(first, second)));
        setPrivateField(controller, "mOriginalSegments", new ArrayList<>(Arrays.asList(first, second)));

        invokePrivate(controller, "skipSegment", long.class, 0L);
        invokePrivate(controller, "skipSegment", long.class, 0L);

        assertEquals(1, playerState.setPositionCount);
        assertEquals(9_000, playerState.positionMs);
    }

    @Test
    public void exoPlayerRelease_detachesListenerAndClearsSurfaceOnce() {
        RecordingEventListener eventListener = new RecordingEventListener(mContext);
        ExoPlayerController controller = new ExoPlayerController(mContext, eventListener);
        SimpleExoPlayer player = mock(SimpleExoPlayer.class);

        controller.setPlayer(player);
        controller.release();
        controller.release();

        verify(player, times(1)).addListener(controller);
        verify(player, times(1)).removeListener(controller);
        verify(player, times(1)).stop(true);
        verify(player, times(1)).clearVideoSurface();
        verify(player, times(1)).release();
    }

    @Test
    public void exoPlayerStateFlow_dispatchesBufferingThenPlay() {
        RecordingEventListener eventListener = new RecordingEventListener(mContext);
        ExoPlayerController controller = new ExoPlayerController(mContext, eventListener);
        SimpleExoPlayer player = mock(SimpleExoPlayer.class);
        when(player.getCurrentPosition()).thenReturn(1_000L);
        when(player.getDuration()).thenReturn(20_000L);

        controller.setPlayer(player);
        controller.onPlayerStateChanged(true, Player.STATE_BUFFERING);
        controller.onPlayerStateChanged(true, Player.STATE_READY);

        assertEquals(Arrays.asList("buffering", "play"), eventListener.events);
    }

    private SponsorSegment mockSegment(String category, long startMs, long endMs) {
        SponsorSegment segment = Mockito.mock(SponsorSegment.class);
        when(segment.getCategory()).thenReturn(category);
        when(segment.getStartMs()).thenReturn(startMs);
        when(segment.getEndMs()).thenReturn(endMs);
        return segment;
    }

    private static Object invokePrivate(Object target, String methodName, Class<?> parameterType, Object argument) throws Exception {
        Method method = target.getClass().getSuperclass().getDeclaredMethod(methodName, parameterType);
        method.setAccessible(true);
        return method.invoke(target, argument);
    }

    private static Object invokePrivate(Object target, String methodName) throws Exception {
        Method method = target.getClass().getSuperclass().getDeclaredMethod(methodName);
        method.setAccessible(true);
        return method.invoke(target);
    }

    private static void setPrivateField(Object target, String fieldName, Object value) throws Exception {
        Field field = target.getClass().getSuperclass().getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static final class RecordingEventListener extends BasePlayerController {
        private final List<String> events = new ArrayList<>();

        RecordingEventListener(Context context) {
            setAltContext(context);
        }

        @Override
        public void onBuffering() {
            events.add("buffering");
        }

        @Override
        public void onPlay() {
            events.add("play");
        }
    }

    private static final class RecordingMainController extends BasePlayerController {
        private final List<Video> openedVideos = new ArrayList<>();
        private Video activeVideo;
        private int playEndCount;

        RecordingMainController(Context context) {
            setAltContext(context);
        }

        @Override
        public void onNewVideo(Video item) {
            openedVideos.add(item);
            activeVideo = item;
        }

        @Override
        public void onPlayEnd() {
            playEndCount++;
        }

        List<String> videoIds() {
            List<String> ids = new ArrayList<>();
            for (Video video : openedVideos) {
                ids.add(video.videoId);
            }
            return ids;
        }
    }

    private static final class QueueSuggestionsController extends SuggestionsController {
        private final Deque<Video> nextVideos = new ArrayDeque<>();

        QueueSuggestionsController(Video... videos) {
            nextVideos.addAll(Arrays.asList(videos));
        }

        @Override
        public Video getNext() {
            return nextVideos.pollFirst();
        }
    }

    private final class TestVideoLoaderController extends VideoLoaderController {
        private final Context context;
        private final PlaybackViewState playerState;
        private final RecordingMainController mainController;
        private final QueueSuggestionsController suggestionsController;
        private Video currentVideo;

        TestVideoLoaderController(Context context, PlaybackViewState playerState, RecordingMainController mainController, QueueSuggestionsController suggestionsController) {
            this.context = context;
            this.playerState = playerState;
            this.mainController = mainController;
            this.suggestionsController = suggestionsController;
        }

        void setCurrentVideo(Video currentVideo) {
            this.currentVideo = currentVideo;
            this.playerState.video = currentVideo;
        }

        PlaybackView player() {
            return playerState.playbackView;
        }

        @Override
        public PlaybackView getPlayer() {
            return playerState.playbackView;
        }

        @Override
        public Video getVideo() {
            return currentVideo;
        }

        @Override
        public Context getContext() {
            return context;
        }

        @Override
        protected PlayerEventListener getMainController() {
            return mainController;
        }

        @Override
        protected <T extends PlayerEventListener> T getController(Class<T> clazz) {
            if (clazz.isInstance(suggestionsController)) {
                return clazz.cast(suggestionsController);
            }
            return null;
        }

        @Override
        protected PlayerData getPlayerData() {
            return mPlayerData;
        }

        @Override
        protected PlayerTweaksData getPlayerTweaksData() {
            return mPlayerTweaksData;
        }

        @Override
        protected GeneralData getGeneralData() {
            return mGeneralData;
        }
    }

    private final class TestSponsorBlockController extends SponsorBlockController {
        private final Context context;
        private final PlaybackViewState playerState;
        private Video currentVideo;

        TestSponsorBlockController(Context context, PlaybackViewState playerState) {
            this.context = context;
            this.playerState = playerState;
        }

        void setCurrentVideo(Video currentVideo) {
            this.currentVideo = currentVideo;
            this.playerState.video = currentVideo;
        }

        @Override
        public PlaybackView getPlayer() {
            return playerState.playbackView;
        }

        @Override
        public Video getVideo() {
            return currentVideo;
        }

        @Override
        public Context getContext() {
            return context;
        }

        @Override
        protected SponsorBlockData getSponsorBlockData() {
            return mSponsorBlockData;
        }

        @Override
        protected PlayerTweaksData getPlayerTweaksData() {
            return mPlayerTweaksData;
        }
    }

    private static final class PlaybackViewState implements InvocationHandler {
        private final PlaybackView playbackView;
        private final Map<Integer, Integer> buttonStates = new HashMap<>();
        private Video video;
        private long positionMs;
        private long durationMs = 120_000;
        private boolean engineInitialized = true;
        private boolean playWhenReady = true;
        private boolean playing = true;
        private boolean overlayShown;
        private boolean suggestionsShown;
        private boolean controlsShown;
        private boolean inPipMode;
        private boolean embed;
        private boolean engineBlocked;
        private boolean containsMedia = true;
        private float speed = 1f;
        private FormatItem videoFormat = FormatItem.VIDEO_HD_AVC_30;
        private FormatItem subtitleFormat = FormatItem.SUBTITLE_NONE;
        private List<FormatItem> videoFormats = new ArrayList<>(Arrays.asList(FormatItem.VIDEO_HD_AVC_30, FormatItem.VIDEO_SD_AVC_30));
        private int restartEngineCount;
        private int resetPlayerStateCount;
        private int setFormatCount;
        private int setPositionCount;

        PlaybackViewState() {
            playbackView = (PlaybackView) Proxy.newProxyInstance(
                    PlaybackView.class.getClassLoader(),
                    new Class<?>[]{PlaybackView.class},
                    this
            );
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) {
            String name = method.getName();

            if ("equals".equals(name)) {
                return proxy == args[0];
            }
            if ("hashCode".equals(name)) {
                return System.identityHashCode(proxy);
            }
            if ("toString".equals(name)) {
                return "PlaybackViewStateProxy";
            }

            switch (name) {
                case "setVideo":
                    video = (Video) args[0];
                    return null;
                case "getVideo":
                    return video;
                case "restartEngine":
                    restartEngineCount++;
                    return null;
                case "resetPlayerState":
                    resetPlayerStateCount++;
                    return null;
                case "setPositionMs":
                    positionMs = (Long) args[0];
                    setPositionCount++;
                    return null;
                case "getPositionMs":
                    return positionMs;
                case "getDurationMs":
                    return durationMs;
                case "setPlayWhenReady":
                    playWhenReady = (Boolean) args[0];
                    return null;
                case "getPlayWhenReady":
                    return playWhenReady;
                case "isPlaying":
                    return playing;
                case "isLoading":
                    return false;
                case "getVideoFormats":
                    return videoFormats;
                case "getAudioFormats":
                case "getSubtitleFormats":
                    return null;
                case "setFormat":
                    FormatItem formatItem = (FormatItem) args[0];
                    if (formatItem != null) {
                        if (formatItem.getType() == FormatItem.TYPE_VIDEO) {
                            videoFormat = formatItem;
                        } else if (formatItem.getType() == FormatItem.TYPE_SUBTITLE) {
                            subtitleFormat = formatItem;
                        }
                        setFormatCount++;
                    }
                    return null;
                case "getVideoFormat":
                    return videoFormat;
                case "getAudioFormat":
                    return null;
                case "getSubtitleFormat":
                    return subtitleFormat;
                case "isEngineInitialized":
                    return engineInitialized;
                case "reloadPlayback":
                case "blockEngine":
                case "setSpeed":
                case "setPitch":
                case "setVolume":
                case "setResizeMode":
                case "setZoomPercents":
                case "setAspectRatio":
                case "setRotationAngle":
                case "setVideoFlipEnabled":
                case "setVideoGravity":
                case "finish":
                case "finishReally":
                case "showBackground":
                case "showBackgroundColor":
                case "openSabr":
                case "openDash":
                case "openDashUrl":
                case "openHlsUrl":
                case "openUrlList":
                case "openMerged":
                case "updateSuggestions":
                case "removeSuggestions":
                case "focusSuggestedItem":
                case "resetSuggestedPosition":
                case "clearSuggestions":
                case "setChannelIcon":
                case "setSeekPreviewTitle":
                case "setNextTitle":
                case "showDebugInfo":
                case "showSubtitles":
                case "loadStoryboard":
                case "setTitle":
                case "showProgressBar":
                case "setSeekBarSegments":
                case "updateEndingTime":
                case "setChatReceiver":
                    return null;
                case "isEngineBlocked":
                    return engineBlocked;
                case "isInPIPMode":
                    return inPipMode;
                case "containsMedia":
                    return containsMedia;
                case "getSpeed":
                    return speed;
                case "getPitch":
                    return 1f;
                case "getVolume":
                    return 1f;
                case "getResizeMode":
                    return 0;
                case "showOverlay":
                    overlayShown = (Boolean) args[0];
                    return null;
                case "isOverlayShown":
                    return overlayShown;
                case "showSuggestions":
                    suggestionsShown = (Boolean) args[0];
                    return null;
                case "isSuggestionsShown":
                    return suggestionsShown;
                case "showControls":
                    controlsShown = (Boolean) args[0];
                    return null;
                case "isControlsShown":
                    return controlsShown;
                case "getButtonState":
                    return buttonStates.getOrDefault((Integer) args[0], PlayerUI.BUTTON_OFF);
                case "setButtonState":
                    buttonStates.put((Integer) args[0], (Integer) args[1]);
                    return null;
                case "getSuggestionsIndex":
                    return -1;
                case "getSuggestionsByIndex":
                    return null;
                case "isSuggestionsEmpty":
                    return true;
                case "isEmbed":
                    return embed;
            }

            return defaultValue(method.getReturnType());
        }

        private Object defaultValue(Class<?> returnType) {
            if (!returnType.isPrimitive()) {
                return null;
            }
            if (returnType == boolean.class) {
                return false;
            }
            if (returnType == long.class) {
                return 0L;
            }
            if (returnType == float.class) {
                return 0f;
            }
            if (returnType == double.class) {
                return 0d;
            }
            if (returnType == int.class) {
                return 0;
            }
            if (returnType == short.class) {
                return (short) 0;
            }
            if (returnType == byte.class) {
                return (byte) 0;
            }
            if (returnType == char.class) {
                return (char) 0;
            }
            return null;
        }
    }
}
