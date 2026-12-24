// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Share;

namespace Sukrara.App;

/// <summary>Why following didn't start.</summary>
enum FollowFailure
{
    InvalidLink, NotFound, Expired,
    /// <summary>Another device asked with it first.</summary>
    Used,
    Offline, FingerprintMismatch, AlreadyFollowing,
    /// <summary>The key to follow couldn't be stored on this PC.</summary>
    Keychain,
    NoQRCode,
    /// <summary>A join nearby that the person ended because the two devices showed different codes.</summary>
    CodesDiffered,
    /// <summary>The invite is of a newer version (docs/48 "When versions differ"): this PC updates.</summary>
    UpdateToJoin,
    /// <summary>The invite is of an older version: whoever invites updates.</summary>
    InviterUpdates,
    /// <summary>This PC holds somebody's history, and nobody was asked whether it is the same person's: nothing was sent.
    /// </summary>
    Whose,
    /// <summary>A request that couldn't be taken back: the wearer can still allow it.</summary>
    NotCancelled,
    /// <summary>The logic isn't there now, or didn't answer.</summary>
    Unanswered,
}

static class FollowFailures
{
    extension(FollowFailure why)
    {
        /// <summary>What the follow step shows; each says what to do next.</summary>
        /// <param name="update">Updates this Sukrara; null = this version can't by itself.</param>
        public NoticeContent Notice(Action? update) => why switch
        {
            // the update notice's pattern: the title names the app to update, the text what then
            FollowFailure.UpdateToJoin => new(
                L10n.T("Update Sukrara"),
                L10n.T("This invite needs a newer Sukrara. Open it again once this one is updated."), NoticeTone.Update)
            {
                Buttons = update is null ? [] : [new Act(L10n.T("Update…"), update)],
            },
            FollowFailure.InviterUpdates => new(
                L10n.T("They need to update Sukrara"),
                L10n.T("Their Sukrara is older than this one. Open the invite again once they update it."),
                NoticeTone.Update),
            _ => new(why.Message, Tone: NoticeTone.Error),
        };

        string Message => why switch
        {
            FollowFailure.InvalidLink =>
                L10n.T("That isn't a Sukrara invite link. Copy the whole link from the phone and try again."),
            FollowFailure.NotFound => L10n.T("This invite wasn't found. Ask for a new invite on the phone."),
            FollowFailure.Expired => L10n.T("This invite has expired. Ask for a new invite on the phone."),
            FollowFailure.Used => L10n.T("Another device used this invite. Ask for a new one."),
            FollowFailure.Offline =>
                L10n.T("Can't connect over the internet. Check the internet connection and try again."),
            FollowFailure.FingerprintMismatch =>
                L10n.T("This invite doesn't match the link. Ask for a new invite on the phone."),
            FollowFailure.AlreadyFollowing => L10n.T(
                "This PC already follows someone. Stop following in Settings › Source first, then open the link again."),
            FollowFailure.Keychain => L10n.T("Sukrara couldn't save the key to follow them on this PC. Try again."),
            FollowFailure.NoQRCode => L10n.T("No Sukrara invite QR code found in that image."),
            FollowFailure.CodesDiffered =>
                L10n.T("The codes didn't match, so nothing was shared. Try again next to their phone."),
            FollowFailure.Whose =>
                L10n.T("This PC has somebody's history. Choose again to follow, and say whether it is the same person's."),
            FollowFailure.NotCancelled => L10n.T("The request wasn't cancelled: they can still allow it. Try again."),
            _ => L10n.T("Sukrara couldn't do it now. Try again in a moment."),
        };
    }
}

/// <summary>Who invites, as the invite itself says it. Nobody has heard of this PC yet.</summary>
/// <param name="CanWrite">It lets this PC add treatments too.</param>
sealed record InviteFound(string? By, Avatar? Avatar, bool CanWrite);

/// <summary>A phone nearby that offers to be followed.</summary>
/// <param name="Update">Theirs is of another version: whose Sukrara updates first; null = it can be followed.</param>
sealed record NearbyOffer(string Id, string Wearer, Avatar? Avatar, NearbyUpdate? Update);

enum NearbyUpdate { ThisApp, Wearer }

