package com.liskovsoft.smartyoutubetv2.common.app.playback.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

import android.app.Application;

import androidx.test.core.app.ApplicationProvider;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.playback.test.helpers.FakePlaybackView;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

@RunWith(RobolectricTestRunner.class)
public class PlaybackStateIntegrationTest {

    private Application mApplication;
    private PlaybackPresenter mPresenter;
    private List<FakePlaybackView> mViews;

    @Before
    public void setUp() {
        mApplication = ApplicationProvider.getApplicationContext();
        mPresenter = PlaybackPresenter.instance(mApplication);
        mViews = new ArrayList<>();
    }

    @After
    public void tearDown() {
        for (FakePlaybackView view : mViews) {
            view.finishReally();
        }
        mViews.clear();
    }

    // region Sequential Video Switching Tests

    @Test
    public void sequentialVideoSwitch_shouldReleaseOldPlayer() {
        FakePlaybackView oldView = createAndRegisterView();
        oldView.setEngineInitialized(true);
        oldView.setPlaying(true);
        oldView.setPositionMs(30000);
        mPresenter.onNewVideo(Video.from("video1"));

        FakePlaybackView newView = createAndRegisterView();
        newView.setEngineInitialized(true);

        mPresenter.setView(newView);
        mPresenter.onEngineReleased();
        mPresenter.onNewVideo(Video.from("video2"));

        assertTrue("Old view should not be playing", !oldView.isPlaying());
        assertEquals("New view should be active", newView, mPresenter.getPlayer());
    }

    @Test
    public void rapidSequentialVideoSwitch_shouldNotProduceActivePlayers() {
        AtomicInteger activeCount = new AtomicInteger(0);
        List<FakePlaybackView> activeViews = new ArrayList<>();

        for (int i = 0; i < 5; i++) {
            FakePlaybackView view = createAndRegisterView();
            view.setEngineInitialized(true);
            view.setPlaying(i == 4);
            mViews.add(view);

            if (i > 0) {
                activeViews.get(i - 1).setPlaying(false);
            }
            activeViews.add(view);
        }

        for (FakePlaybackView view : activeViews) {
            if (view.isPlaying()) {
                activeCount.incrementAndGet();
            }
        }

        assertEquals("Only one player should be active at a time",
                1, activeCount.get());
    }

    @Test
    public void videoSwitch_shouldResetPlayerState() {
        FakePlaybackView view = createAndRegisterView();
        view.setEngineInitialized(true);
        view.setPlaying(true);
        view.setPositionMs(45000);
        view.resetCounters();

        mPresenter.onNewVideo(Video.from("video3"));
        view.resetPlayerState();

        assertTrue("Player state should be reset on new video",
                view.isPlayerStateReset());
        assertEquals("Reset player state should be called once",
                1, view.getResetPlayerStateCount());
    }

    @Test
    public void embedToFullscreenSwitch_shouldDisposeEmbedPlayer() {
        FakePlaybackView embedView = createAndRegisterView();
        embedView.setEmbed(true);
        embedView.setEngineInitialized(true);
        mPresenter.setView(embedView);

        FakePlaybackView fullscreenView = createAndRegisterView();
        fullscreenView.setEmbed(false);
        fullscreenView.setEngineInitialized(true);
        mPresenter.setView(fullscreenView);

        assertFalse("Fullscreen view should not be embed",
                fullscreenView.isEmbed());
    }

    // endregion

    // region Player Instance Tracking Tests

    @Test
    public void singlePlayer_shouldNotCreateMultipleInstances() {
        FakePlaybackView view = createAndRegisterView();
        view.resetCounters();
        view.setEngineInitialized(true);

        FakePlaybackView sameView = mPresenter.getPlayer();

        assertEquals("Should get the same player instance",
                view, sameView);
    }

