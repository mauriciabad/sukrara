// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Graph;
using Sukrara.Share;

namespace Sukrara.App.Tests;

/// <summary>#195 (SPEC §1 "Showing an alert") on the PC: an alert up shows the newest reading without sound with every
/// change (never within 10 s of the ring) or when it turned late / stale, waking for those steps; one the person dismissed
/// or clicked stays away until its next ring; a reading back out of range shows the episode's alert again silently, a
/// milder kind replaces a worse one silently; a follower shows the wearer's <c>show</c> silently unless its own Mute quiets
/// the side. Android: <c>AlertLiveValueTest</c>, <c>AlertLiveNotificationTest</c>.</summary>
public sealed class AlertLiveValueTests : AlertControllerWorld
{
    /// <summary>A reading taken now (no rate: the ring for its trend).</summary>
    Reading Reading(int mgdl) => new(Clock.Now, mgdl);

    AlertLiveValue.Shown Look(double mgdl, double? rate = -1.5, double age = 0) =>
        AlertLiveValue.Look(new GlucoseSample(Clock.Now.AddSeconds(-age), mgdl, rate), Clock.Now);

    // MARK: the rule

    [Fact]
    public void AnyChangeOfTheValueCountsAndTheGuardAfterARingIs10s()
    {
        Assert.Equal(1, AlertLiveValue.MinMoveMgdl);
        Assert.Equal(10, AlertLiveValue.AfterRing);
    }

    [Fact]
    public void AnyChangeOfTheValueChangesItTheSameValueDoesnt()
    {
        Assert.True(AlertLiveValue.Changed(Look(70), Look(71)));
        Assert.True(AlertLiveValue.Changed(Look(70), Look(69)));
        Assert.False(AlertLiveValue.Changed(Look(70), Look(70)));
    }

    [Fact]
    public void ANewArrowOrFreshnessStepChangesIt()
    {
        Assert.True(AlertLiveValue.Changed(Look(70, rate: -1.5), Look(70, rate: -2.5)));
        Assert.False(AlertLiveValue.Changed(Look(70, rate: -1.2), Look(70, rate: -1.8)));
        Assert.True(AlertLiveValue.Changed(Look(70, age: 30), Look(70, age: 120)));
        Assert.True(AlertLiveValue.Changed(Look(70, age: 120), Look(70, age: 400)));
        Assert.True(Look(70, age: 400).Stale);
    }

    [Fact]
    public void NeverWithin10sOfTheRing()
    {
        var now = Clock.Now;
        Assert.False(AlertLiveValue.Due(Look(70), Look(80), rangAt: now.AddSeconds(-9), now));
        Assert.True(AlertLiveValue.Due(Look(70), Look(80), rangAt: now.AddSeconds(-10), now));
        Assert.False(AlertLiveValue.Due(Look(70), Look(70), rangAt: null, now)); // nothing changed
    }

    /// <summary>#195 review: the sensor's LO / HI is said in words ("LO · below 40"): a number after it is news, however
    /// close.</summary>
    [Fact]
    public void LeavingOrReachingLoOrHiChangesItWithoutARateToo()
    {
        Assert.True(AlertLiveValue.Changed(Look(39, rate: null), Look(43, rate: null)));
        Assert.True(AlertLiveValue.Changed(Look(43, rate: null), Look(39, rate: null)));
        Assert.True(AlertLiveValue.Changed(Look(401, rate: null), Look(398, rate: null)));
        Assert.False(AlertLiveValue.Changed(Look(39, rate: null), Look(39, rate: null)));
    }

    /// <summary>#195 review: the clock set back after a ring (the ring now looks in the future) never holds the updates
    /// back.</summary>
    [Fact]
    public void ARingInTheFutureAfterTheClockWentBackDoesntHoldUpdates() =>
        Assert.True(AlertLiveValue.Due(Look(70), Look(80), rangAt: Clock.Now.AddHours(1), Clock.Now));

