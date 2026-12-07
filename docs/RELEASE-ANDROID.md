# Выпуск Glow для Android через GitHub

Репозиторий: `AlexGxZX/GlowPlayer-android`. Тег `vX.Y.Z` → GitHub Actions собирает release-APK, подписывает его ключом из секретов
и создаёт релиз с файлом `Glow-X.Y.Z.apk`. Текст релиза — раздел `## Новое в vX.Y.Z` из README.md.
Приложение («Журнал и обновления») читает список релизов и показывает «что нового» во всех пропущенных версиях.

## Один раз: ключ подписи

1. Создай ключ (PowerShell). Храни файл ВНЕ папки проекта и сделай копию (без него обновления не поставятся поверх):
   ```
   & "C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe" -genkeypair -v -keystore C:\Users\User\glow-release.jks -alias glow -keyalg RSA -keysize 4096 -validity 10000
   ```
2. Скопируй ключ в буфер в base64:
   ```
   [Convert]::ToBase64String([IO.File]::ReadAllBytes("C:\Users\User\glow-release.jks")) | Set-Clipboard
   ```
3. GitHub → репозиторий → Settings → Secrets and variables → Actions → New repository secret:
   - `GLOW_KEYSTORE_BASE64` — вставить из буфера;
   - `GLOW_KEYSTORE_PASSWORD` — пароль хранилища;
   - `GLOW_KEY_ALIAS` — `glow`;
   - `GLOW_KEY_PASSWORD` — пароль ключа (тот же, если не задавал отдельный).

Сборка в Android Studio без этих переменных по-прежнему подписывается debug-ключом.

## Один раз: перейти на новый ключ на телефоне

Glow на телефоне подписан debug-ключом, а выпуски с GitHub — новым. Android не ставит их поверх друг друга.
1. Glow → Настройки → Синхронизация → «Резервная копия» → сохранить.
2. Удалить Glow, поставить APK с GitHub, восстановить резервную копию.
Дальше обновления ставятся поверх как обычно.

## Один раз: репозиторий

```
cd C:\Users\User\Desktop\GlowPlayer
git init
git config user.name "AlexGxZX"
git config user.email "134483821+AlexGxZX@users.noreply.github.com"
git add -A
git commit -m "Glow 1.12.0"
git branch -M main
git remote add origin https://github.com/AlexGxZX/GlowPlayer-android.git
git push -u origin main
```
Если в репозитории на GitHub уже есть README или лицензия: перед push выполни `git pull origin main --allow-unrelated-histories`.

## Каждый выпуск

1. `app/build.gradle.kts`: `versionCode` +1, `versionName = "X.Y.Z"`.
2. README.md: раздел `## Новое в vX.Y.Z` (без него сборка остановится).
3. ```
   git add -A
   git commit -m "Glow X.Y.Z"
   git push
   git tag vX.Y.Z
   git push origin vX.Y.Z
   ```
4. Через ~10 минут релиз с APK появится на GitHub (вкладка Actions — ход сборки).

Ошибка «Тег не совпадает с versionName» — поправь версию, затем `git tag -d vX.Y.Z`, `git push origin :refs/tags/vX.Y.Z` и поставь тег заново.
