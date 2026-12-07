# Формат .glowtheme (версия 3)

Общий файл темы для Glow на Android (v2 — с 1.12.0, v3 — с 2.0.0) и Glow для ПК. Это JSON в UTF-8.
Версия 3 добавила раздел `fx` и плеер `.glowplayer` v2 (раскладка, размеры и формы). Всё новое необязательно: файл v3 открывается в 1.12–1.14 как v2.

```json
{
  "glow": "theme",
  "v": 3,
  "name": "Полночь",
  "base": "AURA",
  "light": false,
  "colors": { "bg": "#FF0B0B14", "surface": "#14FFFFFF", "text": "#FFF2F2F7",
              "muted": "#FF8E8EA0", "accent": "#FF7C5CFF", "line": "#14FFFFFF" },
  "material": { "glow": 1.0, "outline": 1.0, "depth": true },
  "geometry": { "radius": 20, "cover": 28, "font": "SERIF", "density": "NORMAL", "rows": "COVER" },
  "motion": { "transitions": "SMOOTH", "album": "DEPTH", "beat": 1.0, "animations": true },
  "fx": { "particles": "STAR", "backdrop": "LIGHTS", "card": "GLASS" },
  "player": { "glow": "player-preset", "v": 2, "name": "Пластинка", "...": "формат .glowplayer, см. ниже" }
}
```

Правила чтения:
- `glow` должен быть `"theme"` (нет поля — тоже тема, так писали версии до 1.12).
- Цвета: `#AARRGGBB` или `#RRGGBB`. `#00000000` и отсутствие поля — «взять из стиля-основы».
- Все поля `material`, `motion`, `font`, `density`, `rows` и `player` необязательны: нет поля — настройку не менять.
- Незнакомые поля пропускаются. Незнакомое значение (стиль, шрифт, режим) — значение по умолчанию: стиль `AURA`, остальное — «не менять».
- `v` больше, чем знает приложение, — тема всё равно открывается, пользователь видит предупреждение «часть настроек могла не перенестись».
- Диапазоны: `glow` и `beat` 0..2, `outline` 0..3 (dp), `radius` −1..40, `cover` −1..80 (−1 — как в стиле).
- Для старых версий в файле также лежат плоские поля: `bg`, `surface`, `text`, `muted`, `accent`, `line` (целые ARGB), `radius`, `cover`, `border`, `light`, `id`.

Значения перечислений:
- `base`: имена стилей Android (`AURA`, `LIGHT`, `SWISS`, `GLASS`, `ORGANIC`, `MATERIAL_YOU`…). ПК сопоставляет их со своими стилями, неизвестные — свой стиль по умолчанию.
- `font`: `SYSTEM`, `SERIF`, `MONO`, `CONDENSED`; с Android 2.0.1 ещё шрифты стилей: `PIXEL`, `UNBOUNDED`, `PACIFICO`, `CORMORANT`, `INTER`, `ORBITRON`, `FRAUNCES`, `BEBAS`, `SPACE_MONO`, `PLAYFAIR`, `BUNGEE`, `CAVEAT` (пиксельный — Press Start 2P из Dot Matrix). Незнакомый шрифт — «не менять».
- `density`: `COMPACT`, `NORMAL`, `LARGE`. `rows`: `COVER`, `NUMBER`, `PLAIN`, `TILE`.
- `transitions`: `SMOOTH`, `FAST`, `OFF`. `album`: `OFF`, `FADE`, `SLIDE`, `DEPTH`.

Раздел `fx` (v3, всё необязательно):
- `particles`: форма частиц — `AUTO`, `GLOW`, `SPARK`, `STAR`, `HEART`, `NOTE`, `SQUARE`, `TRIANGLE`, `RING`, `BUBBLE`, `SNOW`, `PETAL`, `CONFETTI`, `MIX`.
- `backdrop`: фон плеера стиля — `GLOW`, `BLUR_COVER`, `GRADIENT`, `LIGHTS`, `WAVES`, `PARTICLES`.
- `card`: «окно» вокруг плеера в стилях Material Glass и Glass — `ON` или `OFF` (по умолчанию `OFF`).

Код темы для обмена: `GLOW1:` + base64 (URL-safe, без переносов) от этого же JSON.

---

# Формат .glowplayer (версия 2)

Вид экрана плеера («конструктор»). Лежит отдельным файлом `.glowplayer` или внутри темы в поле `player`.

