package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import com.liskovsoft.mediaserviceinterfaces.MediaItemService;
import com.liskovsoft.mediaserviceinterfaces.ServiceManager;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata;
import com.liskovsoft.mediaserviceinterfaces.data.SponsorSegment;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.BasePlayerController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerUI;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.SeekBarSegment;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.settings.SponsorBlockSettingsPresenter;
import com.liskovsoft.smartyoutubetv2.common.prefs.SponsorBlockData;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;
import io.reactivex.Observable;
import io.reactivex.disposables.Disposable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

public class SponsorBlockController extends BasePlayerController {
    private static final String TAG = SponsorBlockController.class.getSimpleName();
    private static final long POLL_INTERVAL_MS = 1_000;
    private static final int CONTENT_BLOCK_ID = 144;

    private MediaItemService mMediaItemService;
    private List<SponsorSegment> mOriginalSegments;
    private List<SponsorSegment> mActiveSegments;
    private Set<String> mSkippedSegmentIds = new HashSet<>();
    private long mLastSkipPosMs;
    private boolean mSkipExclude;
    private Disposable mSegmentsAction;
    private Observable<List<SponsorSegment>> mCachedSegmentsAction;
    private String mVideoId;
    
    // Seek state management
    private boolean mIsSeeking = false;
    private boolean mUserSeekInProgress = false;
    private long mLastUserSeekPositionMs = -1;
    private long mAutoSeekCooldownUntilMs = 0;
    private static final long AUTO_SEEK_COOLDOWN_MS = 2_000; // 2 seconds cooldown after seek
    private boolean mIsBuffering = false;
    private long mBufferingStartMs = 0;
    private static final long MAX_BUFFERING_WAIT_MS = 10_000; // 10 seconds max buffering wait

    public static class SegmentAction {
        public String segmentCategory;
        public int actionType;

        public static SegmentAction from(String spec) {
            if (spec == null) {
                return null;
            }

            String[] split = spec.split(",");

            if (split.length != 2) {
                return null;
            }

            String name = Helpers.parseStr(split[0]);
            int action = Helpers.parseInt(split[1]);

            return from(name, action);
        }

        public static SegmentAction from(String name, int action) {
            SegmentAction blockedSegment = new SegmentAction();
            blockedSegment.segmentCategory = name;
            blockedSegment.actionType = action;

            return blockedSegment;
        }

        @NonNull
        @Override
        public String toString() {
            return String.format("%s,%s", segmentCategory, actionType);
        }
    }

    @Override
    public void onInit() {
        ServiceManager service = YouTubeServiceManager.instance();
        mMediaItemService = service.getMediaItemService();
        Log.d(TAG, "SponsorBlockController initialized");
    }

    @Override
    public void onNewVideo(Video item) {
        mSkipExclude = false;
        mSkippedSegmentIds.clear();
        mLastSkipPosMs = 0;
        mLastUserSeekPositionMs = -1;
        mAutoSeekCooldownUntilMs = 0;
        mUserSeekInProgress = false;
        mIsSeeking = false;
        mIsBuffering = false;
        
        Log.d(TAG, "onNewVideo: " + (item != null ? item.videoId : "null"));
        
        if (getPlayer() != null) {
            getPlayer().setSeekBarSegments(null); // reset colors
        }
    }

    @Override
    public void onVideoLoaded(Video item) {
        disposeActions();

        if (getPlayer() == null) {
            return;
        }

        boolean enabled = getSponsorBlockData().isSponsorBlockEnabled() && checkVideo(item) && !isChannelExcluded(item.channelId);
        getPlayer().setButtonState(R.id.action_content_block, enabled ? PlayerUI.BUTTON_ON : PlayerUI.BUTTON_OFF);

        Log.d(TAG, "onVideoLoaded: enabled=" + enabled + ", video=" + (item != null ? item.videoId : "null"));

        if (enabled) {
            updateSponsorSegmentsAndWatch(item);
        }
    }

    @Override
    public void onMetadata(MediaItemMetadata metadata) {
        // Disable sponsor for the live streams.
        // Fix when using remote control.
        if (!getSponsorBlockData().isSponsorBlockEnabled() || !checkVideo(getPlayer().getVideo())) {
            disposeActions();
        } else if (isChannelExcluded(metadata.getChannelId())) { // got channel id. check the exclusions
            getPlayer().setButtonState(R.id.action_content_block, PlayerUI.BUTTON_OFF);
            disposeActions();
        }
    }

    @Override
    public void onEngineReleased() {
        Log.d(TAG, "onEngineReleased");
        disposeActions();
    }

