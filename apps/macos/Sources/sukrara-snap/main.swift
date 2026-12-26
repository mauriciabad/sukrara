// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// sukrara-snap <surface> <output-dir>: renders one surface offline with synthetic data, for evidence and review.
// The one snapshot path (the app itself takes no snapshot flags). Debug builds only; no services, isolated data.
import Foundation

#if DEBUG
    import SukraraApp
    import SukraraTesting

    let args = Array(CommandLine.arguments.dropFirst())
    // the showcase is always drawn at its story's time: the process's clock goes there before anything reads its zone
    if let name = args.first, name.hasPrefix("showcase") {
        ShowcaseSnapshots.setClock(low: name.contains("low"), spanish: name.hasSuffix("-es"))
    }
    guard args.count == 2 else {
        FileHandle.standardError.write(Data("usage: sukrara-snap <surface> <output-dir>\n".utf8))
        exit(2)
    }
    let plan: LaunchPlan
    do {
        let scratch = FileManager.default.temporaryDirectory.appending(path: "sukrara-snap-\(UUID().uuidString)")
        plan = try LaunchPlan.snapshot(
            SnapshotRequest(surface: args[0], outputDirectory: URL(fileURLWithPath: args[1])),
            build: BuildInfo(isDebugBuild: true, bundlePath: Bundle.main.bundlePath, isBundle: false),
            scratch: scratch
        )
    } catch {
        FileHandle.standardError.write(Data("sukrara-snap: \(error.message)\n".utf8))
        exit(error.exitCode)
    }
    AlertBeep.follow(plan.mode)
    // Surfaces are registered by the chunks that build them; `…-es` renders the same surface in Spanish.
    var surface = args[0]
    if surface.hasSuffix("-es") {
        surface.removeLast(3)
        WindowSnapshots.useLanguage("es")
    }
    switch surface {
    case "card":
        do {
            let n = try CardSnapshots.render(to: URL(fileURLWithPath: args[1]))
            print("sukrara-snap: \(n) card pictures in \(args[1])")
        } catch {
            FileHandle.standardError.write(Data("sukrara-snap: \(error)\n".utf8))
            exit(1)
        }
    case "windows":
        do {
            let n = try WindowSnapshots.render(to: URL(fileURLWithPath: args[1]))
            print("sukrara-snap: \(n) window pictures in \(args[1])")
        } catch {
            FileHandle.standardError.write(Data("sukrara-snap: \(error)\n".utf8))
            exit(1)
        }
    case "shell":
        do {
            let n = try ShellSnapshots.render(to: URL(fileURLWithPath: args[1]))
            print("sukrara-snap: \(n) menu bar and panel pictures in \(args[1])")
        } catch {
            FileHandle.standardError.write(Data("sukrara-snap: \(error)\n".utf8))
            exit(1)
        }
    case "showcase-low": fallthrough  // the same day at the low (setClock above)
    case "showcase":
        do {
            let n = try ShowcaseSnapshots.render(to: URL(fileURLWithPath: args[1]), cards: ShowcaseCards.draw)
            print("sukrara-snap: \(n) showcase pictures in \(args[1])")
        } catch {
            FileHandle.standardError.write(Data("sukrara-snap: \(error)\n".utf8))
            exit(1)
        }
    case "pump":
        do {
            let n = try PumpSnapshots.render(to: URL(fileURLWithPath: args[1]))
            print("sukrara-snap: \(n) synthetic pump states in \(args[1])/pump.txt")
        } catch {
            FileHandle.standardError.write(Data("sukrara-snap: \(error)\n".utf8))
            exit(1)
        }
    case "flow":
        do {
            let maps = FlowCases.mac
            let n = try FlowSnapshots.render(maps, to: URL(fileURLWithPath: args[1]))
            print("sukrara-snap: \(n) sheets of \(maps.count) maps in \(args[1])")
        } catch {
            FileHandle.standardError.write(Data("sukrara-snap: \(error)\n".utf8))
            exit(1)
        }
    default:
        FileHandle.standardError.write(Data("sukrara-snap: unknown surface '\(args[0])' (plan: \(plan.mode))\n".utf8))
        exit(2)
    }
#else
    FileHandle.standardError.write(Data("sukrara-snap is only available in debug builds\n".utf8))
    exit(2)
#endif
