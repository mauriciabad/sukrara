// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import ActivityKit
import SukraraCore
import SukraraGraph
import SwiftUI
import WidgetKit

/// The glucose on the Lock Screen, in the Dynamic Island, over the whole screen in StandBy, on CarPlay's Dashboard and in the
/// Apple Watch's Smart Stack. With Sukrara asleep iOS draws it again just once, when the value turns old (`isStale`), and that
/// picture may stand for hours: so the value is struck through, how long ago it was goes on by itself (`Text` with a date), and
/// what would be wrong later is left out (`WidgetSnapshot.standing`).
struct GlucoseLiveActivity: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: GlucoseActivity.self) { context in
            Placed(shown: ActivityLook(context.state, isOld: context.isStale), alertsGoOn: context.state.alertsGoOn)
                .privacySensitive()
                // a tap says that somebody is there (as on the widgets)
                .widgetURL(URL(string: SukraraIDs.Link.panel))
        } dynamicIsland: { context in
            let shown = ActivityLook(context.state, isOld: context.isStale)
            return DynamicIsland {
                DynamicIslandExpandedRegion(.leading) {
                    if let shown, !shown.waits { CardPicture(shown, .value).frame(height: 44) }
                }
                DynamicIslandExpandedRegion(.trailing) {
                    if let shown, !shown.waits { CardPicture(shown, .slots).frame(height: 44) }
                }
                DynamicIslandExpandedRegion(.bottom) {
                    if let shown, shown.waits {
                        WaitingText(shown: shown)
                    } else if let shown {
                        VStack(spacing: 4) {
                            ActivityAboutLine(shown: shown)
                            CardPicture(shown.inIsland, .graph).frame(height: shown.hasLine ? 58 : 76)
                        }
                        .accessibilityElement(children: .ignore)
                        .accessibilityLabel(shown.spoken)
                    } else {
                        EndedText(alertsGoOn: context.state.alertsGoOn)
                    }
                }
            } compactLeading: {
                // each small part has the link itself: with only the whole island's, a tap opened Sukrara and brought it no word of it
                // (simulator, iOS 27.0), so it answered nothing
                Group {
                    if let warmUp = shown?.warmUp {
                        WarmUpRing(warmUp: warmUp)
                    } else {
                        Text(verbatim: shown?.now ?? GlucoseCard.noValueText).bold().monospacedDigit()
                            .foregroundStyle(shown?.colour ?? .secondary)
                    }
                }
                .widgetURL(URL(string: SukraraIDs.Link.panel))
            } compactTrailing: {
                Group {
                    if let warmUp = shown?.warmUp {
                        Self.time(to: warmUp.upperBound).foregroundStyle(.secondary)
                    } else if let shown, shown.now != nil {
                        WhereWide { Text(verbatim: shown.look.arrowText ?? "").bold().foregroundStyle(shown.colour) }
                    } else if let shown, !shown.waits {
                        // how long ago the reading was
                        Self.time(to: shown.at).foregroundStyle(.secondary)
                    }
                }
                .widgetURL(URL(string: SukraraIDs.Link.panel))
            } minimal: {
                Group {
                    if let warmUp = shown?.warmUp {
                        WarmUpRing(warmUp: warmUp)
                    } else {
                        Text(verbatim: shown?.now ?? GlucoseCard.noValueText).bold().monospacedDigit()
                            .minimumScaleFactor(0.7)
                            .foregroundStyle(shown?.colour ?? .secondary)
                    }
                }
                .widgetURL(URL(string: SukraraIDs.Link.panel))
            }
            .widgetURL(URL(string: SukraraIDs.Link.panel))
        }
        // without it CarPlay and the watch put the closed Island's two parts side by side
        .supplementalActivityFamilies([.small])
    }

    /// "42 min", since `date` or until it; it goes on without anybody drawing it again.
    private static func time(to date: Date) -> some View {
        Text(
            .currentDate,
            format: .offset(
                to: date, allowedFields: [.day, .hour, .minute], maxFieldCount: 1, sign: .never)
        )
        .textVariant(.sizeDependent)
        // with more room it says "42 minutes", and the Island goes over half the screen's top
        .frame(maxWidth: 48)
        .lineLimit(1)
    }
}

/// The Island has less room beside another app's Live Activity and with the iPhone turned (iOS 27): there the arrow goes, so that
/// the value stays whole.
private struct WhereWide<Content: View>: View {
    @ViewBuilder let content: Content

    var body: some View {
        if #available(iOS 27.0, *) { UnlessNarrow { content } } else { content }
    }
}

@available(iOS 27.0, *)
private struct UnlessNarrow<Content: View>: View {
    @ViewBuilder let content: Content
    @Environment(\.isDynamicIslandLimitedInWidth) private var isNarrow

    var body: some View {
        if !isNarrow { content }
    }
}

/// The form for where iOS shows it.
private struct Placed: View {
    let shown: ActivityLook?
    let alertsGoOn: Bool
    @Environment(\.activityFamily) private var family
    /// Over the whole screen, in StandBy.
    @Environment(\.isActivityFullscreen) private var isFullscreen

    var body: some View {
        Group {
            if family == .small {
                SmallActivityView(shown: shown)
            } else {
                ActivityCardView(shown: shown, alertsGoOn: alertsGoOn)
            }
        }
        .environment(\.colorScheme, .dark)
        // StandBy's own ground is black: with the card's the picture would stand in a grey box
        .activityBackgroundTint(isFullscreen ? .black : Color(cgColor: GlucoseCard.widgetBackground(dark: true)))
        .activitySystemActionForegroundColor(.white)
    }
}

extension CardPicture {
    /// A part of it in the Dynamic Island, which is always dark.
    fileprivate init(_ shown: ActivityLook, _ part: CardPart) {
        self.init(snapshot: shown.snapshot, data: shown.data, surface: .island, part: part, dark: true)
    }
}
