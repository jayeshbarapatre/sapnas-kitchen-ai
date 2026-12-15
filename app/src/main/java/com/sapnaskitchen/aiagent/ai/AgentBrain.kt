package com.sapnaskitchen.aiagent.ai

import com.sapnaskitchen.aiagent.core.format.formatMinutes
import com.sapnaskitchen.aiagent.core.format.formatRupees
import com.sapnaskitchen.aiagent.domain.model.KitchenStatus
import com.sapnaskitchen.aiagent.domain.model.MenuItem
import com.sapnaskitchen.aiagent.domain.model.OwnerSettings

/** Matches free-text dish names against the LOCAL menu only. Never returns a dish that is not in [menu]. */
object MenuMatcher {
    fun normalize(s: String): String = s.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    sealed interface Match {
        data class Found(val item: MenuItem) : Match
        data class Ambiguous(val candidates: List<MenuItem>) : Match
        data object NotFound : Match
    }

    fun match(query: String, menu: List<MenuItem>): Match {
        val q = normalize(query)
        if (q.isEmpty()) return Match.NotFound
        val qTokens = q.split(' ').filter { it.length >= 3 }.toSet()
        val scored = menu.filter { !it.isArchived }.map { item ->
            val n = normalize(item.name)
            val tokens = n.split(' ').filter { it.length >= 3 }.toSet()
            val score = when {
                n == q -> 3
                n.contains(q) || q.contains(n) -> 2
                qTokens.intersect(tokens).isNotEmpty() -> 1
                else -> 0
            }
            item to score
        }.filter { it.second > 0 }
        val best = scored.maxOfOrNull { it.second } ?: return Match.NotFound
        val top = scored.filter { it.second == best }.map { it.first }
        return if (top.size == 1) Match.Found(top.single()) else Match.Ambiguous(top)
    }
}

/**
 * Deterministic business rules for the conversation. Given what the customer said ([AiUnderstanding]) and LOCAL data,
 * decides the next session state, the reply text and any effects. It never invents prices, dishes, availability or
 * delivery times: everything comes from [menu] and [settings].
 */
object AgentBrain {
    const val MIN_CONFIDENCE = 0.5