/// <summary>What following needs of the app (<see cref="AppModel"/>; a test gives its own). Whatever can fail says why; null =
/// it was done.</summary>
interface FollowActions
{
    LinkState Link { get; }
    /// <summary>How this PC appears to the wearer; null = nobody is followed.</summary>
    Profile? Me { get; }
    /// <summary>Why nobody can be followed from this run now; null = it can.</summary>
    string? CantFollow { get; }
    /// <summary>The phones nearby that offer to be followed, while <see cref="SearchNearby"/> is on.</summary>
    ValueList<NearbyOffer> Nearby { get; }

    /// <summary>Whose invite <paramref name="link"/> is. It only reads: nothing is sent to anyone.</summary>
    Task<(InviteFound? Found, FollowFailure? Why)> LookUp(string link);
    /// <summary>Asks whoever sent the invite looked up last to allow this PC. A source in use goes on until they do.</summary>
    /// <param name="same">They are the person whose history this PC holds: it goes on with theirs. False = someone else: it goes
    /// once they allow this PC, never before. null = nobody was asked.</param>
    Task<FollowFailure?> Join(Profile me, bool? same);
    Task<FollowFailure?> JoinNearby(NearbyOffer phone, Profile me, bool? same);
    /// <summary>What the person said of the two codes, about the one they saw here.</summary>
    Task<FollowFailure?> ConfirmNearby(string code, bool same);
    /// <summary>Takes back a lookup, a join, or a request nobody answered yet. False = it couldn't.</summary>
    Task<bool> CancelJoin();
    void SearchNearby(bool on);
    /// <summary>Connects again to whoever is followed. False = it wasn't asked.</summary>
    Task<bool> Reconnect();
}

/// <summary>Following someone, as the follow step shows it (FollowController.swift): the link typed, pasted, opened or scanned,
/// who invites, how this PC will appear, why it didn't work. How the link itself stands is the app's to say. Nothing reaches
/// the relays before the text is an invite, and nothing reaches the wearer before <i>Follow</i>. Used on the UI thread.
/// </summary>
sealed class FollowModel
{
    readonly FollowActions actions;
    readonly Func<double, CancellationToken, Task> sleep;
    /// <summary>How this PC appears, as last chosen here; <see cref="changed"/>: by the person.</summary>
    Profile chosen;
    bool changed;
    /// <summary>Counts what was begun: an answer to something called off, or replaced, is nobody's.</summary>
    int turn;
    /// <summary>The link came from outside (a browser, another app): <i>Cancel</i> takes it out of the field again.</summary>
    bool opened;
    /// <summary>One opened while the logic was still starting (a link can start Sukrara): looked up once it can be.</summary>
    bool waiting;
    /// <summary>How many windows show the step: the settings and the setup can at once.</summary>
    int shown;
    bool searching;
    readonly HashSet<string> putOff = [];

    /// <param name="pcName">What the wearer sees until another name is typed: this PC's own.</param>
    public FollowModel(FollowActions actions, string pcName, Func<double, CancellationToken, Task>? sleep = null)
    {
        (this.actions, this.sleep) = (actions, sleep ?? Sleep.For);
        chosen = new Profile(Profile.NormalisedName(pcName, previous: "PC"), Avatar.Random());
        Draft = NewDraft();
    }

    /// <summary>Something the follow step shows changed.</summary>
    public event Action? Changed;

    void Change() => Changed?.Invoke();

    public LinkState Link => actions.Link;
    public string? CantFollow => actions.CantFollow;

    /// <summary>What stands in the field.</summary>
    public string LinkText { get; private set; } = "";
    /// <summary>Who invites, waiting for <i>Follow</i> or <i>Cancel</i>.</summary>
    public InviteFound? Invite { get; private set; }
    public FollowFailure? Failure { get; private set; }
    /// <summary>The name and picture that go with the request, while a card asks for them.</summary>
    public IdentityDraft Draft { get; private set; }
    /// <summary>The invite is being looked up.</summary>
    public bool LookingUp { get; private set; }
    /// <summary>The request is on its way, or an answer to the codes.</summary>
    public bool Asking { get; private set; }

    /// <summary>Nobody is followed and nothing is on its way: where a link, a picture or a phone nearby can start it. A lookup
    /// is no follow: another link takes its place.</summary>
    public bool CanFollow => !Asking && (LookingUp || !actions.Link.IsActive);

    /// <summary>The first phone nearby that wasn't put off.</summary>
    public NearbyOffer? Nearby =>
        CanFollow && !LookingUp && Invite is null ? actions.Nearby.FirstOrDefault(p => !putOff.Contains(p.Id)) : null;

    // MARK: how this PC appears

