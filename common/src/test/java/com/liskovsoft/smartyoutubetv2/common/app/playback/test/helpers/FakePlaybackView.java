package com.liskovsoft.smartyoutubetv2.common.app.playback.test.helpers;

import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.ChatReceiver;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.SeekBarSegment;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

public class FakePlaybackView implements PlaybackView {
    private Video mVideo;
    private long mPositionMs;
    private long mDurationMs = 60000;
    private boolean mPlayWhenReady;
    private boolean mPlaying;
    private boolean mLoading;
    private boolean mEngineInitialized;
    private boolean mEngineBlocked;
    private boolean mInPIPMode;
    private boolean mContainsMedia;
    private boolean mOverlayShown;
    private boolean mSuggestionsShown;
    private boolean mControlsShown;
    private boolean mDebugInfoShown;
    private boolean mSubtitlesShown;
    private boolean mProgressBarShown;
    private boolean mFinished;
    private boolean mFinishedReally;
    private float mSpeed = 1.0f;
    private float mPitch = 1.0f;
    private float mVolume = 1.0f;
    private int mResizeMode;
    private int mZoomPercents = 100;
    private float mAspectRatio;
    private int mRotationAngle;
    private boolean mVideoFlipEnabled;
    private int mVideoGravity;
    private String mBackgroundUrl;
    private int mBackgroundColorResId;
    private boolean mIsEmbed = true;
    private FormatItem mVideoFormat;
    private FormatItem mAudioFormat;
    private FormatItem mSubtitleFormat;
    private List<SeekBarSegment> mSeekBarSegments;

    private int mRestartCount;
    private int mReloadCount;
    private int mReleaseCount;
    private int mPrepareCount;
    private int mSurfaceAttachCount;
    private int mResetPlayerStateCount;
    private boolean mPlayerStateReset;
    private String mLastOpenedDashUrl;
    private String mLastOpenedHlsUrl;
    private List<List<String>> mOpenedUrlLists = new ArrayList<>();

    @Override
    public void openSabr(MediaItemFormatInfo formatInfo) {
    }

    @Override
    public void openDash(MediaItemFormatInfo formatInfo) {
    }

    @Override
    public void openDash(InputStream dashManifest) {
    }

    @Override
    public void openDashUrl(String dashManifestUrl) {
        mLastOpenedDashUrl = dashManifestUrl;
    }

    @Override
    public void openHlsUrl(String hlsPlaylistUrl) {
        mLastOpenedHlsUrl = hlsPlaylistUrl;
    }

    @Override
    public void openUrlList(List<String> urlList) {
        mOpenedUrlLists.add(new ArrayList<>(urlList));
    }

    @Override
    public void openMerged(MediaItemFormatInfo formatInfo, String hlsPlaylistUrl) {
    }

    @Override
    public void openMerged(InputStream dashManifest, String hlsPlaylistUrl) {
    }

    @Override
    public void setVideo(Video item) {
        mVideo = item;
    }

    @Override
    public Video getVideo() {
        return mVideo;
    }

    @Override
    public long getPositionMs() {
        return mPositionMs;
    }

    @Override
    public void setPositionMs(long positionMs) {
        mPositionMs = positionMs;
    }

    @Override
    public long getDurationMs() {
        return mDurationMs;
    }

    @Override
    public void setPlayWhenReady(boolean play) {
        mPlayWhenReady = play;
    }

    @Override
    public boolean getPlayWhenReady() {
        return mPlayWhenReady;
    }

    @Override
    public boolean isPlaying() {
        return mPlaying;
    }

    @Override
    public boolean isLoading() {
        return mLoading;
    }

    @Override
    public void finish() {
        mFinished = true;
    }

    @Override
    public void finishReally() {
        mFinishedReally = true;
    }

    @Override
    public void showBackground(String url) {
        mBackgroundUrl = url;
    }

    @Override
    public void showBackgroundColor(int colorResId) {
        mBackgroundColorResId = colorResId;
    }

