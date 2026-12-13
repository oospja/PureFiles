# Изменения PureFiles

## 1.0.9 · 13.12.2026

- Открывайте локальные ZIP и JAR как папки и переходите по вложенным каталогам.
- Зажмите файл или папку, затем коснитесь других элементов, чтобы добавить их к выделению.
- Нажмите «Распаковать» внизу экрана и выберите папку назначения. PureFiles сохранит структуру каталогов и не перезапишет существующие файлы.

- Browse local ZIP and JAR archives like folders, including nested directories.
- Long-press a file or folder, then tap other items to add them to the selection.
- Tap Extract at the bottom and choose a destination. PureFiles preserves the folder structure and leaves existing files untouched.

## 1.0.8 · 13.12.2026

- Поиск по умолчанию охватывает всю доступную память, даже если вы начали его внутри папки.
- Чтобы ограничить поиск, включите «Только в этой папке и подпапках». При закрытии поиска область и фильтры сбрасываются.
- В результатах для локальных файлов и папок виден путь. Совпадения можно открывать до конца поиска.

- Search now covers all accessible storage by default, even when started inside a folder.
- Turn on “Only this folder and its subfolders” to narrow the results. Closing search resets the scope and filters.
- Local results show their parent paths. Open matches while the search is still running.

## 1.0.7 · 13.12.2026

- При выборе нескольких файлов внизу доступны «Удалить», «Переместить» и «Ещё». В «Ещё» можно переименовать группу с нумерацией и сохранением расширений.
- Флажок выделяет все элементы. Меню одного выбранного файла открывается рядом с ним.
- Корзина открывается с Главной. Исправлено зависание индикатора обновления на Главной и в Избранном.

- Select multiple files to access Delete, Move and More. Choose More → Rename to number files while preserving extensions.
- Use the checkbox to select all items. A single selected file has its own menu beside it.
- Access Trash from Home. Fixed a stuck refresh indicator on Home and Favorites.

## 1.0.6 · 13.12.2026

- Главная показывает даты папок и расположение недавних файлов. В браузере появились строка сортировки, сетка с плитками и нижняя панель действий. В избранном папки и файлы разделены.
- Home shows folder dates and recent file locations. Files adds a sort control, grid tiles and an action sheet. Favorites groups folders and files separately.

- Общая панель просмотрщиков, перемотка на 10 секунд, первый кадр видео, новый список ZIP и прогресс операций.
- Shared viewer header, 10-second seeking, video preview frame, revised ZIP listing and transfer progress.

- ZIP до 5 ГиБ несжатых данных, ускоренное сжатие, оптимизация фильтрации категорий. Размер архива может увеличиться. Предпросмотр ZIP до 128 МиБ.
- Редактор TXT с сохранением копии, автоскрытие панелей, текстовый просмотр ODT, CSV, Markdown, JSON и XML.
- ZIP supports up to 5 GiB of uncompressed data. Faster compression may produce larger archives. ZIP preview remains limited to 128 MiB. Category filtering reuses extension sets.
- Edit TXT and save a copy. Viewer controls hide after inactivity. Read ODT, CSV, Markdown, JSON and XML as text.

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
