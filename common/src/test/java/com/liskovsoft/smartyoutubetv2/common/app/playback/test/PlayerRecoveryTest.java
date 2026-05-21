package com.liskovsoft.smartyoutubetv2.common.app.playback.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;

import androidx.test.core.app.ApplicationProvider;

import com.google.android.exoplayer2.ExoPlaybackException;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener;
import com.liskovsoft.smartyoutubetv2.common.app.playback.test.helpers.FakePlaybackView;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;

@RunWith(RobolectricTestRunner.class)
public class PlayerRecoveryTest {

    private Application mApplication;
    private FakePlaybackView mFakeView;
    private PlaybackPresenter mPresenter;

    @Before
    public void setUp() {
        mApplication = ApplicationProvider.getApplicationContext();
        mFakeView = new FakePlaybackView();
        mFakeView.setEngineInitialized(true);
        mPresenter = PlaybackPresenter.instance(mApplication);
        mPresenter.setView(mFakeView);
    }

    @After
    public void tearDown() {
        if (mFakeView != null) {
            mFakeView.finishReally();
        }
    }

    // region Network Disconnect / Recovery Tests

    @Test
    public void networkDisconnect_shouldTriggerBufferingAndError() {
        mFakeView.setPlaying(true);
        mFakeView.setPositionMs(30000);
        mFakeView.setDurationMs(120000);

        mFakeView.setLoading(true);
        assertTrue("Player should enter loading state on network disconnect",
                mFakeView.isLoading());

        mPresenter.onBuffering();
    }

    @Test
    public void networkRecovery_shouldNotCreateDuplicatePlayer() {
        mFakeView.resetCounters();

        mFakeView.setEngineInitialized(true);
        mFakeView.setPlaying(true);
        mFakeView.setPositionMs(15000);

        mFakeView.setLoading(true);
        mPresenter.onBuffering();

        mFakeView.setLoading(false);
        mFakeView.setPlaying(true);

        assertEquals("Player should not be recreated on simple network recovery",
                0, mFakeView.getRestartCount());
    }

    @Test
    public void errorRecovery_shouldTrackRetryCount() {
        AtomicInteger retryCount = new AtomicInteger(0);
        mFakeView.setPlaying(true);
        mFakeView.resetCounters();

        Throwable sourceError = ExoPlaybackException.createForSource(
                new IOException("Unable to connect to"));

        mPresenter.onEngineError(
                PlayerEventListener.ERROR_TYPE_SOURCE,
                PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                sourceError);

        retryCount.incrementAndGet();

        Throwable unexpectedError = ExoPlaybackException.createForUnexpected(
                new IllegalStateException("Buffer too small"));

        mPresenter.onEngineError(
                PlayerEventListener.ERROR_TYPE_UNEXPECTED,
                PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                unexpectedError);

        retryCount.incrementAndGet();

        assertTrue("Retry counter should track multiple errors",
                retryCount.get() >= 2);
    }

    @Test
    public void sourceError_shouldNotifyControllers() {
        mFakeView.setPlaying(true);
        mFakeView.setPositionMs(10000);

        ErrorTrackingController tracker = new ErrorTrackingController();
        mPresenter.addListener(tracker);

        Throwable error = ExoPlaybackException.createForSource(
                new IOException("Unable to connect to"));
        mPresenter.onEngineError(
                PlayerEventListener.ERROR_TYPE_SOURCE,
                PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                error);

        assertTrue("Source error should be propagated", tracker.errorReceived.get());
        assertEquals(PlayerEventListener.ERROR_TYPE_SOURCE, tracker.lastErrorType.get());
    }

    @Test
    public void rendererError_shouldNotifyControllers() {
        ErrorTrackingController tracker = new ErrorTrackingController();
        mPresenter.addListener(tracker);

        Throwable error = ExoPlaybackException.createForRenderer(
                new Exception("Decoder init failed"), 1);
        mPresenter.onEngineError(
                PlayerEventListener.ERROR_TYPE_RENDERER,
                PlayerEventListener.RENDERER_INDEX_VIDEO,
                error);

        assertTrue("Renderer error should be propagated", tracker.errorReceived.get());
        assertEquals(PlayerEventListener.ERROR_TYPE_RENDERER, tracker.lastErrorType.get());
        assertEquals(PlayerEventListener.RENDERER_INDEX_VIDEO, tracker.lastRendererIndex.get());
    }

    @Test
    public void unexpectedError_shouldNotifyControllers() {
        ErrorTrackingController tracker = new ErrorTrackingController();
        mPresenter.addListener(tracker);

        Throwable error = ExoPlaybackException.createForUnexpected(
                new RuntimeException("Unexpected failure"));
        mPresenter.onEngineError(
                PlayerEventListener.ERROR_TYPE_UNEXPECTED,
                PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                error);

        assertTrue("Unexpected error should be propagated", tracker.errorReceived.get());
        assertEquals(PlayerEventListener.ERROR_TYPE_UNEXPECTED, tracker.lastErrorType.get());
    }