    fun decide(session: AgentSession, u: AiUnderstanding, menu: List<MenuItem>, settings: OwnerSettings): AgentDecision {
        val lang = u.language
        val t = Templates(lang)
        var s = session.copy(language = lang, turns = session.turns + 1)

        if (s.stage == AgentStage.ESCALATED) return AgentDecision(s, t.stillWithTeam())
        if (u.needsHuman || u.intent == AiIntent.COMPLAINT || u.confidence < MIN_CONFIDENCE) {
            val reason = when {
                u.intent == AiIntent.COMPLAINT -> "Complaint"
                u.needsHuman -> "AI asked for a human"
                else -> "Low confidence (${"%.2f".format(u.confidence)})"
            }
            return AgentDecision(s.copy(stage = AgentStage.ESCALATED), t.handover(), listOf(AgentEffect.Escalate(reason)))
        }

        // After the order was submitted only safe questions are answered; anything else goes to the owner.
        if (s.stage == AgentStage.SUBMITTED) {
            return when (u.intent) {
                AiIntent.DELIVERY_TIME_QUESTION -> AgentDecision(s, t.eta(settings.defaultDeliveryEstimateMinutes))
                AiIntent.EARLY_DELIVERY_REQUEST -> {
                    val note = u.earlyDeliveryNote?.takeIf { it.isNotBlank() } ?: "Customer asked for earlier delivery"
                    AgentDecision(s.copy(priorityNote = note), t.earlyNoted(settings.defaultDeliveryEstimateMinutes), listOf(AgentEffect.RecordPriorityRequest(note)))
                }
                AiIntent.GREETING, AiIntent.CONFIRM_YES -> AgentDecision(s, t.orderWithTeam())
                AiIntent.ORDER_ITEMS -> {
                    // A new order: start a fresh session but keep name/address as suggestions to re-confirm.
                    decide(AgentSession(language = lang, customerName = s.customerName, address = s.address), u, menu, settings)
                }
                else -> AgentDecision(s.copy(stage = AgentStage.ESCALATED), t.handover(), listOf(AgentEffect.Escalate("Request about a submitted order: ${u.intent}")))
            }
        }

        if (u.intent == AiIntent.CANCEL) {
            return AgentDecision(AgentSession(language = lang), t.draftCancelled())
        }

        // ---- Merge what the customer told us ----
        val notes = mutableListOf<String>()
        var items = s.items
        // A question about dishes or prices never changes the order.
        val isQuestion = u.intent == AiIntent.MENU_QUESTION || u.intent == AiIntent.PRICE_QUESTION
        for (e in if (isQuestion) emptyList() else u.items) {
            when (val m = MenuMatcher.match(e.name, menu)) {
                is MenuMatcher.Match.Found -> {
                    if (!m.item.isOrderable) notes += t.unavailable(m.item.name)
                    else if (e.quantity <= 0) items = items - m.item.id
                    else items = items + (m.item.id to e.quantity.coerceAtMost(50))
                }
                is MenuMatcher.Match.Ambiguous -> notes += t.ambiguous(e.name, m.candidates.filter { it.isOrderable }.map { it.name })
                MenuMatcher.Match.NotFound -> notes += t.notOnMenu(e.name)
            }
        }
        u.customerName?.trim()?.takeIf { it.length in 2..60 }?.let { s = s.copy(customerName = it) }
        u.address?.trim()?.takeIf { it.length >= 10 }?.let { s = s.copy(address = it) }
        u.earlyDeliveryNote?.trim()?.takeIf { it.isNotBlank() }?.let { s = s.copy(priorityNote = it) }
        if (u.intent == AiIntent.EARLY_DELIVERY_REQUEST && s.priorityNote == null) s = s.copy(priorityNote = "Customer asked for earlier delivery")
        val changed = items != s.items || u.customerName != null || u.address != null
        s = s.copy(items = items)

        // ---- Informational questions ----
        val info = when (u.intent) {
            AiIntent.MENU_QUESTION -> {
                // Asked about specific dishes: answer with exactly those, with live price and availability.
                val asked = u.items.mapNotNull { (MenuMatcher.match(it.name, menu) as? MenuMatcher.Match.Found)?.item }.distinctBy { it.id }
                if (asked.isEmpty()) t.menu(menu.filter { it.isOrderable }) else t.prices(asked)
            }
            AiIntent.PRICE_QUESTION -> if (u.items.isEmpty()) t.menu(menu.filter { it.isOrderable }) else t.prices(
                u.items.mapNotNull { (MenuMatcher.match(it.name, menu) as? MenuMatcher.Match.Found)?.item },
            )
            AiIntent.DELIVERY_TIME_QUESTION -> t.eta(settings.defaultDeliveryEstimateMinutes)
            AiIntent.EARLY_DELIVERY_REQUEST -> t.earlyNoted(settings.defaultDeliveryEstimateMinutes)
            else -> null
        }

        // ---- Confirmation step ----
        if (s.stage == AgentStage.AWAITING_CONFIRMATION && !changed) {
            when (u.intent) {
                AiIntent.CONFIRM_YES -> {
                    val submitted = s.copy(stage = AgentStage.SUBMITTED)
                    return AgentDecision(submitted, t.submitted(), listOf(AgentEffect.SubmitOrder(submitted)))
                }
                AiIntent.CONFIRM_NO -> return AgentDecision(s.copy(stage = AgentStage.COLLECTING), t.whatToChange())
                else -> Unit
            }
        }

        // ---- Ask for what is missing, or summarise for confirmation ----
        val prefix = (notes + listOfNotNull(info)).joinToString("\n")
        val orderable = menu.associateBy { it.id }
        val next = when {
            s.items.isEmpty() -> {
                val stage = if (u.intent == AiIntent.GREETING && s.stage == AgentStage.IDLE) AgentStage.IDLE else AgentStage.COLLECTING
                s = s.copy(stage = stage)
                if (info != null && u.intent != AiIntent.EARLY_DELIVERY_REQUEST) null
                else if (u.intent == AiIntent.GREETING) t.greeting(settings.businessName) else t.askItems()
            }
            s.customerName == null -> { s = s.copy(stage = AgentStage.COLLECTING); t.askName() }
            s.address == null -> { s = s.copy(stage = AgentStage.COLLECTING); t.askAddress() }
            else -> {
                s = s.copy(stage = AgentStage.AWAITING_CONFIRMATION)
                val lines = s.items.mapNotNull { (id, q) -> orderable[id]?.let { Triple(it.name, q, it.pricePaise * q) } }
                t.summary(lines, lines.sumOf { it.third }, s.customerName!!, s.address!!, settings.kitchenStatus != KitchenStatus.OPEN,
                    settings.defaultDeliveryEstimateMinutes, s.priorityNote != null)
            }
        }
        // Items changed but the full summary is not shown yet: confirm quantities and the running total now.
        val soFar = if (s.items != session.items && s.items.isNotEmpty() && s.stage != AgentStage.AWAITING_CONFIRMATION) {
            val lines = s.items.mapNotNull { (id, q) -> orderable[id]?.let { Triple(it.name, q, it.pricePaise * q) } }
            t.soFar(lines, lines.sumOf { it.third })
        } else null
        val reply = listOfNotNull(prefix.ifBlank { null }, soFar, next).joinToString("\n\n").ifBlank { t.askItems() }
        return AgentDecision(s, reply)
    }

