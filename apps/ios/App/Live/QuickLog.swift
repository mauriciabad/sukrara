// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
@preconcurrency import UserNotifications

extension QuickLog.App {
    /// The real app's.
    init(_ logic: LiveLogic, _ model: AppModel) {
        self.init(
            ready: { [weak logic] in await logic?.settled() },
            lock: { [weak model] in model?.logLock },
            treatments: { [weak model] in model?.treatments ?? [] },
            alerts: { [weak model] in model?.alerts ?? AlertFacts() },
            add: { [weak model] in
                await model?.add($0) ?? .failure(Problem.Error(problem: Problem(doing: .log, why: .noLogic)))
            },
            undo: { [weak model] in await model?.undo($0) },
            openForm: { [weak model] in model?.answersAlert = $0 })
    }
}

/// One treatment that was understood and isn't saved yet.
nonisolated struct Dose: Codable, Equatable, Sendable {
    var kind: Treatment.Kind
    var amount: Double
    /// When it happened (epoch s).
    var at: Int64
    /// Not what this person usually logs, as `OddAmount`.
    var odd: String?

    var entry: Treatment { Treatment(k: kind, a: amount, t: at, u: 0, o: .phone) }
}

/// Treatments logged without Sukrara's form: typed at an alert's notification, said to Siri or typed in Shortcuts
/// (`LogTreatmentIntent`). THE one place that reads and saves them; it needs no screen and works with the iPhone locked.
///
/// - What was said is read by the assistants' rules (contracts/assistants), never guessed: a sentence with a word that they can't
///   explain isn't saved.
/// - Nothing is saved before the person has seen or heard kind and amount and said yes. Carbs typed as a number at a low's own
///   field are that yes: the field is for grams of carbs, and *Save Carbs* is pressed beside the number. Insulin is asked for once more.
/// - One silent notification says what became of it, with *Undo*: a newer one takes its place.
final class QuickLog {
    /// What Sukrara does for it.
    struct App {
        /// All that is kept has been read: iOS may have started Sukrara for just this.
        var ready: () async -> Void
        var lock: () -> LogLock?
        var treatments: () -> [Treatment]
        var alerts: () -> AlertFacts
        var add: ([Dose]) async -> Result<LogChange, Problem.Error>
        var undo: (LogChange) async -> Problem?
        /// Opens the form at this kind.
        var openForm: (TreatmentKind) -> Void
    }

    /// The person's answer to one of the notifications here, or to an alert's text field.
    nonisolated struct Answer: Sendable {
        var action: String
        var typed: String?
        /// The alert whose field it was.
        var side: AlertSide?
        /// What the notification was about.
        var note: Note?

        /// What a number alone means there.
        var kind: TreatmentKind? {
            if case .again(let kind)? = note { kind } else { side?.mainKind.treatment }
        }

        /// It brings Sukrara to the front.
        var isOpening: Bool { action == UNNotificationDefaultActionIdentifier }
    }

    /// What a notification here is about, in its `userInfo`.
    nonisolated enum Note: Codable, Equatable, Sendable {
        /// *Save 4u rapid insulin?*
        case asks([Dose])
        /// Not understood: it can be typed again, at what the alert's field was for.
        case again(TreatmentKind)
        /// Saved: the entries' ids.
        case saved([String])
        case said
    }

    enum Reading: Equatable {
        case understood([Dose])
        case unclear(Unclear)
    }

    /// How long after it was saved *undo the last one* still means it.
    static let undoable: TimeInterval = 12 * 3600

    private let app: App
    private let system: any SystemRings
    private let clock: any TimeSource
    private let url: URL
    private let languages: () -> [String]
    private let hold: () -> () -> Void

    /// `languages`: those a sentence is tried in, the likeliest first.
    init(
        app: App, system: any SystemRings, clock: any TimeSource, paths: SukraraPaths,
        languages: @escaping () -> [String] = { QuickLog.languages() }, hold: @escaping () -> () -> Void = { {} }
    ) {
        (self.app, self.system, self.clock, self.languages, self.hold) = (app, system, clock, languages, hold)
        url = paths.appSupport.appending(path: "quick.json", directoryHint: .notDirectory)
    }

