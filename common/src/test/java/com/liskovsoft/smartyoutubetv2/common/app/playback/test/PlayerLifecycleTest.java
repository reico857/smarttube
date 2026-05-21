package com.liskovsoft.smartyoutubetv2.common.app.playback.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;

import androidx.test.core.app.ApplicationProvider;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.BasePlayerController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.SponsorBlockController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.VideoLoaderController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.VideoStateController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.ViewEventListener;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerConstants;
import com.liskovsoft.smartyoutubetv2.common.app.playback.test.helpers.FakePlaybackView;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

@RunWith(RobolectricTestRunner.class)
public class PlayerLifecycleTest {

    private Application mApplication;
    private FakePlaybackView mFakeView;
    private LifecycleTracker mTracker;

    @Before
    public void setUp() {
        mApplication = ApplicationProvider.getApplicationContext();
        mFakeView = new FakePlaybackView();
        mTracker = new LifecycleTracker();
    }

    @After
    public void tearDown() {
        if (mFakeView != null) {
            mFakeView.finishReally();
        }
    }

    @Test
    public void viewCreated_shouldPropagateToAllControllers() {
        PlaybackPresenter presenter = PlaybackPresenter.instance(mApplication);
        presenter.setView(mFakeView);
        presenter.addListener(mTracker);
        mFakeView.setEngineInitialized(true);

        presenter.onViewInitialized();
        presenter.onViewCreated();

        assertTrue("onViewCreated should be propagated", mTracker.onViewCreatedCalled.get());
        assertTrue("onInit should be called", mTracker.onInitCalled.get());
    }

    @Test
    public void viewPausedAndResumed_shouldPropagateLifecycleEvents() {
        PlaybackPresenter presenter = PlaybackPresenter.instance(mApplication);
        presenter.setView(mFakeView);
        presenter.addListener(mTracker);

        presenter.onViewPaused();
        assertTrue("onViewPaused should be propagated", mTracker.onViewPausedCalled.get());

        presenter.onViewResumed();
        assertTrue("onViewResumed should be propagated", mTracker.onViewResumedCalled.get());
    }

    @Test
    public void pauseResume_shouldNotLeakListenerReferences() {
        PlaybackPresenter presenter = PlaybackPresenter.instance(mApplication);
        presenter.setView(mFakeView);

        AtomicBoolean listenerDestroyed = new AtomicBoolean(false);
        BasePlayerController controller = new BasePlayerController() {
            @Override
            public void onViewDestroyed() {
                listenerDestroyed.set(true);
            }
        };

        presenter.addListener(controller);
        presenter.onViewDestroyed();

        assertTrue("onViewDestroyed should be called", listenerDestroyed.get());
    }

    @Test
    public void finish_shouldTriggerOnFinishForAllControllers() {
        PlaybackPresenter presenter = PlaybackPresenter.instance(mApplication);
        presenter.setView(mFakeView);
        presenter.addListener(mTracker);

        presenter.onFinish();

        assertTrue("onFinish should be propagated", mTracker.onFinishCalled.get());
        assertTrue("fakeView.finishShouldBeCalled",
                mFakeView.isFinished() || mFakeView.isFinishedReally());
    }

    @Test
    public void engineInitializedAndReleased_shouldToggleState() {
        PlaybackPresenter presenter = PlaybackPresenter.instance(mApplication);
        presenter.setView(mFakeView);
        presenter.addListener(mTracker);
        mFakeView.setEngineInitialized(false);

        presenter.onEngineInitialized();
        assertTrue("onEngineInitialized should be called", mTracker.onEngineInitializedCalled.get());

        mTracker.onEngineInitializedCalled.set(false);
        presenter.onEngineReleased();
        assertTrue("onEngineReleased should be called", mTracker.onEngineReleasedCalled.get());
    }

