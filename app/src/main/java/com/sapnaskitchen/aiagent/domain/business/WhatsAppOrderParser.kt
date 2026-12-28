package com.sapnaskitchen.aiagent.domain.business

/** How sure the parser is about one extracted value. Anything below HIGH is highlighted for the owner to check. */
enum class Confidence { HIGH, MEDIUM, LOW }

data class Extracted<T>(val value: T, val confidence: Confidence, val note: String = "")

data class ParsedItem(
    val productId: Long,
    val productName: String,
    val quantity: Int,
    val confidence: Confidence,
    val matchedText: String,
    val note: String = "",
)

data class ParsedOrder(
    val customerName: Extracted<String>?,
    val phone: Extracted<String>?,
    val area: Extracted<String>?,
    val address: Extracted<String>?,
    val items: List<ParsedItem>,
    val notes: String,
    val mapsLink: String?,
    val warnings: List<String>,
) {
    /** True when nothing is uncertain. Even then the owner must review and press Save: nothing is ever auto-saved. */
    val fullyConfident: Boolean
        get() = warnings.isEmpty() && items.isNotEmpty() && items.all { it.confidence == Confidence.HIGH } &&
            listOfNotNull(customerName, phone, address).all { it.confidence == Confidence.HIGH }
}

data class CatalogProduct(val id: Long, val name: String)

/**
 * Extracts order details from text shared or pasted from WhatsApp (single message, multi-line message, or the
 * "[date, time] Name: message" export format). Works fully offline with rules; it never sends the text anywhere.
 */
object WhatsAppOrderParser {

    val DEFAULT_AREAS = listOf(
        "Maninagar", "Kankaria", "Isanpur", "Vatva", "Ghodasar", "Khokhra", "Jashodanagar", "Narol", "Behrampura", "Amraiwadi",
        "Hatkeshwar", "CTM", "Rambaug", "Bhairavnath", "Danilimda", "Shah Alam", "Odhav", "Nikol", "Naroda", "Bapunagar",
        "Vastral", "Ramol", "Lambha", "Navrangpura", "Satellite", "Bopal", "Vastrapur", "Paldi", "Vasna", "Ellisbridge",
        "Ashram Road", "Chandkheda", "Gota", "Thaltej", "Prahlad Nagar", "SG Highway", "Gurukul", "Memnagar", "Naranpura",
        "Sabarmati", "Ranip", "Ghatlodia", "Sola", "Makarba", "Juhapura", "Sarkhej", "Shahibaug", "Kalupur", "Raipur",
        "Khadia", "Jamalpur", "Gomtipur", "Rakhial", "Saraspur", "Kubernagar", "Sardarnagar", "Hansol", "Motera",
        "Mani Nagar", "Jivraj Park", "Vejalpur", "Nava Vadaj", "Usmanpura", "Ambawadi", "Gulbai Tekra", "Shyamal",
    )

