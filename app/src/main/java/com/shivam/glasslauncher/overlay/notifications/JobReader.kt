package com.shivam.glasslauncher.overlay.notifications

/** What an app is for, as far as its card on the island goes. */
enum class Job { Ride, Food, Grocery, Parcel, Train, Payment, Score, Show, Meeting, Answer, Machine, Recording, Other }

/** One labelled thing on a card ("Coach", "B2"). [secret]: a PIN or a delivery code, never on a locked phone. */
data class Fact(val label: String, val value: String, val secret: Boolean = false)

/**
 * The one thing you look for in a notification ([hero]: an amount, a score, minutes) and what stands under it.
 * [good]: it is done (true) or it failed (false); null while it runs.
 */
data class JobCard(
    val job: Job,
    val hero: String = "",
    val unit: String = "",
    val facts: List<Fact> = emptyList(),
    val good: Boolean? = null,
    val secretHero: Boolean = false,
) {
    fun withoutSecrets(): JobCard = copy(hero = if (secretHero) "" else hero, facts = facts.filterNot { it.secret })
}

private val JOB_APPS: Map<String, Job> = listOf(
    Job.Ride to "com.rapido.passenger com.ubercab com.olacabs.customer in.juspay.nammayatri sinet.startup.indriver com.theporter.android.customerapp",
    Job.Food to "in.swiggy.android in.swiggy.android.toing com.application.zomato com.ubercab.eats com.dominos com.poncho.eatclub com.ownly.customer",
    Job.Grocery to "com.zeptoconsumerapp com.grofers.customerapp com.bigbasket.mobileapp com.jpl.jiomart com.bsl.spencers.activity com.dunzo.user",
    Job.Parcel to "in.amazon.mshop.android.shopping com.flipkart.android com.myntra.android com.hm.goe com.mi.global.shop com.snapmint.customerapp",
    Job.Train to "com.whereismytrain.android com.ixigo.train.ixitrain cris.org.in.prs.ima org.cris.aikyam org.cris.kmmts com.suvidha_bihar",
    Job.Payment to "com.google.android.apps.nbu.paisa.user com.phonepe.app net.one97.paytm in.org.npci.upiapp com.dreamplug.androidapp com.mobikwik_new com.salaryse.android in.gokiwi.kiwitpap com.popclub.android",
    Job.Score to "in.cricketexchange.app.cricketexchange in.startv.hotstar com.cricbuzz.android com.espn.score_center",
    Job.Show to "com.bt.bms",
    Job.Meeting to "com.google.android.calendar com.xiaomi.calendar com.google.android.apps.tachyon com.google.android.apps.meetings us.zoom.videomeetings com.microsoft.teams",
    Job.Answer to "com.openai.chatgpt com.anthropic.claude com.google.android.apps.bard",
    Job.Machine to "com.lgeha.nuts com.samsung.android.oneconnect com.quickdrycleaning.tumbledry",
    Job.Recording to "com.android.soundrecorder com.miui.screenrecorder com.google.android.apps.recorder",
).flatMap { (job, apps) -> apps.split(' ').map { it to job } }.toMap()

/** Null for apps Glass has no card for. */
fun jobOf(packageName: String): Job? = JOB_APPS[packageName.lowercase()]

private fun ci(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE)