    /// The app's language, then the person's others that the rules can read: a keyboard says nothing of its own.
    nonisolated static func languages(_ preferred: [String] = Locale.preferredLanguages) -> [String] {
        var all = [AppLanguage.current.rawValue]
        for one in preferred.compactMap({ Locale(identifier: $0).language.languageCode?.identifier })
        where TreatmentSentence.languages.contains(one) && !all.contains(one) { all.append(one) }
        return all
    }

    private var now: Int64 { Int64(clock.now.timeIntervalSince1970) }

    // MARK: reading

    /// What `text` says. `kind`: what a number alone is, in an alert's own field.
    func read(_ text: String, at kind: TreatmentKind? = nil, in languages: [String]? = nil) -> Reading {
        if let kind, let number = Self.number(text, grams: kind == .carbs) {
            // by the same rules, so that an odd amount is seen here too
            return read(kind == .carbs ? "\(number) grams of carbs" : "\(number) units of rapid insulin", in: ["en"])
        }
        var first: Reading?
        for language in languages ?? self.languages() {
            let one = reading(text, language)
            if case .understood = one { return one }
            first = first ?? one
        }
        return first ?? .unclear(Unclear(why: .unknown))
    }

    private func reading(_ text: String, _ language: String) -> Reading {
        let said = TreatmentSentence.read(text, language: language, now: clock.now, usual: usual)
        // what a correction would replace isn't settled yet: it is said again, whole
        if said.corrects { return .unclear(Unclear(why: .correction)) }
        // an odd amount is asked about like every other, and named in the question
        if let unclear = said.unclear, unclear.why != .odd { return .unclear(unclear) }
        let now = self.now
        var doses: [Dose] = []
        for one in said.treatments {
            guard let at = TreatmentForm.When(one.time ?? .now).resolve(now: now) else {
                return .unclear(Unclear(why: .time))
            }
            doses.append(Dose(kind: one.kind, amount: one.amount, at: at, odd: one.odd?.rawValue))
        }
        return doses.isEmpty ? .unclear(Unclear(why: .nothing)) : .understood(doses)
    }

    /// A number and nothing else, within the form's limits.
    private static func number(_ text: String, grams: Bool) -> String? {
        guard case .value(let amount) = TreatmentForm.parse(text, grams: grams) else { return nil }
        return amount.formatted(.number.locale(Locale(identifier: "en")).grouping(.never))
    }

    private var usual: UsualAmounts {
        let from = now - 30 * 86_400
        let recent = app.treatments().filter { $0.t >= from }
        func amounts(_ kind: Treatment.Kind) -> [Double] { recent.filter { $0.k == kind }.map(\.a) }
        return UsualAmounts(rapid: amounts(.rapid), long: amounts(.long), carbs: amounts(.carbs))
    }

    /// Amounts given one by one (Shortcuts); nil = one of them can't be, or there is none.
    func doses(rapid: Double?, long: Double?, carbs: Double?, minutesAgo: Int) -> [Dose]? {
        let given: [(Treatment.Kind, Double?)] = [(.rapid, rapid), (.long, long), (.carbs, carbs)]
        var doses: [Dose] = []
        for case (let kind, let amount?) in given {
            guard case .value(let good) = TreatmentForm.parse("\(amount)", grams: kind == .carbs) else { return nil }
            doses.append(Dose(kind: kind, amount: good, at: now - Int64(max(0, minutesAgo)) * 60))
        }
        return doses.isEmpty ? nil : doses
    }

    // MARK: saving

    /// Why nothing can be saved here now; nil = it can.
    func refusal() async -> String? {
        await app.ready()
        return app.lock().map(Words.lock)
    }

    /// The person said yes to these.
    func save(_ doses: [Dose]) async -> Result<LogChange, Problem.Error> {
        let release = hold()
        defer { release() }
        await app.ready()
        let answer = await app.add(doses)
        if case .success(let change) = answer {
            try? StoreFiles.write(JSONEncoder().encode(Last(ids: change.entries.map(\.id), at: now)), to: url)
            await show(.saved(change.entries.map(\.id)), title: QuickWords.saved(change.entries), body: quiets(doses))
        }
        return answer
    }

