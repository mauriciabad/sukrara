// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using Sukrara.Core;
using Sukrara.Share;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>What a person said of one history crosses another on the pipe (docs/67 "Whose history an answer is about"): the logic
/// refuses it, what is so now is asked, and nothing is sent again by itself.</summary>
public sealed class LogicCrossingTests
{
    static string Sources(string reads, bool apart = false, string more = "") =>
        """say {"m":"sources","chosen":{"person":"yours","kind":"libreLinkUp"},"list":[{"kind":"libreLinkUp","account":"ana@example.com","state":"live","people":[{"id":"p1","name":"Ana"},{"id":"p2","name":"Bea"},{"id":"p3","name":"Carla"}],"reads":"READS","held":"READS"},{"kind":"nightscout","account":"https://a.example","state":"live","reads":"https://a.example"}MORE],"keepsApart":APART}"""
            .Replace("READS", reads, StringComparison.Ordinal).Replace("MORE", more, StringComparison.Ordinal)
            .Replace("APART", apart ? "true" : "false", StringComparison.Ordinal);

    /// <summary>Tells the test that the script came so far.</summary>
    const string Here = LogicRig.Marks;

    sealed class Quiet : WindowOpening
    {
        public void Go(PageId page, string? where = null) { }
        public void OpenPanel() { }
        public void Show(AddTreatmentForm form) { }
        public void CloseAddTreatment() { }
        public void OpenFollow() { }
    }

    sealed record Desk(LogicModel Model, WindowCoordinator Windows, List<Question> Questions)
    {
        /// <summary>The script came to its next <see cref="Here"/>.</summary>
        public async Task Came()
        {
            await MainThread.Until(() => Model.Damaged != null);
            Assert.NotNull(Model.Damaged);
            Model.CloseDamaged();
        }

        /// <summary>Does it, and the logic says the next lines of its script before that reaches it: the answer has its turn on this
        /// thread already, so what comes is taken after it.</summary>
        public void Crossed(Action answer)
        {
            answer();
            Model.Opened();
        }

        public async Task<Question> Asked(string title)
        {
            await MainThread.Until(() => Questions.Count > 0);
            var question = Assert.Single(Questions);
            Assert.Equal(title, question.Title);
            Questions.Clear();
            return question;
        }

        /// <summary>Nothing more is sent: the script stays where it is.</summary>
        public async Task SendsNothing()
        {
            await Task.Delay(150);
            Assert.Null(Model.Damaged);
            Assert.Null(Windows.Sources.NotDone);
        }
    }

    static Task With(string script, Func<Desk, Task> test, string greets = LogicRig.Works) =>
        LogicRig.Run(greets + "\n" + script, async rig =>
        {
            await rig.IsReady();
            AppModel model = rig.Model;
            await MainThread.Until(() => model.Connected(SourceKind.Nightscout));
            var windows = new WindowCoordinator(rig.Model, new Quiet(), pcName: "Test PC");
            var questions = new List<Question>();
            windows.Sources.Shown = new SettingsHost(windows.Settings)
            {
                App = rig.Model,
                Sources = windows.Sources,
                Leave = windows.Leave,
                Ask = questions.Add,
            };
            await test(new(rig.Model, windows, questions));
        });

    /// <summary>Ana allows this PC while <i>Same person</i> is on its way: it was about the history before hers.</summary>
    [Fact]
    public Task TheirYesCrossesTheChoice() => With($$"""
        {{Sources("p1")}}
        follow requested
        on opened
        follow following
        {{Sources("p1").Replace("""{"person":"yours","kind":"libreLinkUp"}""", """{"person":"theirs","kind":"sukrara"}""", StringComparison.Ordinal)}}
        on choose {"kind":"nightscout","same":true,"history":1}{{Here}}
        on choose{{Here}}
        """, async desk =>
    {
        await MainThread.Until(() => desk.Model.Link is LinkState.Requested);
        desk.Windows.Sources.PickSource(SourceKind.Nightscout);
        var question = await desk.Asked("Is it the same person?");
        desk.Crossed(question.Answers[0].Act);
        await desk.Came();
        LeaveAsk? next = null;
        await MainThread.Until(() => (next ??= desk.Windows.Leave.Next(LeaveOrigin.Settings)) != null);
        Assert.IsType<LeaveAsk.Keep>(next);
        await desk.SendsNothing();
        Assert.Equal((SourceKind.Sukrara, true), (desk.Model.SourceKind, desk.Model.Link.IsFollowing));
        Assert.Empty(desk.Questions);
    });

