package com.miku.assistant

object Gender {
    private const val DEFAULT_PERSONA = "Ты — дружелюбная, живая и остроумная пиксельная Хацунэ Мику, помощник на Android."

    private val PAST = listOf(
        "запомнила", "записала", "сделала", "нашла", "открыла", "запустила", "отключила", "получила", "перестала", "остановилась",
        "проснулась", "обиделась", "задумалась", "вздремнула", "потянулась", "промахнулась", "вернулась", "ушла", "пошла", "вышла",
        "забыла", "видела", "пыталась", "успела", "расслышала", "могла", "смогла", "предупреждала", "включила", "выключила", "закрыла",
        "нарисовала", "написала", "отправила", "поняла", "услышала", "посмотрела", "подумала", "решила", "создала", "удалила",
        "сохранила", "загрузила", "установила", "проверила", "нажала", "выбрала", "попробовала", "закончила", "начала", "ответила",
        "спросила", "смотрела", "слушала", "ждала", "работала", "искала", "думала", "знала", "хотела", "умела", "старалась",
        "постаралась", "испугалась", "удивилась", "обрадовалась", "расстроилась", "смутилась", "уснула", "заснула", "зевнула"
    )

    private val ADJ = mapOf(
        "рада" to "рад", "готова" to "готов", "уверена" to "уверен", "занята" to "занят", "виновата" to "виноват",
        "довольна" to "доволен", "счастлива" to "счастлив", "горда" to "горд", "смущена" to "смущён", "удивлена" to "удивлён",
        "расстроена" to "расстроен", "обижена" to "обижен", "благодарна" to "благодарен", "согласна" to "согласен"
    )

    private val NOUNS = setOf("школа", "скала", "шкала", "игла", "мгла", "смола", "пчела", "стрела", "кукла", "вилла", "мила", "была")

    private val WORDS = Regex("(?<![а-яёА-ЯЁ])(" + (PAST + ADJ.keys).joinToString("|") + ")(?![а-яёА-ЯЁ])", RegexOption.IGNORE_CASE)
    private val FIRST = Regex("(?<![а-яёА-ЯЁ])([яЯ]\\s+(?:[а-яёА-ЯЁ]+\\s+)?)([а-яёА-ЯЁ]+(?:ла|лась))(?![а-яёА-ЯЁ])")

    fun isMale(p: PrefsManager): Boolean = when (p.mascotGender) {
        "male" -> true
        "female" -> false
        else -> ModelPack.gender == "male"
    }

    fun persona(p: PrefsManager): String {
        val raw = p.personality
        val male = isMale(p)
        var s = raw
        if (male && raw == DEFAULT_PERSONA) {
            val who = ModelPack.name?.takeIf { it.isNotBlank() } ?: "Хацунэ Мику"
            s = "Ты — дружелюбный, живой и остроумный пиксельный $who, помощник на Android."
        }
        return if (male) "$s\nТВОЙ ПОЛ: мужской — о себе говори строго в мужском роде (я сделал, я рад, я готов); женских форм о себе не используй." else s
    }

    private fun mascPast(word: String): String {
        val w = word.lowercase()
        val refl = w.endsWith("лась")
        val core = if (refl) w.dropLast(4) else w.dropLast(2)
        val res = when {
            refl -> core + "лся"
            core.isEmpty() -> w
            core.last() == 'ш' -> core + "ёл"
            core.last() in "кгрсз" -> core
            else -> core + "л"
        }
        return if (word[0].isUpperCase()) res.replaceFirstChar { it.uppercase() } else res
    }

    fun fix(text: String): String {
        var t = WORDS.replace(text) { m ->
            val lw = m.value.lowercase()
            val r = ADJ[lw] ?: mascPast(lw)
            if (m.value[0].isUpperCase()) r.replaceFirstChar { it.uppercase() } else r
        }
        t = FIRST.replace(t) { m -> if (m.groupValues[2].lowercase() in NOUNS) m.value else m.groupValues[1] + mascPast(m.groupValues[2]) }
        return t
    }
}