    /// <summary>Which card <see cref="Draft"/> is of.</summary>
    string? card;

    /// <summary>A card's own: its fields go with it, what was chosen in it stays for the next.</summary>
    IdentityDraft NewDraft()
    {
        var draft = new IdentityDraft(chosen.Name, chosen.Avatar);
        draft.Changed += () =>
        {
            (chosen, changed) = (new Profile(draft.Name, draft.Avatar), true);
            Change();
        };
        return draft;
    }

    void CardIs(string? now)
    {
        if (now == card) return;
        card = now;
        if (now is null) return;
        // whoever was followed before knew this PC by these
        if (!changed && actions.Me is { } me) chosen = me;
        Draft = NewDraft();
    }

    /// <summary>The logic wants to know whose history this PC holds before it asks anyone.</summary>
    public bool MustSayWhose { get; private set; }

    /// <summary>What goes with the request.</summary>
    Profile Mine => new(Profile.NormalisedName(Draft.Name, previous: chosen.Name), Draft.Avatar);

    // MARK: a link

    public void Type(string text)
    {
        if (text == LinkText) return;
        (LinkText, opened) = (text, false);
        Change();
    }

    /// <summary>The link in the field: looks up whose invite it is. A text that is no invite stays on this PC.</summary>
    public async Task LookUp()
    {
        // a lookup under way is no follow, though the link says `joining`
        var can = CanFollow;
        (Failure, Invite, waiting, LookingUp) = (null, null, false, false);
        StopScanning();
        var link = InviteLink.Of(LinkText);
        // following or waiting: another link changes nothing of that
        if (link is null || !can)
        {
            Failure = link is null ? FollowFailure.InvalidLink : FollowFailure.AlreadyFollowing;
            Change();
            return;
        }
        var mine = ++turn;
        LookingUp = true;
        waiting = CantFollow != null;
        Change();
        if (waiting) return;
        var (found, why) = await actions.LookUp(link);
        if (mine != turn) return;
        (LookingUp, Invite, Failure) = (false, found, why);
        if (found != null) CardIs($"invite {mine}");
        Change();
    }

    /// <summary>An invite link opened on this PC: fills the field and shows who invites. It never follows by itself.</summary>
    public Task Open(string link)
    {
        (LinkText, opened) = (link.Trim(), true);
        return LookUp();
    }

    /// <summary>The link of a QR code, or a text dropped here, goes the way of a pasted one.</summary>
    /// <param name="link">null = the picture has none.</param>
    public Task Read(string? link)
    {
        if (link is null)
        {
            Failure = FollowFailure.NoQRCode;
            Change();
            return Task.CompletedTask;
        }
        (LinkText, opened) = (link, false);
        return LookUp();
    }

    /// <summary><i>Follow</i>: this PC asks whoever invites, with the name and picture chosen.</summary>
    /// <param name="same">What was answered about the history this PC holds; null = nobody was asked.</param>
    public async Task ConfirmInvite(bool? same = null)
    {
        if (Invite is not { } invite || Draft.Greyed != null || Asking) return;
        (Invite, opened) = (null, false);
        await Ask(() => actions.Join(Mine, same));
        // the card is there again, and its *Follow* asks first
        if (Failure != FollowFailure.Whose) return;
        (Invite, MustSayWhose) = (invite, true);
        Change();
    }

    /// <summary><i>Cancel</i> on the invite shown: nobody heard of it.</summary>
    public void CancelInvite()
    {
        if (Invite is null) return;
        Invite = null;
        if (opened) LinkText = "";
        opened = false;
        Change();
    }

    /// <returns>Whether it was done.</returns>
    async Task<bool> Ask(Func<Task<FollowFailure?>> ask)
    {
        var mine = ++turn;
        (Failure, Asking, MustSayWhose) = (null, true, false);
        Change();
        var why = await ask();
        if (mine != turn) return false;
        (Asking, Failure) = (false, why);
        // it is used now, and whoever reads it could ask with it
        if (why is null) LinkText = "";
        Change();
        return why is null;
    }

    /// <summary><i>Cancel</i> while it is looked up, asked, or waits for the wearer.</summary>
    public async Task Cancel()
    {
        var mine = ++turn;
        var began = !waiting;
        (LookingUp, Asking, waiting, Failure) = (false, false, false, null);
        Change();
        if (!began || await actions.CancelJoin() || mine != turn) return;
        // only what is still there matters: a lookup sent nothing
        if (actions.Link is LinkState.Requested) Failure = FollowFailure.NotCancelled;
        Change();
    }