private val PLATE = Regex("""\b([A-Z]{2})[ -]?(\d{1,2})[ -]?([A-Z]{1,3})[ -]?(\d{4})\b""")
private val PLATE_BH = Regex("""\b(\d{2})[ -]?(BH)[ -]?(\d{4})[ -]?([A-Z]{1,2})\b""")
private val PIN = ci("""\b(?:pin|otp|(?:start|ride|delivery|secret) code)\b(?:\s+(?:is|to start|for (?:the |your )?(?:ride|trip|delivery|order)))*\s*[:#-]?\s*(\d{4,6})\b""")
private val PIN_FIRST = ci("""\b(\d{4,6}) is (?:the |your )?(?:\w+ )?(?:pin|otp|code)\b""")
private val AMOUNT = ci("""(?:₹|\brs\.?|\binr)\s?(\d[\d,]*(?:\.\d{1,2})?)""")
private val BY_TIME = ci("""\bby (\d{1,2}(?::\d{2})?\s?(?:am|pm)|\d{1,2}:\d{2})\b""")
private val PLATFORM = ci("""\b(?:platform|pf)\s*(?:no\.?|number)?\s*[:#-]?\s*(\d{1,2}[A-Z]?)\b""")
private val COACH = ci("""\bcoach\s*(?:no\.?)?\s*[:#-]?\s*([A-Z]{1,2}\d{1,2})\b""")
private val SEAT = ci("""\b(?:seat|berth)\s*(?:no\.?|number)?\s*[:#-]?\s*(\d{1,3})\b""")
private val COACH_SEAT = Regex("""\b([A-Z]{1,2}\d{1,2})\s?/\s?(\d{1,2})\b""")
private val BERTH = ci("""\b((?:side )?(?:lower|middle|upper))\b""")
private val LATE = ci("""\b(\d{1,3})\s*min(?:ute)?s?\s*(?:late|delay)|(?:late|delayed) by (\d{1,3})\s*min""")
private val IN_MINUTES = ci("""\b(?:in|within)\s+(\d{1,3})\s*min(?:ute)?s?\b|\b(\d{1,3})\s*min(?:ute)?s?\s+(?:left|away|remaining|to go)\b""")
private val CRICKET = Regex("""(?<![\d/])(\d{1,3})\s?[/-]\s?(10|\d)(?![\d/])""")
private val GOALS = Regex("""(?<![\d/-])(\d{1,2})\s?[-–:]\s?(\d{1,2})(?![\d/-])""")
private val SCREEN = ci("""\b(?:screen|audi|auditorium)\s*(?:no\.?)?\s*[:#-]?\s*(\d{1,2}|[A-Z])\b""")
private val SEATS = ci("""\bseats?\s*(?:no\.?|nos\.?)?\s*[:#-]?\s*([A-Z]{1,2}-?\d{1,2}(?:\s*(?:,|&|and)\s*[A-Z]{0,2}-?\d{1,2})*)\b""")
private val GATE = ci("""\bgate\s*(?:no\.?)?\s*[:#-]?\s*(\d{1,2}|[A-Z])\b""")

private val CAME_IN = ci("""\b(?:received|credited|got|sent you|paid you)\b""")
private val WENT_OUT = ci("""\b(?:paid|sent|debited|successful|completed)\b""")
private val FAILED = ci("""\b(?:failed|declined|unsuccessful|not (?:paid|completed)|could ?n[o']t)\b""")
private val FINISHED = ci("""\b(?:complete[d]?|finished|done|ended|ready|has responded|delivered)\b""")
private val STARTS_NOW = ci("""\b(?:starting now|has started|in progress|happening now)\b|^now\b""")
/** "Your answer isn't ready", "not finished yet". */
private val NOT_YET = ci("""\b(?:not|n't|before|until|when|once|almost|nearly)\b[^.]{0,20}\b(?:complete|finished|done|ready|delivered)""")

private fun MatchResult.first(): String = groupValues.drop(1).first { it.isNotEmpty() }

/** "BR01AB1234" as it stands on the car: "BR 01 AB 1234". */
internal fun numberPlate(text: String): String? =
    (PLATE.find(text) ?: PLATE_BH.find(text))?.groupValues?.drop(1)?.joinToString(" ")

/**
 * The card for [e], or null for the plain one. Only what the app wrote: whatever it leaves out is left out here.
 * Pure, so every rule is tested on sample texts.
 */
fun readJob(e: NotifEntry): JobCard? {
    val job = jobOf(e.packageName) ?: Job.Other
    val text = listOf(e.critical, e.title, e.text, e.subText).filter { it.isNotBlank() }.joinToString(" . ")
    if (!e.isService && e.progressMax <= 0 && isOffer(text)) return null
    val minutes = IN_MINUTES.find(text)?.first().orEmpty()
    fun timed(facts: List<Fact> = emptyList(), good: Boolean? = null) =
        JobCard(job, minutes.takeIf { good != true }.orEmpty(), if (minutes.isEmpty() || good == true) "" else "min", facts, good)
    val done = true.takeIf { FINISHED.containsMatchIn(text) && !NOT_YET.containsMatchIn(text) }
    val pin = (PIN.find(text) ?: PIN_FIRST.find(text))?.first()
    val card = when (job) {
        Job.Ride, Job.Food, Job.Grocery, Job.Other -> JobCard(job, facts = listOfNotNull(
            numberPlate(text)?.let { Fact("Plate", it) },
            pin?.let { Fact("PIN", it, secret = true) },
        ))
        Job.Parcel -> when {
            pin != null -> JobCard(job, pin, secretHero = true)
            done == true -> JobCard(job, good = true)
            else -> JobCard(job, BY_TIME.find(text)?.first().orEmpty())
        }
        Job.Train -> {
            val both = COACH_SEAT.find(text)?.takeIf { COACH.find(text) == null }
            timed(listOfNotNull(
                PLATFORM.find(text)?.let { Fact("Platform", it.first().uppercase()) },
                (COACH.find(text)?.first() ?: both?.groupValues?.get(1))?.let { Fact("Coach", it.uppercase()) },
                (SEAT.find(text)?.first() ?: both?.groupValues?.get(2))?.let { Fact("Seat", it) },
                BERTH.find(text)?.takeIf { SEAT.containsMatchIn(text) || both != null }?.let { Fact("Berth", it.first().lowercase().replaceFirstChar(Char::uppercase)) },
                LATE.find(text)?.let { Fact("Late", it.first() + " min") },
            ))
        }
        Job.Payment -> {
            val amount = AMOUNT.find(text)?.first()?.removeSuffix(".00") ?: return null
            when {
                FAILED.containsMatchIn(text) -> JobCard(job, "₹$amount", good = false)
                CAME_IN.containsMatchIn(text) -> JobCard(job, "+₹$amount", good = true)
                WENT_OUT.containsMatchIn(text) -> JobCard(job, "₹$amount", good = true)
                else -> return null // "₹500 due on 3 January" has not happened yet
            }
        }
        Job.Score -> {
            val runs = CRICKET.find(text)
            JobCard(job, runs?.let { "${it.groupValues[1]}/${it.groupValues[2]}" }.orEmpty().takeIf { runs != null && '/' in runs.value }
                ?: GOALS.find(text)?.let { "${it.groupValues[1]}-${it.groupValues[2]}" }.orEmpty())
        }
        Job.Show -> timed(listOfNotNull(
            SCREEN.find(text)?.let { Fact("Screen", it.first().uppercase()) },
            SEATS.find(text)?.let { Fact("Seats", it.first().uppercase()) },
            GATE.find(text)?.let { Fact("Gate", it.first().uppercase()) },
        ))
        Job.Meeting -> timed(good = true.takeIf { STARTS_NOW.containsMatchIn(text) })
        Job.Answer, Job.Machine -> timed(good = done)
        Job.Recording -> JobCard(job)
    }
    return card.takeIf { it.hero.isNotEmpty() || it.facts.isNotEmpty() || it.good != null }
}

