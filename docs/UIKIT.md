# COACH UI Kit

Единая дизайн-система в стилистике логотипа COACH: **тёмно-синий + золото + лазурь**.
Лёгкая — без тяжёлых UI-библиотек. Один CSS-файл для web и набор ресурсов для Android.

## Токены (одинаковые на web и Android)

| Токен | Hex | Назначение |
|---|---|---|
| bg | `#070D1C` | фон |
| bg2 | `#0C1730` | фон полей |
| card / card2 | `#0E1B38` / `#122349` | карточки (градиент) |
| line | `#1D3161` | границы |
| gold / gold2 | `#E8C15A` / `#F5D98A` | акцент, кнопки, заголовки |
| blue / cyan | `#3F8CFF` / `#39D0FF` | ссылки, чипы, прогресс |
| txt / mut | `#E8EEFC` / `#8BA0C9` | текст / вторичный |
| good / bad / warn | `#43D17C` / `#FF5D6C` / `#FFB020` | статусы |

Скругления: карточки 14, кнопки 10, чипы 7, пузырь 16. Тени мягкие.

## Web — один файл

`uikit/coach.css` — токены (`:root`) + все компоненты. Подключение:

```html
<link rel="stylesheet" href="/uikit/coach.css" />
```

Компоненты: `.card`, `.primary`, `.ghost`, `.chip`, `.reason`, `.sugg-item`, `.item`,
`.lane`, `.bubble`, `.bubble-panel`, `.trend-box`, `.delta`. Никаких зависимостей.

## Android — ресурсы без библиотек

Тема на встроенной `android:Theme.Material.NoActionBar` (без AppCompat/Material lib):

- `res/values/colors.xml` — те же токены (`coach_*`).
- `res/values/themes.xml` — `Theme.Coach`.
- `res/drawable/bg_card.xml`, `bg_button.xml`, `bg_chip.xml`, `bg_bubble.xml`, `bg_input.xml` — формы компонентов.
- Макеты `activity_main.xml`, `overlay_bubble.xml`, `overlay_panel.xml` используют только эти drawable.

Чтобы добавить экран в том же стиле: фон `@color/coach_bg`, карточка `@drawable/bg_card`,
кнопка `@drawable/bg_button` (текст `#1A1405`) или `bg_card` (текст `@color/coach_txt`),
заголовок `@color/coach_gold2`, вторичный текст `@color/coach_mut`.

## Принцип

Один источник стилей на платформу, общие токены. Новые экраны собираются из готовых
компонентов — проект не обрастает файлами и сохраняет единую стилистику.
