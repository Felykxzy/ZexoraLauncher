// SPDX-License-Identifier: GPL-3.0-only
#pragma once
#include "ZexoraStrings.h"
#include <QDir>
#include <QFileInfo>
#include <QFileDialog>
#include <QInputDialog>
#include <QLineEdit>
#include <QMessageBox>
#include <QProcess>
#include <QProcessEnvironment>
#include <QTemporaryDir>
#include <QStringList>

inline bool zexoraHorizonOverlap(const QString& a, const QString& b)
{
    auto normalize = [](const QString& path) {
        QFileInfo ancestor(QFileInfo(path).absoluteFilePath());
        QStringList missing;
        QString resolved = ancestor.canonicalFilePath();
        // A future directory can still have an existing parent reached through a symlink.
        while (resolved.isEmpty()) {
            const QString parent = ancestor.absolutePath();
            if (parent == ancestor.absoluteFilePath()) {
                resolved = parent;
                break;
            }
            missing.prepend(ancestor.fileName());
            ancestor.setFile(parent);
            resolved = ancestor.canonicalFilePath();
        }
        for (const auto& component : missing)
            resolved = QDir(resolved).filePath(component);
        resolved = QDir::cleanPath(QDir::fromNativeSeparators(resolved));
        if (resolved.endsWith('/') && resolved.size() > 1)
            resolved.chop(1);
#if defined(Q_OS_WIN) || defined(Q_OS_MACOS)
        resolved = resolved.toCaseFolded();
#endif
        return resolved;
    };
    const auto left = normalize(a);
    const auto right = normalize(b);
    return left == right || left.startsWith(right + '/') || right.startsWith(left + '/')
           || left == QStringLiteral("/") || right == QStringLiteral("/");
}

inline QProcessEnvironment zexoraHorizonEnvironment(const QString& root)
{
    auto env = QProcessEnvironment::systemEnvironment();
    if (!root.isEmpty()) {
        const QDir dir(root);
        env.insert(QStringLiteral("HORIZON_LAUNCHER_HOME"), dir.filePath("launcher"));
        env.insert(QStringLiteral("HORIZON_HOME"), dir.filePath("game"));
        env.insert(QStringLiteral("HORIZON_LAUNCHER_LOCATION_FILE"), dir.filePath("location.json"));
    }
    // Do not forward configured Zexora AI credentials or common API secrets.
    for (const auto& key : {QStringLiteral("OPENROUTER_API_KEY"), QStringLiteral("OPENAI_API_KEY"),
                           QStringLiteral("ZEXORA_SHARED_AI_URL"), QStringLiteral("ZEXORA_GATEWAY_SECRET")})
        env.remove(key);
    return env;
}

inline bool zexoraHorizonPrepareRoot(const QString& root, const QString& javaInstances, QString& error)
{
    if (root.isEmpty() || javaInstances.isEmpty() || zexoraHorizonOverlap(root, javaInstances)) {
        error = QStringLiteral("Horizon and Java instance directories overlap");
        return false;
    }
    const QDir dir(root);
    for (const auto& path : {root, dir.filePath("launcher"), dir.filePath("game"), dir.filePath("location.json")}) {
        const QFileInfo info(path);
        if (info.isSymLink() || info.isJunction()) {
            error = QStringLiteral("Horizon path contains a symbolic link or junction");
            return false;
        }
    }
    if (!QDir().mkpath(dir.filePath("launcher")) || !QDir().mkpath(dir.filePath("game"))) {
        error = QStringLiteral("Could not create isolated Horizon directories");
        return false;
    }
    return true;
}

inline QString zexoraHorizonPickLauncher(QWidget* parent)
{
    const auto title = QStringLiteral("Horizon (Experimental)");
    return QFileDialog::getOpenFileName(parent, title, QString(),
#ifdef Q_OS_WIN
        QStringLiteral("Horizon launcher (horizon-launcher.exe)")
#else
        QStringLiteral("Horizon launcher (horizon-launcher horizon-launcher*.AppImage)")
#endif
    );
}

