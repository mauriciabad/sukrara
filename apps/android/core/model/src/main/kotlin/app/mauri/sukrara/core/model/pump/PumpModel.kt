// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.pump

/*
 * THE pump model (contracts/pump/model.json, README.md; the Mac's SukraraCore/Pump the same): every pump and source in
 * one vocabulary. Times are epoch seconds, units insulin units, rates absolute u/h. Each enum's ids are model.json's
 * (PumpContractTest checks them).
 */

/** Where the algorithm runs: a pump-run system keeps dosing without the phone; a phone-run loop stops. */
enum class PumpAlgorithm(
    val id: String,
) {
    Pump("pump"),
    Phone("phone"),
    None("none"),
    Unknown("unknown"),
    ;

    companion object {
        fun of(id: String?): PumpAlgorithm? = entries.firstOrNull { it.id == id }
    }
}

/** The automation level now; the vendor's word goes beside it ([PumpAutomation.name]). */
enum class Automation(
    val id: String,
) {
    Automatic("automatic"),
    Limited("limited"),
    Manual("manual"),
    Off("off"),
    Unknown("unknown"),
    ;

    companion object {
        fun of(id: String?): Automation? = entries.firstOrNull { it.id == id }
    }
}

/** What the basal is doing (Tidepool's deliveryType). */
enum class DeliveryKind(
    val id: String,
) {
    Scheduled("scheduled"),
    Temp("temp"),
    Automated("automated"),
    Suspended("suspended"),
    Unknown("unknown"),
    ;

    companion object {
        fun of(id: String?): DeliveryKind? = entries.firstOrNull { it.id == id }
    }
}

/** Who suspended: the person, the pump before / at a low, the pump for a fault, the phone's controller. */
enum class SuspendWhy(
    val id: String,
) {
    Person("person"),
    Low("low"),
    Fault("fault"),
    Controller("controller"),
    ;

    companion object {
        fun of(id: String?): SuspendWhy? = entries.firstOrNull { it.id == id }
    }
}

/** What the source's active insulin counts (docs/53 §1.3). */
enum class IobCounts(
    val id: String,
) {
    Bolus("bolus"),
    Net("net"),
    Delivered("delivered"),
    ;

    companion object {
        fun of(id: String?): IobCounts? = entries.firstOrNull { it.id == id }
    }
}

/** The parts she looks after. */
enum class PartKind(
    val id: String,
) {
    Site("site"),
    Insulin("insulin"),
    Battery("battery"),
    Controller("controller"),
    ;

    companion object {
        fun of(id: String?): PartKind? = entries.firstOrNull { it.id == id }
    }
}

/** The site badge's icon: set D (tubed and clip-on tubeless sets) or Pod A (true pods). */
enum class SiteLook(
    val id: String,
) {
    Set("set"),
    Pod("pod"),
    ;

    companion object {
        fun of(id: String?): SiteLook? = entries.firstOrNull { it.id == id }
    }
}

/** Who said a part changed: the pump's own event wins over a tap. */
enum class PartBy(
    val id: String,
) {
    Pump("pump"),
    Person("person"),
    Follower("follower"),
    ;

    companion object {
        fun of(id: String?): PartBy? = entries.firstOrNull { it.id == id }
    }
}

/** A mode interval's kind (docs/50 "Modes across pumps"); pause over and holding are derived ([PumpFlow]). */
enum class ModeKind(
    val id: String,
) {
    Less("less"),
    More("more"),
    Sleep("sleep"),
    Limited("limited"),
    Manual("manual"),
    Pause("pause"),
    Stopped("stopped"),
    ;

    companion object {
        fun of(id: String?): ModeKind? = entries.firstOrNull { it.id == id }
    }
}

/** Who turned a mode on. */
enum class ModeBy(
    val id: String,
) {
    Person("person"),
    Pump("pump"),
    Automation("automation"),
    ;

    companion object {
        fun of(id: String?): ModeBy? = entries.firstOrNull { it.id == id }
    }
}

/** The bolus now (docs/53 §1.4). */
enum class BolusPhase(
    val id: String,
) {
    None("none"),
    Starting("starting"),
    Delivering("delivering"),
    Extended("extended"),
    Finished("finished"),
    Uncertain("uncertain"),
    ;

    companion object {
        fun of(id: String?): BolusPhase? = entries.firstOrNull { it.id == id }
    }
}