    /// <summary>The registered glyph surface <c>alert-notification</c>: the card's look, asked as itself.</summary>
    [Fact]
    public void TheLookIsTheCardsAskedAsTheAlertNotificationSurface()
    {
        var r = new GlucoseSample(Clock.Now.AddSeconds(-400), 70, -2.5);
        var data = new CardData
        {
            Readings = [new GraphReading(r.At.TimeIntervalSince1970, 70, -2.5)],
            Now = Clock.Now.TimeIntervalSince1970,
        };
        Assert.Equal(
            GlucoseCard.Face(data, GlucoseUnit.Mgdl, CardSurface.AlertNotification), AlertText.Look(r, Clock.Now));
        Assert.True(AlertText.Look(r, Clock.Now).Strike);
        // a 5-minute source (MiniMed's CareLink, #216): not struck while its next reading is on its way
        var late = AlertText.Look(r, Clock.Now, stale: 450);
        Assert.Equal((false, Freshness.Late), (late.Strike, late.Fresh));
        Assert.Equal(r.At.AddSeconds(451), AlertLiveValue.NextStep(r, Clock.Now, stale: 450));
    }

    // MARK: the controller

    [Fact]
    public void TheValueFollowsEveryReadingSilentlyAsTheTaskbar()
    {
        var c = Controller();
        c.Reading(Reading(65));
        Assert.Equal([65d], Notifier.Values);
        Clock.Advance(60);
        c.Reading(Reading(64));
        Assert.Equal([65d, 64], Notifier.Values); // a 1 mg/dL change shows too
        Clock.Advance(60);
        c.Reading(Reading(64));
        Assert.Equal([65d, 64], Notifier.Values); // the same value: nothing posted
        Clock.Advance(60);
        c.Reading(Reading(60));
        Assert.Equal([65d, 64, 60], Notifier.Values);
        Assert.Equal(Notifier.Posts[0] with { Sound = false }, Notifier.Posts[^1]);
    }

    [Fact]
    public void NoUpdateWithin10sOfTheRingItComesWhenTheGuardEnds()
    {
        var c = Controller();
        c.Reading(Reading(65));
        var rang = Clock.Now;
        Clock.Advance(5);
        c.Reading(Reading(58));
        Assert.Equal([65d], Notifier.Values);
        Assert.Equal(rang.AddSeconds(10), Wake.At); // it wakes when the guard ends
        Clock.Advance(5);
        c.Tick();
        Assert.Equal([65d, 58], Notifier.Values);
    }

    [Fact]
    public void ALateReadingIsPostedAgainAtItsFreshnessStepsWakingForThem()
    {
        var c = Controller();
        c.Reading(Reading(65));
        Assert.Equal(Clock.Now.AddSeconds(91), Wake.At); // it wakes at the value's next step
        Clock.Advance(91);
        c.Tick();
        Assert.Equal([65d, 65], Notifier.Values);
        Assert.False(Notifier.Posts[^1].Sound);
        Clock.Advance(210);
        c.Tick();
        Assert.Equal([65d, 65, 65], Notifier.Values); // stale: the ring now
    }

    void Dismisses(AlertController c, string firing) =>
        c.Perform(new AlertAction.Dismissed(AlertSide.Low, firing));

    [Fact]
    public void DismissedOrClickedItStaysAwayUntilItsNextRing()
    {
        var c = Controller();
        c.Reading(Reading(65));
        Dismisses(c, Notifier.Posts[0].Id);
        Clock.Advance(60);
        c.Reading(Reading(58));
        Assert.Equal([65d], Notifier.Values); // an update never brings it back
        Clock.Advance(240); // the low's 5-min repeat rings
        c.Reading(Reading(57));
        Assert.Equal([65d, 57], Notifier.Values);
        Assert.True(Notifier.Posts[^1].Sound);
    }

    /// <summary>A dismissed alert isn't brought back by the relaunch's silent re-show: the dismissal is saved with the
    /// state.</summary>
    [Fact]
    public void ADismissalSurvivesARelaunch()
    {
        var c = Controller();
        c.Reading(Reading(65));
        Dismisses(c, Notifier.Posts[0].Id);
        Notifier.Calls.Clear();
        Clock.Advance(30);
        _ = Controller(); // what was up is resumed silently, not what was dismissed
        Assert.Empty(Notifier.Posts);
    }

    /// <summary>The dismissal of a notification a new ring already replaced (it reaches the app late) keeps the new one
    /// up.</summary>
    [Fact]
    public void ALateDismissalOfAnOlderRingChangesNothing()
    {
        var c = Controller();
        c.Reading(Reading(65));
        var first = Notifier.Posts[0].Id;
        Clock.Advance(300); // the 5-min repeat: a new firing
        c.Reading(Reading(64));
        Dismisses(c, first);
        Clock.Advance(60);
        c.Reading(Reading(62));
        Assert.Equal(62, Notifier.Values[^1]);
    }

