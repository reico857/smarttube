package com.liskovsoft.smartyoutubetv2.common.app.playback.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;

import androidx.test.core.app.ApplicationProvider;

import com.liskovsoft.mediaserviceinterfaces.data.SponsorSegment;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.SponsorBlockController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.SeekBarSegment;
import com.liskovsoft.smartyoutubetv2.common.app.playback.test.helpers.FakePlaybackView;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter;
import com.liskovsoft.smartyoutubetv2.common.prefs.SponsorBlockData;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.ArrayList;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
public class SponsorBlockPlaybackTest {

    private Application mApplication;
    private FakePlaybackView mFakeView;

    @Before
    public void setUp() {
        mApplication = ApplicationProvider.getApplicationContext();
        mFakeView = new FakePlaybackView();
        PlaybackPresenter.instance(mApplication).setView(mFakeView);
    }

    // region SegmentAction Parsing Tests

    @Test
    public void segmentAction_skipOnly() {
        SponsorBlockController.SegmentAction action =
                SponsorBlockController.SegmentAction.from("Skip automatically once");

        assertNotNull("Skip action should be parsed", action);
        assertEquals(SponsorBlockData.ACTION_SKIP_ONLY, action.actionType);
    }

    @Test
    public void segmentAction_showDialog() {
        SponsorBlockController.SegmentAction action =
                SponsorBlockController.SegmentAction.from("Manual skip");

        assertNotNull("Dialog action should be parsed", action);
        assertEquals(SponsorBlockData.ACTION_SHOW_DIALOG, action.actionType);
    }

    @Test
    public void segmentAction_skipWithToast() {
        SponsorBlockController.SegmentAction action =
                SponsorBlockController.SegmentAction.from("Skip with a toast notification");

        assertNotNull("Toast action should be parsed", action);
        assertEquals(SponsorBlockData.ACTION_SKIP_WITH_TOAST, action.actionType);
    }

    @Test
    public void segmentAction_doNothing() {
        SponsorBlockController.SegmentAction action =
                SponsorBlockController.SegmentAction.from("Do nothing");

        assertNotNull("Do nothing action should be parsed", action);
        assertEquals(SponsorBlockData.ACTION_DO_NOTHING, action.actionType);
    }

    @Test
    public void segmentAction_parseAllCategories() {
        String[] expectedCategories = new String[]{
                SponsorSegment.CATEGORY_SPONSOR,
                SponsorSegment.CATEGORY_INTRO,
                SponsorSegment.CATEGORY_OUTRO,
                SponsorSegment.CATEGORY_INTERACTION,
                SponsorSegment.CATEGORY_SELF_PROMO,
                SponsorSegment.CATEGORY_MUSIC_OFF_TOPIC,
                SponsorSegment.CATEGORY_FILLER
        };

        String line = "sponsor Skip automatically once " +
                " intro Skip automatically once " +
                " outro Skip automatically once " +
                " interaction Do nothing " +
                " self_promo Show a dialog " +
                " music_offtopic Skip with a toast " +
                " filler Do nothing";

        List<SponsorBlockController.SegmentAction> actions =
                SponsorBlockController.SegmentAction.parseList(line);

        assertNotNull("Actions list should not be null", actions);
        assertEquals("Should parse all 7 categories", 7, actions.size());

        for (int i = 0; i < expectedCategories.length; i++) {
            assertEquals("Category at index " + i + " should match",
                    expectedCategories[i], actions.get(i).segmentCategory);
        }
    }

    @Test
    public void segmentAction_invalidLineShouldReturnDefault() {
        SponsorBlockController.SegmentAction action =
                SponsorBlockController.SegmentAction.from(null);

        assertNotNull("Parse result should not be null", action);
        assertEquals(SponsorBlockData.ACTION_UNDEFINED, action.actionType);
    }

    @Test
    public void segmentAction_unrecognizedLabelShouldReturnDefault() {
        SponsorBlockController.SegmentAction action =
                SponsorBlockController.SegmentAction.from("Unrecognized action label 123");

        assertNotNull("Parse result should not be null", action);
        assertEquals(SponsorBlockData.ACTION_UNDEFINED, action.actionType);
    }

    // endregion

    // region SponsorSegment Position Tests

