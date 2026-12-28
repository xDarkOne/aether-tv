<div align="center">

# Aether TV

**Лаунчер в стиле Apple tvOS Liquid Glass с голосовым поиском Siri, CEC OSD громкости и термо-HUD для проекторов Hisense Vidda и JMGO (Android TV)**

[![Release](https://img.shields.io/github/v/release/xDarkOne/aether-tv?style=flat-square&color=0A84FF&label=Release)](https://github.com/xDarkOne/aether-tv/releases/latest)
[![Platform](https://img.shields.io/badge/Android%20TV-API%2026%2B%20(arm64--v8a)-30D158?style=flat-square&logo=android&logoColor=white)](#установка)
[![Devices](https://img.shields.io/badge/Tested%20on-Vidda%20C2%20Ultra%20%7C%20JMGO%20N5S-5E5CE6?style=flat-square)](#совместимость-и-надёжность)
[![License](https://img.shields.io/badge/License-MIT-8E8E93?style=flat-square)](LICENSE)

</div>

---

## Обзор

**Aether TV** превращает китайские прошивки проекторов **Hisense Vidda (JUUI)** и **JMGO (Bonfire OS / Android 14)**, а также обычные устройства **Android TV**, в быстрый, минималистичный и живой интерфейс в духе **Apple tvOS**: с живыми 4K видео-обоями Apple Aerial и кино-сценами Cinema Scenes, типографикой Inter, полупрозрачным Liquid Glass доком, офлайн-переводчиком китайских настроек JMGO на русский, нативным переключением HDMI-входов, управлением HDMI-CEC саундбаром, переназначением кнопок пульта, собственным голосовым ассистентом с живой орбой Siri, экранной клавиатурой с диктовкой и термо-HUD (CPU, лазер, кулер).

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
      <p align="center"><b>Голосовой поиск (Siri Fluid Orb)</b><br/>Google Онлайн (Katniss) + Vosk Офлайн прямо с кнопки 🎤 пульта</p>
    </td>
    <td width="50%">
      <img src="docs/screenshots/control_center.png" alt="Пункт управления tvOS" />
      <p align="center"><b>Пункт управления tvOS</b><br/>Wi-Fi, HDMI-входы, Soundbar, таймер сна, обои и настройки</p>
    </td>
  </tr>
  <tr>
    <td width="50%">
      <img src="docs/screenshots/setup_wizard.png" alt="Мастер настройки при первом запуске" />
      <p align="center"><b>Мастер настройки при первом запуске</b><br/>Пошаговая автонастройка под вашу платформу (Vidda / JMGO / Android TV)</p>
    </td>
    <td width="50%">
      <img src="docs/screenshots/home_screen.png" alt="Главный экран и термо-HUD" />
      <p align="center"><b>Liquid Glass Dock + Термо-HUD</b><br/>Выбор угла HUD (слева / по центру / справа сверху)</p>
    </td>
  </tr>
</table>

---

## Основные возможности

- **Apple tvOS Liquid Glass + Cinema Scenes + Aerial 4K**
  - Живые 4K видео-обои Apple Aerial, **Cinema Scenes** (подборка свежих фонов и 18-секундных HD-трейлеров кино с автоматическим определением и заполнением чёрных полос `2.39:1`), «Фото дня 4K», динамический Top Shelf, шрифт **Inter**, курируемые плитки для популярных приложений, адаптивный Liquid Glass док на 6 приложений, папки, «Все приложения», плавный 60 FPS интерфейс на Jetpack Compose + Media3 ExoPlayer.
- **Нативная поддержка Hisense Vidda и JMGO (`DevicePlatform`)**
  - Автоматически определяет платформу (**Hisense Vidda**, **JMGO Bonfire OS** или стандартный **Android TV**) и подключает только нужные модули.
  - **JMGO (N5S / KD11CN, Android 14):**
    - Назначение основным лаунчером в 1 клик через штатный запрос Accessibility (без ADB и без удаления стокового лаунчера) + защита жизненного цикла после STR-сна (`JmgoStrLifecycleGuard`) и подавление стокового китайского голосового ассистента (`JmgoVoiceAssistantGuard`);
    - **Офлайн-переводчик китайских настроек JMGO (`com.jmgo.setting.x`) на русский** — живой оверлей поверх системных настроек Bonfire OS на базе встроенного словаря и шаблонов (`jmgo_settings_ru.tsv`), работает полностью без интернета;
    - **HDMI-CEC контроллер саундбара (`JmgoSoundbarCecController`)** — чтение `HDMI:D` (`<Report Audio Status> 50:7A`) через локальный ADB с поддержкой **Android 14 STLS (TLSv1.3)**, вертикальный Liquid Glass OSD громкости у правого края, автоматический `<Standby>` (`05:36`) при уходе проектора в сон и автопробуждение саундбара + `System Audio Mode` при включении;
    - Нативное переключение **HDMI 1 / HDMI 2** через OEM Binder (`IJmGOTvSettingService`), скрытие китайского системного хлама и аккуратные названия для утилит JMGO (`JMGO Settings+`, `JMGO Lens Shift`, `JMGO Temp`).
  - **Hisense Vidda (C2 Ultra / JUUI):** освобождение HDMI `MI_DISP` видео-плоскости после STR-сна и нажатия Home, интеграция с локальным ADB (`127.0.0.1:5555`), захват микрофона Bluetooth-пульта (`HsPcmShare`), переключение HDMI-входов.
- **Голосовой поиск Siri (Онлайн + Офлайн)**
  - Аппаратная fluid-орба Siri с реакцией на голос, работает прямо с кнопки **🎤** родного пульта: на **Vidda** — через собственный HID/AudioRecord-захват, на **JMGO** — аппаратный **Push-To-Talk** (`keyCode 609`: удержание кнопки на `ACTION_DOWN` → моментальный старт, отпускание на `ACTION_UP` → чистая финализация без обрыва колбэка Katniss).
  - **Google Онлайн** (`com.google.android.katniss` / Google Voice Service) + локальная нейросеть **Vosk Офлайн** без интернета (автофолбэк в режиме `Авто`, строгий выбор в режиме `Онлайн` / `Офлайн`).
  - **Умная маршрутизация и поиск внутри активного приложения:** YouTube (`TizenTube Cobalt` / `SmartTube`), `RUTUBE` / `Futuba`, `Кинопоиск`, `LAMPA`, `VK Видео`, обработка русских падежей и форм слов, определение активного приложения для поиска прямо в нём.
- **Переназначение кнопок пульта**
  - Гибкая настройка кнопок `Home`, `Меню`, `Микрофон` (короткое/долгое нажатие), `Play/Pause` и произвольного количества пользовательских кнопок пульта на запуск приложений, системные действия или оверлеи.
- **Клавиатура Aether Keyboard**
  - Минималистичная TV-клавиатура с RU/EN раскладкой, кнопкой **🎤** прямо в строке ввода и автоматической вставкой голосовой диктовки в любое приложение.
- **Системные OSD поверх всех приложений**
  - **CEC Volume OSD** в стиле Apple tvOS — мгновенно отображает реальную громкость и Mute саундбара/ресивера по HDMI-CEC / eARC (горизонтальная пилюля снизу на **Hisense Vidda** с тихой ресинхронизацией `OP 0x71` и авто-`<Standby>` при сне через `/dev/mik!cec`; вертикальный индикатор справа на **JMGO**).
  - **Термо-HUD проектора** (`CPU · ЛАЗЕР · КУЛЕР`, Hisense Vidda) в стиле Liquid Glass с цветовой индикацией и выбором позиции: **Слева сверху / По центру сверху / Справа сверху**.
- **Мастер настройки и диагностика**
  - Пошаговая настройка с живой проверкой статусов под вашу платформу (Vidda или JMGO) и встроенный экран диагностики служб.
- **Автообновление прямо с GitHub Releases**
  - Тихая проверка обновлений при запуске и каждые **4 часа** в фоне (удобно для проекторов в STR-сне). Когда выходит новая версия, рядом с часами появляется компактная стеклянная пилюля **`Обновление vX.Y.Z`**; скачивание и установка — в 1 клик (через локальный ADB на Vidda или системный установщик / `FileProvider` на JMGO и Android TV).

---

## Установка

### 1. Скачайте APK
Скачайте последний релиз **`aether-tv-x.x.x-arm64.apk`** со страницы [GitHub Releases](https://github.com/xDarkOne/aether-tv/releases/latest).

### 2. Установите на проектор

**Способ А — через ADB по Wi-Fi (рекомендуется):**
```bash
adb connect <IP_ПРОЕКТОРА>:<PORT>
adb install -r aether-tv-1.3.0-arm64.apk
```

**Способ Б — с флешки или через LocalSend:**
1. Передайте `aether-tv-1.3.0-arm64.apk` на проектор через **LocalSend** или USB-флешку.
2. Установите APK через встроенный файловый менеджер проектора.

### 3. Пройдите Мастер настройки
Запустите **Aether TV** — при первом входе автоматически откроется **Мастер настройки**, адаптированный под ваш проектор:
- **На JMGO (Bonfire OS):** в 1 клик включает `AetherAccessibilityService` через системный запрос JMGO (без ADB и без отключения стокового лаунчера), настраивает микрофон и голосовой поиск (Google Katniss / Vosk) и клавиатуру.
- **На Hisense Vidda (JUUI):** пошагово настраивает локальный ADB (`127.0.0.1:5555`), службу пульта `AetherAccessibilityService` (**не трогая** `ViddaCecFix`), клавиатуру Aether Keyboard и голосовой движок (1-клик установка *Google Voice Service* и/или русской модели *Vosk*).

> Мастер настройки всегда можно открыть повторно: **Меню (≡) → Настройки → Мастер настройки**.

<details>
<summary><b>Опционально (Hisense Vidda): разовая выдача прав через ADB с ПК</b></summary>

Если на Vidda вы не хотите включать локальный ADB внутри проектора, выполните эти команды с компьютера один раз (они **сохраняют** `ViddaCecFix`, если он установлен):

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

## Управление пультом

| Кнопка пульта | Действие по умолчанию |
|---|---|
| **Home (🏠)** | Возврат на главный экран Aether TV (перехват родного лаунчера JUUI / Bonfire OS) |
| **Микрофон (🎤)** | **Vidda:** короткое нажатие запускает поиск, повторное — завершает запись. **JMGO:** Push-To-Talk (удерживайте 🎤, пока говорите, и отпустите для поиска) |
| **Меню (≡)** на главном экране | Открыть Пункт управления tvOS (переназначается в **Кнопки пульта**) |
| **Play / Pause** и пользовательские кнопки | Назначаются в **Пункт управления → Настройки → Кнопки пульта** |
| **Громкость + / − / Mute** | Liquid Glass OSD громкости (HDMI-CEC / eARC на Vidda; системная громкость на JMGO) |
| **OK (долгое нажатие)** на иконке | Контекстное меню: перемещение, папки, закрепление в Док, скрытие приложения |

---

## Голосовые команды

Нажмите (или удерживайте на JMGO) **🎤** и скажите:

| Фраза | Результат |
|---|---|
| *«Найди на ютубе обзор Vidda C2 Ultra»* | Откроет YouTube (`TizenTube` / `SmartTube`) и сразу запустит поиск |
| *«Рутуб стендап»* / *«Найди на рутубе новости»* | Откроет `RUTUBE` / `Futuba` и введёт запрос в поиск |
| *«Кинопоиск Матрица»* / *«Включи в кинопоиске Дюна»* | Найдёт точное совпадение в `Кинопоиске` и откроет карточку фильма (если фильма нет — покажет уведомление) |
| *«Лампа Интерстеллар»* / *«Посмотри в лампе Дюна»* | Откроет `LAMPA` и передаст поисковый запрос |
| *«ВК Видео ЧБД»* | Откроет `VK Видео` на странице результатов поиска |
| *«Открой Кинопоиск»* / *«Запусти TizenTube»* | Откроет указанное приложение |
| *«Интерстеллар»* (без указания сервиса) | Выполнит поиск в активном приложении или сервисе по умолчанию (**Настройки → Голосовой поиск**) |

В разделе **Настройки → Голосовой поиск** можно выбрать режим распознавания (`Авто`, `Google Онлайн`, `Vosk Офлайн`), предпочитаемый клиент для YouTube (`TizenTube`, `SmartTube`, `YouTube`), RuTube (`Futuba`, `RUTUBE`), кино (`LAMPA`, `Кинопоиск`) и поисковик по умолчанию.

---

## Автообновление

Aether TV автоматически проверяет новые релизы в репозитории [`xDarkOne/aether-tv`](https://github.com/xDarkOne/aether-tv/releases) при запуске и каждые **4 часа** при возврате на главный экран:
- При наличии новой версии в правом верхнем углу появляется ненавязчивая пилюля **`Обновление vX.Y.Z`** (`◀` от часов + `OK` запускает скачивание и установку).
- Проверить вручную можно в **Пункт управления → Настройки → Обновление Aether TV**.
- При активном локальном ADB (Vidda) обновление ставится автоматически в фоне с перезапуском лаунчера; на JMGO и Android TV — через системный установщик (`FileProvider`).

---

## Совместимость и надёжность

- **Проверено на:**
  - **Hisense Vidda C2 Ultra** (Android TV / JUUI, `arm64-v8a`, MT9679 / Android 11+)
  - **JMGO N5S (`KD11CN`)** (Bonfire OS, `arm64-v8a`, MediaTek / Android 14)
- **Изолированный процесс `:remote`:** `AetherAccessibilityService`, CEC/термо-мониторинг и перехват пульта работают в отдельном процессе `dev.xdark.aethertv:remote`, поэтому 4K видео-обои и UI-нагрузка не влияют на отзывчивость пульта.
- **Защита от зомби-привязок Accessibility:** автоматическое обнаружение и чистый перезапуск «зависших» / `Crashed services` биндингов Android Accessibility (устраняет 500 мс лаги кнопок и дублирование нажатий D-pad).
- **Самовосстановление после перезагрузки и STR-сна:** `BOOT_COMPLETED` / `MY_PACKAGE_REPLACED` / `ACTION_TIME_TICK` + Watchdog-проверка гарантируют возврат Aether TV на экран.
- **Полная совместимость с `ViddaCecFix`:** Aether TV всегда дописывает свой сервис к `enabled_accessibility_services`, никогда не затирая `dev.vidda.cecfix/.CecFixAccessibilityService`, и читает HDMI-CEC без лишних штормов в шину.

---

## Сборка из исходников

Требования: **JDK 21** и **Android SDK** (`compileSdk 37`, `minSdk 26`). Нативная библиотека `libaethermikcec.so` уже собрана в [`app/src/main/jniLibs/arm64-v8a/`](app/src/main/jniLibs/arm64-v8a/) (исходник — [`app/src/main/cpp/aether_mikcec.c`](app/src/main/cpp/aether_mikcec.c)), поэтому NDK для сборки не обязателен.

```bash
git clone https://github.com/xDarkOne/aether-tv.git
cd aether-tv

# Укажите путь к Android SDK в local.properties (если не задан ANDROID_HOME)
echo "sdk.dir=/path/to/Android/Sdk" > local.properties

# Проверка юнит-тестов и debug-сборки
./gradlew testDebugUnitTest assembleDebug

# Сборка релизного APK (arm64-v8a, R8 minification)
./gradlew assembleRelease
```

Готовый APK появится в `app/build/outputs/apk/release/app-release.apk`.

---

## Благодарности

- **[TheMightyD](https://4pda.to/forum/index.php?showuser=3250145)** — за [CecVolumeOSD_0.13.90.apk](https://4pda.to/forum/dl/post/36668015/CecVolumeOSD_0.13.90.apk) и инженерный разбор работы HDMI-CEC громкости, логов `TVMW` и системных OSD на проекторах Hisense Vidda.
- Авторам **`ViddaCecFix`**, **`VoiceKey`** и всему сообществу владельцев проекторов Hisense Vidda и JMGO на **4PDA** — за исследования прошивок JUUI и Bonfire OS, тесты, идеи и вклад в экосистему.

---

## Лицензия

Проект распространяется под лицензией [MIT](LICENSE).
