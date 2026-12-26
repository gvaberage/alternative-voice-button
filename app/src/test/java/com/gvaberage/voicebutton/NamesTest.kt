package com.gvaberage.voicebutton

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class NamesTest {
    private fun read(name: String) = File("src/main/assets/$name").readLines().toHashSet()
    private val names = Names(read("names.txt"), read("lookalikes.txt"))
    private fun check(expected: String, text: String) = assertEquals(expected, names.lowerStarts(text))

    @Test fun everySentenceStartsSmall() =
        check("привет. как дела? я в порядке! ёлка стоит… да.", "Привет. Как дела? Я в порядке! Ёлка стоит… Да.")
    @Test fun insideASentenceTheModelDecides() = check("завтра Маша едет в Лимассол", "Завтра Маша едет в Лимассол")

    @Test fun namesStay() {
        for (w in listOf("Маша", "Машу", "Вера", "Роман", "Лев", "Света", "Серёжа", "Сережа", "Рома", "Юля", "Соня", "Никита", "Ларнака",
            "Лимассол", "Кипр", "Москве", "Нью-Йорк", "Санкт-Петербург", "Маша-то", "Телеграм", "Гугл", "США", "Google",
            "Иванов", "Петрова", "Волков", "Сидоров", "Шевченко", "Сергеевна", "Рабинович")) check("да, $w тут. $w тут", "Да, $w тут. $w тут")
    }

    @Test fun commonWordsDoNot() {
        for (w in listOf("А", "И", "Я", "Но", "Мы", "Он", "По", "Мира", "Кости", "Машина", "Готов", "Готова", "Один", "Причина", "Любовь",
            "Короче", "Окей", "Апка", "Плагин", "Багов", "Админ", "Какой-то", "Новый", "Большая", "Толи", "Картина", "Половина", "Здоров",
            "Нового", "Основной", "Господин", "Домов", "Слов", "Снова", "Слева", "Очевидно", "Именно", "Основа", "Уровень",
            "Деревня", "Ровно", "Равновесие", "Основную")) {
            check("да. ${w.replaceFirstChar { it.lowercase() }} тут", "Да. $w тут")
        }
    }

    @Test fun phrases() {
        check("Нижний Новгород далеко. нижний ящик", "Нижний Новгород далеко. Нижний ящик")
        check("Новый год скоро. новый годный план", "Новый год скоро. Новый годный план")
        check("слава богу. Слава пришёл", "Слава богу. Слава пришёл")
        check("А. С. Пушкин", "А. С. Пушкин")
        check("«привет», — сказал он. — да.", "«Привет», — сказал он. — Да.")
    }

    @Test fun nothingToDo() { check("", ""); check("5 минут. 3.5 часа", "5 минут. 3.5 часа") }

    @Test fun worksThroughTheJoiner() {
        val parts = listOf(Part("Я живу в", false), Part("Ларнаке. Тут тепло", true), Part("Маша тоже", true))
        assertEquals("я живу в Ларнаке. тут тепло. Маша тоже.", Joiner.join(parts, names = names))
        assertEquals("Я живу в ларнаке. Тут тепло. Маша тоже.", Joiner.join(parts)) // the option is off: as before
    }
}
