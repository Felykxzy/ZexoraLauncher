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
#include <QProgressDialog>
#include <QEventLoop>
#include <QTimer>
#include <QTemporaryDir>
#include <QStandardPaths>
#include <QRegularExpression>

inline bool zexoraRunTool(QWidget* parent, const QString& script, const QStringList& args,
                          const QByteArray& input, QString& output)
{
    auto python = QStandardPaths::findExecutable(QStringLiteral("python3"));
    if (python.isEmpty())
        python = QStandardPaths::findExecutable(QStringLiteral("python"));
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
    process.setWorkingDirectory(temp.path());
    process.start(python, QStringList{QStringLiteral("-I"), path} + args);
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
    const QString title = QStringLiteral("Zexora Builder");
    const auto mc = QInputDialog::getText(parent, title, zexoraText("Minecraft version", "Версия Minecraft", "Версія Minecraft"),
        QLineEdit::Normal, QStringLiteral("1.21.1"), &ok).trimmed();
    if (!ok || mc.isEmpty()) return {};
    const auto loader = QInputDialog::getItem(parent, title, zexoraText("Mod loader", "Загрузчик модов", "Завантажувач модів"),
        {QStringLiteral("fabric"), QStringLiteral("forge"), QStringLiteral("neoforge"), QStringLiteral("quilt")}, 0, false, &ok);
    if (!ok) return {};
    const auto lv = QInputDialog::getText(parent, title, zexoraText("Exact loader version", "Точная версия загрузчика", "Точна версія завантажувача"),
        QLineEdit::Normal, QString(), &ok).trimmed();
    if (!ok || lv.isEmpty()) return {};
    QString suggested;
    if (!qEnvironmentVariableIsEmpty("ZEXORA_SHARED_AI_URL") &&
        QMessageBox::question(parent, title, zexoraText(
            "Use configured shared AI? Your description will be sent to that service. Do not include personal information.",
            "Использовать настроенный ИИ? Описание будет отправлено сервису. Не указывайте личные данные.",
            "Використати налаштований ШІ? Опис буде надіслано сервісу. Не вказуйте особистих даних.")) == QMessageBox::Yes) {
        const auto wish = QInputDialog::getMultiLineText(parent, title,
            zexoraText("Describe your modpack", "Опишите сборку", "Опишіть збірку"), QString(), &ok);
        if (!ok) return {};
        if (!wish.trimmed().isEmpty())
            zexoraRunTool(parent, QStringLiteral("zexora_builder.py"),
                {QStringLiteral("--ai-plan"), QStringLiteral("--mc"), mc, QStringLiteral("--loader"), loader},
                wish.toUtf8(), suggested);
    }
    const auto projects = QInputDialog::getMultiLineText(parent, title,
        zexoraText("Modrinth project slugs (space separated)", "Идентификаторы модов Modrinth через пробел", "Ідентифікатори модів Modrinth через пробіл"), suggested, &ok);
    if (!ok || projects.trimmed().isEmpty()) return {};
    const auto mods = projects.split(QRegularExpression(QStringLiteral("[\\s,]+")), Qt::SkipEmptyParts);
    const QRegularExpression token(QStringLiteral("^[A-Za-z0-9][A-Za-z0-9_.+\\-]{0,127}$"));
    for (const auto& mod : mods) {
        if (!token.match(mod).hasMatch()) {
            QMessageBox::warning(parent, title, zexoraText("Invalid project identifier", "Недопустимый идентификатор проекта", "Неприпустимий ідентифікатор проєкту"));
            return {};
        }
    }
    QString report;
    if (!zexoraRunTool(parent, QStringLiteral("zexora_builder.py"),
        QStringList{QStringLiteral("--mc"), mc, QStringLiteral("--loader"), loader, QStringLiteral("--loader-version"), lv,
                    QStringLiteral("--output"), output, QStringLiteral("--")} + mods, {}, report))
        return {};
    return QFileInfo::exists(output) ? output : QString();
}

inline QString zexoraMigrateLegacy(QWidget* parent, const QString& output)
{
    const auto source = QFileDialog::getExistingDirectory(parent,
        zexoraText("Select a closed Zexora 2.x instance", "Выберите закрытую сборку Zexora 2.x", "Виберіть закриту збірку Zexora 2.x"));
    if (source.isEmpty()) return {};
    if (QMessageBox::question(parent, QStringLiteral("Zexora"),
        zexoraText("Close the old launcher and game before importing. Continue?", "Закройте старый лаунчер и игру перед импортом. Продолжить?", "Закрийте старий лаунчер і гру перед імпортом. Продовжити?")) != QMessageBox::Yes)
        return {};
    bool ok;
    const auto lv = QInputDialog::getText(parent, QStringLiteral("Zexora"),
        zexoraText("Loader version override (leave blank if saved)", "Версия загрузчика (пусто, если сохранена)", "Версія завантажувача (порожньо, якщо збережена)"),
        QLineEdit::Normal, QString(), &ok).trimmed();
    if (!ok) return {};
    QStringList args{source, output};
    if (!lv.isEmpty())
        args << QStringLiteral("--loader-version") << lv;
    QString report;
    if (!zexoraRunTool(parent, QStringLiteral("zexora_migrate.py"), args, {}, report))
        return {};
    return QFileInfo::exists(output) ? output : QString();
}