/** How a bolus ended. */
enum class BolusEnd(
    val id: String,
) {
    Completed("completed"),
    Cancelled("cancelled"),
    Alarm("alarm"),
    Uncertain("uncertain"),
    ;

    companion object {
        fun of(id: String?): BolusEnd? = entries.firstOrNull { it.id == id }
    }
}

/** The pump alarm kinds (docs/53 §5.3); [Other] keeps the pump's own code in [PumpAlarm.code]. */
enum class AlarmKind(
    val id: String,
) {
    DeliveryStopped("delivery_stopped"),
    Occlusion("occlusion"),
    InsulinLow("insulin_low"),
    InsulinEmpty("insulin_empty"),
    BatteryLow("battery_low"),
    BatteryEmpty("battery_empty"),
    SiteDetached("site_detached"),
    AutomationExit("automation_exit"),
    PodExpired("pod_expired"),
    PumpLinkLost("pump_link_lost"),

    /** A fingerstick restores automation (the 780G's "BG required" in Safe Basal). */
    BgRequired("bg_required"),

    /** The sensor's signal lost: a pump that reads the sensor itself (780G) says it. */
    SensorSignal("sensor_signal"),
    Other("other"),
    ;

    companion object {
        fun of(id: String?): AlarmKind? = entries.firstOrNull { it.id == id }
    }
}

/** What the insulin is doing now ([PumpRate.flow]); the shape's rate is 0 for every value but [Flowing]. */
enum class PumpFlow(
    val id: String,
) {
    Flowing("flowing"),
    Holding("holding"),
    Paused("paused"),
    PauseOver("pauseOver"),
    Stopped("stopped"),
    ;

    companion object {
        fun of(id: String?): PumpFlow? = entries.firstOrNull { it.id == id }
    }
}

/** The states that take a header slot, most important first (docs/50 "Slots and their priority"; [PumpOverrides]). */
enum class OverrideKind(
    val id: String,
) {
    Stopped("stopped"),
    PauseOver("pauseOver"),
    Paused("paused"),
    Bolus("bolus"),
    Extended("extended"),
    Limited("limited"),
    Manual("manual"),
    More("more"),
    Less("less"),
    Treatment("treatment"),
    Sleep("sleep"),
    ;

    companion object {
        fun of(id: String?): OverrideKind? = entries.firstOrNull { it.id == id }
    }
}

/** A badge's colour: normal, warning (the due day), error (late). */
enum class CareLevel(
    val id: String,
) {
    Ok("ok"),
    Warning("warning"),
    Error("error"),
    ;

    companion object {
        fun of(id: String?): CareLevel? = entries.firstOrNull { it.id == id }
    }
}

/** The automation level, the vendor's word ("Safe Basal", "Limited"), since when, and when it was said. */
data class PumpAutomation(
    val state: Automation,
    val name: String? = null,
    val since: Long? = null,
    val t: Long,
)

/** What the basal is doing now; [rate] is the source's own current rate (null: the source sends only doses). */
data class PumpDeliveryNow(
    val kind: DeliveryKind,
    val why: SuspendWhy? = null,
    val rate: Double? = null,
    /** A suspend's or temp's set end, null = none. */
    val until: Long? = null,
    val t: Long,
)

/** The pump's own active insulin (a minus only when the source sends one). */
data class PumpIob(
    val units: Double,
    val counts: IobCounts,
    val t: Long,
)

/** Insulin left: units, or a floor the source says instead (Omnipod ">50u"). */
data class PumpInsulin(
    val units: Double?,
    val atLeast: Double? = null,
    val t: Long,
)

/** A battery: the pump's or the controller phone's. */
data class PumpBattery(
    val pct: Double,
    val charging: Boolean? = null,
    val t: Long,
)

/**
 * The bolus now: delivered of programmed, the extended part, estimated or reported, how it ended, and the meal she
 * announced with it by size ([meal], null = none).
 */
data class PumpBolus(
    val phase: BolusPhase,
    val delivered: Double? = null,
    val programmed: Double? = null,
    val extUnits: Double? = null,
    val extMinutes: Int? = null,
    val estimated: Boolean = false,
    /** When the running part ends (extended), null = unknown. */
    val end: Long? = null,
    val ended: BolusEnd? = null,
    val t: Long,
    val meal: MealSize? = null,
    /**
     * The share given so far (0–100) when the source says only that (AAPS's `progressPercent`): [delivered] and
     * [programmed] stay null.
     */
    val percent: Double? = null,
)