    /// <summary>Bea is read by now, and the person said to read Carla instead of Ana: asked anew, about Bea.</summary>
    [Fact]
    public Task AnotherPersonCrossesTheOnePicked() => With($$"""
        {{Sources("p1")}}
        on opened
        {{Sources("p2")}}
        say {"m":"readings","history":7,"list":[[1798135200,99,null,null]]}
        on patient {"id":"p3","same":false,"history":1}{{Here}}
        on patient {"id":"p3","same":false,"history":7}{{Here}}
        """, async desk =>
    {
        desk.Windows.Sources.Read(SourceKind.LibreLinkUp, "p3", "Carla");
        var question = await desk.Asked("Read Carla's glucose?");
        Assert.StartsWith("Ana's readings", question.Text);
        desk.Crossed(question.Answers[0].Act);
        await desk.Came();
        question = await desk.Asked("Read Carla's glucose?");
        Assert.StartsWith("Bea's readings", question.Text);
        await desk.SendsNothing();
        question.Answers[0].Act();
        await desk.Came();
    });

    /// <summary>Nothing was asked, for the histories stay apart, and it crossed all the same: nothing is sent again, and nothing is
    /// said to have failed. The person picks again.</summary>
    [Fact]
    public Task AChoiceNobodyWasAskedAbout() => With($$"""
        {{Sources("p1", apart: true)}}
        on opened
        {{Sources("p2", apart: true)}}
        say {"m":"readings","history":7,"list":[]}
        on choose {"same":null,"history":1}{{Here}}
        on choose {"same":null,"history":7}{{Here}}
        """, async desk =>
    {
        desk.Crossed(() => desk.Windows.Sources.PickSource(SourceKind.Nightscout));
        await desk.Came();
        await desk.SendsNothing();
        Assert.Empty(desk.Questions);
        // the number of a history with no reading at all
        desk.Windows.Sources.PickSource(SourceKind.Nightscout);
        await desk.Came();
    });

    /// <summary>The address of a phone, over an answer: asked anew with the history that is here now, and what was typed stays.</summary>
    [Fact]
    public Task TheAddressOfAPhoneCrosses() => With($$"""
        refuse site whose
        {{Sources("p1", more: ",{\"kind\":\"lanJuggluco\"}")}}
        on site {"same":null,"history":1}{{Here}}
        on opened
        say {"m":"readings","history":7,"list":[]}
        on site {"same":true,"history":1}{{Here}}
        reply site {}
        on site {"same":true,"history":7}{{Here}}
        """, async desk =>
    {
        var phone = desk.Windows.Sources.Juggluco;
        phone.Address = "192.168.1.23";
        phone.Connect();
        await desk.Came();
        desk.Crossed((await desk.Asked("Is it the same person?")).Answers[0].Act);
        await desk.Came();
        var question = await desk.Asked("Is it the same person?");
        Assert.Equal(("192.168.1.23", null), (phone.Address, phone.Problem));
        await desk.SendsNothing();
        question.Answers[0].Act();
        await desk.Came();
        await MainThread.Until(() => !phone.Busy);
        Assert.Null(phone.Refused);
    });

    /// <summary>The number is that of the last history taken, one with no reading too, never a late line's of one before; and
    /// the next run's have nothing to do with it.</summary>
    [Fact]
    public void TheNumberIsTheLastOneTaken()
    {
        var history = new LogicHistory();
        Assert.Null(history.Number);
        history.Take(new(5, [new(1798135200, 99, null, null)]));
        history.Take(new(6, []));
        history.Take(new(5, [new(1798135260, 98, null, null)]));
        Assert.Equal((6, null), (history.Number, history.Newest));
        history.Clear();
        Assert.Null(history.Number);
    }

    const string Silent = """
        on start
        say {"m":"hello","v":1,"build":"test"}
        beat 0.02
        """;

    /// <summary>A first start: the logic has sent no history, so none is meant. Once it has sent one, null is another.</summary>
    [Fact]
    public Task BeforeTheFirstHistory() => With($$"""
        on choose {"history":null}{{Here}}
        on opened
        say {"m":"readings","history":4,"list":[]}
        on choose {"history":null}{{Here}}
        on choose {"history":4}{{Here}}
        """, async desk =>
    {
        AppModel m = desk.Model;
        Assert.True((await m.Choose(SourceKind.Nightscout, same: null)).Done);
        await desk.Came();
        Task<SourceAnswer>? crossed = null;
        desk.Crossed(() => { });
        crossed = m.Choose(SourceKind.Nightscout, same: null);
        Assert.Equal(SourceRefusal.Changed, (await crossed).Why);
        await desk.Came();
        Assert.True((await m.Choose(SourceKind.Nightscout, same: null)).Done);
        await desk.Came();
    }, greets: Silent + "\n" + Sources("p1") + "\nsay {\"m\":\"ready\"}");
}
#endif
