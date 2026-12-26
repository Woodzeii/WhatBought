# Умный трекер бюджета

Базовый Android-проект на Kotlin, Jetpack Compose, Room, Coroutines, WorkManager и Hilt.

## Запуск

Откройте проект в Android Studio с установленным Android SDK 35 и JDK 17, затем соберите модуль `app`.
Минимальная версия Android — API 26. Проект использует Gradle Version Catalog в `gradle/libs.versions.toml`.

## Локальные данные

Room хранит транзакции, позиции чеков и категории. Стратегии `MirPayNotificationParser` и
`SberbankNotificationParser` извлекают данные уведомлений, а `NotificationParserManager`
выбирает парсер по имени пакета. `ProcessIncomingNotificationUseCase` атомарно объединяет
уведомления разных источников с одинаковой суммой в окне ±180 секунд; номера карт не
сравниваются, поскольку банковский номер и токен Mir Pay могут различаться. Повторные
уведомления того же источника создают отдельные операции. Notification listener передает
распознанные события в UseCase. Отправка в Google Sheets пока не настроена: `SheetsSyncWorker`
явно возвращает ошибку до подключения API и credentials пользователя.
