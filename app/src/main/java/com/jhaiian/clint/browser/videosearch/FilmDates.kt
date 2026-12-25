package com.jhaiian.clint.browser.videosearch

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Z jaką dokładnością strona podaje datę: „7 months ago” to tylko miesiąc. Kolejność od najdokładniejszej. */
internal enum class DatePrecision(val key: Char, val span: Int) { DAY('D', 0), WEEK('W', 7), MONTH('M', 31), YEAR('Y', 183) }

/** Dzień dodania filmu ([day] od 1.01.1970). Bez godziny, bo strony podają ją w różnych strefach. */
internal data class FilmDate(val day: Int, val precision: DatePrecision) {
    val exact: Boolean get() = precision == DatePrecision.DAY
    fun encode(): String = "$day${precision.key}"
    fun date(): LocalDate = LocalDate.ofEpochDay(day.toLong())

    companion object {
        fun decode(text: String): FilmDate? {
            val precision = DatePrecision.entries.firstOrNull { it.key == text.lastOrNull() } ?: return null
            return text.dropLast(1).toIntOrNull()?.let { FilmDate(it, precision) }
        }
    }
}

/** Kolejność w zapisie `03/04/2025`; na jednej stronie zawsze ta sama. */
internal enum class DayOrder { DAY_FIRST, MONTH_FIRST }

/** Data dodania filmu: odczyt z tekstu, listy i strony filmu oraz wybór z kilku. Bez zależności od Androida. */
internal object FilmDates {
    fun today(now: Long = System.currentTimeMillis()): Int = Math.floorDiv(now + java.util.TimeZone.getDefault().getOffset(now), 86_400_000L).toInt()

    // Zapis daty

    private val OLDEST = LocalDate.of(2000, 1, 1).toEpochDay().toInt()
    private const val PREFIXES = "added|uploaded|published|posted|submitted|released|dodano|dodany|dodane|opublikowano|data dodania|release date|upload date|date added|date"
    private val PREFIX = Regex("^(?:$PREFIXES)\\s*(?:on\\b)?\\s*:?\\s*")
    private val CLOCK = Regex(",?\\s*(?:at |o )?\\d{1,2}:\\d{2}(?::\\d{2})?\\s*(?:am|pm)?$")
    private val ISO = Regex("(\\d{4})[-/](\\d{1,2})[-/](\\d{1,2})(?:[t ]+\\d{1,2}:?\\d{2}.{0,20})?")
    private val COMPACT = Regex("(\\d{4})(\\d{2})(\\d{2})")
    private val STAMP = Regex("1\\d{9}(?:\\d{3})?")
    private val AGO = Regex("(?:about |over |almost |ok\\. |ponad |prawie )?(?:(\\d{1,3})|an?|one)?\\s*([a-z]+)\\.?\\s+(?:ago|temu)")
    private val DAY_MONTH = Regex("(\\d{1,2})(?:st|nd|rd|th|\\.)?\\s+([a-z]{3,})\\.?,?\\s+(\\d{4})(?:\\s*r\\.?)?")
    private val MONTH_DAY = Regex("([a-z]{3,})\\.?\\s+(\\d{1,2})(?:st|nd|rd|th)?,?\\s+(\\d{4})")
    private val NUMBERS = Regex("(\\d{1,2})([./-])(\\d{1,2})\\2(\\d{4})")
    private val SLASHED = Regex("(?<![\\d./-])(\\d{1,2})[/-](\\d{1,2})[/-]\\d{4}(?![\\d./-])")
    private val MONTHS = listOf(
        listOf("january", "styczen", "stycznia"), listOf("february", "luty", "lutego"), listOf("march", "marzec", "marca"), listOf("april", "kwiecien", "kwietnia"),
        listOf("may", "maj", "maja"), listOf("june", "czerwiec", "czerwca"), listOf("july", "lipiec", "lipca"), listOf("august", "sierpien", "sierpnia"),
        listOf("september", "wrzesien", "wrzesnia"), listOf("october", "pazdziernik", "pazdziernika"), listOf("november", "listopad", "listopada"), listOf("december", "grudzien", "grudnia"))
    private class Unit(names: String, val days: Double, val precision: DatePrecision) { val names = names.split(' ').toSet() }
    private val UNITS = listOf(
        Unit("s sec secs second seconds min mins minute minutes sek sekunda sekundy sekund minuta minute minuty minut", 0.0, DatePrecision.DAY),
        Unit("h hr hrs hour hours godz godzina godzine godziny godzin", 1.0 / 24, DatePrecision.DAY),
        Unit("d day days dzien dni", 1.0, DatePrecision.DAY),
        Unit("w wk wks week weeks tydz tyg tydzien tygodnie tygodni", 7.0, DatePrecision.WEEK),
        Unit("mo mos month months mies miesiac miesiace miesiecy", 30.44, DatePrecision.MONTH),
        Unit("y yr yrs year years rok lata lat", 365.25, DatePrecision.YEAR))