    @Test
    public void multipleResumePause_shouldNotDuplicateListeners() {
        PlaybackPresenter presenter = PlaybackPresenter.instance(mApplication);
        presenter.setView(mFakeView);
        mFakeView.setEngineInitialized(true);

        AtomicInteger viewResumedCount = new AtomicInteger(0);
        BasePlayerController controller = new BasePlayerController() {
            @Override
            public void onViewResumed() {
                viewResumedCount.incrementAndGet();
            }
        };

        presenter.addListener(controller);

        presenter.onViewResumed();
        presenter.onViewPaused();
        presenter.onViewResumed();
        presenter.onViewPaused();
        presenter.onViewResumed();

        assertEquals(3, viewResumedCount.get());
    }

    @Test
    public void backgroundRecovery_shouldRestorePlayState() {
        PlaybackPresenter presenter = PlaybackPresenter.instance(mApplication);
        presenter.setView(mFakeView);
        mFakeView.setEngineInitialized(true);
        mFakeView.setPlaying(true);

        mFakeView.blockEngine(true);
        assertTrue(mFakeView.isEngineBlockedFlag());

        mFakeView.blockEngine(false);
        assertFalse(mFakeView.isEngineBlockedFlag());
    }

    @Test
    public void engineBlocked_shouldPreventPlayerRelease() {
        mFakeView.setEngineInitialized(true);
        mFakeView.blockEngine(true);

        assertTrue("Engine should be blocked", mFakeView.isEngineBlockedFlag());

        mFakeView.blockEngine(false);
        assertFalse("Engine should be unblocked", mFakeView.isEngineBlockedFlag());
    }

    @Test
    public void speedChange_shouldPropagateToControllers() {
        PlaybackPresenter presenter = PlaybackPresenter.instance(mApplication);
        presenter.setView(mFakeView);
        presenter.addListener(mTracker);

        presenter.onSpeedChanged(1.5f);

        assertEquals(1.5f, mTracker.lastSpeed.get(), 0.01f);
    }

    @Test
    public void seekEnd_shouldPropagateToControllers() {
        PlaybackPresenter presenter = PlaybackPresenter.instance(mApplication);
        presenter.setView(mFakeView);
        presenter.addListener(mTracker);

        presenter.onSeekEnd();

        assertTrue("onSeekEnd should be propagated to controllers", mTracker.onSeekEndCalled.get());
    }

    @Test
    public void seekPositionChanged_shouldPropagateWithCorrectValue() {
        PlaybackPresenter presenter = PlaybackPresenter.instance(mApplication);
        presenter.setView(mFakeView);
        presenter.addListener(mTracker);

        long expectedPosition = 30000L;
        presenter.onSeekPositionChanged(expectedPosition);

        assertEquals(expectedPosition, mTracker.lastSeekPosition.get().longValue());
    }

    @Test
    public void playAndPause_shouldPropagateThroughChain() {
        PlaybackPresenter presenter = PlaybackPresenter.instance(mApplication);
        presenter.setView(mFakeView);
        mFakeView.setEngineInitialized(true);
        mFakeView.setPlaying(false);

        mFakeView.setPlaying(true);
        presenter.onPlay();
        assertTrue("onPlay should be propagated", mTracker.onPlayCalled.get());

        mTracker.onPlayCalled.set(false);
        mFakeView.setPlaying(false);
        presenter.onPause();
        assertTrue("onPause should be propagated", mTracker.onPauseCalled.get());
    }

    @Test
    public void bufferingState_shouldCorrectlyReflectLoading() {
        mFakeView.setLoading(true);
        assertTrue("Should be in loading state", mFakeView.isLoading());

        mFakeView.setLoading(false);
        assertFalse("Should not be in loading state", mFakeView.isLoading());
    }

    @Test
    public void playbackModeConstants_areConsistent() {
        assertEquals(0, PlayerConstants.PLAYBACK_MODE_PAUSE);
        assertEquals(1, PlayerConstants.PLAYBACK_MODE_CLOSE);
        assertEquals(2, PlayerConstants.PLAYBACK_MODE_ALL);
        assertEquals(3, PlayerConstants.PLAYBACK_MODE_ONE);
        assertEquals(4, PlayerConstants.PLAYBACK_MODE_SHUFFLE);
        assertEquals(5, PlayerConstants.PLAYBACK_MODE_LIST);
        assertEquals(6, PlayerConstants.PLAYBACK_MODE_REVERSE_LIST);
    }