    @Override
    public void resetPlayerState() {
        mResetPlayerStateCount++;
        mPlayerStateReset = true;
    }

    @Override
    public boolean isEmbed() {
        return mIsEmbed;
    }

    @Override
    public boolean isEngineInitialized() {
        return mEngineInitialized;
    }

    @Override
    public void restartEngine() {
        mRestartCount++;
    }

    @Override
    public void reloadPlayback() {
        mReloadCount++;
    }

    @Override
    public void blockEngine(boolean block) {
        mEngineBlocked = block;
    }

    @Override
    public boolean isEngineBlocked() {
        return mEngineBlocked;
    }

    @Override
    public boolean isInPIPMode() {
        return mInPIPMode;
    }

    @Override
    public boolean containsMedia() {
        return mContainsMedia;
    }

    @Override
    public void setSpeed(float speed) {
        mSpeed = speed;
    }

    @Override
    public float getSpeed() {
        return mSpeed;
    }

    @Override
    public void setPitch(float pitch) {
        mPitch = pitch;
    }

    @Override
    public float getPitch() {
        return mPitch;
    }

    @Override
    public void setVolume(float volume) {
        mVolume = volume;
    }

    @Override
    public float getVolume() {
        return mVolume;
    }

    @Override
    public void setResizeMode(int mode) {
        mResizeMode = mode;
    }

    @Override
    public int getResizeMode() {
        return mResizeMode;
    }

    @Override
    public void setZoomPercents(int percents) {
        mZoomPercents = percents;
    }

    @Override
    public void setAspectRatio(float ratio) {
        mAspectRatio = ratio;
    }

    @Override
    public void setRotationAngle(int angle) {
        mRotationAngle = angle;
    }

    @Override
    public void setVideoFlipEnabled(boolean enabled) {
        mVideoFlipEnabled = enabled;
    }

    @Override
    public void setVideoGravity(int gravity) {
        mVideoGravity = gravity;
    }

    @Override
    public List<FormatItem> getVideoFormats() {
        return null;
    }

    @Override
    public List<FormatItem> getAudioFormats() {
        return null;
    }

    @Override
    public List<FormatItem> getSubtitleFormats() {
        return null;
    }

    @Override
    public void setFormat(FormatItem option) {
    }

    @Override
    public FormatItem getVideoFormat() {
        return mVideoFormat;
    }

    @Override
    public FormatItem getAudioFormat() {
        return mAudioFormat;
    }

    @Override
    public FormatItem getSubtitleFormat() {
        return mSubtitleFormat;
    }

    @Override
    public void updateSuggestions(VideoGroup group) {
    }

    @Override
    public void removeSuggestions(VideoGroup group) {
    }

    @Override
    public int getSuggestionsIndex(VideoGroup group) {
        return 0;
    }

    @Override
    public VideoGroup getSuggestionsByIndex(int index) {
        return null;
    }

    @Override
    public void focusSuggestedItem(int index) {
    }

    @Override
    public void focusSuggestedItem(Video video) {
    }

    @Override
    public void resetSuggestedPosition() {
    }

    @Override
    public boolean isSuggestionsEmpty() {
        return false;
    }

    @Override
    public void clearSuggestions() {
    }

    @Override
    public void showOverlay(boolean show) {
        mOverlayShown = show;
    }

    @Override
    public boolean isOverlayShown() {
        return mOverlayShown;
    }

    @Override
    public void showSuggestions(boolean show) {
        mSuggestionsShown = show;
    }

    @Override
    public boolean isSuggestionsShown() {
        return mSuggestionsShown;
    }

    @Override
    public void showControls(boolean show) {
        mControlsShown = show;
    }

    @Override
    public boolean isControlsShown() {
        return mControlsShown;
    }

    @Override
    public int getButtonState(int buttonId) {
        return 0;
    }

    @Override
    public void setButtonState(int buttonId, int buttonState) {
    }

    @Override
    public void setChannelIcon(String iconUrl) {
    }

