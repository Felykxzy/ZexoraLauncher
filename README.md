# Zexora Launcher — 3.0.0 RC 2

Независимый Minecraft Java Edition лаунчер на основе [Prism Launcher](https://github.com/PrismLauncher/PrismLauncher). Не связан с разработчиками Prism Launcher, Mojang или Microsoft.

[Скачать](https://github.com/Felykxzy/ZexoraLauncher/releases) · [Сборки и тесты](https://github.com/Felykxzy/ZexoraLauncher/actions) · [Сообщить об ошибке](https://github.com/Felykxzy/ZexoraLauncher/issues)

## Возможности

- Vanilla, Fabric, Forge, NeoForge, Quilt; независимые сборки, обычный импорт модпаков, управление модами и Java через Prism.
- Интерфейс Zexora, EN/RU/UK, тёмная и светлая темы.
- Резервные копии и восстановление в отдельную сборку без перезаписи оригинала. Перед копированием закройте игру и другие процессы лаунчера; большие копии пока выполняются синхронно.
- Импорт Zexora 2.x через меню помощи (нужен Python 3); импорт Prism ZIP сохранён. Старый лаунчер и игра должны быть закрыты. Проверьте моды и настройки после импорта.
- Zexora Doctor: локальная диагностика логов по правилам без отправки данных.
- Проверка обновлений через GitHub Releases; установка обновлений вручную.
- Horizon и ИИ-сборщик исключены из RC 2 и сохранены в ветке experimental/horizon-ai.

## Установка и ограничения RC 2

Windows x64: Setup.exe или ZIP. Linux x64: AppImage или tar.gz. Контрольные суммы SHA256 приложены; пакеты не подписаны. macOS отложена. Это предварительная версия, не гарантия полной совместимости. Перед тестированием сохраните резервную копию миров.

Microsoft: CI требует непустой публичный Client ID в формате UUID из переменной репозитория ZEXORA_MSA_CLIENT_ID и проверяет, что он попал в сгенерированную конфигурацию. Это не проверяет одобрение приложения или реальный OAuth-вход. Локально ID можно задать в Settings > APIs и перезапустить лаунчер. Без ID вход недоступен; реальный вход не подтверждён. Автономные профили сохраняют проверку владения игрой. CurseForge требует одобренную конфигурацию.

## Проверки

Публикация RC 2 запускается только после успешного CI точного коммита develop: Windows/Linux компиляция, unit-тесты, миграция, Linux EN/RU/UK UI, реальные метаданные и официальный демо-запуск пяти конфигураций, проверка импорта одного Modrinth файла и резервных копий, сборка пакетов и Windows install/reinstall с сохранением тестовых данных. Демо-тесты не подтверждают лицензированный вход, игру с произвольными модами или все сценарии обновления/удаления. Нет подписанных автообновлений. Исчерпывающий аудит безопасности не проводился.

## License and credits

GPL-3.0-only; see [LICENSE](LICENSE). Original copyright notices, source history and third-party licenses are retained. This fork is derived from Prism Launcher, MultiMC and PolyMC; see [UPSTREAM_README.md](UPSTREAM_README.md). Upstream public metadata and translation endpoints are retained subject to their availability and terms. No upstream private API credentials are bundled.