inline bool zexoraHorizonValidateLauncher(QWidget* parent, const QString& binary, const QStringList& javaDirs)
{
    const auto title = QStringLiteral("Horizon (Experimental)");
    const QFileInfo executable(binary);
    const auto name = executable.fileName().toLower();
    if (!executable.isFile() || !executable.isExecutable() || executable.isSymLink()
        || (name != "horizon-launcher.exe" && name != "horizon-launcher"
            && !(name.startsWith("horizon-launcher-") && name.endsWith(".appimage")))
        || executable.isJunction()) {
        QMessageBox::warning(parent, title, zexoraText("Select a trusted Horizon launcher outside the Java instances folder.",
            "Выберите доверенный лаунчер Horizon вне папки Java-сборок.", "Виберіть довірений лаунчер Horizon поза папкою Java-збірок."));
        return false;
    }

    for (const auto& java : javaDirs) {
        if (zexoraHorizonOverlap(executable.absoluteFilePath(), java)) {
            QMessageBox::warning(parent, title, zexoraText("Choose a launcher outside the Java instances folder.",
                "Выберите лаунчер вне папки Java-сборок.", "Виберіть лаунчер поза текою збірок Java."));
            return false;
        }
    }
    return true;
}

inline QString zexoraHorizonAskInstance(QWidget* parent, const QString& previous)
{
    const auto title = QStringLiteral("Horizon (Experimental)");
    bool ok = false;
    const auto instance = QInputDialog::getText(parent, title,
            zexoraText("Exact name or ID of your Rust instance in Horizon Launcher",
                       "Точное имя или ID Rust-сборки в Horizon Launcher",
                       "Точна назва або ID Rust-збірки в Horizon Launcher"),
            QLineEdit::Normal, previous.isEmpty() ? QStringLiteral("Horizon") : previous, &ok).trimmed();
    return ok ? instance : QString();
}

inline QStringList zexoraHorizonPlayArguments(const QString& instance)
{
    return {QStringLiteral("play"), QStringLiteral("--instance=") + instance};
}

inline bool zexoraHorizonLaunch(QWidget* parent, const QFileInfo& executable, const QStringList& arguments, const QString& root)
{
    const auto title = QStringLiteral("Horizon (Experimental)");
    QProcess process;
    process.setProgram(executable.absoluteFilePath());
    process.setArguments(arguments);
    process.setProcessEnvironment(zexoraHorizonEnvironment(root));
    process.setWorkingDirectory(root.isEmpty() ? executable.absolutePath() : QDir(root).absolutePath());
    // Never expose game/account logs in Zexora's ordinary Java log stream.
    process.setStandardOutputFile(QProcess::nullDevice());
    process.setStandardErrorFile(QProcess::nullDevice());
    if (!process.startDetached()) {
        QMessageBox::warning(parent, title, zexoraText("Horizon could not start. Java instances are unchanged.",
            "Не удалось запустить Horizon. Java-сборки не изменены.", "Не вдалося запустити Horizon. Java-збірки не змінено."));
        return false;
    }
    return true;
}

