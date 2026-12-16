package app.myown.core.ical

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

/** Accès typés aux propriétés courantes, sur un VEVENT ou un VTODO. */
val ICalComponent.uid get() = value("UID")
var ICalComponent.summary: String?
    get() = text("SUMMARY")
    set(v) = setText("SUMMARY", v?.takeIf { it.isNotBlank() })
var ICalComponent.description: String?
    get() = text("DESCRIPTION")
    set(v) = setText("DESCRIPTION", v?.takeIf { it.isNotBlank() })
var ICalComponent.location: String?
    get() = text("LOCATION")
    set(v) = setText("LOCATION", v?.takeIf { it.isNotBlank() })

fun ICalComponent.date(name: String): ICalDate? = prop(name)?.let(ICalDate::parse)
fun ICalComponent.setDate(name: String, d: ICalDate?) = if (d == null) { remove(name); Unit } else d.writeTo(this, name)

var ICalComponent.dtStart: ICalDate?
    get() = date("DTSTART")
    set(v) = setDate("DTSTART", v)
var ICalComponent.rrule: RRule?
    get() = value("RRULE")?.let(RRule::parse)
    set(v) = set("RRULE", v?.format())
val ICalComponent.recurrenceId: ICalDate? get() = date("RECURRENCE-ID")
val ICalComponent.isRecurring get() = prop("RRULE") != null || prop("RDATE") != null

var ICalComponent.categories: List<String>
    get() = props("CATEGORIES").flatMap { ICalText.splitList(it.value) }.distinct()
    set(v) {
        remove("CATEGORIES")
        if (v.isNotEmpty()) properties += ICalProperty("CATEGORIES", value = v.joinToString(",") { ICalText.escape(it) })
    }

/** Met à jour DTSTAMP / LAST-MODIFIED / SEQUENCE comme le ferait le web. */
fun ICalComponent.touch(bumpSequence: Boolean = false) {
    val now = ICalDate.now()
    now.writeTo(this, "DTSTAMP")
    now.writeTo(this, "LAST-MODIFIED")
    if (bumpSequence) set("SEQUENCE", ((value("SEQUENCE")?.toIntOrNull() ?: 0) + 1).toString())
}

// ---------------------------------------------------------------- VEVENT

var ICalComponent.dtEnd: ICalDate?
    get() = date("DTEND")
    set(v) = setDate("DTEND", v)

/** Durée effective d'un VEVENT (DTEND − DTSTART, ou DURATION, ou 1 jour / 0 par défaut). */
fun ICalComponent.eventDuration(zone: ZoneId = ZoneId.systemDefault()): Duration {
    val s = dtStart ?: return Duration.ZERO
    dtEnd?.let { e -> return Duration.between(s.localDateTime(zone), e.localDateTime(zone)).coerceAtLeast(Duration.ZERO) }
    value("DURATION")?.let(ICalDuration::parse)?.let { return it }
    return if (s.isAllDay) Duration.ofDays(1) else Duration.ZERO
}

private fun Duration.coerceAtLeast(min: Duration) = if (this < min) min else this

data class Alarm(val trigger: Duration, val relatedToEnd: Boolean = false, val absolute: ICalDate? = null)

/** Rappels (VALARM) d'un composant, sous forme de décalage relatif ou de date absolue. */
var ICalComponent.alarms: List<Alarm>
    get() = children("VALARM").mapNotNull { a ->
        val t = a.prop("TRIGGER") ?: return@mapNotNull null
        if (t.param("VALUE").equals("DATE-TIME", true)) Alarm(Duration.ZERO, absolute = ICalDate.parse(t))
        else ICalDuration.parse(t.value)?.let { Alarm(it, t.param("RELATED").equals("END", true)) }
    }
    set(list) {
        components.removeAll { it.name == "VALARM" }
        list.forEach { al ->
            val a = ICalComponent("VALARM")
            a.set("ACTION", "DISPLAY")
            a.setText("DESCRIPTION", summary ?: "Rappel")
            if (al.absolute != null) al.absolute.writeTo(a, "TRIGGER").also { a.prop("TRIGGER")?.setParam("VALUE", "DATE-TIME") }
            else a.set("TRIGGER", ICalDuration.format(al.trigger), if (al.relatedToEnd) listOf("RELATED" to "END") else emptyList())
            components += a
        }
    }

// ---------------------------------------------------------------- VTODO

var ICalComponent.due: ICalDate?
    get() = date("DUE")
    set(v) = setDate("DUE", v)
val ICalComponent.isCompleted get() = value("STATUS").equals("COMPLETED", true) || prop("COMPLETED") != null
var ICalComponent.priority: Int
    get() = value("PRIORITY")?.toIntOrNull() ?: 0
    set(v) = set("PRIORITY", v.takeIf { it in 1..9 }?.toString())
var ICalComponent.percentComplete: Int
    get() = value("PERCENT-COMPLETE")?.toIntOrNull() ?: 0
    set(v) = set("PERCENT-COMPLETE", v.takeIf { it in 1..100 }?.toString())

/** UID du parent (sous-tâche), via RELATED-TO;RELTYPE=PARENT (défaut RFC). */
var ICalComponent.parentUid: String?
    get() = props("RELATED-TO").firstOrNull { (it.param("RELTYPE") ?: "PARENT").equals("PARENT", true) }?.value
    set(v) {
        properties.removeAll { it.name == "RELATED-TO" && (it.param("RELTYPE") ?: "PARENT").equals("PARENT", true) }
        if (v != null) properties += ICalProperty("RELATED-TO", value = v)
    }