    /** Cały [text] jako data widziana dnia [today]; null, gdy to coś innego, data jest niemożliwa albo nie wiadomo, co jest miesiącem. */
    fun parse(text: String, today: Int, order: DayOrder? = null): FilmDate? {
        if (text.isBlank() || text.length > 80) return null
        val t = PREFIX.replace(fold(TagReader.decode(text)), "")
        (ISO.matchEntire(t) ?: COMPACT.matchEntire(t))?.let { m -> return exact(m.groupValues[1], m.groupValues[2], m.groupValues[3], today) }
        if (STAMP.matches(t)) return check(Instant.ofEpochSecond(t.take(10).toLong()).atZone(ZoneOffset.UTC).toLocalDate(), today)
        when (t) {
            "today", "just now", "now", "dzisiaj", "dzis", "przed chwila" -> return FilmDate(today, DatePrecision.DAY)
            "yesterday", "wczoraj" -> return FilmDate(today - 1, DatePrecision.DAY)
        }
        AGO.matchEntire(t)?.let { m ->
            val unit = UNITS.firstOrNull { m.groupValues[2] in it.names } ?: return null
            val n = m.groupValues[1].toIntOrNull() ?: 1
            // „7 months ago” to od 7 do 8 miesięcy, więc bierzemy środek.
            val back = (if (unit.precision == DatePrecision.DAY) n * unit.days else (n + 0.5) * unit.days).toInt()
            return FilmDate(today - back, unit.precision).takeIf { it.day >= OLDEST }
        }
        val d = CLOCK.replace(t, "").trimEnd()
        DAY_MONTH.matchEntire(d)?.let { m -> return exact(m.groupValues[3], month(m.groupValues[2]), m.groupValues[1], today) }
        MONTH_DAY.matchEntire(d)?.let { m -> return exact(m.groupValues[3], month(m.groupValues[1]), m.groupValues[2], today) }
        val m = NUMBERS.matchEntire(d) ?: return null
        val (a, sign, b, year) = m.destructured
        val dayFirst = when {
            a.toInt() > 12 || a.toInt() == b.toInt() || sign == "." -> true
            b.toInt() > 12 -> false
            else -> order?.let { it == DayOrder.DAY_FIRST } ?: return null
        }
        return if (dayFirst) exact(year, b, a, today) else exact(year, a, b, today)
    }

    /** Kolejność dnia i miesiąca wynikająca z dat, w których jedna z liczb jest większa niż 12. */
    fun order(texts: List<String>): DayOrder? = texts.flatMap { t -> SLASHED.findAll(t).mapNotNull { m ->
        val a = m.groupValues[1].toInt()
        val b = m.groupValues[2].toInt()
        if (a in 13..31 && b in 1..12) DayOrder.DAY_FIRST else if (b in 13..31 && a in 1..12) DayOrder.MONTH_FIRST else null
    }.toList() }.distinct().singleOrNull()

    /** Daty z kafelków jednej listy; pomagają sobie nawzajem przy `03/04/2025`. */
    fun listed(texts: List<String>, today: Int): List<FilmDate?> = order(texts).let { o -> texts.map { parse(it, today, o) } }