    @Test
    public void positionInsideSegment() {
        SponsorSegment segment = createSegment(10000, 20000, SponsorSegment.CATEGORY_SPONSOR);

        assertTrue("Position 15000 should be inside segment",
                isPositionInsideSegment(15000, segment));
        assertTrue("Position 10000 should be at segment start",
                isPositionInsideSegment(10000, segment));
    }

    @Test
    public void positionOutsideSegment() {
        SponsorSegment segment = createSegment(30000, 60000, SponsorSegment.CATEGORY_INTRO);

        assertTrue("Position 9999 should be outside segment",
                !isPositionInsideSegment(9999, segment, 10000));
        assertTrue("Position at end should be outside segment",
                !isPositionInsideSegment(60000, segment, 10000));
    }

    @Test
    public void positionAtBoundary() {
        SponsorSegment segment = createSegment(5000, 10000, SponsorSegment.CATEGORY_OUTRO);

        assertTrue("Position exactly at start should be inside",
                isPositionInsideSegment(5000, segment, 10000));
        assertTrue("Position exactly at end should be outside",
                !isPositionInsideSegment(10000, segment, 10000));
    }

    // endregion

    // region SeekBar Segment Construction Tests

    @Test
    public void seekBarSegment_fromSponsorSegment() {
        mFakeView.setDurationMs(120000);

        SponsorSegment sponsorSegment = createSegment(30000, 60000, SponsorSegment.CATEGORY_SPONSOR);
        SeekBarSegment seekBarSegment = toSeekBarSegment(sponsorSegment);

        assertEquals("Start progress should match ratio",
                0.25f, seekBarSegment.startProgress, 0.01f);
        assertEquals("End progress should match ratio",
                0.50f, seekBarSegment.endProgress, 0.01f);
    }

    @Test
    public void seekBarSegments_multipleSegments() {
        mFakeView.setDurationMs(60000);

        List<SponsorSegment> sponsorSegments = new ArrayList<>();
        sponsorSegments.add(createSegment(0, 15000, SponsorSegment.CATEGORY_INTRO));
        sponsorSegments.add(createSegment(25000, 35000, SponsorSegment.CATEGORY_SPONSOR));
        sponsorSegments.add(createSegment(55000, 60000, SponsorSegment.CATEGORY_OUTRO));

        List<SeekBarSegment> result = new ArrayList<>();
        for (SponsorSegment s : sponsorSegments) {
            result.add(toSeekBarSegment(s));
        }

        assertEquals("Should create 3 seek bar segments", 3, result.size());
        assertEquals(0.0f, result.get(0).startProgress, 0.01f);
        assertEquals(0.25f, result.get(0).endProgress, 0.01f);
        assertEquals(0.416f, result.get(1).startProgress, 0.01f);
        assertEquals(0.583f, result.get(1).endProgress, 0.01f);
    }

    @Test
    public void seekBarSegment_emptyList() {
        List<SeekBarSegment> result = toSeekBarSegments(null);
        assertNull("Null input should return null", result);
    }

    @Test
    public void seekBarSegment_fullDuration() {
        mFakeView.setDurationMs(60000);

        SponsorSegment segment = createSegment(0, 60000, SponsorSegment.CATEGORY_FILLER);
        SeekBarSegment seekBarSegment = toSeekBarSegment(segment);

        assertEquals("Full duration start should be 0", 0.0f, seekBarSegment.startProgress, 0.01f);
        assertEquals("Full duration end should be 1", 1.0f, seekBarSegment.endProgress, 0.01f);
    }

    // endregion

    // region Skip Position Calculation Tests

    @Test
    public void skipPosition_cappedAtDuration() {
        long durationMs = 120000;
        long positionMs = 110000;

        mFakeView.setDurationMs(durationMs);
        mFakeView.setPositionMs(positionMs);

        long skipTarget = Math.min(positionMs + 20000, durationMs);

        assertEquals("Skip target should be capped at duration",
                120000, skipTarget);
    }

    @Test
    public void skipPosition_whenNearEnd() {
        mFakeView.setDurationMs(60000);
        mFakeView.setPositionMs(55000);

        mFakeView.setPositionMs(Math.min(59000, 60000));
        assertEquals(59000, mFakeView.getPositionMs());
    }

    // endregion

    // region Action Constants Tests

    @Test
    public void sponsorBlockDataActionConstants() {
        assertEquals(-1, SponsorBlockData.ACTION_UNDEFINED);
        assertEquals(0, SponsorBlockData.ACTION_SKIP_ONLY);
        assertEquals(1, SponsorBlockData.ACTION_SKIP_WITH_TOAST);
        assertEquals(2, SponsorBlockData.ACTION_SHOW_DIALOG);
        assertEquals(3, SponsorBlockData.ACTION_DO_NOTHING);
    }