fun ICalComponent.markCompleted(done: Boolean) {
    if (done) {
        set("STATUS", "COMPLETED")
        ICalDate.now().writeTo(this, "COMPLETED")
        set("PERCENT-COMPLETE", "100")
    } else {
        set("STATUS", "NEEDS-ACTION")
        remove("COMPLETED")
        remove("PERCENT-COMPLETE")
    }
    touch()
}

/**
 * Le modèle « date / deadline » demandé, exprimé en iCalendar standard :
 * - **date** : à faire *ce jour-là* → DTSTART = DUE = ce jour (invisible avant) ;
 * - **deadline** : à faire *avant* → DUE seul (visible dès maintenant) ;
 * - **période** : DTSTART et DUE différents (visible à partir du début, échéance à la fin) ;
 * - **sans date**.
 */
enum class TaskTiming { NONE, DATE, DEADLINE, RANGE }

fun ICalComponent.taskTiming(zone: ZoneId = ZoneId.systemDefault()): TaskTiming {
    val s = dtStart
    val d = due
    return when {
        s == null && d == null -> TaskTiming.NONE
        s == null -> TaskTiming.DEADLINE
        d == null -> TaskTiming.DATE
        s.localDate(zone) == d.localDate(zone) -> TaskTiming.DATE
        else -> TaskTiming.RANGE
    }
}

/** Jour à partir duquel la tâche apparaît dans « Aujourd'hui » (null = tout de suite). */
fun ICalComponent.visibleFrom(zone: ZoneId = ZoneId.systemDefault()): LocalDate? = dtStart?.localDate(zone)

/**
 * Coche une tâche. Si elle est récurrente, on applique la méthode « avance » (celle de tasks.org,
 * comprise par le web) : une copie terminée est renvoyée pour l'historique, et la tâche d'origine
 * est déplacée à l'occurrence suivante (DTSTART et DUE décalés du même écart).
 *
 * @return la copie terminée à créer (nouvel UID), ou null si la tâche est simplement terminée.
 */
fun ICalComponent.completeOccurrence(zone: ZoneId = ZoneId.systemDefault(), now: LocalDateTime = LocalDateTime.now(zone)): ICalComponent? {
    val rule = rrule
    val anchorName = if (dtStart != null) "DTSTART" else "DUE"
    val anchor = date(anchorName)
    if (rule == null || anchor == null) { markCompleted(true); return null }

    val fromCompletion = value("X-MYOWN-REPEAT-FROM").equals("COMPLETION", true)
    val next: ICalDate? = if (fromCompletion) {
        // Répéter à partir de la date de réalisation : prochaine occurrence d'une règle qui
        // démarrerait aujourd'hui.
        val shifted = anchor.withLocal(now.toLocalDate().atTime(anchor.localDateTime(zone).toLocalTime()))
        Recurrence(shifted, rule.copy(count = null, until = null)).nextAfter(shifted.localDateTime(zone))
    } else {
        Recurrence.of(this, anchorName)?.nextAfter(anchor.localDateTime(zone))
    }

    val done = deepCopy().apply {
        remove("RRULE"); remove("RDATE"); remove("EXDATE"); remove("X-MYOWN-REPEAT-FROM")
        set("UID", UUID.randomUUID().toString())
        // L'historique n'est pas une sous-tâche cochée à refaire : on garde le lien parent tel quel.
        markCompleted(true)
    }

    if (next == null) { markCompleted(true); return null }
    val delta = Duration.between(anchor.localDateTime(zone), next.localDateTime(zone))
    dtStart?.let { dtStart = it.withLocal(it.localDateTime(zone).plus(delta)) }
    due?.let { due = it.withLocal(it.localDateTime(zone).plus(delta)) }
    rule.count?.let { c -> rrule = if (c > 1) rule.copy(count = c - 1) else null }
    // Les rappels relatifs suivent ; les rappels absolus sont décalés aussi.
    alarms = alarms.map { a -> a.absolute?.let { abs -> a.copy(absolute = abs.withLocal(abs.localDateTime(zone).plus(delta))) } ?: a }
    remove("COMPLETED")
    set("STATUS", "NEEDS-ACTION")
    remove("PERCENT-COMPLETE")
    touch()
    return done
}

// ---------------------------------------------------------------- Création

object ICalFactory {
    const val PRODID = "-//MyOwn//MyOwn Android//FR"

    fun newCalendar(component: ICalComponent): ICalComponent = ICalComponent("VCALENDAR").apply {
        set("VERSION", "2.0")
        set("PRODID", PRODID)
        components += component
    }

    fun newComponent(name: String, uid: String = UUID.randomUUID().toString()): ICalComponent =
        ICalComponent(name).apply {
            set("UID", uid)
            ICalDate.now().writeTo(this, "DTSTAMP")
            ICalDate.now().writeTo(this, "CREATED")
            ICalDate.now().writeTo(this, "LAST-MODIFIED")
        }
}

/** Composant principal d'un objet CalDAV (le maître, sans RECURRENCE-ID). */
fun ICalComponent.master(type: String): ICalComponent? =
    children(type).firstOrNull { it.prop("RECURRENCE-ID") == null } ?: children(type).firstOrNull()

/** Exceptions (occurrences modifiées) d'un objet récurrent. */
fun ICalComponent.overrides(type: String): List<ICalComponent> = children(type).filter { it.prop("RECURRENCE-ID") != null }
