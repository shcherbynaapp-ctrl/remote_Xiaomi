package app.tvremote.xiaomi.net

/**
 * Every remote button the app can send.
 * [code] is the Android KeyEvent code (Android TV / Google TV protocol),
 * [patchwall] the keycode name of the old MIUI TV / PatchWall service on port 6095,
 * [ir] the function byte of the Xiaomi IR protocol (device 0x86), when known.
 */
enum class Key(val label: String, val code: Int, val patchwall: String? = null, val ir: Int? = null) {
    POWER("Питание", 26, "power", 0xCC),
    HOME("Домой", 3, "home", 0x08),
    BACK("Назад", 4, "back", 0x07),
    MENU("Меню", 82, "menu", 0x04),
    SETTINGS("Настройки", 176, null, 0xA4),
    SOURCE("Источник", 178, null, 0x01),
    UP("Вверх", 19, "up", 0x05),
    DOWN("Вниз", 20, "down", 0x06),
    LEFT("Влево", 21, "left", 0x0B),
    RIGHT("Вправо", 22, "right", 0x0C),
    OK("OK", 23, "enter", 0x0D),
    VOL_UP("Громкость +", 24, "volumeup", 0x0E),
    VOL_DOWN("Громкость −", 25, "volumedown", 0x0F),
    MUTE("Без звука", 164, null, 0xA1),
    CH_UP("Канал +", 166),
    CH_DOWN("Канал −", 167),
    PLAY_PAUSE("Пуск / пауза", 85),
    STOP("Стоп", 86),
    REWIND("Перемотка назад", 89, null, 0xA8),
    FORWARD("Перемотка вперёд", 90, null, 0xA7),
    PREV("Предыдущий", 88),
    NEXT("Следующий", 87),
    INFO("Инфо", 165),
    GUIDE("Телегид", 172),
    CAPTIONS("Субтитры", 175),
    SEARCH("Поиск", 84),
    ASSIST("Ассистент", 219),
    RED("Красная", 183), GREEN("Зелёная", 184), YELLOW("Жёлтая", 185), BLUE("Синяя", 186),
    D0("0", 7, null, 0xCA), D1("1", 8, null, 0xC1), D2("2", 9, null, 0xC2), D3("3", 10, null, 0xC3),
    D4("4", 11, null, 0xC4), D5("5", 12, null, 0xC5), D6("6", 13, null, 0xC6), D7("7", 14, null, 0xC7),
    D8("8", 15, null, 0xC8), D9("9", 16, null, 0xC9),
    LAST_CH("Пред. канал", 229),
    TV("ТВ-тюнер", 170), HDMI1("HDMI 1", 243), HDMI2("HDMI 2", 244), HDMI3("HDMI 3", 245),
    ENTER("Ввод", 66), DEL("Стереть", 67);

    companion object {
        val digits = listOf(D0, D1, D2, D3, D4, D5, D6, D7, D8, D9)
    }
}