    @Override
    public void onSeekStart() {
        Log.d(TAG, "onSeekStart: user seek in progress");
        mUserSeekInProgress = true;
        mIsSeeking = true;
        mAutoSeekCooldownUntilMs = System.currentTimeMillis() + AUTO_SEEK_COOLDOWN_MS;
    }

    @Override
    public void onSeekEnd() {
        Log.d(TAG, "onSeekEnd: seek completed, resetting state");
        mIsSeeking = false;
        mUserSeekInProgress = false;
        if (getPlayer() != null) {
            mLastUserSeekPositionMs = getPlayer().getPositionMs();
            Log.d(TAG, "onSeekEnd: new position=" + mLastUserSeekPositionMs);
        }
    }

    @Override
    public void onBuffering() {
        Log.d(TAG, "onBuffering: buffering started");
        mIsBuffering = true;
        mBufferingStartMs = System.currentTimeMillis();
    }

    @Override
    public void onPlay() {
        Log.d(TAG, "onPlay: playback resumed");
        if (mIsBuffering) {
            long bufferingDuration = System.currentTimeMillis() - mBufferingStartMs;
            Log.d(TAG, "onPlay: buffering ended, duration=" + bufferingDuration + "ms");
        }
        mIsBuffering = false;
    }

    @Override
    public void onPause() {
        Log.d(TAG, "onPause: playback paused");
    }

    @Override
    public void onButtonClicked(int buttonId, int buttonState) {
        if (buttonId == R.id.action_content_block) {
            List<SponsorSegment> foundSegments = findMatchedSegments(getPlayer().getPositionMs(), mOriginalSegments, true);

            if (foundSegments != null) {
                SponsorSegment lastSegment = foundSegments.get(foundSegments.size() - 1);
                Log.d(TAG, "Manual content block: skipping to " + lastSegment.getEndMs());
                setPositionMs(lastSegment.getEndMs());
            }
        }
    }

    @Override
    public void onButtonLongClicked(int buttonId, int buttonState) {
        if (buttonId == R.id.action_content_block) {
            SponsorBlockSettingsPresenter.instance(getContext()).show(() -> {
                if (getPlayer() != null) {
                    onVideoLoaded(getPlayer().getVideo());
                }
            });
        }
    }

    private boolean checkVideo(Video video) {
        // Important: Don't enable for live streams or upcoming videos
        if (video == null) {
            return false;
        }
        boolean isNotLiveOrUpcoming = !video.isLive && !video.isUpcoming;
        Log.d(TAG, "checkVideo: isLive=" + video.isLive + ", isUpcoming=" + video.isUpcoming + 
              ", result=" + isNotLiveOrUpcoming);
        return isNotLiveOrUpcoming;
    }

    private void updateSponsorSegmentsAndWatch(Video item) {
        if (item == null || item.videoId == null || item.isLive || getSponsorBlockData().getEnabledCategories().isEmpty()) {
            mActiveSegments = mOriginalSegments = null;
            mCachedSegmentsAction = null;
            Log.d(TAG, "updateSponsorSegmentsAndWatch: conditions not met, disabling");
            return;
        }

        if (!Helpers.equals(mVideoId, item.videoId) || mCachedSegmentsAction == null) {
            // NOTE: SponsorBlock (when happened java.net.SocketTimeoutException) could block whole application with Schedulers.io()
            // Because Schedulers.io() reuses blocked threads in RxJava 2: https://github.com/ReactiveX/RxJava/issues/6542
            mCachedSegmentsAction = mMediaItemService.getSponsorSegmentsObserve(item.videoId, getSponsorBlockData().getEnabledCategories())
                    .cache();
            mVideoId = item.videoId;
            Log.d(TAG, "updateSponsorSegmentsAndWatch: fetching segments for video=" + item.videoId);
        }

        mSegmentsAction = mCachedSegmentsAction
                .flatMap(this::startSponsorWatcher)
                .subscribe(
                        this::skipSegment,
                        error -> Log.d(TAG, "It's ok. Nothing to block in this video. Error msg: %s", error.getMessage())
                );
    }

    private Observable<Long> startSponsorWatcher(List<SponsorSegment> segments) {
        if (segments == null || segments.isEmpty()) {
            mActiveSegments = mOriginalSegments = null;
            Log.d(TAG, "startSponsorWatcher: no segments found");
            return Observable.empty();
        }

        mOriginalSegments = segments;
        mActiveSegments = new ArrayList<>(segments);
        
        Log.d(TAG, "startSponsorWatcher: loaded " + segments.size() + " segments");

        if (getSponsorBlockData().isColorMarkersEnabled()) {
            getPlayer().setSeekBarSegments(toSeekBarSegments(segments));
        }
        if (getSponsorBlockData().isActionsEnabled()) {
            // Warn. Try to not access player object here.
            // Or you'll get "Player is accessed on the wrong thread" error.
            return RxHelper.interval(POLL_INTERVAL_MS, TimeUnit.MILLISECONDS);
        } else {
            return Observable.empty();
        }
    }