    /// What was saved here last.
    private struct Last: Codable {
        var ids: [String]
        var at: Int64
    }

    enum Undone: Equatable {
        case done([Treatment])
        /// Nothing was logged this way, too long ago, or it isn't in the log as it was.
        case nothing
        case failed(Problem)
    }

    /// Takes back what was saved here last.
    func undoLast() async -> Undone {
        guard let last = (try? Data(contentsOf: url)).flatMap({ try? JSONDecoder().decode(Last.self, from: $0) }),
            now - last.at <= Int64(Self.undoable)
        else { return .nothing }
        return await undo(last.ids)
    }

    private func undo(_ ids: [String]) async -> Undone {
        let release = hold()
        defer { release() }
        await app.ready()
        let entries = entries(ids)
        guard !entries.isEmpty else { return .nothing }
        if let problem = await app.undo(LogChange(.added, entries)) { return .failed(problem) }
        await show(.said, title: QuickWords.undone(entries), body: "")
        return .done(entries)
    }

    /// Those of `ids` that are in the log.
    func entries(_ ids: [String]) -> [Treatment] {
        ids.compactMap { id in app.treatments().first { $0.id == id } }
    }

    /// "Mutes lows for 15 min"; nil = nothing goes quiet.
    func quiets(_ doses: [Dose]) -> String? {
        let alerts = app.alerts()
        // each at its own time: the later one of a kind is what counts
        func at(_ kind: Treatment.Kind) -> Int64? { doses.filter { $0.kind == kind }.map(\.at).max() }
        let (rapid, carbs) = (at(.rapid), at(.carbs))
        guard let time = [rapid, carbs].compactMap(\.self).max() else { return nil }
        return Words.mutes(
            rapid: rapid == time, carbs: carbs == time, at: time, now: now, rules: alerts.rules,
            mirroring: alerts.mirroring)
    }

    // MARK: answers

    func take(_ answer: Answer) async {
        let release = hold()
        defer { release() }
        switch (answer.action, answer.note) {
        case (Self.typedAction, _):
            if let kind = answer.kind { await typed(answer.typed ?? "", at: kind) }
        case (Self.saveAction, .asks(let doses)?): await saveAsked(doses)
        case (Self.undoAction, .saved(let ids)?):
            switch await undo(ids) {
            case .done: break
            case .nothing:
                await show(
                    .said, title: Words.title(Problem(doing: .undo, why: .notFound)), body: QuickWords.changedSince)
            case .failed(let problem):
                await show(.saved(ids), title: Words.title(problem), body: Words.text(problem))
            }
        case (UNNotificationDefaultActionIdentifier, .asks(let doses)?):
            app.openForm(doses.first?.kind == .carbs ? .carbs : .rapidInsulin)
        case (UNNotificationDefaultActionIdentifier, .again(let kind)?): app.openForm(kind)
        default: break
        }
    }

    private func typed(_ text: String, at kind: TreatmentKind) async {
        if let why = await refusal() { return await show(.said, title: QuickWords.notSaved, body: why) }
        switch read(text, at: kind) {
        case .unclear(let unclear):
            await show(.again(kind), title: QuickWords.notSaved, body: QuickWords.why(unclear))
        case .understood(let doses):
            // the field for carbs, and a number of grams in it
            if kind == .carbs, Self.number(text, grams: true) != nil, doses.allSatisfy({ $0.odd == nil }) {
                await saveAsked(doses)
            } else {
                await show(
                    .asks(doses), title: QuickWords.ask(doses), body: QuickWords.details(doses, quiets: quiets(doses)))
            }
        }
    }

    private func saveAsked(_ doses: [Dose]) async {
        guard case .failure(let failure) = await save(doses) else { return }
        // the question stays, to be tried again
        await show(
            .asks(doses), title: Words.title(failure.problem) + ": " + QuickWords.list(doses.map(\.entry)),
            body: Words.text(failure.problem))
    }

    // MARK: the notification

    nonisolated static let id = "app.mauri.sukrara.quick"
    nonisolated static let noteKey = "quick"
    nonisolated static let typedAction = "app.mauri.sukrara.quick.typed"
    nonisolated static let saveAction = "app.mauri.sukrara.quick.save"
    nonisolated static let undoAction = "app.mauri.sukrara.quick.undo"