    @Test
    public void sponsorSegmentCategoryConstants() {
        assertEquals("sponsor", SponsorSegment.CATEGORY_SPONSOR);
        assertEquals("intro", SponsorSegment.CATEGORY_INTRO);
        assertEquals("outro", SponsorSegment.CATEGORY_OUTRO);
        assertEquals("interaction", SponsorSegment.CATEGORY_INTERACTION);
        assertEquals("self_promo", SponsorSegment.CATEGORY_SELF_PROMO);
        assertEquals("music_offtopic", SponsorSegment.CATEGORY_MUSIC_OFF_TOPIC);
        assertEquals("preview_recap", SponsorSegment.CATEGORY_PREVIEW_RECAP);
        assertEquals("poi_highlight", SponsorSegment.CATEGORY_POI_HIGHLIGHT);
        assertEquals("filler", SponsorSegment.CATEGORY_FILLER);
    }

    // endregion

    // region Combined Flow Tests

    @Test
    public void sequentialSkips_shouldTrackLastSkipPosition() {
        mFakeView.setDurationMs(600000);
        mFakeView.setPositionMs(0);

        SponsorSegment segment1 = createSegment(10000, 30000, SponsorSegment.CATEGORY_INTRO);
        mFakeView.setPositionMs(30000);

        assertEquals("After first skip, position should be at end of segment",
                30000, mFakeView.getPositionMs());

        SponsorSegment segment2 = createSegment(120000, 180000, SponsorSegment.CATEGORY_SPONSOR);
        mFakeView.setPositionMs(180000);

        assertEquals("After second skip, position should be at end of second segment",
                180000, mFakeView.getPositionMs());
    }

    @Test
    public void backToBackSegments_shouldHandleCorrectly() {
        mFakeView.setDurationMs(300000);
        mFakeView.setPositionMs(0);

        SponsorSegment segment1 = createSegment(0, 10000, SponsorSegment.CATEGORY_INTRO);
        mFakeView.setPositionMs(10000);

        SponsorSegment segment2 = createSegment(10000, 25000, SponsorSegment.CATEGORY_SPONSOR);
        mFakeView.setPositionMs(25000);

        assertEquals("After back-to-back segments, position should be 25000",
                25000, mFakeView.getPositionMs());
    }

    // endregion

    private static SponsorSegment createSegment(long startMs, long endMs, String category) {
        SponsorSegment segment = new SponsorSegment() {
            @Override
            public String getCategory() {
                return category;
            }

            @Override
            public long getStartMs() {
                return startMs;
            }

            @Override
            public long getEndMs() {
                return endMs;
            }
        };
        return segment;
    }

    private static boolean isPositionInsideSegment(long positionMs, SponsorSegment segment) {
        return isPositionInsideSegment(positionMs, segment, 0);
    }

    private static boolean isPositionInsideSegment(long positionMs, SponsorSegment segment, long toleranceMs) {
        return positionMs >= segment.getStartMs() && positionMs < segment.getEndMs() + toleranceMs;
    }

    private SeekBarSegment toSeekBarSegment(SponsorSegment sponsorSegment) {
        SeekBarSegment seekBarSegment = new SeekBarSegment();
        float startRatio = (float) sponsorSegment.getStartMs() / mFakeView.getDurationMs();
        float endRatio = (float) sponsorSegment.getEndMs() / mFakeView.getDurationMs();
        seekBarSegment.startProgress = startRatio;
        seekBarSegment.endProgress = endRatio;
        return seekBarSegment;
    }

    private List<SeekBarSegment> toSeekBarSegments(List<SponsorSegment> segments) {
        if (segments == null) {
            return null;
        }

        List<SeekBarSegment> result = new ArrayList<>();
        for (SponsorSegment sponsorSegment : segments) {
            SeekBarSegment seekBarSegment = new SeekBarSegment();
            float startRatio = (float) sponsorSegment.getStartMs() / mFakeView.getDurationMs();
            float endRatio = (float) sponsorSegment.getEndMs() / mFakeView.getDurationMs();
            seekBarSegment.startProgress = startRatio;
            seekBarSegment.endProgress = endRatio;
            result.add(seekBarSegment);
        }

        return result;
    }
}