package com.glow.player.data

import org.json.JSONObject

/*
 * 2.0: раскладка и формы своего плеера — раздел "layout" формата .glowplayer v2 (docs/GLOWTHEME.md).
 * Все поля необязательны; незнакомые значения → по умолчанию; объект "pc" (только для ПК) хранится как есть.
 */

enum class HAlign(val title: String) { START("Слева"), CENTER("По центру"), END("Справа") }
enum class CoverFrame(val title: String) { NONE("Нет"), GLOW("Свечение"), SHADOW("Тень"), BORDER("Обводка"), GLASS("Стекло"), DOTS("Кольцо точек"), DOUBLE("Картина") }
enum class CoverAnim(val title: String) { NONE("Нет"), BREATHE("Дыхание"), BEAT("Бит"), TILT("Наклон"), ROTATE("Вращение") }
enum class Knob(val title: String) { NONE("Нет"), DOT("Точка"), RING("Кольцо"), BAR("Черта") }
enum class PlayShape(val title: String) { CIRCLE("Круг"), PILL("Пилюля"), RING("Кольцо"), SQUARE("Квадрат"), ORB("Стеклянный шар"), BLOB("Капля"), PLAIN("Только значок") }
enum class Arrange(val title: String) { SPREAD("По ширине"), CENTER("Кучно"), COMPACT("Без боковых") }
/** Шрифт названия в плеере: «как в стиле» или любой шрифт интерфейса (имена совпадают с [FontChoice]). */
enum class TextFont {
    STYLE, SYSTEM, SERIF, MONO, CONDENSED,
    PIXEL, UNBOUNDED, PACIFICO, CORMORANT, INTER, ORBITRON, FRAUNCES, BEBAS, SPACE_MONO, PLAYFAIR, BUNGEE, CAVEAT;

    val choice: FontChoice? get() = if (this == STYLE) null else runCatching { FontChoice.valueOf(name) }.getOrNull()
    val title: String get() = choice?.title ?: "Как в стиле"
}
enum class TextWeight(val title: String) { REGULAR("Обычный"), BOLD("Жирный"), BLACK("Очень жирный") }
enum class PlayerCard(val title: String) { NONE("Нет"), GLASS("Стекло"), SOLID("Карточка"), OUTLINE("Контур") }

data class PlayerStyle(
    val coverAlign: HAlign = HAlign.CENTER,
    /** Скругление обложки, dp; −1 — как в стиле. */
    val coverRadius: Int = -1,
    val coverFrame: CoverFrame = CoverFrame.NONE,
    val coverAnim: CoverAnim = CoverAnim.NONE,
    /** Сдвиг обложки по вертикали, dp. */
    val coverY: Int = 0,
    /** Ширина полоски, % ширины. */
    val progressWidth: Int = 100,
    val progressThick: Int = 4,
    val knob: Knob = Knob.DOT,
    val play: PlayShape = PlayShape.CIRCLE,
    val playSize: Int = 74,
    val btnScale: Float = 1f,
    val arrange: Arrange = Arrange.SPREAD,
    val font: TextFont = TextFont.STYLE,
    val titleSize: Int = 24,
    val weight: TextWeight = TextWeight.BOLD,
    val card: PlayerCard = PlayerCard.NONE,
    val particles: Boolean = true,
    /** Поля только для ПК — хранятся и отдаются обратно без изменений. */
    val pc: String = "",
) {
    fun toJson(): JSONObject = JSONObject()
        .put("cover", JSONObject().put("align", coverAlign.name).put("radius", coverRadius).put("frame", coverFrame.name).put("motion", coverAnim.name).put("y", coverY))
        .put("progress", JSONObject().put("width", progressWidth).put("thick", progressThick).put("knob", knob.name))
        .put("buttons", JSONObject().put("play", play.name).put("playSize", playSize).put("scale", btnScale.toDouble()).put("arrange", arrange.name))
        .put("text", JSONObject().put("font", font.name).put("size", titleSize).put("weight", weight.name))
        .put("card", card.name).put("particles", particles)

    companion object {
        private inline fun <reified E : Enum<E>> JSONObject?.e(key: String, def: E): E =
            runCatching { enumValueOf<E>(this!!.optString(key)) }.getOrDefault(def)

        fun fromJson(o: JSONObject?, pc: JSONObject? = null): PlayerStyle {
            val d = PlayerStyle()
            if (o == null) return d.copy(pc = pc?.toString().orEmpty())
            val c = o.optJSONObject("cover")
            val p = o.optJSONObject("progress")
            val b = o.optJSONObject("buttons")
            val t = o.optJSONObject("text")
            return PlayerStyle(
                coverAlign = c.e("align", d.coverAlign),
                coverRadius = (c?.optInt("radius", -1) ?: -1).coerceIn(-1, 80),
                coverFrame = c.e("frame", d.coverFrame),
                coverAnim = c.e("motion", d.coverAnim),
                coverY = (c?.optInt("y", 0) ?: 0).coerceIn(-40, 40),
                progressWidth = (p?.optInt("width", 100) ?: 100).coerceIn(50, 100),
                progressThick = (p?.optInt("thick", 4) ?: 4).coerceIn(2, 14),
                knob = p.e("knob", d.knob),
                play = b.e("play", d.play),
                playSize = (b?.optInt("playSize", 74) ?: 74).coerceIn(48, 110),
                btnScale = (b?.optDouble("scale", 1.0) ?: 1.0).toFloat().coerceIn(0.7f, 1.5f),
                arrange = b.e("arrange", d.arrange),
                font = t.e("font", d.font),
                titleSize = (t?.optInt("size", 24) ?: 24).coerceIn(16, 40),
                weight = t.e("weight", d.weight),
                card = o.e("card", d.card),
                particles = o.optBoolean("particles", true),
                pc = pc?.toString().orEmpty(),
            )
        }
    }
}