    /// It never sounds: the person is there, and what must ring is the alert's.
    private func show(_ note: Note, title: String, body: String?) async {
        let content = UNMutableNotificationContent()
        content.title = title
        content.body = body ?? ""
        content.sound = nil
        content.interruptionLevel = .active
        content.threadIdentifier = Self.id
        content.categoryIdentifier = Self.category(note)
        if let data = try? JSONEncoder().encode(note) { content.userInfo = [Self.noteKey: data] }
        let request = UNNotificationRequest(identifier: Self.id, content: content, trigger: nil)
        _ = await atMost(PhoneCenter.patience) { [system] in await system.add(request) }
    }

    nonisolated private static func category(_ note: Note) -> String {
        switch note {
        case .asks: id + ".asks"
        case .again(let kind): id + ".again." + kind.rawValue
        case .saved: id + ".saved"
        case .said: id + ".said"
        }
    }

    /// The answer in `response`; nil = it isn't for this.
    nonisolated static func answer(_ response: UNNotificationResponse) -> Answer? {
        answer(
            action: response.actionIdentifier, info: response.notification.request.content.userInfo,
            typed: (response as? UNTextInputNotificationResponse)?.userText)
    }

    nonisolated static func answer(action: String, info: [AnyHashable: Any], typed: String?) -> Answer? {
        let note = (info[noteKey] as? Data).flatMap { try? JSONDecoder().decode(Note.self, from: $0) }
        let side = (info[Notifier.sideKey] as? String).flatMap(AlertSide.init(rawValue:))
        guard note != nil || action == typedAction else { return nil }
        return Answer(action: action, typed: typed, side: side, note: note)
    }

    /// `alerts`' categories, each that has *Treatment* also with a text field in its place, one for carbs and one for rapid
    /// insulin; and the ones here.
    static func categories(with alerts: Set<UNNotificationCategory>) -> Set<UNNotificationCategory> {
        var all = alerts
        for category in alerts where category.identifier.hasSuffix(AlertNotificationIDs.treatmentSuffix) {
            for kind in fields {
                all.insert(
                    UNNotificationCategory(
                        identifier: category.identifier + "." + kind.rawValue,
                        actions: category.actions.map {
                            $0.identifier == AlertNotificationIDs.treatmentAction ? field(kind) : $0
                        }, intentIdentifiers: [], options: category.options))
            }
        }
        func add(_ note: Note, _ actions: [UNNotificationAction]) {
            all.insert(
                UNNotificationCategory(identifier: Self.category(note), actions: actions, intentIdentifiers: []))
        }
        add(
            .asks([]),
            [
                UNNotificationAction(identifier: saveAction, title: QuickWords.save),
                // it goes, and nothing was saved
                UNNotificationAction(identifier: id + ".no", title: QuickWords.dontSave),
            ])
        for kind in fields { add(.again(kind), [field(kind)]) }
        add(.saved([]), [UNNotificationAction(identifier: undoAction, title: QuickWords.undo)])
        return all
    }

    private static let fields = [TreatmentKind.carbs, .rapidInsulin]

    private static func field(_ kind: TreatmentKind) -> UNTextInputNotificationAction {
        UNTextInputNotificationAction(
            identifier: typedAction, title: QuickWords.field(kind), options: [],
            textInputButtonTitle: kind == .carbs ? QuickWords.saveCarbs : QuickWords.goOn,
            textInputPlaceholder: QuickWords.placeholder(kind))
    }

    /// An alert's notification with its text field in the place of *Treatment*, which would ask for the unlock.
    static func withField(_ request: UNNotificationRequest) -> UNNotificationRequest {
        let content = request.content
        guard content.categoryIdentifier.hasSuffix(AlertNotificationIDs.treatmentSuffix),
            let side = (content.userInfo[Notifier.sideKey] as? String).flatMap(AlertSide.init(rawValue:)),
            let kind = side.mainKind.treatment,
            let changed = content.mutableCopy() as? UNMutableNotificationContent
        else { return request }
        changed.categoryIdentifier += "." + kind.rawValue
        return UNNotificationRequest(identifier: request.identifier, content: changed, trigger: request.trigger)
    }
}