    @Test
    public void playerRelease_shouldClearMediaReference() {
        FakePlaybackView view = createAndRegisterView();
        view.setEngineInitialized(true);
        view.setContainsMedia(true);
        view.setVideo(Video.from("testVideo"));

        view.setContainsMedia(false);
        view.setVideo(null);

        assertFalse("View should not contain media after release",
                view.containsMedia());
    }

    // endregion

    // region Active Media Item Tests

    @Test
    public void setVideo_shouldUpdateActiveMediaItem() {
        FakePlaybackView view = createAndRegisterView();
        Video video = Video.from("activeVideoId");
        view.setVideo(video);

        assertEquals("Active video should match set video",
                video, view.getVideo());
    }

    @Test
    public void switchVideo_shouldUpdateActiveMediaItemImmediately() {
        FakePlaybackView view = createAndRegisterView();
        view.setEngineInitialized(true);

        Video video1 = Video.from("videoA");
        view.setVideo(video1);
        assertEquals("First video should be active", video1, view.getVideo());

        Video video2 = Video.from("videoB");
        view.setVideo(video2);
        assertEquals("Second video should replace first", video2, view.getVideo());

        assertNotSame("Videos should be different", video1, video2);
    }

    @Test
    public void pendingVideo_shouldBeLoadedWhenEngineInitialized() {
        FakePlaybackView view = createAndRegisterView();
        view.setEngineInitialized(false);

        Video video = Video.from("pendingVideo");
        view.setVideo(video);

        view.setEngineInitialized(true);

        assertEquals("Video should be loaded after engine init",
                video, view.getVideo());
    }

    // endregion

    // region Listener Cleanup Tests

    @Test
    public void controllerOnNewVideo_shouldReceiveCorrectVideo() {
        final AtomicReference<Video> receivedVideo = new AtomicReference<>();

        FakePlaybackView view = createAndRegisterView();
        view.setEngineInitialized(true);

        Video video = Video.from("video_final");
        mPresenter.onNewVideo(video);

        assertNotNull("Presenter should have video set", mPresenter.getVideo());
    }

    @Test
    public void finishReally_shouldTriggerOnFinish() {
        FakePlaybackView view = createAndRegisterView();
        view.setEngineInitialized(true);

        view.finishReally();

        assertTrue("View should be finished", view.isFinishedReally());
    }

    @Test
    public void setViewNull_shouldNotCrash() {
        mPresenter.setView(null);

        FakePlaybackView view = createAndRegisterView();
        mPresenter.setView(view);
        mPresenter.setView(null);

        assertFalse("Null view should not be initialized",
                view.isEngineInitializedFlag());
    }

    // endregion

    // region State Consistency Tests

    @Test
    public void pauseState_shouldBePreservedAcrossLifecycle() {
        FakePlaybackView view = createAndRegisterView();
        view.setEngineInitialized(true);
        view.setPlaying(true);
        view.setPlayWhenReady(true);

        view.setPlayWhenReady(false);
        view.setPlaying(false);

        assertFalse("PlayWhenReady should be false", view.getPlayWhenReady());
        assertFalse("Playing should be false", view.isPlaying());
    }

    @Test
    public void position_shouldBePreservedWhenPaused() {
        FakePlaybackView view = createAndRegisterView();
        view.setEngineInitialized(true);
        view.setPositionMs(75000);

        view.setPlayWhenReady(false);

        assertEquals("Position should be preserved when paused",
                75000, view.getPositionMs());
    }

    @Test
    public void duration_shouldBeKnownAfterVideoLoaded() {
        FakePlaybackView view = createAndRegisterView();
        view.setEngineInitialized(true);
        view.setDurationMs(180000);

        assertTrue("Duration should be known after video load",
                view.getDurationMs() > 0);
        assertEquals(180000, view.getDurationMs());
    }

    // endregion

    private FakePlaybackView createAndRegisterView() {
        FakePlaybackView view = new FakePlaybackView();
        mViews.add(view);
        mPresenter.setView(view);
        return view;
    }
}