    [Fact]
    public void ADismissalOfAnotherNotificationChangesNothing()
    {
        var c = Controller();
        c.Reading(Reading(65));
        Dismisses(c, "another");
        Clock.Advance(60);
        c.Reading(Reading(58));
        Assert.Equal([65d, 58], Notifier.Values);
    }

    static readonly RecordingNotifier.Call LevelCleared = new RecordingNotifier.Call.Clear(AlertGroup.Level);

    [Fact]
    public void LowAgainAfterAMomentInRangeIsShownAtOnceWithoutSound()
    {
        var c = Controller();
        c.Reading(Reading(65));
        Clock.Advance(60);
        c.Reading(Reading(75));
        Assert.Equal(LevelCleared, Notifier.Calls[^1]);
        Clock.Advance(60);
        c.Reading(Reading(66));
        Assert.Equal([65d, 66], Notifier.Values);
        Assert.False(Notifier.Posts[^1].Sound);
    }

    [Fact]
    public void DismissedTheSilentShowAfterABounceWaitsForTheRing()
    {
        var c = Controller();
        c.Reading(Reading(65));
        Dismisses(c, Notifier.Posts[0].Id);
        Clock.Advance(60);
        c.Reading(Reading(75));
        Clock.Advance(60);
        c.Reading(Reading(66));
        Assert.Equal([65d], Notifier.Values);
    }

    /// <summary>#193 + #195: a rising low's quiet takes the alert away; stalled while still low (repeat once: nothing would
    /// ring again), it is back at once without sound.</summary>
    [Fact]
    public void ARisingLowThatStallsIsShownAgainSilentlyAlsoWithRepeatOnce()
    {
        var s = new AlertSettings();
        var c = Controller(s.With(AlertKind.Low, s[AlertKind.Low] with { RepeatMin = 0 }));
        foreach (var v in new[] { 58, 59, 60, 61 })
        {
            c.Reading(Reading(v));
            Clock.Advance(60);
        }
        Assert.Equal(LevelCleared, Notifier.Calls[^1]); // rising back into range: quiet
        c.Reading(Reading(61));
        Clock.Advance(60);
        c.Reading(Reading(61));
        Assert.Equal([58d, 59, 60, 61], Notifier.Values); // each change while rising, then the silent show
        Assert.False(Notifier.Posts[^1].Sound);
    }

    [Fact]
    public void VeryLowGettingBetterIsReplacedByTheLowSilently()
    {
        var c = Controller();
        foreach (var v in new[] { 56, 55, 56 })
        {
            c.Reading(Reading(v));
            Clock.Advance(60);
        }
        Assert.Equal((AlertKind.Low, false), (Notifier.Posts[^1].Kind, Notifier.Posts[^1].Sound));
        Assert.Contains(LevelCleared, Notifier.Calls);
    }

    [Fact]
    public void AFollowerShowsTheWearersShowSilentlyUnlessItsMuteQuietsIt()
    {
        AlertPayload Show(string id) =>
            new(id, "low", Fires: false, NowS, NowS, Sgv: 66, Threshold: 70) { Shows = true };
        var c = Controller();
        c.SetMirroring(true);
        c.WearerAlert(Show("s1"));
        var post = Assert.Single(Notifier.Posts);
        Assert.Equal((AlertKind.Low, "s1", false), (post.Kind, post.Id, post.Sound));
        c.Perform(new AlertAction.Mute(AlertSide.Low, 30));
        Notifier.Calls.Clear();
        c.WearerAlert(Show("s2"));
        Assert.Empty(Notifier.Posts);
    }

    [Fact]
    public void AnAlertsDismissalReachesTheAppTheMutedNotesDoesnt()
    {
        foreach (var c in App.Notifier.Categories(new(AppLanguage.En)))
        {
            var note = c.Id.StartsWith(AlertNotificationIDs.MutedNoteCategory, StringComparison.Ordinal)
                || c.Id is LastWord.Category or UpdateNotice.Category or UpdateNotice.PageCategory or UpdateNotice.StoreCategory;
            Assert.True(c.Dismissal != note, c.Id);
        }
    }
}