    private void disposeActions() {
        RxHelper.disposeActions(mSegmentsAction);

        // Note, removes all segments at once.
        //getPlayer().setSeekBarSegments(null); // reset colors

        // Reset previously found segment (fix no dialog popup)
        mLastSkipPosMs = 0;
        mSkippedSegmentIds.clear();
        Log.d(TAG, "disposeActions: resources disposed");
    }

    private void skipSegment(long interval) {
        if (mActiveSegments == null || mActiveSegments.isEmpty() || getVideo() == null || !Helpers.equals(mVideoId, getVideo().videoId)) {
            disposeActions();
            return;
        }

        // Check if user seek is in progress - don't interfere
        if (mUserSeekInProgress || mIsSeeking) {
            Log.d(TAG, "skipSegment: user seek in progress, skipping auto skip");
            return;
        }

        // Check if we're in cooldown period after seek
        if (System.currentTimeMillis() < mAutoSeekCooldownUntilMs) {
            Log.d(TAG, "skipSegment: in auto seek cooldown period");
            return;
        }

        // Check if buffering - don't skip during buffering to avoid issues
        if (mIsBuffering) {
            long bufferingDuration = System.currentTimeMillis() - mBufferingStartMs;
            if (bufferingDuration < MAX_BUFFERING_WAIT_MS) {
                Log.d(TAG, "skipSegment: buffering in progress, waiting");
                return;
            }
            Log.d(TAG, "skipSegment: buffering timed out, proceeding");
        }

        // Fix looping messages at the end of the video (playback mode: pause at the end of the video)
        if (!getPlayer().isPlaying()) {
            return;
        }

        long positionMs = getPlayer().getPositionMs();
        long durationMs = getPlayer().getDurationMs();

        // Safety check - position shouldn't be near end of video
        if (positionMs >= durationMs - 100) {
            return;
        }

        List<SponsorSegment> foundSegments = findMatchedSegments(positionMs, mActiveSegments, false);

        if (foundSegments != null && !foundSegments.isEmpty()) {
            Log.d(TAG, "skipSegment: found " + foundSegments.size() + " segments at position " + positionMs);
            applyActions(foundSegments);
        }
    }

    private boolean isPositionInsideSegment(long positionMs, SponsorSegment segment, boolean fullMatch) {
        if (fullMatch) {
            return positionMs >= segment.getStartMs() && positionMs <= segment.getEndMs();
        } else {
            long windowSizeMs = (long) (2_000 * getPlayer().getSpeed());
            return positionMs >= segment.getStartMs() && positionMs <= Math.min(segment.getStartMs() + windowSizeMs, segment.getEndMs());
        }
    }

    private void simpleSkip(long skipPosMs, List<SponsorSegment> segments) {
        // Safety checks
        if (skipPosMs <= 0) {
            Log.d(TAG, "simpleSkip: invalid skip position " + skipPosMs);
            return;
        }

        // Check if this is the same position as last skip - avoid loop
        if (Math.abs(mLastSkipPosMs - skipPosMs) < 100) {
            Log.d(TAG, "simpleSkip: duplicate skip to same position, ignoring");
            return;
        }

        // Check if we already skipped this segment
        if (isAnySegmentSkipped(segments)) {
            Log.d(TAG, "simpleSkip: segment already skipped, ignoring");
            return;
        }

        // Mark segments as skipped
        markSegmentsAsSkipped(segments);

        Log.d(TAG, "simpleSkip: skipping from " + getPlayer().getPositionMs() + " to " + skipPosMs);
        
        mLastSkipPosMs = skipPosMs;
        mAutoSeekCooldownUntilMs = System.currentTimeMillis() + AUTO_SEEK_COOLDOWN_MS;
        
        setPositionMs(skipPosMs);
        closeTransparentDialog();
    }