    /** Reply after the order was actually created, based on the REAL resulting status. */
    fun afterSubmit(lang: Lang, confirmed: Boolean, minutes: Int): String =
        if (confirmed) Templates(lang).confirmed(minutes) else Templates(lang).submitted()
}

/** All customer-facing wording. Facts are passed in; nothing here invents them. */
class Templates(private val lang: Lang) {
    private fun pick(en: String, hinglish: String, hi: String, gu: String) = when (lang) {
        Lang.EN -> en; Lang.HINGLISH -> hinglish; Lang.HI -> hi; Lang.GU -> gu
    }

    fun greeting(business: String) = pick(
        "Hello! Welcome to $business. What would you like to order today? Ask for the menu any time.",
        "Namaste! $business mein aapka swagat hai. Aaj kya order karna chahenge? Menu chahiye to bata dijiye.",
        "नमस्ते! $business में आपका स्वागत है। आज क्या ऑर्डर करना चाहेंगे? मेनू चाहिए तो बताइए।",
        "નમસ્તે! $business માં આપનું સ્વાગત છે. આજે શું ઓર્ડર કરવું છે? મેનુ જોઈએ તો કહો.",
    )

    fun askItems() = pick(
        "Which dishes would you like, and how many of each?",
        "Kaunsi dishes chahiye aur kitni quantity?",
        "कौन-सी डिश चाहिए और कितनी मात्रा में?",
        "કઈ વાનગી જોઈએ અને કેટલી માત્રામાં?",
    )

    fun askName() = pick("May I have your name for the order?", "Order ke liye aapka naam bata dijiye?",
        "ऑर्डर के लिए आपका नाम बताइए?", "ઓર્ડર માટે આપનું નામ જણાવશો?")

    fun askAddress() = pick(
        "Please share the full delivery address, with area and PIN code.",
        "Please poora delivery address area aur PIN code ke saath bhej dijiye.",
        "कृपया पूरा डिलीवरी पता एरिया और पिन कोड के साथ भेजें।",
        "કૃપા કરીને વિસ્તાર અને પિન કોડ સાથે પૂરું ડિલિવરી સરનામું મોકલો.",
    )

    fun menu(items: List<MenuItem>): String {
        if (items.isEmpty()) return pick("Sorry, no dishes are available right now.", "Sorry, abhi koi dish available nahi hai.",
            "माफ़ कीजिए, अभी कोई डिश उपलब्ध नहीं है।", "માફ કરશો, હમણાં કોઈ વાનગી ઉપલબ્ધ નથી.")
        val lines = items.take(20).joinToString("\n") { "• ${it.name} — ${formatRupees(it.pricePaise)}" }
        return pick("Today's menu:", "Aaj ka menu:", "आज का मेनू:", "આજનું મેનુ:") + "\n" + lines
    }

    fun prices(items: List<MenuItem>): String =
        if (items.isEmpty()) askItems() else items.joinToString("\n") { "• ${it.name} — ${formatRupees(it.pricePaise)}" + if (!it.isOrderable) " (${unavailableWord()})" else "" }

    private fun unavailableWord() = pick("not available now", "abhi available nahi", "अभी उपलब्ध नहीं", "હમણાં ઉપલબ્ધ નથી")

    fun notOnMenu(name: String) = pick("Sorry, \"$name\" is not on our menu.", "Sorry, \"$name\" hamare menu mein nahi hai.",
        "माफ़ कीजिए, \"$name\" हमारे मेनू में नहीं है।", "માફ કરશો, \"$name\" અમારા મેનુમાં નથી.")

    fun unavailable(name: String) = pick("Sorry, $name is not available right now.", "Sorry, $name abhi available nahi hai.",
        "माफ़ कीजिए, $name अभी उपलब्ध नहीं है।", "માફ કરશો, $name હમણાં ઉપલબ્ધ નથી.")

    fun ambiguous(name: String, options: List<String>) = pick(
        "Which \"$name\" do you mean: ${options.joinToString(", ")}?",
        "\"$name\" mein kaunsa: ${options.joinToString(", ")}?",
        "\"$name\" में से कौन-सा: ${options.joinToString(", ")}?",
        "\"$name\" માંથી કયું: ${options.joinToString(", ")}?",
    )

