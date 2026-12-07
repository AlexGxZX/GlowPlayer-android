# Формат .glowtheme (версия 2)

Общий файл темы для Glow на Android (с 1.12.0) и Glow для ПК. Это JSON в UTF-8.

```json
{
  "glow": "theme",
  "v": 2,
  "name": "Полночь",
  "base": "AURA",
  "light": false,
  "colors": { "bg": "#FF0B0B14", "surface": "#14FFFFFF", "text": "#FFF2F2F7",
              "muted": "#FF8E8EA0", "accent": "#FF7C5CFF", "line": "#14FFFFFF" },
  "material": { "glow": 1.0, "outline": 1.0, "depth": true },
  "geometry": { "radius": 20, "cover": 28, "font": "SERIF", "density": "NORMAL", "rows": "COVER" },
  "motion": { "transitions": "SMOOTH", "album": "DEPTH", "beat": 1.0, "animations": true },
  "player": { "glow": "player-preset", "v": 1, "name": "Пластинка", "...": "формат .glowplayer" }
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
- `font`: `SYSTEM`, `SERIF`, `MONO`, `CONDENSED`.
- `density`: `COMPACT`, `NORMAL`, `LARGE`. `rows`: `COVER`, `NUMBER`, `PLAIN`, `TILE`.
- `transitions`: `SMOOTH`, `FAST`, `OFF`. `album`: `OFF`, `FADE`, `SLIDE`, `DEPTH`.

Код темы для обмена: `GLOW1:` + base64 (URL-safe, без переносов) от этого же JSON.