    private void messageSkip(long skipPosMs, String category, List<SponsorSegment> segments) {
        // Safety checks
        if (skipPosMs <= 0) {
            Log.d(TAG, "messageSkip: invalid skip position " + skipPosMs);
            return;
        }

        // Check if this is the same position as last skip - avoid loop
        if (Math.abs(mLastSkipPosMs - skipPosMs) < 100) {
            Log.d(TAG, "messageSkip: duplicate skip to same position, ignoring");
            return;
        }

        // Check if we already skipped this segment
        if (isAnySegmentSkipped(segments)) {
            Log.d(TAG, "messageSkip: segment already skipped, ignoring");
            return;
        }

        // Mark segments as skipped
        markSegmentsAsSkipped(segments);

        Log.d(TAG, "messageSkip: skipping to " + skipPosMs + ", category=" + category);

        MessageHelpers.showMessage(getContext(),
                String.format("%s: %s", getContext().getString(R.string.content_block_provider), getContext().getString(R.string.msg_skipping_segment, category)));
        
        mLastSkipPosMs = skipPosMs;
        mAutoSeekCooldownUntilMs = System.currentTimeMillis() + AUTO_SEEK_COOLDOWN_MS;
        
        setPositionMs(skipPosMs);
        closeTransparentDialog();
    }

    private void confirmSkip(long skipPosMs, String category, List<SponsorSegment> segments) {
        // Safety checks
        if (skipPosMs <= 0) {
            Log.d(TAG, "confirmSkip: invalid skip position " + skipPosMs);
            return;
        }

        // Check if this is the same position as last skip - avoid loop
        if (Math.abs(mLastSkipPosMs - skipPosMs) < 100) {
            Log.d(TAG, "confirmSkip: duplicate skip to same position, ignoring");
            return;
        }

        // Check if we already skipped this segment
        if (isAnySegmentSkipped(segments)) {
            Log.d(TAG, "confirmSkip: segment already skipped, ignoring");
            return;
        }

        AppDialogPresenter dialogPresenter = AppDialogPresenter.instance(getContext());

        if (dialogPresenter.isDialogShown() || getPlayer().isSuggestionsShown()) {
            // Another dialog is opened. Don't distract a user.
            Log.d(TAG, "confirmSkip: another dialog is shown, skipping");
            return;
        }

        Log.d(TAG, "confirmSkip: showing dialog for skip to " + skipPosMs);

        getPlayer().showControls(false);

        OptionItem acceptOption = UiOptionItem.from(
                getContext().getString(R.string.confirm_segment_skip, category),
                option -> {
                    // return to previous dialog or close if no other dialogs in stack
                    dialogPresenter.goBack();
                    // Mark segments as skipped only when user confirms
                    markSegmentsAsSkipped(segments);
                    mLastSkipPosMs = skipPosMs;
                    mAutoSeekCooldownUntilMs = System.currentTimeMillis() + AUTO_SEEK_COOLDOWN_MS;
                    setPositionMs(skipPosMs);
                }
        );

        dialogPresenter.appendSingleButton(acceptOption);
        dialogPresenter.setCloseTimeoutMs((long) ((skipPosMs - getPlayer().getPositionMs()) * getPlayer().getSpeed()));

        dialogPresenter.enableTransparent(true);
        dialogPresenter.enableOverlay(true);
        dialogPresenter.enableExpandable(false);
        dialogPresenter.setId(CONTENT_BLOCK_ID);
        dialogPresenter.showDialog(getContext().getString(R.string.content_block_provider));
    }

    private boolean isAnySegmentSkipped(List<SponsorSegment> segments) {
        for (SponsorSegment segment : segments) {
            String segmentId = getSegmentId(segment);
            if (mSkippedSegmentIds.contains(segmentId)) {
                return true;
            }
        }
        return false;
    }

    private void markSegmentsAsSkipped(List<SponsorSegment> segments) {
        for (SponsorSegment segment : segments) {
            String segmentId = getSegmentId(segment);
            mSkippedSegmentIds.add(segmentId);
            Log.d(TAG, "markSegmentsAsSkipped: marked segment " + segmentId + " as skipped");
        }
        
        // Also remove from active segments if enabled
        if (getSponsorBlockData().isDontSkipSegmentAgainEnabled() && mActiveSegments != null) {
            mActiveSegments.removeAll(segments);
        }
    }

    private String getSegmentId(SponsorSegment segment) {
        return segment.getCategory() + "_" + segment.getStartMs() + "_" + segment.getEndMs();
    }