    fun summary(lines: List<Triple<String, Int, Long>>, totalPaise: Long, name: String, address: String, kitchenClosed: Boolean, minutes: Int, priority: Boolean): String {
        val items = lines.joinToString("\n") { (n, q, p) -> "• $q × $n — ${formatRupees(p)}" }
        val head = pick("Please check your order:", "Apna order check kar lijiye:", "कृपया अपना ऑर्डर जाँच लें:", "કૃપા કરીને તમારો ઓર્ડર તપાસો:")
        val total = pick("Food total", "Food total", "खाने का कुल", "ભોજનનો કુલ") + ": " + formatRupees(totalPaise)
        val fee = pick("Delivery charges, if any, will be confirmed by us.", "Delivery charges (agar ho) hum confirm karenge.",
            "डिलीवरी चार्ज (यदि हो) हम पुष्टि करेंगे।", "ડિલિવરી ચાર્જ (જો હોય) અમે પુષ્ટિ કરીશું.")
        val eta = pick("Delivery is usually about ${formatMinutes(minutes)} after we confirm the order (not guaranteed).",
            "Order confirm hone ke baad delivery usually lagbhag ${formatMinutes(minutes)} mein hoti hai (guaranteed nahi).",
            "ऑर्डर कन्फर्म होने के बाद डिलीवरी आमतौर पर लगभग ${formatMinutes(minutes)} में होती है (गारंटी नहीं)।",
            "ઓર્ડર કન્ફર્મ થયા પછી ડિલિવરી સામાન્ય રીતે લગભગ ${formatMinutes(minutes)} માં થાય છે (ગેરંટી નથી).")
        val closed = if (kitchenClosed) pick("The kitchen is closed right now — we'll confirm as soon as we can.",
            "Kitchen abhi band hai — hum jaldi se jaldi confirm karenge.", "रसोई अभी बंद है — हम जल्द से जल्द पुष्टि करेंगे।",
            "રસોડું હમણાં બંધ છે — અમે શક્ય તેટલું જલ્દી પુષ્ટિ કરીશું.") else null
        val prio = if (priority) pick("We noted your request for earlier delivery, but we can't promise it.",
            "Jaldi delivery ki request note kar li hai, par promise nahi kar sakte.", "जल्दी डिलीवरी का अनुरोध नोट किया है, पर वादा नहीं कर सकते।",
            "વહેલી ડિલિવરીની વિનંતી નોંધી છે, પણ વચન આપી શકતા નથી.") else null
        val ask = pick("Reply YES to place the order, or tell me what to change.", "Order place karne ke liye YES likhiye, ya batayiye kya badalna hai.",
            "ऑर्डर देने के लिए YES लिखें, या बताएँ क्या बदलना है।", "ઓર્ડર આપવા માટે YES લખો, અથવા શું બદલવું છે તે જણાવો.")
        return listOfNotNull(head, items, total, "$name · $address", fee, eta, closed, prio, ask).joinToString("\n")
    }

    fun submitted() = pick(
        "Thank you! Your order request is with Sapna's Kitchen. We'll message you once it is confirmed.",
        "Thank you! Aapka order request Sapna's Kitchen ke paas hai. Confirm hote hi hum message karenge.",
        "धन्यवाद! आपका ऑर्डर अनुरोध Sapna's Kitchen के पास है। कन्फर्म होते ही हम संदेश भेजेंगे।",
        "આભાર! તમારી ઓર્ડર વિનંતી Sapna's Kitchen પાસે છે. કન્ફર્મ થતાં જ અમે મેસેજ કરીશું.",
    )

    fun confirmed(minutes: Int) = pick(
        "Thank you! Your order is confirmed. Estimated delivery is about ${formatMinutes(minutes)} from now (approximate, not guaranteed).",
        "Thank you! Aapka order confirm ho gaya. Delivery lagbhag ${formatMinutes(minutes)} mein (approx., guaranteed nahi).",
        "धन्यवाद! आपका ऑर्डर कन्फर्म है। अनुमानित डिलीवरी लगभग ${formatMinutes(minutes)} में (अनुमान, गारंटी नहीं)।",
        "આભાર! તમારો ઓર્ડર કન્ફર્મ છે. અંદાજિત ડિલિવરી લગભગ ${formatMinutes(minutes)} માં (અંદાજ, ગેરંટી નથી).",
    )