/** A meal announced by size, not grams (iLet, Medtrum, Diabeloop): less, usual or more than she usually eats. */
enum class MealSize(
    val id: String,
) {
    Less("less"),
    Usual("usual"),
    More("more"),
    ;

    companion object {
        fun of(id: String?): MealSize? = entries.firstOrNull { it.id == id }
    }
}

/** A pump alarm: its kind, the pump's own code, raised and cleared. */
data class PumpAlarm(
    val kind: AlarmKind,
    val code: String? = null,
    val t: Long,
    val cleared: Long? = null,
)

/**
 * The latest per source, a time per part (Tidepool's pumpStatus): parts arrive at different moments. [t] is the
 * source's last contact. [controller] is the phone's battery (for a pump-run system, the phone that uploads).
 */
data class PumpStatus(
    val t: Long,
    val model: String? = null,
    val algorithm: PumpAlgorithm = PumpAlgorithm.Unknown,
    val automation: PumpAutomation? = null,
    val delivery: PumpDeliveryNow? = null,
    val iob: PumpIob? = null,
    val insulin: PumpInsulin? = null,
    val battery: PumpBattery? = null,
    val controller: PumpBattery? = null,
    val bolus: PumpBolus? = null,
    /** The pump may or may not have delivered: never shown as delivered. */
    val uncertain: Boolean = false,
    val alarm: PumpAlarm? = null,
    /**
     * Her usual (u/h) as another Sukrara worked it out (a follower's `sukrara` source, PROTOCOL-v2 "Pump"): taken as
     * sent; null = worked out here from the rows.
     */
    val usual: Double? = null,
    /** Her typical peak (u) as another Sukrara worked it out: taken as sent; null = worked out here. */
    val peak: Double? = null,
)

/** A basal interval (Tidepool's basal): the floor line's source and her usual's for sources that report rates. */
data class DeliveryInterval(
    val kind: DeliveryKind,
    val start: Long,
    /** Its actual end, null = running. */
    val end: Long? = null,
    val expectedEnd: Long? = null,
    /** Absolute u/h, null = unknown. */
    val rate: Double? = null,
    /** The share of the scheduled basal for a percent temp (70 = 70 %). */
    val percent: Double? = null,
    /** Delivered units when the source says them: they win over rate × time. */
    val units: Double? = null,
    val why: SuspendWhy? = null,
)

/**
 * The automatic doses of one 5-minute slot `[start, start + 300)`: a dose-only source's auto basal pulses in [basal],
 * every automatic bolus (auto correction, SMB, Control-IQ's auto-bolus) in [bolus]. A source never puts the same
 * insulin in a slot and in an interval's rate.
 */
data class AutoSlot(
    val start: Long,
    val basal: Double = 0.0,
    val bolus: Double = 0.0,
    val count: Int = 0,
) {
    val units: Double get() = basal + bolus
}

/** One automatic dose as a source gives it, before it's grouped into its slot ([PumpRate.slots]). */
data class AutoDose(
    val t: Long,
    val units: Double,
    /** An automatic bolus (correction, SMB), not an auto basal pulse. */
    val bolus: Boolean,
)

/** One point of the active-insulin series: the pump's number as it arrived. */
data class IobPoint(
    val t: Long,
    val units: Double,
)

/** A mode interval: what ran, not the preset. [percent] is the share of normal insulin (an override's 70 or 135). */
data class PumpMode(
    val id: String,
    val kind: ModeKind,
    val name: String? = null,
    /** mg/dL. */
    val target: Double? = null,
    val percent: Double? = null,
    val start: Long,
    val expectedEnd: Long? = null,
    val end: Long? = null,
    val by: ModeBy = ModeBy.Person,
)

/** One part's session: its badge counts from [start]; [lifeDays] null = a level only. */
data class PumpPart(
    val kind: PartKind,
    val look: SiteLook? = null,
    /** The set's id (contracts/pump/sets.json), or a custom one's. */
    val type: String? = null,
    val lifeDays: Int? = null,
    val start: Long,
    val by: PartBy = PartBy.Person,
)
