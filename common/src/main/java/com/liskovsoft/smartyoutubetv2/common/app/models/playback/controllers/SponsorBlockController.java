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
    private static final long AUTO_SKIP_COOLDOWN_MS = 2_000;
    private static final long USER_SEEK_SUPPRESS_MS = 3_000;
    private static final long SEGMENT_GROUP_GAP_MS = 3_000;
    private MediaItemService mMediaItemService;
    private List<SponsorSegment> mOriginalSegments;
    private List<SponsorSegment> mActiveSegments;
    private long mLastSkipPosMs;
    private boolean mSkipExclude;
    private Disposable mSegmentsAction;
    private Observable<List<SponsorSegment>> mCachedSegmentsAction;
    private String mVideoId;
    private volatile boolean mUserSeeking;
    private volatile long mUserSeekTimeMs;
    private volatile boolean mAutoSeekInProgress;
    private volatile long mLastAutoSeekTimeMs;
    private final Set<Long> mSkippedSegmentEndPositions = new HashSet<>();
    private volatile boolean mIsBufferingAfterAutoSeek;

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
        mUserSeeking = false;
        mAutoSeekInProgress = false;
        mIsBufferingAfterAutoSeek = false;
        mSkippedSegmentEndPositions.clear();
        if (getPlayer() != null) {
            getPlayer().setSeekBarSegments(null);
        }
        Log.d(TAG, "onNewVideo: videoId=%s, reset all seek states", item != null ? item.videoId : null);
    }

    @Override
    public void onVideoLoaded(Video item) {
        disposeActions();

        if (getPlayer() == null) {
            return;
        }

        boolean enabled = getSponsorBlockData().isSponsorBlockEnabled() && checkVideo(item) && !isChannelExcluded(item.channelId);
        getPlayer().setButtonState(R.id.action_content_block, enabled ? PlayerUI.BUTTON_ON : PlayerUI.BUTTON_OFF);

        if (enabled) {
            updateSponsorSegmentsAndWatch(item);
        }

        Log.d(TAG, "onVideoLoaded: videoId=%s, enabled=%s, isLive=%s", item != null ? item.videoId : null, enabled, item != null && item.isLive);
    }

    @Override
    public void onMetadata(MediaItemMetadata metadata) {
        if (!getSponsorBlockData().isSponsorBlockEnabled() || !checkVideo(getPlayer().getVideo())) {
            disposeActions();
            Log.d(TAG, "onMetadata: disabled, disposing actions");
        } else if (isChannelExcluded(metadata.getChannelId())) {
            getPlayer().setButtonState(R.id.action_content_block, PlayerUI.BUTTON_OFF);
            disposeActions();
            Log.d(TAG, "onMetadata: channel excluded, disposing actions");
        }
    }

    @Override
    public void onEngineReleased() {
        disposeActions();
    }

    @Override
    public void onSeekPositionChanged(long positionMs) {
        mUserSeeking = true;
        mUserSeekTimeMs = System.currentTimeMillis();
        mAutoSeekInProgress = false;
        mIsBufferingAfterAutoSeek = false;
        Log.d(TAG, "User seek detected: positionMs=%d, auto-seek suppressed", positionMs);
    }

    @Override
    public void onSeekEnd() {
        if (mUserSeeking) {
            mUserSeeking = false;
            mSkippedSegmentEndPositions.clear();
            Log.d(TAG, "User seek ended, auto-seek re-enabled, skipped positions cleared");
        }
        if (mAutoSeekInProgress) {
            mAutoSeekInProgress = false;
            Log.d(TAG, "Auto-seek completed, auto-seek flag cleared");
        }
    }

    @Override
    public void onPlay() {
        if (mIsBufferingAfterAutoSeek) {
            mIsBufferingAfterAutoSeek = false;
            mAutoSeekInProgress = false;
            Log.d(TAG, "Playback resumed after auto-seek buffering, auto-seek flag cleared");
        }
    }

    @Override
    public void onBuffering() {
        Log.d(TAG, "onBuffering: userSeeking=%s, autoSeekInProgress=%s, positionMs=%d",
                mUserSeeking, mAutoSeekInProgress, getPlayer() != null ? getPlayer().getPositionMs() : -1);
    }

    @Override
    public void onButtonClicked(int buttonId, int buttonState) {
        if (buttonId == R.id.action_content_block) {
            List<SponsorSegment> foundSegments = findMatchedSegments(getPlayer().getPositionMs(), mOriginalSegments, true);

            if (foundSegments != null) {
                SponsorSegment lastSegment = foundSegments.get(foundSegments.size() - 1);
                setPositionMs(lastSegment.getEndMs());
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
        return video != null && !video.isLive;
    }

    private void updateSponsorSegmentsAndWatch(Video item) {
        if (item == null || item.videoId == null || item.isLive || getSponsorBlockData().getEnabledCategories().isEmpty()) {
            mActiveSegments = mOriginalSegments = null;
            mCachedSegmentsAction = null;
            Log.d(TAG, "updateSponsorSegmentsAndWatch: skipped, item=%s, isLive=%s, categories empty=%s",
                    item != null ? item.videoId : null, item != null && item.isLive, getSponsorBlockData().getEnabledCategories().isEmpty());
            return;
        }

        if (!Helpers.equals(mVideoId, item.videoId) || mCachedSegmentsAction == null) {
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

        Log.d(TAG, "startSponsorWatcher: %d segments loaded", segments.size());
        for (SponsorSegment seg : segments) {
            Log.d(TAG, "  segment: category=%s, start=%d, end=%d", seg.getCategory(), seg.getStartMs(), seg.getEndMs());
        }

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
        mAutoSeekInProgress = false;
        mIsBufferingAfterAutoSeek = false;
        mSkippedSegmentEndPositions.clear();
    }

    private boolean isUserSeekActive() {
        if (!mUserSeeking) {
            return false;
        }
        if (System.currentTimeMillis() - mUserSeekTimeMs > USER_SEEK_SUPPRESS_MS) {
            mUserSeeking = false;
            Log.d(TAG, "User seek suppress expired, re-enabling auto-skip");
            return false;
        }
        return true;
    }

    private boolean isInAutoSkipCooldown() {
        long elapsed = System.currentTimeMillis() - mLastAutoSeekTimeMs;
        if (elapsed < AUTO_SKIP_COOLDOWN_MS) {
            Log.d(TAG, "Auto-skip cooldown active, %dms remaining", AUTO_SKIP_COOLDOWN_MS - elapsed);
            return true;
        }
        return false;
    }

    private void skipSegment(long interval) {
        if (mActiveSegments == null || mActiveSegments.isEmpty() || getVideo() == null || !Helpers.equals(mVideoId, getVideo().videoId)) {
            disposeActions();
            return;
        }

        if (isUserSeekActive()) {
            Log.d(TAG, "skipSegment: suppressed, user seek in progress");
            return;
        }

        if (mAutoSeekInProgress) {
            Log.d(TAG, "skipSegment: suppressed, auto-seek already in progress");
            return;
        }

        if (isInAutoSkipCooldown()) {
            return;
        }

        if (!getPlayer().isPlaying() && !mIsBufferingAfterAutoSeek) {
            return;
        }

        long positionMs = getPlayer().getPositionMs();

        List<SponsorSegment> foundSegments = findMatchedSegments(positionMs, mActiveSegments, false);

        if (foundSegments != null) {
            SponsorSegment lastSegment = foundSegments.get(foundSegments.size() - 1);
            long skipPosMs = lastSegment.getEndMs();

            if (mSkippedSegmentEndPositions.contains(skipPosMs)) {
                Log.d(TAG, "skipSegment: segment end %d already skipped, preventing loop", skipPosMs);
                if (getSponsorBlockData().isDontSkipSegmentAgainEnabled()) {
                    mActiveSegments.removeAll(foundSegments);
                }
                return;
            }

            Log.d(TAG, "skipSegment: positionMs=%d, found %d segments, skipPosMs=%d, categories=%s",
                    positionMs, foundSegments.size(), skipPosMs, describeSegments(foundSegments));
        }

        applyActions(foundSegments);

        if (foundSegments != null && getSponsorBlockData().isDontSkipSegmentAgainEnabled()) {
            mActiveSegments.removeAll(foundSegments);
        }
    }

    private String describeSegments(List<SponsorSegment> segments) {
        if (segments == null) return "null";
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < segments.size(); i++) {
            SponsorSegment s = segments.get(i);
            if (i > 0) sb.append(", ");
            sb.append(s.getCategory()).append("(").append(s.getStartMs()).append("-").append(s.getEndMs()).append(")");
        }
        sb.append("]");
        return sb.toString();
    }

    private boolean isPositionInsideSegment(long positionMs, SponsorSegment segment, boolean fullMatch) {
        if (fullMatch) {
            return positionMs >= segment.getStartMs() && positionMs <= segment.getEndMs();
        } else {
            long windowSizeMs = (long) (2_000 * getPlayer().getSpeed());
            return positionMs >= segment.getStartMs() && positionMs <= Math.min(segment.getStartMs() + windowSizeMs, segment.getEndMs());
        }
    }

    private void simpleSkip(long skipPosMs) {
        if (mLastSkipPosMs == skipPosMs && mSkippedSegmentEndPositions.contains(skipPosMs)) {
            Log.d(TAG, "simpleSkip: already skipped to %d, ignoring", skipPosMs);
            return;
        }

        Log.d(TAG, "simpleSkip: seeking to %d, source=AUTO", skipPosMs);
        mAutoSeekInProgress = true;
        mLastAutoSeekTimeMs = System.currentTimeMillis();
        mSkippedSegmentEndPositions.add(skipPosMs);
        setPositionMs(skipPosMs);
        closeTransparentDialog();
    }

    private void messageSkip(long skipPosMs, String category) {
        if (mLastSkipPosMs == skipPosMs && mSkippedSegmentEndPositions.contains(skipPosMs)) {
            Log.d(TAG, "messageSkip: already skipped to %d, ignoring", skipPosMs);
            return;
        }

        Log.d(TAG, "messageSkip: seeking to %d, category=%s, source=AUTO", skipPosMs, category);
        mAutoSeekInProgress = true;
        mLastAutoSeekTimeMs = System.currentTimeMillis();
        mSkippedSegmentEndPositions.add(skipPosMs);
        MessageHelpers.showMessage(getContext(),
                String.format("%s: %s", getContext().getString(R.string.content_block_provider), getContext().getString(R.string.msg_skipping_segment, category)));
        setPositionMs(skipPosMs);
        closeTransparentDialog();
    }

    private void confirmSkip(long skipPosMs, String category) {
        if (mLastSkipPosMs == skipPosMs && mSkippedSegmentEndPositions.contains(skipPosMs)) {
            Log.d(TAG, "confirmSkip: already skipped to %d, ignoring", skipPosMs);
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
                    Log.d(TAG, "confirmSkip: user confirmed, seeking to %d, source=CONFIRM", skipPosMs);
                    mAutoSeekInProgress = true;
                    mLastAutoSeekTimeMs = System.currentTimeMillis();
                    mSkippedSegmentEndPositions.add(skipPosMs);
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

    private void setPositionMs(long positionMs) {
        long durationMs = getPlayer().getDurationMs();
        long clampedPosMs = Math.min(positionMs, durationMs);

        Log.d(TAG, "setPositionMs: target=%d, clamped=%d, current=%d, source=%s",
                positionMs, clampedPosMs, getPlayer().getPositionMs(), mUserSeeking ? "USER" : "AUTO");

        getPlayer().setPositionMs(clampedPosMs);
    }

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

                    if (!isSkipAction) {
                        break;
                    }
                }
            } else {
                SponsorSegment lastSegment = foundSegment.get(foundSegment.size() - 1);
                if (isSkipAction && isPositionInsideSegment(lastSegment.getEndMs() + SEGMENT_GROUP_GAP_MS, segment, fullMatch)) {
                    foundSegment.add(segment);
                }
            }
        }

        return foundSegment;
    }

    private void applyActions(List<SponsorSegment> foundSegments) {
        if (getPlayer() == null || foundSegments == null) {
            mLastSkipPosMs = 0;
            return;
        }

        SponsorSegment lastSegment = foundSegments.get(foundSegments.size() - 1);

        Integer resId = getSponsorBlockData().getLocalizedRes(lastSegment.getCategory());
        String skipMessage = resId != null ? getContext().getString(resId) : lastSegment.getCategory();

        int type = getSponsorBlockData().getAction(lastSegment.getCategory());

        long skipPosMs = lastSegment.getEndMs();
        long skipDurationMs = Math.min(skipPosMs, getPlayer().getDurationMs()) - getPlayer().getPositionMs();
        boolean isDurationIgnored = (skipDurationMs < 10_000 && getPlayerTweaksData().isTextureViewEnabled())
                || (skipDurationMs < getSponsorBlockData().getIgnoredDurationMs());

        if (isDurationIgnored) {
            Log.d(TAG, "applyActions: segment duration %dms ignored (min=%d)", skipDurationMs, getSponsorBlockData().getIgnoredDurationMs());
            mSkippedSegmentEndPositions.add(skipPosMs);
        } else {
            if (type == SponsorBlockData.ACTION_SKIP_ONLY || getPlayer().isInPIPMode() || Utils.isScreenOff(getContext()) || isEmbedPlayer()) {
                simpleSkip(skipPosMs);
            } else if (type == SponsorBlockData.ACTION_SKIP_WITH_TOAST) {
                messageSkip(skipPosMs, skipMessage);
            } else if (type == SponsorBlockData.ACTION_SHOW_DIALOG) {
                confirmSkip(skipPosMs, skipMessage);
            }
            mIsBufferingAfterAutoSeek = true;
        }

        mLastSkipPosMs = skipPosMs;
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