inline void zexoraHorizonOpen(QWidget* parent, const QStringList& javaDirs)
{
    const auto title = QStringLiteral("Horizon (Experimental)");
    const auto choice = QMessageBox::question(parent, title,
        zexoraText("Horizon is a separate, unofficial Rust game. Select a trusted installed Horizon launcher. It uses its own account and directories; do not import or select a Zexora Java world inside Horizon. No downloads are performed by Zexora. Continue?",
                   "Horizon — отдельная неофициальная игра на Rust. Выберите доверенный установленный лаунчер Horizon. У него свои аккаунты и папки; не импортируйте и не выбирайте миры Java-сборок Zexora внутри Horizon. Zexora ничего не скачивает. Продолжить?",
                   "Horizon — окрема неофіційна гра на Rust. Виберіть довірений встановлений лаунчер Horizon. Він має власні акаунти й папки; не імпортуйте та не вибирайте світи Java-збірок Zexora у Horizon. Zexora нічого не завантажує. Продовжити?"));
    if (choice != QMessageBox::Yes)
        return;

    const auto binary = zexoraHorizonPickLauncher(parent);
    if (binary.isEmpty() || !zexoraHorizonValidateLauncher(parent, binary, javaDirs))
        return;
    const QFileInfo executable(binary);

    const auto root = QDir::current().absoluteFilePath("horizon-experimental");
    QString error;
    if (javaDirs.isEmpty()) return;
    for (const auto& java : javaDirs) {
        if (zexoraHorizonOverlap(root, java)) {
            QMessageBox::warning(parent, title, zexoraText("Horizon overlaps a Java instance directory.", "Папки Horizon пересекаются с Java-сборками.", "Теки Horizon перетинаються зі збірками Java."));
            return;
        }
    }
    bool ok = false;
    const auto configure = zexoraText("Open Horizon setup / sign in", "Открыть настройки / вход Horizon", "Відкрити налаштування / вхід Horizon");
    const auto play = zexoraText("Play an installed Horizon instance", "Запустить установленную сборку Horizon", "Запустити встановлену збірку Horizon");
    const auto mode = QInputDialog::getItem(parent, title, zexoraText("Choose action", "Выберите действие", "Виберіть дію"),
        {configure, play}, 0, false, &ok);
    if (!ok)
        return;

    QStringList arguments;
    const bool installed = mode == play;
    if (installed) {
        const auto instance = zexoraHorizonAskInstance(parent, {});
        if (instance.isEmpty())
            return;
        arguments = zexoraHorizonPlayArguments(instance);
    }

    if (!installed && !zexoraHorizonPrepareRoot(root, javaDirs.first(), error)) {
        QMessageBox box(QMessageBox::Warning, title, error, QMessageBox::Ok, parent);
        box.setTextFormat(Qt::PlainText);
        box.exec();
        return;
    }

    if (!zexoraHorizonLaunch(parent, executable, arguments, installed ? QString() : root))
        return;
    QMessageBox::information(parent, title,
        zexoraText("Horizon process started. Game startup is not verified. Use Horizon setup for errors and account sign-in.",
            "Процесс Horizon запущен. Запуск игры не подтверждён. Для ошибок и входа используйте настройки Horizon.",
            "Процес Horizon запущено. Запуск гри не підтверджено. Для помилок і входу використовуйте налаштування Horizon."));
}

inline bool zexoraHorizonIsolationTest()
{
    QTemporaryDir temp;
    if (!temp.isValid())
        return false;
    const auto java = temp.filePath("instances");
    const auto horizon = temp.filePath("horizon-experimental");
    if (!QDir().mkpath(java))
        return false;
    QString error;
    if (zexoraHorizonPrepareRoot(java, java, error)
        || zexoraHorizonPrepareRoot(QDir(java).filePath("horizon"), java, error)
        || zexoraHorizonPrepareRoot(temp.path(), java, error)
        || !zexoraHorizonPrepareRoot(horizon, java, error))
        return false;
    const auto env = zexoraHorizonEnvironment(horizon);
    return QDir(java).isEmpty()
        && env.value("HORIZON_LAUNCHER_HOME") == QDir(horizon).filePath("launcher")
        && env.value("HORIZON_HOME") == QDir(horizon).filePath("game")
        && env.value("HORIZON_LAUNCHER_LOCATION_FILE") == QDir(horizon).filePath("location.json")
        && QFileInfo(QDir(horizon).filePath("launcher")).isDir()
        && QFileInfo(QDir(horizon).filePath("game")).isDir();
}