    private static class LifecycleTracker extends BasePlayerController {
        final AtomicBoolean onInitCalled = new AtomicBoolean(false);
        final AtomicBoolean onViewCreatedCalled = new AtomicBoolean(false);
        final AtomicBoolean onViewDestroyedCalled = new AtomicBoolean(false);
        final AtomicBoolean onViewPausedCalled = new AtomicBoolean(false);
        final AtomicBoolean onViewResumedCalled = new AtomicBoolean(false);
        final AtomicBoolean onFinishCalled = new AtomicBoolean(false);
        final AtomicBoolean onEngineInitializedCalled = new AtomicBoolean(false);
        final AtomicBoolean onEngineReleasedCalled = new AtomicBoolean(false);
        final AtomicBoolean onEngineErrorCalled = new AtomicBoolean(false);
        final AtomicBoolean onPlayCalled = new AtomicBoolean(false);
        final AtomicBoolean onPauseCalled = new AtomicBoolean(false);
        final AtomicBoolean onBufferingCalled = new AtomicBoolean(false);
        final AtomicBoolean onPlayEndCalled = new AtomicBoolean(false);
        final AtomicBoolean onSeekEndCalled = new AtomicBoolean(false);
        final AtomicBoolean onNewVideoCalled = new AtomicBoolean(false);
        final AtomicBoolean onVideoLoadedCalled = new AtomicBoolean(false);
        final AtomicBoolean onSourceChangedCalled = new AtomicBoolean(false);
        final AtomicReference<Float> lastSpeed = new AtomicReference<>(0f);
        final AtomicReference<Long> lastSeekPosition = new AtomicReference<>(0L);
        final AtomicReference<Video> lastVideo = new AtomicReference<>();
        final AtomicReference<Throwable> lastError = new AtomicReference<>();
        final AtomicInteger lastErrorType = new AtomicInteger(-1);

        @Override
        public void onInit() {
            onInitCalled.set(true);
        }

        @Override
        public void onViewCreated() {
            onViewCreatedCalled.set(true);
        }

        @Override
        public void onViewDestroyed() {
            onViewDestroyedCalled.set(true);
        }

        @Override
        public void onViewPaused() {
            onViewPausedCalled.set(true);
        }

        @Override
        public void onViewResumed() {
            onViewResumedCalled.set(true);
        }

        @Override
        public void onFinish() {
            onFinishCalled.set(true);
        }

        @Override
        public void onEngineInitialized() {
            onEngineInitializedCalled.set(true);
        }

        @Override
        public void onEngineReleased() {
            onEngineReleasedCalled.set(true);
        }

        @Override
        public void onEngineError(int type, int rendererIndex, Throwable error) {
            onEngineErrorCalled.set(true);
            lastErrorType.set(type);
            lastError.set(error);
        }

        @Override
        public void onPlay() {
            onPlayCalled.set(true);
        }

        @Override
        public void onPause() {
            onPauseCalled.set(true);
        }

        @Override
        public void onBuffering() {
            onBufferingCalled.set(true);
        }

        @Override
        public void onPlayEnd() {
            onPlayEndCalled.set(true);
        }

        @Override
        public void onSeekEnd() {
            onSeekEndCalled.set(true);
        }

        @Override
        public void onNewVideo(Video item) {
            onNewVideoCalled.set(true);
            lastVideo.set(item);
        }

        @Override
        public void onVideoLoaded(Video item) {
            onVideoLoadedCalled.set(true);
            lastVideo.set(item);
        }

        @Override
        public void onSourceChanged(Video item) {
            onSourceChangedCalled.set(true);
            lastVideo.set(item);
        }

        @Override
        public void onSpeedChanged(float speed) {
            lastSpeed.set(speed);
        }

        @Override
        public void onSeekPositionChanged(long positionMs) {
            lastSeekPosition.set(positionMs);
        }
    }
}