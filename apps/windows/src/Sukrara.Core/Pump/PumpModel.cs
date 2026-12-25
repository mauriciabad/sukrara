// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

// THE pump model (contracts/pump/model.json, README.md): every pump and source in one vocabulary. Times are epoch
// seconds, units insulin units, rates absolute u/h. Each enum's raw values are model.json's ids (PumpTests checks
// them).

/// <summary>Where the algorithm runs: a pump-run system keeps dosing without the phone; a phone-run loop
/// stops.</summary>
public enum PumpAlgorithm { Pump, Phone, None, Unknown }

/// <summary>The automation level now; the vendor's word goes beside it (<c>PumpAutomation.Name</c>).</summary>
public enum Automation { Automatic, Limited, Manual, Off, Unknown }

/// <summary>What the basal is doing (Tidepool's deliveryType).</summary>
public enum DeliveryKind { Scheduled, Temp, Automated, Suspended, Unknown }

/// <summary>Who suspended: the person, the pump before / at a low, the pump for a fault, the phone's
/// controller.</summary>
public enum SuspendWhy { Person, Low, Fault, Controller }

/// <summary>What the source's active insulin counts (docs/53 §1.3).</summary>
public enum IobCounts { Bolus, Net, Delivered }

/// <summary>The parts she looks after.</summary>
public enum PartKind { Site, Insulin, Battery, Controller }

/// <summary>The site badge's icon: set D (tubed and clip-on tubeless sets) or Pod A (true pods).</summary>
public enum SiteLook { Set, Pod }

/// <summary>Who said a part changed: the pump's own event wins over a tap.</summary>
public enum PartBy { Pump, Person, Follower }

/// <summary>A mode interval's kind (docs/50 "Modes across pumps"); pause over and holding are derived
/// (<see cref="PumpFlow"/>).</summary>
public enum ModeKind { Less, More, Sleep, Limited, Manual, Pause, Stopped }

/// <summary>Who turned a mode on.</summary>
public enum ModeBy { Person, Pump, Automation }

/// <summary>The bolus now (docs/53 §1.4).</summary>
public enum BolusPhase { None, Starting, Delivering, Extended, Finished, Uncertain }

/// <summary>How a bolus ended.</summary>
public enum BolusEnd { Completed, Cancelled, Alarm, Uncertain }

/// <summary>The pump alarm kinds (docs/53 §5.3); <c>Other</c> keeps the pump's own code in
/// <c>PumpAlarm.Code</c>.</summary>
public enum AlarmKind
{
    [Raw("delivery_stopped")] DeliveryStopped,
    Occlusion,
    [Raw("insulin_low")] InsulinLow,
    [Raw("insulin_empty")] InsulinEmpty,
    [Raw("battery_low")] BatteryLow,
    [Raw("battery_empty")] BatteryEmpty,
    [Raw("site_detached")] SiteDetached,
    [Raw("automation_exit")] AutomationExit,
    [Raw("pod_expired")] PodExpired,
    [Raw("pump_link_lost")] PumpLinkLost,
    /// <summary>A fingerstick restores automation (the 780G's "BG required" in Safe Basal).</summary>
    [Raw("bg_required")] BgRequired,
    /// <summary>The sensor's signal lost: a pump that reads the sensor itself (780G) says it.</summary>
    [Raw("sensor_signal")] SensorSignal,
    Other,
}

/// <summary>A meal announced by size, not grams (iLet, Medtrum, Diabeloop): less, usual or more than she usually eats.
/// </summary>
public enum MealSize { Less, Usual, More }

/// <summary>What the insulin is doing now (<c>PumpRate.Flow</c>); the shape's rate is 0 for every value but
/// <c>Flowing</c>. </summary>
public enum PumpFlow { Flowing, Holding, Paused, PauseOver, Stopped }

/// <summary>The states that take a header slot, most important first (docs/50 "Slots and their priority";
/// <see cref="PumpOverrides"/>): the order declared is the priority.</summary>
public enum OverrideKind { Stopped, PauseOver, Paused, Bolus, Extended, Limited, Manual, More, Less, Treatment, Sleep }

public static class OverrideKinds
{
    extension(OverrideKind kind)
    {
        /// <summary>The priority: lower first.</summary>
        public int Rank => (int)kind;
    }
}

/// <summary>A badge's colour: normal, warning (the due day), error (late).</summary>
public enum CareLevel { Ok, Warning, Error }

/// <summary>The automation level, the vendor's word ("Safe Basal", "Limited"), since when, and when it was
/// said.</summary>
public sealed record PumpAutomation(Automation State, long T, string? Name = null, long? Since = null);

/// <summary>What the basal is doing now.</summary>
/// <param name="Rate">The source's own current rate (null: the source sends only doses).</param>
/// <param name="Until">A suspend's or temp's set end, null = none.</param>
public sealed record PumpDeliveryNow(
    DeliveryKind Kind, long T, SuspendWhy? Why = null, double? Rate = null, long? Until = null);

