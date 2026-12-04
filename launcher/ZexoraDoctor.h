// SPDX-License-Identifier: GPL-3.0-only
#pragma once
#include "ZexoraStrings.h"
#include <QFile>
#include <QFileInfo>
#include <QFileDialog>
#include <QMessageBox>
#include <QStringList>
#include <QDir>

inline void zexoraDoctor(QWidget* parent)
{
    const auto path = QFileDialog::getOpenFileName(parent,
        zexoraText("Select Minecraft log", "Выберите лог Minecraft", "Виберіть лог Minecraft"),
        QString(), QStringLiteral("Logs (*.log *.txt);;All files (*)"));
    if (path.isEmpty())
        return;
    QFile file(path);
    if (!QFileInfo(path).isFile() || !file.open(QIODevice::ReadOnly) || file.size() > 16 * 1024 * 1024) {
        QMessageBox::warning(parent, QStringLiteral("Zexora Doctor"),
            zexoraText("Cannot read log (16 MiB limit).", "Не удалось прочитать лог (лимит 16 МиБ).", "Не вдалося прочитати лог (ліміт 16 МіБ)."));
        return;
    }
    const auto data = file.read(16 * 1024 * 1024 + 1);
    if (file.error() != QFileDevice::NoError || data.size() > 16 * 1024 * 1024) {
        QMessageBox::warning(parent, QStringLiteral("Zexora Doctor"),
            zexoraText("Cannot read log (16 MiB limit).", "Не удалось прочитать лог (лимит 16 МиБ).", "Не вдалося прочитати лог (ліміт 16 МіБ)."));
        return;
    }
    const auto log = QString::fromUtf8(data).toLower();
    QStringList hints;
    if (log.contains(QStringLiteral("unsupportedclassversionerror")))
        hints << zexoraText("Check the Java version required by Minecraft and its mods.", "Проверьте версию Java, необходимую Minecraft и модам.", "Перевірте версію Java, потрібну Minecraft і модам.");
    if (log.contains(QStringLiteral("outofmemoryerror")))
        hints << zexoraText("Check memory settings and reduce excessive mod or resource usage.", "Проверьте настройки памяти и нагрузку модов или ресурсов.", "Перевірте налаштування пам'яті й навантаження модів або ресурсів.");
    if (log.contains(QStringLiteral("incompatible mods")) || log.contains(QStringLiteral("mod resolution failed")) ||
        log.contains(QStringLiteral("missing mandatory dependencies")))
        hints << zexoraText("Check missing dependencies and Minecraft/loader compatibility.", "Проверьте зависимости и совместимость версии Minecraft и загрузчика.", "Перевірте залежності й сумісність версії Minecraft та завантажувача.");
    if (log.contains(QStringLiteral("mixin apply failed")) || log.contains(QStringLiteral("mixintransformererror")))
        hints << zexoraText("A mod transformation failed. Check the named mod and recent changes.", "Ошибка трансформации мода. Проверьте указанный мод и последние изменения.", "Помилка трансформації мода. Перевірте вказаний мод та останні зміни.");
    if (log.contains(QStringLiteral("glfw error")))
        hints << zexoraText("Check graphics drivers and the supported OpenGL version.", "Проверьте драйверы видеокарты и поддержку OpenGL.", "Перевірте драйвери відеокарти й підтримку OpenGL.");
    if (hints.isEmpty())
        hints << zexoraText("No known pattern found. This does not prove the instance is healthy.", "Известные признаки не найдены. Это не означает, что сборка исправна.", "Відомих ознак не знайдено. Це не означає, що збірка справна.");
    hints << zexoraText("Local heuristic analysis only. No files changed or sent online.", "Локальный анализ по правилам. Файлы не изменены и не отправлены в сеть.", "Локальний аналіз за правилами. Файли не змінено й не надіслано в мережу.");
    QMessageBox box(QMessageBox::Information, QStringLiteral("Zexora Doctor"), hints.join(QStringLiteral("\n\n")), QMessageBox::Ok, parent);
    box.setTextFormat(Qt::PlainText);
    box.exec();
}
