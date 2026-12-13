# Умный трекер бюджета

Базовый Android-проект на Kotlin, Jetpack Compose, Room, Coroutines, WorkManager и Hilt.

## Запуск

Откройте проект в Android Studio с установленным Android SDK 35 и JDK 17, затем соберите модуль `app`.
Минимальная версия Android — API 26. Проект использует Gradle Version Catalog в `gradle/libs.versions.toml`.

## Локальные данные

Room хранит транзакции, позиции чеков и категории. `ProcessIncomingNotificationUseCase`
атомарно объединяет уведомления разных источников с одинаковой суммой в окне ±180 секунд,
учитывая источник и последние цифры карты. Уведомления одного источника создают отдельные
операции. Служба перехвата уведомлений и отправка в Google Sheets пока не подключены;
`SheetsSyncWorker` явно возвращает ошибку, пока не настроен Google Sheets API.
Для интеграции нужны обработчики банковских форматов и credentials пользователя.