    private List<SeekBarSegment> toSeekBarSegments(List<SponsorSegment> segments) {
        if (segments == null) {
            return null;
        }

        List<SeekBarSegment> result = new ArrayList<>();

        for (SponsorSegment sponsorSegment : segments) {
            if (!getSponsorBlockData().isColorMarkerEnabled(sponsorSegment.getCategory())) {
                continue;
            }

            SeekBarSegment seekBarSegment = new SeekBarSegment();
            float startRatio = (float) sponsorSegment.getStartMs() / getPlayer().getDurationMs(); // Range: [0, 1]
            float endRatio = (float) sponsorSegment.getEndMs() / getPlayer().getDurationMs(); // Range: [0, 1]
            seekBarSegment.startProgress = startRatio;
            seekBarSegment.endProgress = endRatio;
            seekBarSegment.color = ContextCompat.getColor(getContext(), getSponsorBlockData().getColorRes(sponsorSegment.getCategory()));
            result.add(seekBarSegment);
        }

        return result;
    }

    /**
     * Sponsor block fix. Position may exceed real media length.
     */
    private void setPositionMs(long positionMs) {
        long durationMs = getPlayer().getDurationMs();
        long safePosition = Math.min(positionMs, durationMs);
        
        Log.d(TAG, "setPositionMs: seeking to " + safePosition);
        
        getPlayer().setPositionMs(safePosition);
    }

    /**
     * @param fullMatch Match only the beginning or the full segment length
     */
    private List<SponsorSegment> findMatchedSegments(long positionMs, List<SponsorSegment> segments, boolean fullMatch) {
        if (segments == null) {
            return null;
        }

        List<SponsorSegment> foundSegment = null;

        for (SponsorSegment segment : segments) {
            int action = getSponsorBlockData().getAction(segment.getCategory());
            boolean isSkipAction = action == SponsorBlockData.ACTION_SKIP_ONLY ||
                    action == SponsorBlockData.ACTION_SKIP_WITH_TOAST;
            if (foundSegment == null) {
                if (isPositionInsideSegment(positionMs, segment, fullMatch)) {
                    foundSegment = new ArrayList<>();
                    foundSegment.add(segment);

                    // Action grouping aren't supported for dialogs
                    if (!isSkipAction) {
                        break;
                    }
                }
            } else {
                SponsorSegment lastSegment = foundSegment.get(foundSegment.size() - 1);
                if (isSkipAction && isPositionInsideSegment(lastSegment.getEndMs() + 3_000, segment, fullMatch)) {
                    foundSegment.add(segment);
                }
            }
        }

        return foundSegment;
    }

    private void applyActions(List<SponsorSegment> foundSegments) {
        if (getPlayer() == null || foundSegments == null || foundSegments.isEmpty()) {
            return;
        }

        SponsorSegment lastSegment = foundSegments.get(foundSegments.size() - 1);

        Integer resId = getSponsorBlockData().getLocalizedRes(lastSegment.getCategory());
        String skipMessage = resId != null ? getContext().getString(resId) : lastSegment.getCategory();

        int type = getSponsorBlockData().getAction(lastSegment.getCategory());

        long skipPosMs = lastSegment.getEndMs();
        // Fix infinite skip loop by ignoring short segments. TextureView has a seek bug.
        long skipDurationMs = Math.min(skipPosMs, getPlayer().getDurationMs()) - getPlayer().getPositionMs();
        boolean isDurationIgnored = (skipDurationMs < 10_000 && getPlayerTweaksData().isTextureViewEnabled())
                || (skipDurationMs < getSponsorBlockData().getIgnoredDurationMs());

        Log.d(TAG, "applyActions: type=" + type + ", skipPos=" + skipPosMs + 
              ", skipDuration=" + skipDurationMs + ", ignored=" + isDurationIgnored);

        if (!isDurationIgnored) {
            if (type == SponsorBlockData.ACTION_SKIP_ONLY || getPlayer().isInPIPMode() || Utils.isScreenOff(getContext()) || isEmbedPlayer()) {
                simpleSkip(skipPosMs, foundSegments);
            } else if (type == SponsorBlockData.ACTION_SKIP_WITH_TOAST) {
                messageSkip(skipPosMs, skipMessage, foundSegments);
            } else if (type == SponsorBlockData.ACTION_SHOW_DIALOG) {
                confirmSkip(skipPosMs, skipMessage, foundSegments);
            }
        } else {
            Log.d(TAG, "applyActions: duration too short, marking as skipped without seeking");
            markSegmentsAsSkipped(foundSegments);
        }
    }

    private void closeTransparentDialog() {
        AppDialogPresenter dialogPresenter = AppDialogPresenter.instance(getContext());

        if (dialogPresenter.isDialogShown() && dialogPresenter.getId() == CONTENT_BLOCK_ID) {
            dialogPresenter.closeDialog();
        }
    }

    private boolean isChannelExcluded(String channelId) {
        return !mSkipExclude && getSponsorBlockData().isChannelExcluded(channelId);
    }
}