    private fun fold(text: String) = Normalizer.normalize(text.lowercase().replace('ł', 'l'), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").replace(Regex("[\\s\\u00a0]+"), " ").trim()

    private fun month(name: String): String = (MONTHS.indexOfFirst { l -> l.any { it.startsWith(name) } } + 1).toString()

    private fun exact(year: String, month: String, day: String, today: Int): FilmDate? = runCatching { LocalDate.of(year.toInt(), month.toInt(), day.toInt()) }.getOrNull()?.let { check(it, today) }

    /** Jeden dzień zapasu na różnicę stref czasowych. */
    private fun check(d: LocalDate, today: Int): FilmDate? = d.toEpochDay().toInt().takeIf { it in OLDEST..today + 1 }?.let { FilmDate(it, DatePrecision.DAY) }

    // Strona filmu

    private val LD = Regex("<script\\b[^>]*ld\\+json[^>]*>(.*?)</script>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val ITEM = Regex("<[a-z]+\\b[^>]*\\bitemprop\\s*=\\s*[\"']?(uploadDate|datePublished)\\b[^>]*>([^<]{0,40})", RegexOption.IGNORE_CASE)
    private const val WORDS = "(?:video\\s+)?(?:added|uploaded|published|posted|submitted|released|release date|upload date|date added|date|dodano|dodany|dodane|data dodania|data|opublikowano)(?:\\s+on)?"
    private val LABELLED = Regex(">\\s*$WORDS\\s*(?:</\\w+>\\s*)*:\\s*(?:</?\\w+[^>]*>\\s*)*([^<>]{3,60})<", RegexOption.IGNORE_CASE)
    private val SENTENCE = Regex(">\\s*((?:added|uploaded|published|posted|submitted|dodano|opublikowano)\\s[^<>:]{3,40})<", RegexOption.IGNORE_CASE)
    private val SMALL = Regex("<(?:span|div|time|li|em|small|p|i|b|strong|td|dd)\\b([^>]*)>([^<>]{3,60})<", RegexOption.IGNORE_CASE)
    private val NAMED = Regex("(?:^|[\\s_-])(?:date|added|uploaded|published|posted|submitted|time|ago)(?:[\\s_-]|$)", RegexOption.IGNORE_CASE)
    private val PAGES = setOf("WebPage", "ItemPage", "Article", "BlogPosting", "NewsArticle", "Movie")
    private const val MIN_TITLE_MATCH = 0.6f
    private const val MAX_NODES = 3000

    private class Described(val name: String, val video: Boolean, val uploaded: String, val published: String)

    /**
     * Data filmu [title] z kodu jego strony. Źródła od najpewniejszego; takie, które podaje kilka różnych dat, nic nie mówi,
     * bo mogą to być daty filmów polecanych. Data zmiany nigdy nie jest datą dodania.
     */
    fun read(html: String, title: String, today: Int, own: String = PageFrame.own(html)): FilmDate? {
        val order by lazy(LazyThreadSafetyMode.NONE) { order(listOf(own)) }
        fun single(values: Iterable<String>): FilmDate? = values.mapNotNull { if (it.isBlank()) null else parse(it, today) ?: parse(it, today, order) }.distinct().singleOrNull()
        val described = described(html)
        // Dane z nazwą tego filmu, a gdy strona opisuje tylko jeden film, właśnie jego.
        val videos = described.filter { it.video }.let { all -> all.filter { VideoSearchMatcher.score(title, it.name) >= MIN_TITLE_MATCH }.ifEmpty { all.takeIf { it.size == 1 }.orEmpty() } }
        val metas = DurationReader.metas(html)
        fun meta(vararg names: String) = metas.filter { (it["property"] ?: it["name"])?.lowercase() in names }.mapNotNull { it["content"] }
        val items = ITEM.findAll(html).map { m -> m.groupValues[1].lowercase() to DurationReader.attributes(m.value.substringBefore('>')).let { it["content"] ?: it["datetime"] ?: m.groupValues[2] } }.toList()
        return single(videos.map { it.uploaded })
            ?: single(items.filter { it.first == "uploaddate" }.map { it.second })
            ?: single(meta("article:published_time"))
            ?: single(meta("video:release_date", "og:video:release_date"))
            ?: single(videos.map { it.published })
            ?: single(described.filter { !it.video }.map { it.published })
            ?: single(items.filter { it.first == "datepublished" }.map { it.second })
            ?: single(LABELLED.findAll(own).map { it.groupValues[1] }.asIterable())
            ?: single(SENTENCE.findAll(own).map { it.groupValues[1] }.asIterable())
            ?: single(SMALL.findAll(own).mapNotNull { m ->
                val a = DurationReader.attributes(m.groupValues[1])
                if (NAMED.containsMatchIn(a["class"].orEmpty()) || NAMED.containsMatchIn(a["id"].orEmpty())) a["datetime"] ?: m.groupValues[2] else null
            }.asIterable())
    }

    private fun described(html: String): List<Described> {
        val out = ArrayList<Described>()
        var budget = MAX_NODES
        fun walk(node: Any?) {
            if (budget-- <= 0) return
            if (node is JSONArray) { for (i in 0 until node.length()) walk(node.opt(i)); return }
            if (node !is JSONObject) return
            val given = node.opt("@type")
            val types = (if (given is JSONArray) (0 until given.length()).map { given.optString(it) } else listOf(node.optString("@type"))).map { it.substringAfterLast('/') }
            val video = "VideoObject" in types
            if (video || types.any { it in PAGES }) out += Described(DurationReader.unescape(node.optString("name").ifEmpty { node.optString("headline") }), video, node.optString("uploadDate"), node.optString("datePublished"))
            node.keys().forEach { k -> node.opt(k).let { if (it is JSONObject || it is JSONArray) walk(it) } }
        }
        for (m in LD.findAll(html)) if ("\"uploadDate\"" in m.groupValues[1] || "\"datePublished\"" in m.groupValues[1]) {
            runCatching { walk(JSONTokener(m.groupValues[1].replace(Regex("[\\u0000-\\u001f]+"), " ").trim()).nextValue()) }
        }
        return out
    }

    // Wybór z kilku dat

    /** Dokładniejsza z dat tego samego filmu; przy równej dokładności [next], czyli ze strony filmu. */
    fun better(old: FilmDate?, next: FilmDate?): FilmDate? = if (old == null || next != null && next.precision <= old.precision) next ?: old else old

    /**
     * Data pozycji listy: najwcześniejsza z jej stron. [shown]: tylko data pokazanego filmu, bo przy scalaniu po samej
     * długości w grupie bywają różne filmy.
     */
    fun of(row: ResultRow, shown: Boolean, date: (SearchResult) -> FilmDate? = { it.added }): FilmDate? {
        if (shown || row.alternates.isEmpty()) return date(row.primary)
        val all = row.members.mapNotNull(date)
        val first = all.minByOrNull { it.day } ?: return null
        // „7 months ago” i dokładna data z tego samego okresu to pewnie ten sam dzień.
        return if (first.exact) first else all.filter { it.exact && it.day - first.day <= first.precision.span }.minByOrNull { it.day } ?: first
    }
}

/**
 * Daty, według których ułożono listę. Dopóki czytane są strony filmów, lista zostaje na miejscu, a nowe daty czekają na
 * „Ułóż”. Film, którego wtedy nie było, ma swoją zwykłą datę.
 */
internal class DateOrder private constructor(private val placed: Map<String, FilmDate?>) {
    fun date(r: SearchResult): FilmDate? = key(r).let { k -> if (k in placed) placed[k] else r.added }
    fun date(row: ResultRow, shown: Boolean): FilmDate? = FilmDates.of(row, shown) { date(it) }

    /** Ile pozycji ma już inną datę niż ta, według której stoją na liście. */
    fun moved(rows: List<ResultRow>, shown: Boolean): Int = rows.count { FilmDates.of(it, shown)?.day != date(it, shown)?.day }

    /** Od której pozycji ułożonej listy zaczynają się filmy bez daty; -1, gdy ich nie ma. */
    fun undatedFrom(rows: List<ResultRow>, shown: Boolean): Int = rows.indexOfFirst { date(it, shown) == null }

    companion object {
        fun of(results: List<SearchResult>) = DateOrder(results.associate { key(it) to it.added })
        private fun key(r: SearchResult) = r.sourceId + "\n" + r.url
    }
}