    private val exportHeader = Regex("""^\[?\d{1,2}[/.-]\d{1,2}[/.-]\d{2,4},?\s+\d{1,2}[:.]\d{2}(?:[:.]\d{2})?\s*(?:[ap]\.?m\.?)?]?\s*(?:-\s*)?([^:]{1,60}):\s*(.*)$""", RegexOption.IGNORE_CASE)
    private val phoneRegex = Regex("""(?<!\d)(?:\+?91[\s-]?|0)?([6-9]\d{4}[\s-]?\d{5}|[6-9]\d{2}[\s-]?\d{3}[\s-]?\d{4})(?!\d)""")
    private val urlRegex = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
    private val nameLabel = Regex("""(?:^|\b)(?:name|naam|customer)\s*[:\-–]\s*([A-Za-z][A-Za-z .']{1,40})""", RegexOption.IGNORE_CASE)
    /** "Name Rakesh Patel" / "name is Rakesh": a label without a colon, so less certain. */
    private val nameLoose = Regex("""(?:^|[\s,.;])(?:customer\s+name|name|naam)(?:\s+is)?\s+([A-Za-z][A-Za-z.']*(?:[ \t]+[A-Za-z][A-Za-z.']*){0,2})""", RegexOption.IGNORE_CASE)
    private val nameIntro = Regex("""\b(?:my name is|i am|i'm|this is|mera naam|maru naam)\s+([A-Za-z][A-Za-z.']+(?:\s+[A-Za-z][A-Za-z.']+){0,2})""", RegexOption.IGNORE_CASE)
    private val addressLabel = Regex("""(?:^|\b)(?:address|addr|add|location|pata|saranamu)\s*[:\-–]\s*(.+)""", RegexOption.IGNORE_CASE)
    private val addressWords = Regex(
        """\b(flat|house|h\.?\s?no|block|blk|society|soc|apartment|apt|appt|tower|wing|floor|near|opp|opposite|behind|beside|road|rd|street|st|lane|gali|nagar|colony|sector|plot|bungalow|bunglow|row\s?house|char\s?rasta|cross\s?road|chowk|park|residency|heights|enclave|complex|vihar|pol|ahmedabad|amdavad|pin|landmark|\d{6})\b""",
        RegexOption.IGNORE_CASE,
    )
    private val noteWords = Regex(
        """\b(spicy|teekha|tikha|less|extra|without|no onion|no garlic|jain|mild|time|baje|pm|am|evening|tonight|lunch|dinner|tomorrow|kal|aaj|today|cash|upi|gpay|paytm|phonepe|cod|parcel|pickup|pick up|deliver)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val greeting = Regex("""^(hi|hello|hey|hii+|namaste|good (morning|evening|afternoon)|ok|okay|thanks|thank you|thx)[\s!.,]*$""", RegexOption.IGNORE_CASE)

    private val numberWords = mapOf(
        "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10,
        "ek" to 1, "do" to 2, "teen" to 3, "char" to 4, "chaar" to 4, "paanch" to 5, "panch" to 5, "be" to 2, "tran" to 3,
        "single" to 1, "double" to 2, "a" to 1, "an" to 1,
    )

    fun parse(text: String, products: List<CatalogProduct>, knownAreas: List<String> = emptyList()): ParsedOrder {
        val warnings = mutableListOf<String>()
        var sender: String? = null
        val bodyLines = text.replace("\r", "").lines().map { raw ->
            val m = exportHeader.find(raw.trim())
            if (m != null) {
                val who = m.groupValues[1].trim()
                if (!who.equals("you", ignoreCase = true) && phoneRegex.find(who) == null && sender == null) sender = who
                m.groupValues[2]
            } else raw
        }.map { it.trim() }.filter { it.isNotEmpty() && !it.equals("<Media omitted>", true) }

        val joined = bodyLines.joinToString("\n")
        val mapsLink = urlRegex.findAll(joined).map { it.value.trimEnd('.', ',', ')') }
            .firstOrNull { it.contains("map", true) || it.contains("goo.gl", true) || it.contains("g.co", true) }
        val noUrls = urlRegex.replace(joined, " ")

        // ---- phone
        val phones = phoneRegex.findAll(noUrls).mapNotNull { m -> normalizePhone(m.value)?.let { it to m.value } }.distinctBy { it.first }.toList()
        val phone = phones.firstOrNull()?.let { Extracted(it.first, if (phones.size == 1) Confidence.HIGH else Confidence.MEDIUM,
            if (phones.size > 1) "Several numbers found: " + phones.joinToString { p -> p.first } else "") }
        if (phones.size > 1) warnings += "More than one phone number in the text — check which one is the customer's."
        if (phone == null) {
            val senderPhone = sender?.let { normalizePhone(it) }
            if (senderPhone == null) warnings += "No phone number found."
        }

        // ---- name
        val name = nameLabel.find(noUrls)?.let { Extracted(cleanName(it.groupValues[1]), Confidence.HIGH) }
            ?: nameLoose.find(noUrls)?.let { Extracted(cleanName(it.groupValues[1]), Confidence.MEDIUM, "From \"${it.value.trim()}\"") }
            ?: nameIntro.find(noUrls)?.let { Extracted(cleanName(it.groupValues[1]), Confidence.MEDIUM, "From \"${it.value.trim()}\"") }
            ?: sender?.let { Extracted(cleanName(it), Confidence.MEDIUM, "WhatsApp sender name") }
        if (name == null) warnings += "Customer name not found."

        // ---- items
        val itemResult = findItems(noUrls, products)
        if (itemResult.first.isEmpty()) warnings += "No product from the catalogue was recognised."
        if (itemResult.first.any { it.confidence != Confidence.HIGH }) warnings += "Some quantities were assumed — check them."

        // ---- address & area
        val areas = (knownAreas + DEFAULT_AREAS).filter { it.isNotBlank() }.distinctBy { it.lowercase() }.sortedByDescending { it.length }
        fun hasArea(l: String) = areas.any { a -> Regex("\\b" + Regex.escape(a) + "\\b", RegexOption.IGNORE_CASE).containsMatchIn(l) }
        val phoneSpans = phones.map { it.second }
        fun stripPhones(l: String) = phoneSpans.fold(l) { acc, p -> acc.replace(p, "") }.trim().trim(',', '-', ' ', '.')
        val candidateLines = noUrls.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val labelled = addressLabel.find(noUrls)?.groupValues?.get(1)?.trim()
        val addressLines = if (labelled != null) {
            // A labelled address may continue on the following lines until a line that is clearly something else.
            val idx = candidateLines.indexOfFirst { addressLabel.containsMatchIn(it) }
            buildList {
                add(labelled)
                candidateLines.drop(idx + 1).takeWhile { l -> addressWords.containsMatchIn(l) && !isItemLine(l, itemResult.second) }.forEach(::add)
            }
        } else {
            // Each sentence is split at commas. Parts that are clearly something else (greeting, name, product, phone,
            // instruction) are dropped; what is left is kept as address if it mentions an address word or a known area.
            candidateLines.flatMap { it.split(Regex("(?<=[.!?])\\s+")) }.map { it.trim() }.filter { it.isNotEmpty() }.mapNotNull { seg ->
                val kept = seg.split(",").map { stripPhones(it.trim()) }.filter { part ->
                    part.isNotEmpty() && !greeting.matches(part) && !isNamePart(part) && !isItemLine(part, itemResult.second) &&
                        !isNoteOnly(part, ::hasArea)
                }
                if (kept.any { addressWords.containsMatchIn(it) || hasArea(it) }) kept.joinToString(", ") else null
            }.filter { it.length >= 4 }
        }
        val addressText = addressLines.joinToString(", ").replace(Regex("\\s+"), " ").replace(Regex(",\\s*,"), ",").trim().trim(',')
        val address = addressText.takeIf { it.isNotBlank() }?.let {
            Extracted(it, if (labelled != null) Confidence.HIGH else Confidence.MEDIUM)
        }
        if (address == null) warnings += "Delivery address not found."

        val areaHit = areas.firstOrNull { a -> Regex("\\b" + Regex.escape(a) + "\\b", RegexOption.IGNORE_CASE).containsMatchIn(noUrls) }
        val area = areaHit?.let { Extracted(if (it.equals("Mani Nagar", true)) "Maninagar" else it, Confidence.HIGH) }

        // ---- notes: leftover lines that look like instructions
        val notes = candidateLines.flatMap { it.split(Regex("(?<=[.!?])\\s+|,")) }.map { it.trim().trimEnd('.') }.filter { part ->
            part.isNotEmpty() && isNoteOnly(part, ::hasArea) && !isItemLine(part, itemResult.second) && !greeting.matches(part)
        }.distinct().joinToString("; ")
        return ParsedOrder(name, phone, area, address, itemResult.first, listOfNotNull(notes.takeIf { it.isNotBlank() }).joinToString(), mapsLink, warnings)
    }

    private fun isNamePart(part: String) = nameLabel.containsMatchIn(part) || nameLoose.containsMatchIn(part) || nameIntro.containsMatchIn(part)

    /** An instruction such as "less spicy" or "deliver by 8 pm" that carries no address information. */
    private fun isNoteOnly(part: String, hasArea: (String) -> Boolean) =
        noteWords.containsMatchIn(part) && !addressWords.containsMatchIn(part) && !hasArea(part)

    fun normalizePhone(raw: String): String? {
        val digits = raw.filter { it.isDigit() }
        val national = when {
            digits.length == 10 -> digits
            digits.length == 11 && digits.startsWith("0") -> digits.substring(1)
            digits.length == 12 && digits.startsWith("91") -> digits.substring(2)
            else -> return null
        }
        if (national.first() !in '6'..'9') return null
        return "+91$national"
    }

    private fun cleanName(raw: String): String = raw.trim().trimEnd('.', ',').split(Regex("\\s+")).take(3)
        .filterNot { it.equals("and", true) || it.equals("here", true) }
        .joinToString(" ") { w -> w.lowercase().replaceFirstChar { it.uppercase() } }

    private fun isItemLine(line: String, matched: List<String>): Boolean = matched.any { line.contains(it, ignoreCase = true) }

    /** Aliases per product: its name, the words reversed, and any word that no other product uses ("dry", "curry"). */
    private fun aliases(products: List<CatalogProduct>): List<Pair<CatalogProduct, String>> {
        val wordCount = products.flatMap { p -> words(p.name).distinct() }.groupingBy { it }.eachCount()
        return products.flatMap { p ->
            val ws = words(p.name)
            buildList {
                add(p to ws.joinToString(" "))
                if (ws.size == 2) add(p to ws.reversed().joinToString(" "))
                ws.filter { (wordCount[it] ?: 0) == 1 && it.length >= 3 && it !in setOf("and", "with", "the") }.forEach { add(p to it) }
                if (ws.contains("curry")) add(p to "gravy")
            }
        }.distinctBy { it.second }.sortedByDescending { it.second.length }
    }

    private fun words(s: String) = s.lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() }

    private fun findItems(text: String, products: List<CatalogProduct>): Pair<List<ParsedItem>, List<String>> {
        if (products.isEmpty()) return emptyList<ParsedItem>() to emptyList()
        val lower = text.lowercase()
        val masked = CharArray(lower.length) { lower[it] }
        val found = mutableListOf<ParsedItem>()
        val matchedTexts = mutableListOf<String>()
        val qtyNumber = """(\d{1,2}|${numberWords.keys.joinToString("|")})"""
        val unit = """(?:\s*(?:x|nos?|pcs?|plates?|plate|portions?|packets?|pkt|box(?:es)?|parcel|full|qty))?"""
        for ((product, alias) in aliases(products)) {
            val aliasRx = Regex("""\b${alias.split(" ").joinToString("""\s+""") { Regex.escape(it) }}\b""")
            for (m in aliasRx.findAll(String(masked))) {
                if (String(masked).substring(m.range).contains('\u0000')) continue
                val before = lower.substring(maxOf(0, m.range.first - 24), m.range.first)
                val after = lower.substring(m.range.last + 1, minOf(lower.length, m.range.last + 1 + 24))
                var qty: Int? = null
                var conf = Confidence.HIGH
                var note = ""
                val weight = Regex("""(\d+(?:\.\d+)?)\s*(kg|kilo|gm|gms|g|gram|grams)\b""").find(before.takeLast(14) + " " + after.take(14))
                val pre = Regex("""$qtyNumber$unit\s*(?:of\s+)?$""").find(before.trimEnd())
                val post = Regex("""^\s*(?:[-:x×*]\s*)?$qtyNumber$unit\b""").find(after)
                when {
                    pre != null -> { qty = toInt(pre.groupValues[1]); if (!pre.groupValues[1][0].isDigit()) conf = Confidence.MEDIUM }
                    post != null -> { qty = toInt(post.groupValues[1]); if (!post.groupValues[1][0].isDigit()) conf = Confidence.MEDIUM }
                    weight != null -> {
                        val v = weight.groupValues[1].toDouble()
                        val grams = if (weight.groupValues[2].startsWith("k")) v * 1000 else v
                        qty = maxOf(1, Math.round(grams / 500.0).toInt())
                        conf = Confidence.MEDIUM
                        note = "From weight ${weight.value.trim()} (1 portion = 500 g raw chicken)"
                    }
                }
                if (qty == null || qty <= 0 || qty > 50) { qty = 1; conf = Confidence.LOW; note = "Quantity not stated — assumed 1" }
                if (alias.split(" ").size == 1 && words(product.name).size > 1 && conf == Confidence.HIGH) conf = Confidence.MEDIUM
                found += ParsedItem(product.id, product.name, qty, conf, m.value, note)
                matchedTexts += m.value
                for (i in m.range) masked[i] = '\u0000'
            }
        }
        val merged = found.groupBy { it.productId }.map { (_, list) ->
            if (list.size == 1) list.first()
            else list.first().copy(quantity = list.sumOf { it.quantity }, confidence = Confidence.MEDIUM,
                note = "Mentioned ${list.size} times — quantities added")
        }
        return merged to matchedTexts
    }

    private fun toInt(s: String): Int? = s.toIntOrNull() ?: numberWords[s]
}