/// <summary>The pump's own active insulin (a minus only when the source sends one).</summary>
public sealed record PumpIob(double Units, IobCounts Counts, long T);

/// <summary>Insulin left: units, or a floor the source says instead (Omnipod "&gt;50u").</summary>
public sealed record PumpInsulin(double? Units, long T, double? AtLeast = null);

/// <summary>A battery: the pump's or the controller phone's.</summary>
public sealed record PumpBattery(double Pct, long T, bool? Charging = null);

/// <summary>The bolus now: delivered of programmed, the extended part, estimated or reported, how it ended.</summary>
/// <param name="End">When the running part ends (extended), null = unknown.</param>
/// <param name="Meal">The meal she announced with it by size, null = none.</param>
/// <param name="Percent">The share given so far (0–100) when the source says only that (AAPS's <c>progressPercent</c>):
/// delivered and programmed stay null.</param>
public sealed record PumpBolus(
    BolusPhase Phase, long T, double? Delivered = null, double? Programmed = null, double? ExtUnits = null,
    int? ExtMinutes = null, bool Estimated = false, long? End = null, BolusEnd? Ended = null, MealSize? Meal = null,
    double? Percent = null);

/// <summary>A pump alarm: its kind, the pump's own code, raised and cleared.</summary>
public sealed record PumpAlarm(AlarmKind Kind, long T, string? Code = null, long? Cleared = null);

/// <summary>The latest per source, a time per part (Tidepool's pumpStatus): parts arrive at different
/// moments.</summary>
/// <param name="T">The source's last contact.</param>
/// <param name="Controller">The phone's battery (for a pump-run system, the phone that uploads).</param>
/// <param name="Uncertain">The pump may or may not have delivered: never shown as delivered.</param>
/// <param name="Usual">Her usual (u/h) as another Sukrara worked it out (a follower's <c>sukrara</c> source,
/// PROTOCOL-v2 "Pump"): taken as sent; null = worked out here from the rows.</param>
/// <param name="Peak">Her typical peak (u) as another Sukrara worked it out: taken as sent; null = worked out
/// here.</param>
public sealed record PumpStatus(
    long T, string? Model = null, PumpAlgorithm Algorithm = PumpAlgorithm.Unknown, PumpAutomation? Automation = null,
    PumpDeliveryNow? Delivery = null, PumpIob? Iob = null, PumpInsulin? Insulin = null, PumpBattery? Battery = null,
    PumpBattery? Controller = null, PumpBolus? Bolus = null, bool Uncertain = false, PumpAlarm? Alarm = null,
    double? Usual = null, double? Peak = null);

/// <summary>A basal interval (Tidepool's basal): the floor line's source and her usual's for sources that report rates.
/// </summary>
/// <param name="End">Its actual end, null = running.</param>
/// <param name="Rate">Absolute u/h, null = unknown.</param>
/// <param name="Percent">The share of the scheduled basal for a percent temp (70 = 70 %).</param>
/// <param name="Units">Delivered units when the source says them: they win over rate × time.</param>
public sealed record DeliveryInterval(
    DeliveryKind Kind, long Start, long? End = null, long? ExpectedEnd = null, double? Rate = null, double? Percent = null,
    double? Units = null, SuspendWhy? Why = null);

/// <summary>The automatic doses of one 5-minute slot <c>[Start, Start + 300)</c>: a dose-only source's auto basal
/// pulses in
/// <paramref name="Basal"/>, every automatic bolus (auto correction, SMB, Control-IQ's auto-bolus) in
/// <paramref name="Bolus"/>. A source never puts the same insulin in a slot and in an interval's rate.</summary>
public sealed record AutoSlot(long Start, double Basal = 0, double Bolus = 0, int Count = 0)
{
    public double Units => Basal + Bolus;
}

/// <summary>One automatic dose as a source gives it, before it's grouped into its slot
/// (<c>PumpRate.Slots</c>).</summary>
/// <param name="Bolus">An automatic bolus (correction, SMB), not an auto basal pulse.</param>
public sealed record AutoDose(long T, double Units, bool Bolus);

/// <summary>One point of the active-insulin series: the pump's number as it arrived.</summary>
public sealed record IobPoint(long T, double Units);

/// <summary>A mode interval: what ran, not the preset.</summary>
/// <param name="Target">mg/dL.</param>
/// <param name="Percent">The share of normal insulin (an override's 70 or 135).</param>
public sealed record PumpMode(
    string Id, ModeKind Kind, long Start, string? Name = null, double? Target = null, double? Percent = null,
    long? ExpectedEnd = null, long? End = null, ModeBy By = ModeBy.Person);

/// <summary>One part's session: its badge counts from <paramref name="Start"/>; <paramref name="LifeDays"/> null = a
/// level only.</summary>
/// <param name="Type">The set's id (contracts/pump/sets.json), or a custom one's.</param>
public sealed record PumpPart(
    PartKind Kind, long Start, SiteLook? Look = null, string? Type = null, int? LifeDays = null,
    PartBy By = PartBy.Person);
