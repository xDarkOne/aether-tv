<div align="center">

# Aether TV

**Лаунчер в стиле Apple tvOS Liquid Glass с голосовым поиском Siri, CEC OSD громкости и термо-HUD для проекторов Hisense Vidda**

[![Release](https://img.shields.io/github/v/release/xDarkOne/aether-tv?style=flat-square&color=0A84FF&label=Release)](https://github.com/xDarkOne/aether-tv/releases/latest)
[![Platform](https://img.shields.io/badge/Android%20TV-API%2026%2B%20(arm64--v8a)-30D158?style=flat-square&logo=android&logoColor=white)](#установка)
[![Device](https://img.shields.io/badge/Tested%20on-Hisense%20Vidda%20C2%20Ultra-5E5CE6?style=flat-square)](#совместимость-и-надёжность)
[![License](https://img.shields.io/badge/License-MIT-8E8E93?style=flat-square)](LICENSE)

</div>

---

## Обзор

**Aether TV** превращает китайскую прошивку проекторов Hisense Vidda (JUUI) в быстрый, минималистичный и живой интерфейс в духе **Apple tvOS**: с 4K видео-обоями Apple Aerial, полупрозрачным Liquid Glass доком, собственным голосовым ассистентом с живой орбой Siri, экранной клавиатурой с диктовкой, системным OSD громкости по HDMI-CEC и аккуратным термо-HUD (CPU, лазер, кулер).

<p align="center">
  <a href="https://youtu.be/kVCPVRdLNVY">
    <img src="docs/screenshots/promo_preview.webp" alt="Анимированное превью Aether TV — нажмите для просмотра 1080p 60 FPS со звуком на YouTube" width="100%" />
  </a>
  <br/>
  <sub>
    ▶ <a href="https://youtu.be/kVCPVRdLNVY">Смотреть полную версию со звуком на YouTube (1080p 60 FPS)</a>
    &nbsp;·&nbsp;
    <a href="https://github.com/xDarkOne/aether-tv/releases/download/v1.0.0/aether-tv-1.0.0-promo.mp4">Скачать оригинал MP4</a>
  </sub>
</p>

---

## Скриншоты

<table>
  <tr>
    <td width="50%">
      <img src="docs/screenshots/siri_voice.png" alt="Голосовой поиск Siri" />
      <p align="center"><b>Голосовой поиск (Siri Fluid Orb)</b><br/>Google Онлайн + Vosk Офлайн прямо с кнопки 🎤 пульта</p>
    </td>
    <td width="50%">
      <img src="docs/screenshots/control_center.png" alt="Пункт управления tvOS" />
      <p align="center"><b>Пункт управления tvOS</b><br/>Wi-Fi, HDMI Soundbar, таймер сна, обои и настройки</p>
    </td>
  </tr>
  <tr>
    <td width="50%">
      <img src="docs/screenshots/setup_wizard.png" alt="Мастер настройки при первом запуске" />
      <p align="center"><b>Мастер настройки при первом запуске</b><br/>Пошаговая автонастройка ADB, пульта, клавиатуры и голоса</p>
    </td>
    <td width="50%">
      <img src="docs/screenshots/home_screen.png" alt="Главный экран и термо-HUD" />
      <p align="center"><b>Liquid Glass Dock + Термо-HUD</b><br/>Выбор угла HUD (слева / по центру / справа сверху)</p>
    </td>
  </tr>
</table>

---

## Основные возможности

- **Apple tvOS Liquid Glass + Aerial 4K**
  - Живые 4K видео-обои Apple Aerial (или собственные обои / чистые градиенты), адаптивный Liquid Glass док на 6 приложений, «Мои приложения», перестановка и скрытие карточек, плавный 60 FPS интерфейс на Jetpack Compose + ExoPlayer.
- **Голосовой поиск Siri (Онлайн + Офлайн)**
  - Аппаратная fluid-орба Siri с реакцией на голос, работает прямо с кнопки **🎤** родного Bluetooth-пульта Vidda (через собственный HID/AudioRecord-захват).
  - **Google Онлайн** (максимальная точность распознавания) + автоматический фолбэк на локальную нейросеть **Vosk Офлайн** без интернета.
  - **Умная маршрутизация по приложениям**: YouTube (`TizenTube Cobalt` / `SmartTube`), `RUTUBE` / `Futuba`, `Кинопоиск`, `LAMPA`, `VK Видео` — открывает и сразу запускает поиск нужного фильма или ролика. Если фильма нет в Кинопоиске, честно сообщает об этом вместо открытия случайного фильма.
  - **Повторное нажатие 🎤** во время диктовки мгновенно завершает запись и сразу отправляет запрос (не нужно ждать паузу).
- **Клавиатура Aether Keyboard**
  - Минималистичная TV-клавиатура с RU/EN раскладкой, быстрой кнопкой **🎤** прямо в строке ввода и автоматической вставкой голосовой диктовки в любое приложение.
- **Системные OSD поверх всех приложений**
  - **CEC Volume OSD** в стиле Apple tvOS — мгновенно отображает громкость саундбара/ресивера по HDMI-CEC / eARC без задержек.
  - **Термо-HUD проектора** (`CPU · ЛАЗЕР · КУЛЕР`) в полупрозрачном Liquid Glass стиле с цветовой индикацией и выбором позиции: **Слева сверху / По центру сверху / Справа сверху**.
- **Мастер настройки при первом запуске**
  - Проводит через 5 понятных шагов с живой проверкой статусов: Локальный ADB, перехват пульта Vidda (`AetherAccessibilityService`), клавиатура Aether Keyboard и голосовой движок (1-клик установка Google Voice Service и офлайн-модели Vosk).
- **Автообновление прямо с GitHub Releases**
  - Проверяет свежие версии в фоне, скачивает APK с прогресс-баром и устанавливает обновление в один клик (через локальный ADB с автоперезапуском или через системный установщик).

---

## Установка

### 1. Скачайте APK
Скачайте последний релиз **`aether-tv-x.x.x-arm64.apk`** со страницы [GitHub Releases](https://github.com/xDarkOne/aether-tv/releases/latest).

### 2. Установите на проектор

**Способ А — через ADB по Wi-Fi (рекомендуется):**
```bash
adb connect <IP_ПРОЕКТОРА>:5555
adb install -r aether-tv-1.0.0-arm64.apk
```

**Способ Б — с флешки или через LocalSend:**
1. Передайте `aether-tv-1.0.0-arm64.apk` на проектор через **LocalSend** или USB-флешку.
2. Установите APK через встроенный файловый менеджер проектора.

### 3. Пройдите Мастер настройки
Запустите **Aether TV** — при первом входе автоматически откроется **Мастер настройки Vidda**, который пошагово настроит:
1. **Локальный ADB (`127.0.0.1:5555`)** — позволяет лаунчеру сам включать службы, назначать себя домашним экраном и ставить обновления без ПК.
2. **Службу пульта Vidda** — включает `AetherAccessibilityService`, **не трогая** сторонние службы вроде `ViddaCecFix`.
3. **Клавиатуру Aether** — включает и активирует клавиатуру с голосовым вводом.
4. **Голосовой поиск** — в 1 клик скачивает и устанавливает *Google Voice Service* (онлайн) и/или русскую модель *Vosk* (офлайн).

> Мастер настройки всегда можно открыть повторно: **Меню (⚙️) → Настройки → Мастер настройки Vidda**.

<details>
<summary><b>Опционально: разовая выдача прав через ADB с ПК (если на проекторе отключён локальный ADB)</b></summary>

Если вы не хотите включать ADB по сети внутри проектора, выполните эти команды с компьютера один раз (они **сохраняют** `ViddaCecFix`, если он установлен):

```bash
# 1. Включить AetherAccessibilityService, сохранив существующие службы (в т.ч. ViddaCecFix)
CUR=$(adb shell settings get secure enabled_accessibility_services | tr -d '\r')
SVC="dev.xdark.aethertv/dev.xdark.aethertv.vidda.AetherAccessibilityService"
case "$CUR" in
  *"$SVC"*) ;;
  ""|null) adb shell settings put secure enabled_accessibility_services "$SVC" ;;
  *) adb shell settings put secure enabled_accessibility_services "$CUR:$SVC" ;;
esac
adb shell settings put secure accessibility_enabled 1

# 2. Включить клавиатуру Aether Keyboard
adb shell ime enable dev.xdark.aethertv/.ime.AetherKeyboardService
adb shell ime set dev.xdark.aethertv/.ime.AetherKeyboardService

# 3. Разрешить показ OSD поверх всех окон и запись с микрофона
adb shell appops set dev.xdark.aethertv SYSTEM_ALERT_WINDOW allow
adb shell pm grant dev.xdark.aethertv android.permission.RECORD_AUDIO
```

</details>

---

## Управление пультом Vidda

| Кнопка пульта | Действие |
|---|---|
| **Home (🏠)** | Возврат на главный экран Aether TV (перехват родного JUUI Home) |
| **Микрофон (🎤) — короткое нажатие** | Запуск голосового поиска Siri. Повторное нажатие во время речи — мгновенно закончить запись и выполнить поиск |
| **Меню (≡)** на главном экране | Открыть Пункт управления tvOS |
| **Громкость + / − / Mute** | Мгновенный Liquid Glass OSD громкости (HDMI-CEC / системный звук) |
| **OK (долгое нажатие)** на иконке | Режим редактирования: перемещение, закрепление в Док, скрытие приложения |

---

## Голосовые команды

Просто нажмите **🎤** и скажите:

| Фраза | Результат |
|---|---|
| *«Найди на ютубе обзор Vidda C2 Ultra»* | Откроет YouTube (`TizenTube` / `SmartTube`) и сразу запустит поиск |
| *«Рутуб стендап»* / *«Найди на рутубе новости»* | Откроет `RUTUBE` / `Futuba` и введёт запрос в поиск |
| *«Кинопоиск Матрица»* / *«Включи в кинопоиске Дюна»* | Найдёт точное совпадение в `Кинопоиске` и откроет карточку фильма (если фильма нет — покажет уведомление) |
| *«Лампа Интерстеллар»* / *«Посмотри в лампе Дюна»* | Откроет `LAMPA` и передаст поисковый запрос |
| *«ВК Видео ЧБД»* | Откроет `VK Видео` на странице результатов поиска |
| *«Открой Кинопоиск»* / *«Запусти TizenTube»* | Откроет указанное приложение |
| *«Интерстеллар»* (без указания сервиса) | Выполнит поиск в сервисе по умолчанию (настраивается в **Настройки → Голосовой поиск**) |

В разделе **Настройки → Голосовой поиск** можно выбрать предпочитаемый клиент для YouTube (`TizenTube`, `SmartTube`, `YouTube`), RuTube (`Futuba`, `RUTUBE`), кино (`LAMPA`, `Кинопоиск`) и поисковик по умолчанию.

---

## Автообновление

Aether TV автоматически проверяет новые релизы в репозитории [`xDarkOne/aether-tv`](https://github.com/xDarkOne/aether-tv/releases) при запуске:
- Проверить вручную или установить обновление можно в **Пункт управления → Настройки → Обновление Aether TV**.
- При активном локальном ADB обновление устанавливается автоматически в фоне с перезапуском лаунчера; без ADB — открывается стандартный системный установщик Android.

---

## Совместимость и надёжность

- **Проверено на:** Hisense Vidda C2 Ultra (Android TV / JUUI, `arm64-v8a`, MT9679 / Android 11+).
- **Изолированный процесс `:remote`:** `AetherAccessibilityService`, CEC/термо-мониторинг и перехват пульта работают в отдельном процессе `dev.xdark.aethertv:remote`, поэтому тяжёлые видео-обои или UI-нагрузка не влияют на отзывчивость пульта.
- **4-уровневое самовосстановление:** `BOOT_COMPLETED` / `MY_PACKAGE_REPLACED` / `ACTION_TIME_TICK` + Watchdog-проверка гарантируют возврат Aether TV после перезагрузки или глубокого сна.
- **Полная совместимость с `ViddaCecFix`:** Aether TV всегда дописывает свой сервис к `enabled_accessibility_services`, никогда не затирая `dev.vidda.cecfix/.CecFixAccessibilityService`, и читает HDMI-CEC напрямую без лишних штормов в шину.

---

## Сборка из исходников

Требования: **JDK 21** и **Android SDK** (`compileSdk 37`, `minSdk 26`). Нативная библиотека `libaethermikcec.so` уже собрана в [`app/src/main/jniLibs/arm64-v8a/`](app/src/main/jniLibs/arm64-v8a/) (исходник — [`app/src/main/cpp/aether_mikcec.c`](app/src/main/cpp/aether_mikcec.c)), поэтому NDK для сборки не обязателен.

```bash
git clone https://github.com/xDarkOne/aether-tv.git
cd aether-tv

# Укажите путь к Android SDK в local.properties (если не задан ANDROID_HOME)
echo "sdk.dir=/path/to/Android/Sdk" > local.properties

# Сборка релизного APK (arm64-v8a, R8 minification)
./gradlew assembleRelease
```

Готовый APK появится в `app/build/outputs/apk/release/app-release.apk`.

---

## Благодарности

- **[TheMightyD](https://4pda.to/forum/index.php?showuser=3250145)** — за [CecVolumeOSD_0.13.90.apk](https://4pda.to/forum/dl/post/36668015/CecVolumeOSD_0.13.90.apk) и инженерный разбор работы HDMI-CEC громкости и системных OSD на проекторах Hisense Vidda.
- Авторам **`ViddaCecFix`**, **`VoiceKey`** и всему сообществу владельцев проекторов Hisense Vidda на **4PDA** — за исследования прошивки JUUI, тесты, идеи и вклад в экосистему.

---

## Лицензия

Проект распространяется под лицензией [MIT](LICENSE).
