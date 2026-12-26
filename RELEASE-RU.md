# WhatBought • Google OAuth и обновления

## Один раз для проекта Google

1. В [Google Cloud](https://console.cloud.google.com/projectselector2/home/dashboard) выберите проект WhatBought или [создайте проект](https://console.cloud.google.com/projectcreate). Во всех вкладках проверяйте выбранный проект.
2. Включите [Google Drive API](https://console.cloud.google.com/apis/library/drive.googleapis.com) и [Google Sheets API](https://console.cloud.google.com/apis/library/sheets.googleapis.com).
3. В [Google Auth Platform → Branding](https://console.cloud.google.com/auth/branding) нажмите Get started, если это первая настройка. Название приложения — WhatBought. Укажите адрес поддержки и контакт разработчика.
4. В [Audience](https://console.cloud.google.com/auth/audience) выберите External для личных аккаунтов и оставьте Testing. Добавьте адрес Google-аккаунта телефона в Test users. Каждого следующего тестировщика добавляйте отдельно.
5. В [Data Access](https://console.cloud.google.com/auth/scopes) добавьте два разрешения. Создание личной копии использует `https://www.googleapis.com/auth/drive.file`. Подключение таблицы по ссылке использует `https://www.googleapis.com/auth/spreadsheets` и даёт широкий доступ к таблицам.
6. Откройте [Clients](https://console.cloud.google.com/auth/clients). Создайте OAuth client типа Android. Для release укажите следующие значения.

| Поле | Значение |
|---|---|
| Name | WhatBought Android Release |
| Package name | `com.example.smartbudget` |
| SHA-1 | `45:28:EA:97:3B:17:D0:5E:9E:0F:77:1B:47:4F:DB:11:FA:1F:9F:83` |

Приложение использует Google Identity AuthorizationClient. Секрет веб-клиента и JSON сервисного аккаунта не нужны. Сохраните Android-клиент. Не удаляйте существующих клиентов других сборок.

## Проверка на телефоне

Откройте подписанный релиз. В настройках выберите «Войти через Google и создать таблицу». Выберите тестовый аккаунт. Дождитесь сообщения о подключении и откройте созданную таблицу. Проверьте листы «Сводка», «Транзакции» и «Позиции». Категории берутся из B28:B44. При подключении автоматически отправляются ожидающие покупки.

## Подпись релиза

После каждого обновления main GitHub Actions запускает модульные тесты и собирает WhatBought-unsigned. Отдельное задание без checkout подписывает APK и сверяет SHA-256 сертификата. Для установки скачайте WhatBought-signed и распакуйте WhatBought.apk. Срок хранения обоих архивов составляет 7 дней.

Окружение apk-signing ограничено веткой main. WB_STORE_B64 содержит хранилище PKCS12 в Base64, WB_STORE_PASSWORD содержит пароль. Проверяйте изменения всех workflow перед слиянием. Сохраняйте переносимую копию ключа и отдельно пароль к ней вне GitHub.

Для резервной локальной подписи используйте WhatBought-unsigned. Для следующей версии повысьте versionCode. Скачайте и распакуйте артефакт проверенного коммита, затем из каталога проекта запустите в PowerShell

```powershell
.\sign-release.ps1 -UnsignedApk ..\app-release-unsigned.apk -OutputApk ..\WhatBought-release.apk
```

Для подписи используется соседняя с репозиторием папка Signing. В ней находятся ключ, сертификат, пароль в формате Windows DPAPI и apksigner.jar. Пароль привязан к профилю Windows. До переустановки Windows создайте переносимую зашифрованную резервную копию на отдельном накопителе. Пример для диска E

```powershell
.\backup-signing-key.ps1 -BackupPath E:\WhatBought-offline.p12
```

Задайте уникальный пароль и сохраните его отдельно. Не публикуйте ключ, пароль и резервную копию. При утрате ключа дальнейшая установка обновлений поверх текущего релиза станет невозможной.