```json
{
  "glow": "player-preset", "v": 2, "name": "Сцена",
  "blocks": "COVER,TITLE,PROGRESS,CONTROLS,-WAVE,LINKS,-TECH,-NEXT",
  "cs": "ROUNDED", "pr": "LINE", "sym": "●", "lb": "SHUFFLE", "rb": "REPEAT",
  "pbg": "STYLE", "csz": 88, "tc": false, "aa": "DEPTH",
  "layout": {
    "cover": { "align": "CENTER", "radius": -1, "frame": "GLOW", "motion": "BEAT", "y": 0 },
    "progress": { "width": 100, "thick": 4, "knob": "DOT" },
    "buttons": { "play": "CIRCLE", "playSize": 74, "scale": 1.0, "arrange": "SPREAD" },
    "text": { "font": "SERIF", "size": 24, "weight": "BOLD" },
    "card": "NONE",
    "particles": true
  },
  "pc": { "...": "поля только для ПК, телефон их хранит и не трогает" }
}
```

Поля v1 (есть с 1.10):
- `blocks` — порядок блоков, `-` в начале — блок скрыт. Блоки: `COVER`, `TITLE`, `WAVE`, `PROGRESS`, `CONTROLS`, `LINKS`, `TECH`, `NEXT`. Незнакомые пропускаются, отсутствующие добавляются скрытыми.
- `cs` форма обложки: `SQUARE`, `ROUNDED`, `CIRCLE`, `VINYL`, `EARS`; v2 добавила `BLOB` (капля), `ARCH` (арка), `HEX` (шестиугольник), `SQUIRCLE`.
- `pr` полоска: `LINE`, `WAVE`, `DOTS`, `PAW`, `SYMBOL` (символ `sym`, до 2 знаков); v2 добавила `BAR` (толстая), `SEGMENTS` (сегменты), `GLOW` (светящаяся), `BLOCKS` (точечный дисплей).
- `lb`, `rb` кнопки по краям: `SHUFFLE`, `REPEAT`, `LIKE`, `QUEUE`, `LYRICS`, `NONE`.
- `pbg` фон: `STYLE`, `BLUR`, `GRADIENT` (`IMAGE` между устройствами не переносится → `STYLE`); v2 добавила `LIGHTS`, `WAVES`, `PARTICLES`.
- `csz` ширина обложки, % ширины экрана, 40..100. `tc` название по центру. `aa` смена альбома: `OFF`, `FADE`, `SLIDE`, `DEPTH`.

Раздел `layout` (v2, всё необязательно, нет поля — значение по умолчанию):
- `cover.align`: `START`, `CENTER`, `END` — где обложка по горизонтали, если она уже экрана. `cover.radius` −1..80 dp (−1 — как в стиле, только для `ROUNDED`). `cover.y` −40..40 — сдвиг обложки вверх/вниз в dp.
- `cover.frame`: `NONE`, `GLOW` (свечение), `SHADOW` (тень), `BORDER` (обводка), `GLASS` (стеклянная рамка), `DOTS` (кольцо точек-визуализатора), `DOUBLE` (двойная рамка «картина»).
- `cover.motion`: `NONE`, `BREATHE`, `BEAT`, `TILT` (наклон телефона), `ROTATE` (только `CIRCLE`/`VINYL`).
- `progress.width` 50..100 (% ширины), `progress.thick` 2..14 (dp), `progress.knob`: `NONE`, `DOT`, `RING`, `BAR`.
- `buttons.play`: `CIRCLE`, `PILL`, `RING`, `SQUARE`, `ORB` (стеклянный шар), `BLOB`, `PLAIN` (только значок). `buttons.playSize` 48..110 (dp). `buttons.scale` 0.7..1.5 — размер остальных кнопок. `buttons.arrange`: `SPREAD` (по всей ширине), `CENTER` (кучно по центру), `COMPACT` (без боковых, в одну линию).
- `text.font`: `STYLE` (как в стиле), `SYSTEM`, `SERIF`, `MONO`, `CONDENSED` и шрифты стилей (с 2.0.1): `PIXEL`, `UNBOUNDED`, `PACIFICO`, `CORMORANT`, `INTER`, `ORBITRON`, `FRAUNCES`, `BEBAS`, `SPACE_MONO`, `PLAYFAIR`, `BUNGEE`, `CAVEAT`. `text.size` 16..40 (sp, название; исполнитель — 2/3 от него). `text.weight`: `REGULAR`, `BOLD`, `BLACK`.
- `card`: окно вокруг всех блоков, кроме обложки — `NONE`, `GLASS`, `SOLID`, `OUTLINE`.
- `particles`: частицы вокруг обложки.
- `pc`: объект только для ПК (абсолютные координаты, размеры окна и т. п.). Телефон его не читает, но сохраняет и отдаёт обратно без изменений.

Правила чтения: числа вне диапазона приводятся к границе; незнакомые значения перечислений → значение по умолчанию; `v` больше 2 — открывается с предупреждением.
