# Изменения PureFiles

## 1.0.5 · 13.12.2026

- Открытие MP3 и MP4 из других приложений, распознавание дополнительных MIME-типов, текстовый просмотр DOCX.
- Open MP3 and MP4 from other apps, recognize additional MIME types and read the main text of DOCX documents.

## 1.0.4 · локальная сборка

- Настройки разделены на группы «Приложение», «Доступ к памяти» и «Перенос настроек». Текущая тема и режим доступа видны прямо в списке.
- Settings now groups app preferences, storage access and settings transfer. The list shows the current theme and access mode.

## 1.0.3 · локальная сборка

- Перенос настроек через системный выбор файла. В Настройках при обнаружении съёмного тома можно выбрать папку для чтения.
- Portable settings and a read-only system folder picker for detected removable storage.

## 1.0.2 · локальная сборка

- Встроенное воспроизведение аудио и видео, распаковка GZIP и JAR, размер папки и поиск дубликатов по SHA-256.
- Audio and video playback, GZIP and JAR extraction, folder sizes and SHA-256 duplicate detection.

## 1.0.1 · 13.12.2026

- Акцентные цвета расположены по оттенкам в сетке с равными колонками. При крупном шрифте число колонок уменьшается.
- Accent colors are ordered by hue in equal-width columns. The grid adapts to larger text.

## 1.0.0 · 13.12.2026

**English** · First signed release. Local file management, search, trash, ZIP archives, previews, AMOLED themes and Android file picker integration. Includes startup and navigation profiles. See [installation and upgrade notes](README.en.md#install-and-update).

**Русский** · Первый подписанный выпуск.

- Проверено обновление с 1.0.0-rc1 на Redmi с сохранением настроек и доступа к файлам.
- Включены R8, удаление неиспользуемых ресурсов и профили запуска и навигации для performance и release.
- Возврат из папки учитывает точку входа с главной. При переключении папок рисуется один список.
- Поиск в текущей локальной папке сначала проверяет имена. Для совпадений загружаются актуальные метаданные.
- Изменение порядка сортировки загруженного локального списка не требует повторного обхода папки.
- Сортировка по имени готовит ключи один раз. Экспериментальная реализация Rust осталась в тестах.

## 0.1.0 · тестовые сборки этапов 0–7

- Локальные папки, чтение SAF, категории, избранное, поиск и настройка интерфейса.
- Копирование, перемещение, корзина, ZIP, просмотр текста и изображений, системный выбор и импорт файлов.
- Предупреждение о прерванном переносе и экспериментальное чтение Загрузок через DocumentsProvider в debug.