    fun eta(minutes: Int) = pick(
        "Delivery usually takes about ${formatMinutes(minutes)} after the order is confirmed — this includes cooking, packing and travel. It is an estimate, not a guarantee.",
        "Order confirm hone ke baad delivery mein lagbhag ${formatMinutes(minutes)} lagte hain — cooking, packing aur travel milake. Yeh estimate hai, guarantee nahi.",
        "ऑर्डर कन्फर्म होने के बाद डिलीवरी में लगभग ${formatMinutes(minutes)} लगते हैं — खाना बनाना, पैकिंग और रास्ता मिलाकर। यह अनुमान है, गारंटी नहीं।",
        "ઓર્ડર કન્ફર્મ થયા પછી ડિલિવરીમાં લગભગ ${formatMinutes(minutes)} લાગે છે — રસોઈ, પેકિંગ અને મુસાફરી સહિત. આ અંદાજ છે, ગેરંટી નથી.",
    )

    fun earlyNoted(minutes: Int) = pick(
        "I've noted your request for earlier delivery and passed it to the kitchen. We can't promise it — the usual time is about ${formatMinutes(minutes)} after confirmation.",
        "Jaldi delivery ki request kitchen tak pahucha di hai. Promise nahi kar sakte — normal time confirm ke baad lagbhag ${formatMinutes(minutes)} hai.",
        "जल्दी डिलीवरी का अनुरोध रसोई तक पहुँचा दिया है। वादा नहीं कर सकते — सामान्य समय कन्फर्म के बाद लगभग ${formatMinutes(minutes)} है।",
        "વહેલી ડિલિવરીની વિનંતી રસોડા સુધી પહોંચાડી છે. વચન આપી શકતા નથી — સામાન્ય સમય કન્ફર્મ પછી લગભગ ${formatMinutes(minutes)} છે.",
    )

    fun whatToChange() = pick("No problem — what would you like to change?", "Koi baat nahi — kya badalna hai?",
        "कोई बात नहीं — क्या बदलना है?", "કોઈ વાંધો નહીં — શું બદલવું છે?")

    fun soFar(lines: List<Triple<String, Int, Long>>, totalPaise: Long): String =
        pick("Your order so far:", "Aapka order abhi tak:", "आपका ऑर्डर अब तक:", "તમારો ઓર્ડર અત્યાર સુધી:") + "\n" +
            lines.joinToString("\n") { (n, q, p) -> "• $q × $n — ${formatRupees(p)}" } + "\n" +
            pick("Total", "Total", "कुल", "કુલ") + ": ${formatRupees(totalPaise)}"

    fun clarify() = pick(
        "Sorry, I didn't quite understand. Could you tell me which dishes you'd like, or what you need help with?",
        "Sorry, samajh nahi aaya. Kaunsi dish chahiye ya kis cheez mein madad chahiye, bata dijiye?",
        "माफ़ कीजिए, समझ नहीं आया। कौन सी डिश चाहिए या किस बात में मदद चाहिए, बता दीजिए?",
        "માફ કરશો, સમજાયું નહીં. કઈ વાનગી જોઈએ છે અથવા શેમાં મદદ જોઈએ છે, જણાવશો?",
    )

    fun draftCancelled() = pick("Okay, I've cleared this order. Message us any time to order again.",
        "Theek hai, yeh order cancel kar diya. Jab chahein phir order kar sakte hain.",
        "ठीक है, यह ऑर्डर रद्द कर दिया। जब चाहें फिर ऑर्डर कर सकते हैं।", "બરાબર, આ ઓર્ડર રદ કર્યો. ક્યારેય પણ ફરી ઓર્ડર કરી શકો છો.")

    fun orderWithTeam() = pick("Your order is with our team. We'll update you here.", "Aapka order hamari team ke paas hai. Hum yahin update karenge.",
        "आपका ऑर्डर हमारी टीम के पास है। हम यहीं अपडेट देंगे।", "તમારો ઓર્ડર અમારી ટીમ પાસે છે. અમે અહીં અપડેટ આપીશું.")

    fun handover() = pick("Thank you — I'm passing this to the Sapna's Kitchen team. Someone will reply to you shortly.",
        "Thank you — yeh Sapna's Kitchen team ko de raha hoon. Jaldi koi reply karega.",
        "धन्यवाद — यह Sapna's Kitchen टीम को दे रहा हूँ। जल्द कोई जवाब देगा।", "આભાર — આ Sapna's Kitchen ટીમને આપું છું. જલ્દી કોઈ જવાબ આપશે.")

    fun stillWithTeam() = pick("The Sapna's Kitchen team will reply to you shortly.", "Sapna's Kitchen team jaldi reply karegi.",
        "Sapna's Kitchen टीम जल्द जवाब देगी।", "Sapna's Kitchen ટીમ જલ્દી જવાબ આપશે.")
}