/** A code to type in somewhere: [code] as it is copied, [purpose] as far as the message says ("₹1,240 at Paper Shop"). */
data class OneTimeCode(val code: String, val purpose: String = "") {
    /** In two halves, easier to keep in mind on the way to the other app. */
    val spaced: String get() = if (code.length in 6..8 && code.length % 2 == 0) code.chunked(code.length / 2).joinToString(" ") else code
}

private val STRONG = ci("""\botp\b|one[- ]time (?:password|passcode|pin|code)|(?:verification|security|log-?in|sign-?in|authentication|authori[sz]ation|confirmation|access) (?:code|pin)|\bpasscode\b|\b2fa\b""")
private val WEAK = ci("""\bcode\b|\bpin\b""")
/** Codes that unlock nothing. Blanked out first, so that "PIN code 800001" has no "code" left in it. */
private val OTHER_CODES = ci("""\b(?:coupon|promo(?:tional)?|offer|discount|referral|invite|zip|postal|pin|dress|bar|qr|gift|voucher|source|error|country|area|store|status|colou?r|product|hsn|ifsc|swift)[- ]?codes?\b""")
private val CANDIDATE = Regex("""(?<![\w₹$.,/*])(?<!\d-)(?:G-)?(\d{3}[ -]\d{3}|\d{4,8}|(?=[A-Z]*\d)(?=\d*[A-Z])[A-Z\d]{5,8})(?![\w%*/])(?![.,:-]\d)""")
private val NOT_BEFORE = ci("""(?:₹|\brs\.?|\binr|\$|a/c|\bacct?\.?|\baccount|\bcard|\bending(?: in| with)?|x{2,}|\*+|\bpnr|\border|\bref(?:erence)?|\btxn|\btransaction|\bcall|\bdial|\bhelpline|\bticket|\bflight|\btrain|\binvoice|\bbill)(?:\s*(?:no|id|number)\b\.?)?\W*$""")
private val NOT_AFTER = ci("""^\s*(?:rupees|rs\b|/-|min|hours?\b|hrs?\b|days?\b|km\b|kg\b|am\b|pm\b|%|points?\b|people|items?\b|steps\b|jan|feb|mar|apr|may\b|jun|jul|aug|sep|oct|nov|dec)""")
private val SAID_BEFORE = ci("""(?:\bis|[:=\-]|\b(?:otp|code|pin|passcode))\s*(?:G-)?$""")
private val SAID_AFTER = ci("""^\s*(?:is\b|as\b|\()""")
private val PLACE = Regex("""\b(?:at|to|towards|on|for)\s+([A-Z][\w&'’]*(?:\s+[A-Z][\w&'’]*){0,2})""")

/**
 * The one-time code in a message, or null. It has to stand near a word such as OTP, code or verification; amounts,
 * card endings, phone numbers, dates and coupon codes do not count.
 */
