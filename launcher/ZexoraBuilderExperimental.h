// SPDX-License-Identifier: GPL-3.0-only
#pragma once
#include "ZexoraStrings.h"
#include <QFile>
#include <QFileInfo>
#include <QFileDialog>
#include <QInputDialog>
#include <QLineEdit>
#include <QMessageBox>
#include <QProcess>
#include <QProcessEnvironment>
#include <QProgressDialog>
#include <QEventLoop>
#include <QTimer>
#include <QTemporaryDir>
#include <QStandardPaths>
#include <QRegularExpression>

inline bool zexoraRunTool(QWidget* parent, const QString& script, const QStringList& args,
                          const QByteArray& input, QString& output)
{
    QString python;
    bool usePythonLauncher = false;
    for (const auto& name : {QStringLiteral("python3"), QStringLiteral("python"), QStringLiteral("py")}) {
        const auto candidate = QStandardPaths::findExecutable(name);
        if (candidate.isEmpty())
            continue;
        QProcess probe;
        auto arguments = QStringList{QStringLiteral("-I"), QStringLiteral("--version")};
        if (name == QStringLiteral("py"))
            arguments.prepend(QStringLiteral("-3"));
        probe.start(candidate, arguments);
        if (!probe.waitForFinished(1500)) {
            if (probe.state() != QProcess::NotRunning) {
                probe.kill();
                probe.waitForFinished(250);
            }
            continue;
        }
        if (probe.exitStatus() == QProcess::NormalExit && probe.exitCode() == 0
            && (probe.readAllStandardOutput() + probe.readAllStandardError()).startsWith("Python 3.")) {
            python = candidate;
            usePythonLauncher = name == QStringLiteral("py");
            break;
        }
    }
    if (python.isEmpty()) {
        QMessageBox::warning(parent, QStringLiteral("Zexora"),
            zexoraText("Python 3 is required for this tool.", "Для этого инструмента нужен Python 3.", "Для цього інструмента потрібен Python 3."));
        return false;
    }
    QTemporaryDir temp;
    if (!temp.isValid())
        return false;
    const auto path = temp.filePath(script);
    if (!QFile::copy(QStringLiteral(":/zexora-tools/") + script, path)) {
        QMessageBox::warning(parent, QStringLiteral("Zexora"), QStringLiteral("Bundled tool missing"));
        return false;
    }
    QProcess process;
    QProgressDialog progress(zexoraText("Preparing instance...", "Подготовка сборки...", "Підготовка збірки..."),
        zexoraText("Cancel", "Отмена", "Скасувати"), 0, 0, parent);
    progress.setWindowModality(Qt::WindowModal);
    progress.setMinimumDuration(0);
    QEventLoop loop;
    QTimer timeout;
    timeout.setSingleShot(true);
    bool cancelled = false;
    QObject::connect(&progress, &QProgressDialog::canceled, &loop, [&] {
        cancelled = true;
        process.kill();
    });
    QObject::connect(&timeout, &QTimer::timeout, &loop, [&] {
        cancelled = true;
        process.kill();
    });
    QObject::connect(&process, &QProcess::finished, &loop, &QEventLoop::quit);
    QObject::connect(&process, &QProcess::errorOccurred, &loop, [&](QProcess::ProcessError error) {
        if (error == QProcess::FailedToStart)
            loop.quit();
    });
    QObject::connect(&process, &QProcess::started, &loop, [&] {
        process.write(input);
        process.closeWriteChannel();
    });
    auto env = QProcessEnvironment::systemEnvironment();
    for (const auto& key : {"OPENROUTER_API_KEY", "OPENAI_API_KEY", "ZEXORA_SHARED_AI_URL", "ZEXORA_GATEWAY_SECRET"}) env.remove(QString::fromLatin1(key));
    process.setProcessEnvironment(env);
    process.setWorkingDirectory(temp.path());
    auto arguments = QStringList{QStringLiteral("-I"), path};
    if (usePythonLauncher)
        arguments.prepend(QStringLiteral("-3"));
    process.start(python, arguments + args);
    timeout.start(300000);
    progress.show();
    if (process.state() != QProcess::NotRunning)
        loop.exec();
    timeout.stop();
    progress.hide();
    output = QString::fromUtf8(process.readAllStandardOutput()).trimmed();
    if (cancelled)
        return false;
    if (process.error() == QProcess::FailedToStart || process.exitStatus() != QProcess::NormalExit || process.exitCode() != 0) {
        QMessageBox box(QMessageBox::Warning, QStringLiteral("Zexora"),
            zexoraText("Tool failed:", "Ошибка инструмента:", "Помилка інструмента:") + QStringLiteral("\n")
            + QString::fromUtf8(process.readAllStandardError()).right(3000), QMessageBox::Ok, parent);
        box.setTextFormat(Qt::PlainText);
        box.exec();
        return false;
    }
    return true;
}