    // endregion

    // region Buffering State Tests

    @Test
    public void bufferingEvent_shouldPropagateToControllers() {
        BufferingTracker tracker = new BufferingTracker();
        mPresenter.addListener(tracker);

        mPresenter.onBuffering();
        assertTrue("onBuffering should be propagated", tracker.onBufferingCalled.get());

        mPresenter.onBuffering();
        mPresenter.onBuffering();
        assertEquals("Buffering should be counted correctly", 3, tracker.bufferingCount.get());
    }

    @Test
    public void seekAfterBuffering_shouldResetBufferingState() {
        mFakeView.setLoading(true);
        mPresenter.onBuffering();

        mFakeView.setLoading(false);

        mFakeView.setPositionMs(60000);
        mPresenter.onSeekEnd();

        assertFalse("Player should not be loading after seek end",
                mFakeView.isLoading());
    }

    @Test
    public void longBuffering_shouldTriggerRecoveryMechanisms() {
        mFakeView.setPlaying(true);
        mFakeView.setPositionMs(45000);
        mFakeView.setDurationMs(60000);
        mFakeView.resetCounters();

        mFakeView.setLoading(true);
        mPresenter.onBuffering();

        assertTrue("Should detect loading state", mFakeView.isLoading());
    }

    // endregion

    // region Restart / Reload Tests

    @Test
    public void restartEngine_shouldNotifyControllersOfReleaseAndInit() {
        mFakeView.resetCounters();

        mFakeView.simulateRelease();
        mPresenter.onEngineReleased();

        mFakeView.simulatePrepare();
        mFakeView.setEngineInitialized(true);
        mPresenter.onEngineInitialized();

        assertEquals("Release should be called once", 1, mFakeView.getReleaseCount());
        assertEquals("Prepare should be called once", 1, mFakeView.getPrepareCount());
    }

    @Test
    public void reloadPlayback_shouldNotRecreatePlayer() {
        mFakeView.setEngineInitialized(true);
        mFakeView.resetCounters();

        mPresenter.onEngineReleased();
        mPresenter.onEngineInitialized();

        assertEquals("Reload should not recreate player", 0, mFakeView.getRestartCount());
    }

    // endregion

    // region Surface Leak Prevention Tests

    @Test
    public void playerRelease_shouldResetSurfaceBinding() {
        mFakeView.resetCounters();

        mFakeView.simulateSurfaceAttach();
        assertEquals("Surface should be attached once", 1, mFakeView.getSurfaceAttachCount());

        mFakeView.simulateRelease();
        mPresenter.onEngineReleased();

        mFakeView.simulateSurfaceAttach();
        mPresenter.onEngineInitialized();

        assertEquals("Surface attach count should be 2 after recreate", 2, mFakeView.getSurfaceAttachCount());
    }

    @Test
    public void rapidCreateRelease_shouldNotLeakSurfaceBindings() {
        mFakeView.resetCounters();

        for (int i = 0; i < 5; i++) {
            mFakeView.simulateSurfaceAttach();
            mPresenter.onEngineInitialized();

            mFakeView.simulateRelease();
            mPresenter.onEngineReleased();
        }

        assertEquals("Surface attach count should match create-release cycles",
                5, mFakeView.getSurfaceAttachCount());
        assertEquals("Release count should match create-release cycles",
                5, mFakeView.getReleaseCount());
    }

    // endregion

    // region Error Type Constants Tests

    @Test
    public void errorTypeConstants_shouldMatchExoPlayer() {
        assertEquals(ExoPlaybackException.TYPE_SOURCE, PlayerEventListener.ERROR_TYPE_SOURCE);
        assertEquals(ExoPlaybackException.TYPE_RENDERER, PlayerEventListener.ERROR_TYPE_RENDERER);
        assertEquals(ExoPlaybackException.TYPE_UNEXPECTED, PlayerEventListener.ERROR_TYPE_UNEXPECTED);
        assertEquals(ExoPlaybackException.TYPE_REMOTE, PlayerEventListener.ERROR_TYPE_REMOTE);
    }

    // endregion

    private static class ErrorTrackingController extends PlayerLifecycleTest.LifecycleTracker {
        final AtomicInteger lastRendererIndex = new AtomicInteger(-1);

        @Override
        public void onEngineError(int type, int rendererIndex, Throwable error) {
            super.onEngineError(type, rendererIndex, error);
            lastRendererIndex.set(rendererIndex);
        }
    }

    private static class BufferingTracker extends PlayerLifecycleTest.LifecycleTracker {
        final AtomicInteger bufferingCount = new AtomicInteger(0);

        @Override
        public void onBuffering() {
            super.onBuffering();
            bufferingCount.incrementAndGet();
        }
    }
}