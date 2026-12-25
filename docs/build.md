# Сборка и выпуск APK

Для macOS или Linux нужны JDK 21, Android SDK Platform 35, Build Tools 35.0.0, Bash, curl, shasum, zip, unzip и OpenSSL. Укажите каталог SDK в `ANDROID_HOME`, а путь к JDK 21 в `JAVA_HOME`. При первом запуске скрипты получают JAR из Maven Central и сверяют SHA-256.

```bash
./check.sh
./build.sh
```

Результат — `2SUB-Cinema.apk`. Если локального ключа выпуска нет, сборка создаст пару `build/development.p12` и `build/development.pass`. Такой APK подходит для отдельного эмулятора. Для обновления установленного релиза используйте APK из [Releases](https://github.com/mainpart/2sub-movie-tv/releases).

## Проверки

- `./check.sh` проверяет WebVTT, режимы субтитров, навигацию, фильтры и разбор карточек на тестовых данных.
- `./check.sh --live` дополнительно обращается к публичному каталогу 2SUB. Результат зависит от доступности сайта и наличия тестовых фильмов.
- `./build.sh --unsigned` создаёт `build/unsigned.apk` и проверяет точку входа Android TV и баннер приложения.

## Воспроизводимая сборка

Начиная с 1.3.1, GitHub Actions дважды собирает APK с разными правами на создаваемые файлы и сверяет SHA-256 перед подписанием. JDK 21 нужен для совпадения байт-кода. Сборка фиксирует порядок файлов, их права и время внутри ZIP. Параметр `--alignment-preserved true` сохраняет выравнивание после `zipalign`, чтобы F-Droid мог проверить подпись релиза на своей сборке.

## Релиз

1. В `AndroidManifest.xml` увеличьте `versionCode` и задайте `versionName`. Сохраните идентификатор `local.twosub.cinema`.
2. Отправьте изменения в `main` и дождитесь успешной сборки.
3. Создайте на проверенном коммите тег `v<versionName>` и отправьте его в GitHub. Для версии 1.3 тег имеет вид `v1.3`.

[GitHub Actions](../.github/workflows/release.yml) проверяет совпадение версии с тегом, подписывает APK и сверяет отпечаток сертификата. В релиз попадают APK и его контрольная сумма SHA-256. Для подписи используются секреты репозитория `ANDROID_KEYSTORE_BASE64` и `ANDROID_KEYSTORE_PASSWORD`. Храните резервную копию ключа отдельно.

## Устройство приложения

Интерфейс использует Android Canvas, плеер — MediaPlayer и HLS. Клиент получает каталог, поиск и данные плеера через запросы сайта. Изменения разметки 2SUB могут потребовать обновления `src/Api.java`.

| Компонент | Назначение | Лицензия |
| --- | --- | --- |
| jsoup 1.18.3 | Разбор HTML | [MIT](https://jsoup.org/license) |
| ZXing Core 3.5.3 | QR-код входа | [Apache 2.0 и уведомления](../licenses/ZXing.txt) |
| JSON-java 20240303 | Тесты на JVM | [Public Domain](https://github.com/stleary/JSON-java/blob/20240303/LICENSE) |