    @Override
    public void setSeekPreviewTitle(String title) {
    }

    @Override
    public void setNextTitle(Video nextVideo) {
    }

    @Override
    public void showDebugInfo(boolean show) {
        mDebugInfoShown = show;
    }

    @Override
    public void showSubtitles(boolean show) {
        mSubtitlesShown = show;
    }

    @Override
    public void loadStoryboard() {
    }

    @Override
    public void setTitle(String title) {
    }

    @Override
    public void showProgressBar(boolean show) {
        mProgressBarShown = show;
    }

    @Override
    public void setSeekBarSegments(List<SeekBarSegment> segments) {
        mSeekBarSegments = segments;
    }

    @Override
    public void updateEndingTime() {
    }

    @Override
    public void setChatReceiver(ChatReceiver chatReceiver) {
    }

    // Test helper getters/setters

    public void setPlaying(boolean playing) {
        mPlaying = playing;
    }

    public void setLoading(boolean loading) {
        mLoading = loading;
    }

    public void setEngineInitialized(boolean engineInitialized) {
        mEngineInitialized = engineInitialized;
    }

    public void setDurationMs(long durationMs) {
        mDurationMs = durationMs;
    }

    public void setContainsMedia(boolean containsMedia) {
        mContainsMedia = containsMedia;
    }

    public void setEmbed(boolean embed) {
        mIsEmbed = embed;
    }

    public void setInPIPMode(boolean inPIPMode) {
        mInPIPMode = inPIPMode;
    }

    public void setVideoFormat(FormatItem videoFormat) {
        mVideoFormat = videoFormat;
    }

    public void setAudioFormat(FormatItem audioFormat) {
        mAudioFormat = audioFormat;
    }

    public void setSubtitleFormat(FormatItem subtitleFormat) {
        mSubtitleFormat = subtitleFormat;
    }

    // Counter getters

    public int getRestartCount() {
        return mRestartCount;
    }

    public int getReloadCount() {
        return mReloadCount;
    }

    public int getReleaseCount() {
        return mReleaseCount;
    }

    public int getPrepareCount() {
        return mPrepareCount;
    }

    public int getResetPlayerStateCount() {
        return mResetPlayerStateCount;
    }

    public int getSurfaceAttachCount() {
        return mSurfaceAttachCount;
    }

    public boolean isPlayerStateReset() {
        return mPlayerStateReset;
    }

    public String getLastOpenedDashUrl() {
        return mLastOpenedDashUrl;
    }

    public String getLastOpenedHlsUrl() {
        return mLastOpenedHlsUrl;
    }

    public List<List<String>> getOpenedUrlLists() {
        return mOpenedUrlLists;
    }

    public boolean isFinished() {
        return mFinished;
    }

    public boolean isFinishedReally() {
        return mFinishedReally;
    }

    public boolean isProgressBarShown() {
        return mProgressBarShown;
    }

    public List<SeekBarSegment> getSeekBarSegments() {
        return mSeekBarSegments;
    }

    public String getBackgroundUrl() {
        return mBackgroundUrl;
    }

    public boolean isEngineInitializedFlag() {
        return mEngineInitialized;
    }

    public boolean isEngineBlockedFlag() {
        return mEngineBlocked;
    }

    public void incrementSurfaceAttach() {
        mSurfaceAttachCount++;
    }

    public void incrementRelease() {
        mReleaseCount++;
    }

    public void incrementPrepare() {
        mPrepareCount++;
    }

    public void resetCounters() {
        mRestartCount = 0;
        mReloadCount = 0;
        mReleaseCount = 0;
        mPrepareCount = 0;
        mSurfaceAttachCount = 0;
        mResetPlayerStateCount = 0;
        mPlayerStateReset = false;
    }

    public void simulateSurfaceAttach() {
        incrementSurfaceAttach();
    }

    public void simulatePrepare() {
        incrementPrepare();
        mContainsMedia = true;
    }

    public void simulateRelease() {
        incrementRelease();
        mContainsMedia = false;
    }
}