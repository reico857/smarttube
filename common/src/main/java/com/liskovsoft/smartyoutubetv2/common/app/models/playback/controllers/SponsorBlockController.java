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
import com.liskovsoft.smartyoutubetv2.common.exoplayer.controller.ExoPlayerController;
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
    private static final long SEEK_TOLERANCE_MS = 1_000;
    private static final int CONTENT_BLOCK_ID = 144;
    private MediaItemService mMediaItemService;
    private List<SponsorSegment> mOriginalSegments;
    private List<SponsorSegment> mActiveSegments;
    private long mLastSkipPosMs;
    private boolean mSkipExclude;
    private Disposable mSegmentsAction;
    private Observable<List<SponsorSegment>> mCachedSegmentsAction;
    private String mVideoId;
    private final Set<String> mHandledSegmentKeys = new HashSet<>();
    private List<SponsorSegment> mPendingSeekSegments;
    private long mPendingSeekTargetMs = -1;
    private String mPendingSeekSource = ExoPlayerController.SEEK_SOURCE_UNKNOWN;
    private boolean mIsUserSeeking;
    private long mLastUserSeekPositionMs = -1;
    private long mUserOverrideSegmentStartMs = -1;
    private long mUserOverrideSegmentEndMs = -1;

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
    }

    @Override
    public void onNewVideo(Video item) {
        mSkipExclude = false;
        resetSessionState();
        if (getPlayer() != null) {
            getPlayer().setSeekBarSegments(null);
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

        Log.d(TAG, "video loaded: enabled=%s videoId=%s live=%s durationMs=%s", enabled,
                item != null ? item.videoId : null, item != null && item.isLive, getPlayer().getDurationMs());

        if (enabled) {
            updateSponsorSegmentsAndWatch(item);
        }
    }

    @Override
    public void onMetadata(MediaItemMetadata metadata) {
        Video video = getVideo();
        boolean enabled = getSponsorBlockData().isSponsorBlockEnabled() && checkVideo(video);

        if (!enabled) {
            Log.d(TAG, "metadata disabled sponsor block: videoId=%s live=%s upcoming=%s",
                    video != null ? video.videoId : null, video != null && video.isLive, video != null && video.isUpcoming);
            disposeActions();
            if (getPlayer() != null) {
                getPlayer().setButtonState(R.id.action_content_block, PlayerUI.BUTTON_OFF);
            }
        } else if (isChannelExcluded(metadata.getChannelId())) {
            getPlayer().setButtonState(R.id.action_content_block, PlayerUI.BUTTON_OFF);
            disposeActions();
        }
    }

    @Override
    public void onEngineReleased() {
        disposeActions();
    }

    @Override
    public void onSeekPositionChanged(long positionMs) {
        if (getPlayer() == null) {
            return;
        }

        mIsUserSeeking = true;
        mLastUserSeekPositionMs = positionMs;
        Log.d(TAG, "user seek: positionMs=%s currentMs=%s pendingAutoTargetMs=%s segmentState=%s",
                positionMs, getPlayer().getPositionMs(), mPendingSeekTargetMs, describeSegments(mPendingSeekSegments));
    }

    @Override
    public void onSeekEnd() {
        if (getPlayer() == null) {
            return;
        }

        if (getPlayer().isSeeking()) {
            Log.d(TAG, "seek callback while UI seeking: currentMs=%s pendingSource=%s pendingTargetMs=%s",
                    getPlayer().getPositionMs(), mPendingSeekSource, mPendingSeekTargetMs);
            return;
        }

        long positionMs = getPlayer().getPositionMs();

        if (mPendingSeekTargetMs >= 0) {
            completePendingSeek(positionMs);
            return;
        }

        if (mIsUserSeeking) {
            finalizeUserSeek(positionMs, "callback");
            return;
        }

        clearUserOverrideIfNeeded(positionMs);
        Log.d(TAG, "seek callback: source=%s currentMs=%s buffering=%s", mPendingSeekSource, positionMs, getPlayer().isLoading());
    }

    @Override
    public void onButtonClicked(int buttonId, int buttonState) {
        if (buttonId == R.id.action_content_block) {
            List<SponsorSegment> foundSegments = findMatchedSegments(getPlayer().getPositionMs(), mOriginalSegments, true, false);

            if (foundSegments != null) {
                SponsorSegment lastSegment = foundSegments.get(foundSegments.size() - 1);
                Log.d(TAG, "manual sponsor block seek: currentMs=%s targetMs=%s segments=%s",
                        getPlayer().getPositionMs(), lastSegment.getEndMs(), describeSegments(foundSegments));
                markSegmentsHandled(foundSegments);
                requestSkip(lastSegment.getEndMs(), ExoPlayerController.SEEK_SOURCE_SPONSOR_BLOCK_MANUAL, foundSegments);
                return;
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
        return video != null && !video.isLive && !video.isUpcoming;
    }

    private void updateSponsorSegmentsAndWatch(Video item) {
        if (item == null || item.videoId == null || item.isLive || getSponsorBlockData().getEnabledCategories().isEmpty()) {
            mActiveSegments = mOriginalSegments = null;
            mCachedSegmentsAction = null;
            resetSeekTracking();
            return;
        }

        if (!Helpers.equals(mVideoId, item.videoId) || mCachedSegmentsAction == null) {
            resetSessionState();
            mCachedSegmentsAction = mMediaItemService.getSponsorSegmentsObserve(item.videoId, getSponsorBlockData().getEnabledCategories())
                    .cache();
            mVideoId = item.videoId;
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
            return Observable.empty();
        }

        mOriginalSegments = segments;
        mActiveSegments = new ArrayList<>(segments);

        Log.d(TAG, "segments loaded: videoId=%s count=%s segments=%s", mVideoId, segments.size(), describeSegments(segments));

        if (getSponsorBlockData().isColorMarkersEnabled()) {
            getPlayer().setSeekBarSegments(toSeekBarSegments(segments));
        }
        if (getSponsorBlockData().isActionsEnabled()) {
            return RxHelper.interval(POLL_INTERVAL_MS, TimeUnit.MILLISECONDS);
        } else {
            return Observable.empty();
        }
    }

    private void disposeActions() {
        RxHelper.disposeActions(mSegmentsAction);
        mLastSkipPosMs = 0;
        resetSeekTracking();
    }

    private void skipSegment(long interval) {
        if (mActiveSegments == null || mActiveSegments.isEmpty() || getVideo() == null || !Helpers.equals(mVideoId, getVideo().videoId)) {
            disposeActions();
            return;
        }

        if (!getPlayer().isPlaying()) {
            return;
        }

        syncSeekState();

        if (mPendingSeekTargetMs >= 0) {
            Log.d(TAG, "skip suppressed: pending auto seek source=%s targetMs=%s currentMs=%s buffering=%s",
                    mPendingSeekSource, mPendingSeekTargetMs, getPlayer().getPositionMs(), getPlayer().isLoading());
            return;
        }

        if (mIsUserSeeking || getPlayer().isSeeking()) {
            Log.d(TAG, "skip suppressed: user seek active currentMs=%s userSeekMs=%s buffering=%s",
                    getPlayer().getPositionMs(), mLastUserSeekPositionMs, getPlayer().isLoading());
            return;
        }

        processAutoSkip(getPlayer().getPositionMs(), "poll");
    }

    private void processAutoSkip(long positionMs, String trigger) {
        if (isUserOverrideActive(positionMs)) {
            Log.d(TAG, "skip suppressed: user override currentMs=%s overrideStartMs=%s overrideEndMs=%s trigger=%s",
                    positionMs, mUserOverrideSegmentStartMs, mUserOverrideSegmentEndMs, trigger);
            return;
        }

        List<SponsorSegment> foundSegments = findMatchedSegments(positionMs, mActiveSegments, false, true);

        if (foundSegments == null) {
            return;
        }

        Log.d(TAG, "auto seek trigger: trigger=%s currentMs=%s buffering=%s segments=%s",
                trigger, positionMs, getPlayer().isLoading(), describeSegments(foundSegments));
        applyActions(foundSegments, positionMs);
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
        if (mLastSkipPosMs == skipPosMs) {
            return;
        }

        requestSkip(skipPosMs, ExoPlayerController.SEEK_SOURCE_SPONSOR_BLOCK_AUTO, segments);
        closeTransparentDialog();
    }

    private void messageSkip(long skipPosMs, String category, List<SponsorSegment> segments) {
        if (mLastSkipPosMs == skipPosMs) {
            return;
        }

        MessageHelpers.showMessage(getContext(),
                String.format("%s: %s", getContext().getString(R.string.content_block_provider), getContext().getString(R.string.msg_skipping_segment, category)));
        requestSkip(skipPosMs, ExoPlayerController.SEEK_SOURCE_SPONSOR_BLOCK_AUTO, segments);
        closeTransparentDialog();
    }

    private void confirmSkip(long skipPosMs, String category, List<SponsorSegment> segments) {
        if (mLastSkipPosMs == skipPosMs) {
            return;
        }

        AppDialogPresenter dialogPresenter = AppDialogPresenter.instance(getContext());

        if (dialogPresenter.isDialogShown() || getPlayer().isSuggestionsShown()) {
            return;
        }

        getPlayer().showControls(false);

        OptionItem acceptOption = UiOptionItem.from(
                getContext().getString(R.string.confirm_segment_skip, category),
                option -> {
                    dialogPresenter.goBack();
                    markSegmentsHandled(segments);
                    requestSkip(skipPosMs, ExoPlayerController.SEEK_SOURCE_SPONSOR_BLOCK_AUTO, segments);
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
            float startRatio = (float) sponsorSegment.getStartMs() / getPlayer().getDurationMs();
            float endRatio = (float) sponsorSegment.getEndMs() / getPlayer().getDurationMs();
            seekBarSegment.startProgress = startRatio;
            seekBarSegment.endProgress = endRatio;
            seekBarSegment.color = ContextCompat.getColor(getContext(), getSponsorBlockData().getColorRes(sponsorSegment.getCategory()));
            result.add(seekBarSegment);
        }

        return result;
    }

    private void setPositionMs(long positionMs, String seekSource) {
        long durationMs = getPlayer().getDurationMs();
        long targetMs = Math.min(positionMs, durationMs);
        getPlayer().setPositionMs(targetMs, seekSource);
    }

    private List<SponsorSegment> findMatchedSegments(long positionMs, List<SponsorSegment> segments, boolean fullMatch, boolean skipHandled) {
        if (segments == null) {
            return null;
        }

        List<SponsorSegment> foundSegment = null;

        for (SponsorSegment segment : segments) {
            if (skipHandled && isSegmentHandled(segment)) {
                continue;
            }

            int action = getSponsorBlockData().getAction(segment.getCategory());
            boolean isSkipAction = action == SponsorBlockData.ACTION_SKIP_ONLY ||
                    action == SponsorBlockData.ACTION_SKIP_WITH_TOAST;
            if (foundSegment == null) {
                if (isPositionInsideSegment(positionMs, segment, fullMatch)) {
                    foundSegment = new ArrayList<>();
                    foundSegment.add(segment);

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

    private void applyActions(List<SponsorSegment> foundSegments, long positionMs) {
        if (getPlayer() == null || foundSegments == null) {
            mLastSkipPosMs = 0;
            return;
        }

        SponsorSegment lastSegment = foundSegments.get(foundSegments.size() - 1);

        Integer resId = getSponsorBlockData().getLocalizedRes(lastSegment.getCategory());
        String skipMessage = resId != null ? getContext().getString(resId) : lastSegment.getCategory();

        int type = getSponsorBlockData().getAction(lastSegment.getCategory());

        long skipPosMs = lastSegment.getEndMs();
        long skipDurationMs = Math.min(skipPosMs, getPlayer().getDurationMs()) - positionMs;
        boolean isDurationIgnored = (skipDurationMs < 10_000 && getPlayerTweaksData().isTextureViewEnabled())
                || (skipDurationMs < getSponsorBlockData().getIgnoredDurationMs());

        if (isDurationIgnored) {
            Log.d(TAG, "skip ignored: currentMs=%s targetMs=%s skipDurationMs=%s segments=%s",
                    positionMs, skipPosMs, skipDurationMs, describeSegments(foundSegments));
            return;
        }

        if (type == SponsorBlockData.ACTION_SKIP_ONLY || getPlayer().isInPIPMode() || Utils.isScreenOff(getContext()) || isEmbedPlayer()) {
            markSegmentsHandled(foundSegments);
            simpleSkip(skipPosMs, foundSegments);
        } else if (type == SponsorBlockData.ACTION_SKIP_WITH_TOAST) {
            markSegmentsHandled(foundSegments);
            messageSkip(skipPosMs, skipMessage, foundSegments);
        } else if (type == SponsorBlockData.ACTION_SHOW_DIALOG) {
            confirmSkip(skipPosMs, skipMessage, foundSegments);
        }

        mLastSkipPosMs = skipPosMs;
    }

    private void requestSkip(long skipPosMs, String seekSource, List<SponsorSegment> segments) {
        long durationMs = getPlayer().getDurationMs();
        long targetMs = Math.min(skipPosMs, durationMs);

        mPendingSeekTargetMs = targetMs;
        mPendingSeekSource = seekSource;
        mPendingSeekSegments = segments != null ? new ArrayList<>(segments) : null;

        Log.d(TAG, "seek request: source=%s targetMs=%s currentMs=%s buffering=%s segments=%s",
                seekSource, targetMs, getPlayer().getPositionMs(), getPlayer().isLoading(), describeSegments(segments));
        setPositionMs(targetMs, seekSource);
    }

    private void completePendingSeek(long positionMs) {
        boolean reachedTarget = Math.abs(positionMs - mPendingSeekTargetMs) <= SEEK_TOLERANCE_MS || positionMs >= mPendingSeekTargetMs;
        Log.d(TAG, "seek processed: source=%s targetMs=%s currentMs=%s buffering=%s segments=%s reachedTarget=%s",
                mPendingSeekSource, mPendingSeekTargetMs, positionMs, getPlayer().isLoading(), describeSegments(mPendingSeekSegments), reachedTarget);

        List<SponsorSegment> completedSegments = mPendingSeekSegments;
        mPendingSeekSegments = null;
        mPendingSeekTargetMs = -1;
        mPendingSeekSource = ExoPlayerController.SEEK_SOURCE_UNKNOWN;

        if (completedSegments != null && reachedTarget && getSponsorBlockData().isDontSkipSegmentAgainEnabled()) {
            mActiveSegments.removeAll(completedSegments);
        }

        clearUserOverrideIfNeeded(positionMs);

        if (reachedTarget) {
            processAutoSkip(positionMs, "seek_processed");
        }
    }

    private void syncSeekState() {
        if (getPlayer() == null) {
            return;
        }

        if (mIsUserSeeking && !getPlayer().isSeeking()) {
            finalizeUserSeek(getPlayer().getPositionMs(), "poll");
        } else {
            clearUserOverrideIfNeeded(getPlayer().getPositionMs());
        }
    }

    private void finalizeUserSeek(long positionMs, String trigger) {
        mIsUserSeeking = false;
        mLastUserSeekPositionMs = positionMs;

        List<SponsorSegment> foundSegments = findMatchedSegments(positionMs, mOriginalSegments, true, false);

        if (foundSegments == null) {
            clearUserOverride();
            Log.d(TAG, "user seek finished: trigger=%s currentMs=%s segmentState=none buffering=%s",
                    trigger, positionMs, getPlayer().isLoading());
            return;
        }

        SponsorSegment firstSegment = foundSegments.get(0);
        SponsorSegment lastSegment = foundSegments.get(foundSegments.size() - 1);
        mUserOverrideSegmentStartMs = firstSegment.getStartMs();
        mUserOverrideSegmentEndMs = lastSegment.getEndMs();

        Log.d(TAG, "user seek finished: trigger=%s currentMs=%s overrideStartMs=%s overrideEndMs=%s segments=%s",
                trigger, positionMs, mUserOverrideSegmentStartMs, mUserOverrideSegmentEndMs, describeSegments(foundSegments));
    }

    private boolean isUserOverrideActive(long positionMs) {
        clearUserOverrideIfNeeded(positionMs);
        return mUserOverrideSegmentStartMs >= 0 && positionMs >= mUserOverrideSegmentStartMs - SEEK_TOLERANCE_MS
                && positionMs <= mUserOverrideSegmentEndMs + SEEK_TOLERANCE_MS;
    }

    private void clearUserOverrideIfNeeded(long positionMs) {
        if (mUserOverrideSegmentStartMs < 0) {
            return;
        }

        if (positionMs < mUserOverrideSegmentStartMs - SEEK_TOLERANCE_MS || positionMs > mUserOverrideSegmentEndMs + SEEK_TOLERANCE_MS) {
            Log.d(TAG, "user override cleared: currentMs=%s overrideStartMs=%s overrideEndMs=%s",
                    positionMs, mUserOverrideSegmentStartMs, mUserOverrideSegmentEndMs);
            clearUserOverride();
        }
    }

    private void clearUserOverride() {
        mUserOverrideSegmentStartMs = -1;
        mUserOverrideSegmentEndMs = -1;
    }

    private void resetSeekTracking() {
        mPendingSeekSegments = null;
        mPendingSeekTargetMs = -1;
        mPendingSeekSource = ExoPlayerController.SEEK_SOURCE_UNKNOWN;
        mIsUserSeeking = false;
        mLastUserSeekPositionMs = -1;
        clearUserOverride();
    }

    private void resetSessionState() {
        resetSeekTracking();
        mHandledSegmentKeys.clear();
        mLastSkipPosMs = 0;
    }

    private void markSegmentsHandled(List<SponsorSegment> segments) {
        if (segments == null) {
            return;
        }

        for (SponsorSegment segment : segments) {
            mHandledSegmentKeys.add(toSegmentKey(segment));
        }
    }

    private boolean isSegmentHandled(SponsorSegment segment) {
        return mHandledSegmentKeys.contains(toSegmentKey(segment));
    }

    private String toSegmentKey(SponsorSegment segment) {
        return String.format("%s:%s:%s", segment.getCategory(), segment.getStartMs(), segment.getEndMs());
    }

    private String describeSegments(List<SponsorSegment> segments) {
        if (segments == null || segments.isEmpty()) {
            return "[]";
        }

        StringBuilder builder = new StringBuilder("[");

        for (int i = 0; i < segments.size(); i++) {
            SponsorSegment segment = segments.get(i);
            builder.append(segment.getCategory())
                    .append(':')
                    .append(segment.getStartMs())
                    .append('-')
                    .append(segment.getEndMs());
            if (i < segments.size() - 1) {
                builder.append(", ");
            }
        }

        return builder.append(']').toString();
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