    // MARK: a phone nearby

    /// <summary><i>Ask to follow</i>.</summary>
    /// <param name="same">As in <see cref="ConfirmInvite"/>.</param>
    public async Task AskNearby(bool? same = null)
    {
        if (Nearby is not { Update: null } phone || Draft.Greyed != null) return;
        await Ask(() => actions.JoinNearby(phone, Mine, same));
        if (Failure != FollowFailure.Whose) return;
        MustSayWhose = true;
        Change();
    }

    /// <summary><i>Not now</i>: this offer isn't shown again.</summary>
    public void PutOff(NearbyOffer phone)
    {
        putOff.Add(phone.Id);
        Change();
    }

    /// <summary><i>Same code</i> lets the wearer's key in; <i>Different code</i> ends the join and says why.</summary>
    /// <param name="code">The one that was on screen.</param>
    public async Task ConfirmNearby(string code, bool same)
    {
        if (Asking) return;
        if (!await Ask(() => actions.ConfirmNearby(code, same)) || same) return;
        Failure = FollowFailure.CodesDiffered;
        Change();
    }

    // MARK: Reconnect now

    public bool Reconnecting { get; private set; }
    /// <summary>The last <i>Reconnect now</i> couldn't be asked.</summary>
    public bool ReconnectFailed { get; private set; }

    public async Task Reconnect()
    {
        if (Reconnecting) return;
        (Reconnecting, ReconnectFailed) = (true, false);
        Change();
        ReconnectFailed = !await actions.Reconnect();
        Reconnecting = false;
        Change();
    }

    // MARK: on screen

    /// <summary>The follow step came on screen, or went: phones nearby are looked for, and the camera runs, only there.
    /// </summary>
    public void OnScreen(bool now)
    {
        shown += now ? 1 : -1;
        if (shown == 0) StopScanning();
        Search();
    }

    void Search()
    {
        var now = shown > 0 && CanFollow && CantFollow is null;
        if (now == searching) return;
        searching = now;
        actions.SearchNearby(now);
    }

    /// <summary>The app says something new of the link or the phones nearby.</summary>
    public void Update()
    {
        // somebody is followed now, or asked: what stood here is over
        if (Link is LinkState.Following or LinkState.Requested && !LookingUp)
        {
            StopScanning();
            Invite = null;
            if (Link.IsFollowing) Failure = null;
        }
        if (waiting && CantFollow is null)
        {
            waiting = false;
            MainActor.Start(LookUp);
        }
        if (Nearby is { } phone) CardIs($"nearby {phone.Id}");
        else if (Invite is null) CardIs(null);
        Search();
        Change();
    }

    public void ClearFailure()
    {
        Failure = null;
        Change();
    }

    // MARK: the scanner (QRScanner.swift's part of FollowModel)

    /// <summary>The scanner while it is open.</summary>
    public QRScanner? Scanner { get; private set; }
    /// <summary>Makes its camera; null = this run uses none.</summary>
    public Func<QRCamera>? MakeCamera { get; set; }
    /// <summary>How long (s) the scanner shows that it read the invite before it is looked up.</summary>
    internal double ScanHandoff { get; init; } = 0.45;

    /// <summary><i>Scan QR code…</i>: opens the scanner; its camera starts once it is on screen.</summary>
    public void StartScanning()
    {
        if (Scanner != null || !CanFollow || LookingUp || Invite != null) return;
        Failure = null;
        Scanner = new QRScanner(MakeCamera?.Invoke(), link => MainActor.Start(() => Scanned(link)), sleep);
        Scanner.Changed += Change;
        Change();
    }

    /// <summary><i>Cancel</i>, or the step left the screen: the camera goes off.</summary>
    public void StopScanning()
    {
        if (Scanner is not { } scanner) return;
        Scanner = null;
        scanner.Changed -= Change;
        scanner.Disappear();
        Change();
    }

    async Task Scanned(string link)
    {
        var scanner = Scanner;
        await sleep(ScanHandoff, CancellationToken.None);
        // closed meanwhile: nothing is looked up
        if (Scanner is { Phase: ScanPhase.Found } still && still == scanner) await Read(link);
    }
}

static class LinkStates
{
    extension(LinkState link)
    {
        /// <summary>Somebody is followed, asked or being looked up.</summary>
        public bool IsActive => link is LinkState.Following or LinkState.Requested or LinkState.Joining;
    }
}