inline QString zexoraBuildPack(QWidget* parent, const QString& output)
{
    bool ok = false;
    const QString title = QStringLiteral("AI Builder (Experimental)");
    const auto mc = QInputDialog::getText(parent, title, zexoraText("Minecraft version", "Версия Minecraft", "Версія Minecraft"),
        QLineEdit::Normal, QStringLiteral("1.21.1"), &ok).trimmed();
    if (!ok || mc.isEmpty()) return {};
    const auto automatic = zexoraText("Auto (match all mods)", "Авто (по совместимости модов)", "Авто (за сумісністю модів)");
    const auto choice = QInputDialog::getItem(parent, title, zexoraText("Mod loader", "Загрузчик модов", "Завантажувач модів"),
        {automatic, QStringLiteral("NeoForge"), QStringLiteral("Forge"), QStringLiteral("Fabric"), QStringLiteral("Quilt")}, 0, false, &ok);
    if (!ok) return {};
    const auto loader = choice == automatic ? QStringLiteral("auto") : choice.toLower();
    QStringList loaderArgs{QStringLiteral("--loader"), loader};
    if (choice != automatic) {
        const auto version = QInputDialog::getText(parent, title,
            zexoraText("Loader version (leave blank for automatic selection)", "Версия загрузчика (оставь пустой для автоподбора)",
                       "Версія завантажувача (залиш порожньою для автодобору)"), QLineEdit::Normal, {}, &ok).trimmed();
        if (!ok) return {};
        if (!version.isEmpty())
            loaderArgs << QStringLiteral("--loader-version") << version;
    }
    QString suggested;
    const auto cloud = zexoraText("Zexora cloud AI", "Облачный ИИ Zexora", "Хмарний ШІ Zexora");
    const auto local = zexoraText("Installed local model", "Установленная локальная модель", "Встановлена локальна модель");
    const auto manual = zexoraText("Enter mods manually", "Ввести моды вручную", "Ввести моди вручну");
    const auto source = QInputDialog::getItem(parent, title, zexoraText("Choose mods", "Подбор модов", "Добір модів"),
                                              {cloud, manual, local}, 0, false, &ok);
    if (!ok) return {};
    if (source != manual) {
        QStringList planArgs;
        if (source == local) {
            const auto model = QInputDialog::getText(parent, title, zexoraText("Installed model name", "Имя установленной модели",
                "Назва встановленої моделі"), QLineEdit::Normal, {}, &ok).trimmed();
            if (!ok || model.isEmpty()) return {};
            planArgs << QStringLiteral("--local-plan") << model;
        } else {
            planArgs << QStringLiteral("--cloud-plan");
        }
        const auto prompt = source == cloud
            ? zexoraText("Describe the pack. Its description, Minecraft version and loader will be sent to OpenRouter via Zexora.",
                         "Опишите сборку. Zexora отправит описание, версию Minecraft и загрузчик в OpenRouter.",
                         "Опишіть збірку. Zexora надішле опис, версію Minecraft і завантажувач в OpenRouter.")
            : zexoraText("Describe your modpack", "Опишите сборку", "Опишіть збірку");
        const auto wish = QInputDialog::getMultiLineText(parent, title, prompt, {}, &ok).trimmed();
        if (!ok) return {};
        if (wish.size() > 1500) {
            QMessageBox::warning(parent, title, zexoraText("Maximum 1500 characters.", "Максимум 1500 символов.", "Максимум 1500 символів."));
            return {};
        }
        if (!wish.isEmpty()) {
            planArgs << QStringLiteral("--mc") << mc << QStringLiteral("--loader") << loader;
            zexoraRunTool(parent, QStringLiteral("zexora_builder.py"), planArgs, wish.toUtf8(), suggested);
        }
    }
    const auto projects = QInputDialog::getMultiLineText(parent, title,
        zexoraText("Modrinth project slugs (space separated)", "Идентификаторы модов Modrinth через пробел", "Ідентифікатори модів Modrinth через пробіл"), suggested, &ok);
    if (!ok || projects.trimmed().isEmpty()) return {};
    if (projects.size() > 15000) return {};
    const auto mods = projects.split(QRegularExpression(QStringLiteral("[\\s,]+")), Qt::SkipEmptyParts);
    const QRegularExpression token(QStringLiteral("^[A-Za-z0-9][A-Za-z0-9_.+\\-]{0,127}$"));
    for (const auto& mod : mods) {
        if (!token.match(mod).hasMatch()) {
            QMessageBox::warning(parent, title, zexoraText("Invalid project identifier", "Недопустимый идентификатор проекта", "Неприпустимий ідентифікатор проєкту"));
            return {};
        }
    }
    if (mods.size() > 100) return {};
    QString report;
    if (!zexoraRunTool(parent, QStringLiteral("zexora_builder.py"),
        loaderArgs + QStringList{QStringLiteral("--mc"), mc, QStringLiteral("--output"), output, QStringLiteral("--")} + mods, {}, report))
        return {};
    return QFileInfo::exists(output) ? output : QString();
}