fun oneTimeCode(raw: String): OneTimeCode? {
    val text = OTHER_CODES.replace(raw) { " ".repeat(it.value.length) }
    val strong = STRONG.findAll(text).map { it.range }.toList()
    val words = strong.ifEmpty { if (isOffer(raw)) emptyList() else WEAK.findAll(text).map { it.range }.toList() }
    if (words.isEmpty()) return null
    val reach = if (strong.isNotEmpty()) 100 else 28
    val best = CANDIDATE.findAll(text).mapNotNull { m ->
        val before = text.substring(0, m.range.first)
        val after = text.substring(m.range.last + 1)
        val value = m.groupValues[1]
        if (NOT_BEFORE.containsMatchIn(before.takeLast(28)) || NOT_AFTER.containsMatchIn(after)) return@mapNotNull null
        val said = SAID_BEFORE.containsMatchIn(before) || SAID_AFTER.containsMatchIn(after)
        // "Welcome2026", "HDFC24" and a year are only a code where the message says so.
        if (!said && (value.any { it.isLetter() } || value.length == 4 && value.startsWith("20"))) return@mapNotNull null
        // "Code review at 1630": a bare "code" is no reason to believe a number that merely stands near it.
        if (!said && strong.isEmpty()) return@mapNotNull null
        val away = words.minOf { w -> if (m.range.first > w.last) m.range.first - w.last else (w.first - m.range.last).coerceAtLeast(0) }
        if (away > reach) null else (away - if (said) 60 else 0) to value
    }.minByOrNull { it.first }?.second ?: return null
    val amount = AMOUNT.find(raw)
    val place = amount?.let { PLACE.find(raw, it.range.last) }?.groupValues?.get(1)?.takeIf { it.lowercase() !in setOf("your", "a", "card", "otp") }
    return OneTimeCode(best.filter { it.isLetterOrDigit() }, amount?.let { "₹" + it.first().removeSuffix(".00") + place?.let { p -> " at $p" }.orEmpty() }.orEmpty())
}

/** An app with a card of its own keeps its PIN there; everything else that was just sent is searched. */
fun oneTimeCode(e: NotifEntry): OneTimeCode? =
    if (!e.isClearable || e.isOngoing || e.isGroupSummary || e.isMedia || e.progressMax > 0 || jobOf(e.packageName).let { it != null && it != Job.Payment }) null
    else oneTimeCode(if (e.title.any { it.isDigit() } || STRONG.containsMatchIn(e.title)) "${e.title}. ${e.text}" else e.text)

/** [text] without what the card already shows large: "White hatchback BR01AB1234. PIN 7304" is "White hatchback". */
internal fun JobCard.rest(text: String): String {
    val shown = facts.map { it.value } + listOfNotNull(hero.takeIf { secretHero && it.isNotEmpty() })
    if (shown.isEmpty()) return text
    val left = shown.fold(text) { t, v ->
        val value = v.filter { it.isLetterOrDigit() }.toList().joinToString("[\\s,-]*") { Regex.escape(it.toString()) }
        t.replace(Regex("(?:\\b(?:delivery code|code|pin|otp|platform|pf|coach|seats?|gate|screen|berth|plate)\\b[\\s.:#]*(?:(?:no|is)\\b[\\s.:#]*)?)?(?<![\\p{L}\\d])$value(?![\\p{L}\\d])", RegexOption.IGNORE_CASE), "")
    }
    return left.split(Regex("[\\s]*[,;·|\\n]+[\\s]*|\\.(?:\\s+|$)")).map { it.trim() }.filter { p -> p.any { it.isLetterOrDigit() } }.joinToString(", ")
}

/** [text] without the PINs and delivery codes of this card. */
internal fun JobCard.mask(text: String): String =
    (facts.filter { it.secret }.map { it.value } + listOfNotNull(hero.takeIf { secretHero && it.isNotEmpty() })).fold(text) { t, s -> t.replace(s, "••••") }

const val LOCK_CODE_TEXT = "One-time code · unlock to see it"

/** For a locked phone: that a code came, not which. Whoever holds the phone could use it, so it holds even where messages may show. */
fun withoutCodes(e: NotifEntry): NotifEntry {
    val code = oneTimeCode(e)?.code
    if (code != null) return e.copy(title = if (code in e.title.filter { it.isLetterOrDigit() }) e.appLabel else e.title, text = LOCK_CODE_TEXT, subText = "", critical = "", subtitle = "")
    val card = readJob(e) ?: return e
    return e.copy(title = card.mask(e.title), text = card.mask(e.text), subText = card.mask(e.subText), critical = card.mask(e.critical))
}

/** "VM-HDFCBK-S" as people know it: "HDFCBK". */
fun senderName(title: String): String = Regex("""^[A-Z]{2}-([A-Z0-9]{3,9})(?:-[STPG])?$""").find(title.trim())?.groupValues?.get(1) ?: title
